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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
        const val EXTRA_CHANNEL_TITLES = "extra_channel_titles"
        const val EXTRA_CHANNEL_URLS = "extra_channel_urls"
        const val EXTRA_CHANNEL_CATEGORIES = "extra_channel_categories"
        const val EXTRA_CHANNEL_REFERERS = "extra_channel_referers"
        const val EXTRA_CHANNEL_USER_AGENTS = "extra_channel_user_agents"
        const val EXTRA_CHANNEL_WEB_RESOLVE = "extra_channel_web_resolve"
        const val EXTRA_CHANNEL_INDEX = "extra_channel_index"
        const val EXTRA_IS_VOD = "extra_is_vod"
        private const val SEEK_INCREMENT_MS = 10_000L
    }

    private lateinit var binding: ActivityPlayerBinding
    private var player: ExoPlayer? = null
    private var activeWebView: WebView? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var webTimeoutRunnable: Runnable? = null
    private var playerInitialized = false
    private var resolveJob: Job? = null
    private var channelTitles: ArrayList<String> = arrayListOf()
    private var channelUrls: ArrayList<String> = arrayListOf()
    private var channelCategories: ArrayList<String> = arrayListOf()
    private var channelReferers: ArrayList<String> = arrayListOf()
    private var channelUserAgents: ArrayList<String> = arrayListOf()
    private var channelWebResolve: BooleanArray = booleanArrayOf()
    private var currentChannelIndex: Int = 0
    private var isVodContent: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        channelTitles = intent.getStringArrayListExtra(EXTRA_CHANNEL_TITLES) ?: arrayListOf()
        channelUrls = intent.getStringArrayListExtra(EXTRA_CHANNEL_URLS) ?: arrayListOf()
        channelCategories = intent.getStringArrayListExtra(EXTRA_CHANNEL_CATEGORIES) ?: arrayListOf()
        channelReferers = intent.getStringArrayListExtra(EXTRA_CHANNEL_REFERERS) ?: arrayListOf()
        channelUserAgents = intent.getStringArrayListExtra(EXTRA_CHANNEL_USER_AGENTS) ?: arrayListOf()
        channelWebResolve = intent.getBooleanArrayExtra(EXTRA_CHANNEL_WEB_RESOLVE) ?: booleanArrayOf()
        currentChannelIndex = intent.getIntExtra(EXTRA_CHANNEL_INDEX, 0).coerceAtLeast(0)
        isVodContent = intent.getBooleanExtra(EXTRA_IS_VOD, false)

        binding.playerView.setOnClickListener { binding.playerView.showController() }
        startSelectedChannel()
    }

    private fun startSelectedChannel() {
        resolveJob?.cancel()
        cleanupWebView()
        playerInitialized = false
        player?.release()
        player = null
        binding.playerView.player = null

        val fromList = channelUrls.isNotEmpty() && currentChannelIndex in channelUrls.indices
        val title = if (fromList) channelTitles.getOrNull(currentChannelIndex).orEmpty()
            else intent.getStringExtra(EXTRA_TITLE) ?: "Serkan Hocam TV"
        val rawUrl = if (fromList) channelUrls[currentChannelIndex]
            else intent.getStringExtra(EXTRA_URL).orEmpty()
        val category = if (fromList) channelCategories.getOrNull(currentChannelIndex).orEmpty()
            else intent.getStringExtra(EXTRA_CATEGORY) ?: "Canlı Yayın"
        val referer = if (fromList) channelReferers.getOrNull(currentChannelIndex)?.ifBlank { null }
            else intent.getStringExtra(EXTRA_REFERER)
        val userAgent = if (fromList) channelUserAgents.getOrNull(currentChannelIndex)?.ifBlank { null }
            else intent.getStringExtra(EXTRA_USER_AGENT)
        val effectiveUserAgent = userAgent ?: StreamRepository.DEFAULT_USER_AGENT

        if (rawUrl.isBlank()) {
            Toast.makeText(this, "Yayın adresi bulunamadı.", Toast.LENGTH_SHORT).show()
            return
        }

        resolveJob = lifecycleScope.launch {
            binding.playerLoading.visibility = View.VISIBLE
            binding.tvResolvingHint.text = "Yayın türü ve akış adresi kontrol ediliyor..."
            binding.tvResolvingHint.visibility = View.VISIBLE
            try {
                val resolved = resolveStreamUrl(rawUrl, referer, effectiveUserAgent)
                if (isFinishing || isDestroyed) return@launch
                when (resolved.status) {
                    ResolveStatus.READY -> initializeExoPlayer(
                        streamUrl = resolved.url,
                        mimeType = resolved.mimeType,
                        referer = resolved.referer,
                        userAgent = effectiveUserAgent
                    )
                    ResolveStatus.NEEDS_WEBVIEW -> {
                        binding.tvResolvingHint.text = "Embed/JS oynatıcıdan yayın yakalanıyor..."
                        interceptStreamWithWebView(
                            pageUrl = resolved.url,
                            referer = resolved.referer,
                            userAgent = effectiveUserAgent,
                            onStreamFound = { interceptedUrl ->
                                if (!isFinishing && !isDestroyed) {
                                    initializeExoPlayer(
                                        streamUrl = interceptedUrl,
                                        mimeType = detectMimeType(interceptedUrl, ""),
                                        referer = resolved.url,
                                        userAgent = effectiveUserAgent
                                    )
                                }
                            },
                            onNotFound = {
                                if (!isFinishing && !isDestroyed) {
                                    binding.playerLoading.visibility = View.GONE
                                    Toast.makeText(
                                        this@PlayerActivity,
                                        "Bağlantı video değil, web sayfası döndürüyor ve akış bulunamadı.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (!isFinishing && !isDestroyed) {
                    binding.playerLoading.visibility = View.GONE
                    binding.tvResolvingHint.visibility = View.GONE
                    Toast.makeText(
                        this@PlayerActivity,
                        "Yayın açılırken hata oluştu: ${error.localizedMessage ?: error.javaClass.simpleName}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun changeChannel(step: Int) {
        if (isVodContent || channelUrls.isEmpty()) return
        val next = currentChannelIndex + step
        if (next !in channelUrls.indices) {
            Toast.makeText(this, if (step > 0) "Son kanal" else "İlk kanal", Toast.LENGTH_SHORT).show()
            return
        }
        currentChannelIndex = next
        startSelectedChannel()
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

        try {
            require(streamUrl.startsWith("http://", true) || streamUrl.startsWith("https://", true) ||
                streamUrl.startsWith("rtsp://", true)) { "Desteklenmeyen yayın adresi" }
            val exoPlayer = ExoPlayer.Builder(this)
                .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
                .setLoadControl(loadControl)
                .build()

            player = exoPlayer
            binding.playerView.player = exoPlayer

            val mediaItemBuilder = MediaItem.Builder().setUri(Uri.parse(streamUrl))
            if (!mimeType.isNullOrBlank()) mediaItemBuilder.setMimeType(mimeType)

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
        } catch (error: Exception) {
            player?.release()
            player = null
            binding.playerView.player = null
            binding.playerLoading.visibility = View.GONE
            binding.tvResolvingHint.visibility = View.GONE
            Toast.makeText(
                this,
                "Oynatıcı başlatılamadı: ${error.localizedMessage ?: error.javaClass.simpleName}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun seekVodBy(deltaMs: Long) {
        val activePlayer = player ?: return
        val target = (activePlayer.currentPosition + deltaMs).coerceAtLeast(0L)
        val duration = activePlayer.duration
        activePlayer.seekTo(if (duration != C.TIME_UNSET && duration >= 0L) target.coerceAtMost(duration) else target)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (!isVodContent) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_DPAD_UP -> {
                        changeChannel(-1)
                        return true
                    }
                    KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        changeChannel(1)
                        return true
                    }
                }
            } else {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        seekVodBy(-SEEK_INCREMENT_MS)
                        binding.playerView.showController()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        seekVodBy(SEEK_INCREMENT_MS)
                        binding.playerView.showController()
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            finish()
            return true
        }

        // Live TV: only channel keys / vertical D-pad change channels.
        // VOD: horizontal D-pad and media seek keys only move the playhead.
        if (!isVodContent) {
            when (keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_DPAD_UP -> {
                    changeChannel(-1)
                    return true
                }
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    changeChannel(1)
                    return true
                }
            }
        } else {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    seekVodBy(-SEEK_INCREMENT_MS)
                    binding.playerView.showController()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    seekVodBy(SEEK_INCREMENT_MS)
                    binding.playerView.showController()
                    return true
                }
            }
        }

        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            player?.let { p -> if (p.isPlaying) p.pause() else p.play() }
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
        resolveJob?.cancel()
        cleanupWebView()
        player?.release()
        player = null
        super.onDestroy()
    }
}
