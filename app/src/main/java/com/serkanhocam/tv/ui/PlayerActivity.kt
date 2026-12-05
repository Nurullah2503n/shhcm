package com.serkanhocam.tv.ui

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.serkanhocam.tv.databinding.ActivityPlayerBinding
import com.serkanhocam.tv.network.StreamRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.jsoup.Jsoup

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_URL = "extra_url"
        const val EXTRA_CATEGORY = "extra_category"
        const val EXTRA_REFERER = "extra_referer"
        const val EXTRA_USER_AGENT = "extra_user_agent"
        const val EXTRA_WEB_RESOLVE = "extra_web_resolve"
    }

    private lateinit var binding: ActivityPlayerBinding
    private var player: ExoPlayer? = null
    private var activeWebView: WebView? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var webTimeoutRunnable: Runnable? = null
    private var playerInitialized = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Serkan Hocam TV"
        val rawUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        val category = intent.getStringExtra(EXTRA_CATEGORY) ?: "Canlı Yayın"
        val referer = intent.getStringExtra(EXTRA_REFERER)
        val userAgent = intent.getStringExtra(EXTRA_USER_AGENT) ?: StreamRepository.DEFAULT_USER_AGENT

        binding.tvPlayerTitle.text = "$title  •  $category"
        binding.btnBackPlayer.setOnClickListener { finish() }

        if (rawUrl.isBlank()) {
            Toast.makeText(this, "Yayın adresi bulunamadı.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        lifecycleScope.launch {
            binding.playerLoading.visibility = View.VISIBLE
            binding.tvResolvingHint.text = "Yayın türü ve akış adresi kontrol ediliyor..."
            binding.tvResolvingHint.visibility = View.VISIBLE

            val resolved = resolveStreamUrl(rawUrl, referer, userAgent)
            when (resolved.status) {
                ResolveStatus.READY -> {
                    initializeExoPlayer(
                        streamUrl = resolved.url,
                        mimeType = resolved.mimeType,
                        referer = resolved.referer,
                        userAgent = userAgent
                    )
                }
                ResolveStatus.NEEDS_WEBVIEW -> {
                    binding.tvResolvingHint.text = "Embed/JS oynatıcıdan yayın yakalanıyor..."
                    interceptStreamWithWebView(
                        pageUrl = resolved.url,
                        referer = resolved.referer,
                        userAgent = userAgent,
                        onStreamFound = { interceptedUrl ->
                            val mime = detectMimeType(interceptedUrl, "")
                            initializeExoPlayer(
                                streamUrl = interceptedUrl,
                                mimeType = mime,
                                referer = resolved.url,
                                userAgent = userAgent
                            )
                        },
                        onNotFound = {
                            if (!isFinishing && !isDestroyed) {
                                binding.playerLoading.visibility = View.GONE
                                Toast.makeText(
                                    this@PlayerActivity,
                                    "Bağlantı video değil, web sayfası döndürüyor ve akış bulunamadı.",
                                    Toast.LENGTH_LONG
                                ).show()
                                finish()
                            }
                        }
                    )
                }
            }
        }
    }

    private enum class ResolveStatus {
        READY,
        NEEDS_WEBVIEW
    }

    private data class ResolvedResult(
        val status: ResolveStatus,
        val url: String,
        val mimeType: String?,
        val referer: String
    )

    private suspend fun resolveStreamUrl(
        rawUrl: String,
        referer: String?,
        userAgent: String
    ): ResolvedResult = withContext(Dispatchers.IO) {
        val effectiveRef = referer?.takeIf { it.isNotBlank() } ?: rawUrl
        val (finalUrl, peekBody) = requestPeek(rawUrl, effectiveRef, userAgent)
        val trimmed = peekBody.trimStart()

        val detectedMime = detectMimeType(finalUrl, trimmed)
        if (detectedMime != null) {
            return@withContext ResolvedResult(
                status = ResolveStatus.READY,
                url = finalUrl,
                mimeType = detectedMime,
                referer = effectiveRef
            )
        }

        val isHtml = trimmed.startsWith("<!DOCTYPE", ignoreCase = true) ||
            trimmed.startsWith("<html", ignoreCase = true) ||
            trimmed.contains("<html", ignoreCase = true)

        if (isHtml) {
            val extractedStream = extractStreamFromHtml(peekBody, finalUrl, userAgent)
            if (!extractedStream.isNullOrBlank()) {
                return@withContext ResolvedResult(
                    status = ResolveStatus.READY,
                    url = extractedStream,
                    mimeType = detectMimeType(extractedStream, ""),
                    referer = finalUrl
                )
            }
            return@withContext ResolvedResult(
                status = ResolveStatus.NEEDS_WEBVIEW,
                url = finalUrl,
                mimeType = null,
                referer = effectiveRef
            )
        }

        ResolvedResult(
            status = ResolveStatus.READY,
            url = finalUrl,
            mimeType = null,
            referer = effectiveRef
        )
    }

    private fun detectMimeType(url: String, bodyPrefix: String): String? {
        val lowerUrl = url.lowercase()
        val lowerBody = bodyPrefix.trimStart().lowercase()
        return when {
            lowerBody.startsWith("#extm3u") || lowerUrl.contains(".m3u8") -> MimeTypes.APPLICATION_M3U8
            lowerBody.contains("<mpd") || lowerUrl.contains(".mpd") -> MimeTypes.APPLICATION_MPD
            lowerBody.contains("<smoothstreamingmedia") || lowerUrl.contains(".ism") -> MimeTypes.APPLICATION_SS
            else -> null
        }
    }

    private fun requestPeek(targetUrl: String, currentRef: String, userAgent: String): Pair<String, String> {
        return try {
            val req = Request.Builder()
                .url(targetUrl)
                .header("User-Agent", userAgent)
                .header("Referer", currentRef)
                .header("Accept", "*/*")
                .build()
            StreamRepository.okHttpClient.newCall(req).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                val peek = resp.body?.source()?.let { src ->
                    src.request(65536L)
                    src.buffer.clone().readUtf8()
                }.orEmpty()
                finalUrl to peek
            }
        } catch (_: Exception) {
            targetUrl to ""
        }
    }

    private fun extractStreamFromHtml(html: String, pageUrl: String, userAgent: String): String? {
        val patterns = listOf(
            Regex("""https?://[^\s"'<>\\]+\.m3u8(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE),
            Regex("""https?://[^\s"'<>\\]+\.mpd(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE),
            Regex("""https?://[^\s"'<>\\]+\.mp4(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
        )
        for (pattern in patterns) {
            pattern.find(html)?.value?.replace("\\/", "/")?.let { return it }
        }

        val doc = Jsoup.parse(html, pageUrl)
        val iframeUrl = doc.selectFirst("iframe[src]")?.absUrl("src")
        if (!iframeUrl.isNullOrBlank() && iframeUrl != pageUrl) {
            val (_, iframeHtml) = requestPeek(iframeUrl, pageUrl, userAgent)
            for (pattern in patterns) {
                pattern.find(iframeHtml)?.value?.replace("\\/", "/")?.let { return it }
            }
        }
        return null
    }

    private fun interceptStreamWithWebView(
        pageUrl: String,
        referer: String,
        userAgent: String,
        onStreamFound: (String) -> Unit,
        onNotFound: () -> Unit
    ) {
        val webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.userAgentString = userAgent
        }
        activeWebView = webView

        var resolved = false
        val timeout = Runnable {
            if (!resolved) {
                resolved = true
                cleanupWebView()
                onNotFound()
            }
        }
        webTimeoutRunnable = timeout

        fun checkCandidateUrl(url: String?) {
            if (resolved || url.isNullOrBlank()) return
            val lower = url.lowercase()
            if (lower.contains(".m3u8") || lower.contains(".mpd") || lower.contains(".mp4")) {
                resolved = true
                webTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                mainHandler.post {
                    cleanupWebView()
                    onStreamFound(url)
                }
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                checkCandidateUrl(request?.url?.toString())
                return super.shouldInterceptRequest(view, request)
            }

            override fun onLoadResource(view: WebView?, url: String?) {
                checkCandidateUrl(url)
                super.onLoadResource(view, url)
            }
        }

        mainHandler.postDelayed(timeout, 8000L)
        val headers = if (referer.isNotBlank()) mapOf("Referer" to referer) else emptyMap()
        webView.loadUrl(pageUrl, headers)
    }

    private fun cleanupWebView() {
        webTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        webTimeoutRunnable = null
        activeWebView?.apply {
            stopLoading()
            destroy()
        }
        activeWebView = null
    }

    private fun initializeExoPlayer(
        streamUrl: String,
        mimeType: String?,
        referer: String,
        userAgent: String
    ) {
        if (playerInitialized || isFinishing || isDestroyed) return
        playerInitialized = true

        player?.release()

        val headers = mutableMapOf(
            "User-Agent" to userAgent,
            "Referer" to referer
        )
        if (referer.startsWith("http")) {
            headers["Origin"] = referer.trimEnd('/')
        }

        val dataSourceFactory = OkHttpDataSource.Factory(StreamRepository.okHttpClient)
            .setDefaultRequestProperties(headers)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 2_500, 5_000)
            .build()

        val exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(loadControl)
            .build()

        player = exoPlayer
        binding.playerView.player = exoPlayer

        val mediaItemBuilder = MediaItem.Builder().setUri(Uri.parse(streamUrl))
        if (!mimeType.isNullOrBlank()) {
            mediaItemBuilder.setMimeType(mimeType)
        }

        exoPlayer.setMediaItem(mediaItemBuilder.build())
        exoPlayer.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
        exoPlayer.playWhenReady = true

        exoPlayer.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        binding.playerLoading.visibility = View.VISIBLE
                    }
                    Player.STATE_READY -> {
                        binding.playerLoading.visibility = View.GONE
                        binding.tvResolvingHint.visibility = View.GONE
                    }
                    Player.STATE_ENDED -> {
                        binding.playerLoading.visibility = View.GONE
                    }
                    else -> Unit
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                binding.playerLoading.visibility = View.GONE
                binding.tvResolvingHint.visibility = View.GONE
                Toast.makeText(
                    this@PlayerActivity,
                    "Yayın açılamadı (${error.errorCodeName}).",
                    Toast.LENGTH_LONG
                ).show()
            }
        })

        exoPlayer.prepare()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            finish()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            player?.let { p ->
                if (p.isPlaying) p.pause() else p.play()
            }
            binding.playerView.showController()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    override fun onDestroy() {
        cleanupWebView()
        player?.release()
        player = null
        super.onDestroy()
    }
}
