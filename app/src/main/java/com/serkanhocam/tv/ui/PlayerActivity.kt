package com.serkanhocam.tv.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import java.util.Locale
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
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
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.ui.PlayerView
import com.serkanhocam.tv.databinding.ActivityPlayerBinding
import com.serkanhocam.tv.model.PlaybackQueue
import com.serkanhocam.tv.model.SectionType
import com.serkanhocam.tv.network.StreamRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.serkanhocam.tv.model.ChannelItem
import okhttp3.Call
import okhttp3.Request
import java.util.concurrent.TimeUnit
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

        private const val MAX_RETRIES = 5
        private const val SWITCH_DEBOUNCE_MS = 400L      // hızlı kanal geçişinde sadece son kanal açılır
        private const val STALL_TIMEOUT_MS = 12_000L     // bu süre tamponda takılırsa yayın yeniden bağlanır
        private const val PROGRESS_CHECK_MS = 2_000L     // görüntü ilerliyor mu kontrolü
        private const val FROZEN_TICKS_LIMIT = 3         // 3 x 2 sn ilerlemezse görüntü dondu say
        private const val BANNER_VISIBLE_MS = 3_500L
        private const val TOP_BAR_VISIBLE_MS = 4_000L
    }

    private lateinit var binding: ActivityPlayerBinding
    private var player: ExoPlayer? = null
    private var activeWebView: WebView? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var webTimeoutRunnable: Runnable? = null
    private var playerInitialized = false
    private var resolveJob: Job? = null
    private var playbackToken = 0

    // Ekran uyumasın / donma kontrolü / ağ dönüşü
    private var screenWakeLock: PowerManager.WakeLock? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var lastProgressPos = -1L
    private var frozenTicks = 0
    private val progressRunnable = object : Runnable {
        override fun run() {
            checkPlaybackProgress()
            mainHandler.postDelayed(this, PROGRESS_CHECK_MS)
        }
    }
    private val playbackClient by lazy {
        StreamRepository.okHttpClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
    @Volatile private var currentPeekCall: Call? = null

    // Donma / kopma önlemleri
    private var retryCount = 0
    private var stallRetries = 0
    private var mimeFallbackStep = 0
    private val retryRunnable = Runnable {
        player?.let {
            it.prepare()
            it.play()
        }
    }
    private val stallRunnable = Runnable { onStallDetected() }

    // Kanal geçişi (debounce) ve kanal adı bandı
    private var pendingItem: ChannelItem? = null
    private val pendingSwitchRunnable = Runnable {
        val item = pendingItem
        pendingItem = null
        if (item != null) playQueueItem(item)
    }
    // Üstteki Geri / kanal adı çubuğu: yayın başlayınca kaybolur, dokununca veya kumandada
    // OK / sarma / kanal geçişinde kısa süre görünür.
    private val hideTopBarRunnable = Runnable { binding.playerTopBar.visibility = View.GONE }
    private val bannerHideRunnable = Runnable { binding.channelBanner.visibility = View.GONE }

    // Kumanda: ekran üstü bilgi (OSD) ve rakamla kanal seçimi
    private val osdHideRunnable = Runnable { binding.tvOsd.visibility = View.GONE }
    private var numberBuffer = ""
    private val numberCommitRunnable = Runnable { commitNumberEntry() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Yayın izlerken ekran uyku moduna / ekran koruyucuya geçmesin
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding.root.keepScreenOn = true
        enterImmersiveMode()

        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Serkan Hocam TV"
        val rawUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        val category = intent.getStringExtra(EXTRA_CATEGORY) ?: "Canlı Yayın"
        val referer = intent.getStringExtra(EXTRA_REFERER)
        val userAgent = intent.getStringExtra(EXTRA_USER_AGENT) ?: StreamRepository.DEFAULT_USER_AGENT

        binding.btnBackPlayer.setOnClickListener { finish() }
        binding.playerView.setControllerVisibilityListener(
            PlayerView.ControllerVisibilityListener { visibility ->
                if (visibility == View.VISIBLE) showTopBar() else hideTopBar()
            }
        )
        // Fare/air-mouse ile player üzerine gelince üst çubuk görünür; dokunmada
        // kısa süre belirir ve kendi kendine kaybolur. Sürekli ekranda kalmaz.
        binding.playerView.setOnHoverListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> showTopBar()
                MotionEvent.ACTION_HOVER_EXIT -> hideTopBar()
            }
            false
        }
        binding.playerView.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_DOWN) showTopBar()
            false
        }

        if (rawUrl.isBlank()) {
            Toast.makeText(this, "Yayın adresi bulunamadı.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        // Liste bu yayınla eşleşmiyorsa (tek yayın) kanal geçişi kapalı kalsın
        if (PlaybackQueue.current()?.streamUrl != rawUrl) {
            PlaybackQueue.clear()
        }

        startPlayback(title, rawUrl, category, referer, userAgent)
        PlaybackQueue.current()?.let { showChannelBanner(it) }
    }

    private fun showTopBar(durationMs: Long = TOP_BAR_VISIBLE_MS) {
        binding.playerTopBar.visibility = View.VISIBLE
        mainHandler.removeCallbacks(hideTopBarRunnable)
        mainHandler.postDelayed(hideTopBarRunnable, durationMs)
    }

    private fun hideTopBar() {
        mainHandler.removeCallbacks(hideTopBarRunnable)
        binding.playerTopBar.visibility = View.GONE
    }

    private fun enterImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, binding.root).let { controller ->
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    /** Yeni bir yayını baştan çözümleyip oynatır; kanal geçişlerinde de bunu kullanır. */
    private fun startPlayback(
        title: String,
        rawUrl: String,
        category: String,
        referer: String?,
        userAgent: String
    ) {
        val token = ++playbackToken
        currentPeekCall?.cancel()
        mainHandler.removeCallbacks(retryRunnable)
        mainHandler.removeCallbacks(stallRunnable)
        stopProgressWatchdog()
        retryCount = 0
        stallRetries = 0
        mimeFallbackStep = 0
        resolveJob?.cancel()
        cleanupWebView()
        player?.release()
        player = null
        binding.playerView.player = null
        playerInitialized = false

        binding.tvPlayerTitle.text = "$title  •  $category"

        resolveJob = lifecycleScope.launch {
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
                            // Kullanıcı bu arada başka kanala geçtiyse eski yayını açma
                            if (token == playbackToken) {
                                val mime = detectMimeType(interceptedUrl, "")
                                initializeExoPlayer(
                                    streamUrl = interceptedUrl,
                                    mimeType = mime,
                                    referer = resolved.url,
                                    userAgent = userAgent
                                )
                            }
                        },
                        onNotFound = {
                            if (!isFinishing && !isDestroyed) {
                                binding.playerLoading.visibility = View.GONE
                                binding.tvResolvingHint.visibility = View.GONE
                                Toast.makeText(
                                    this@PlayerActivity,
                                    "Bağlantı video değil, web sayfası döndürüyor ve akış bulunamadı.",
                                    Toast.LENGTH_LONG
                                ).show()
                                // Kanal listesi varsa kullanıcı başka kanala geçebilsin
                                if (!PlaybackQueue.hasMultiple()) finish()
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
            // Yanıt vermeyen sunucu kanal geçişini dondurmasın: kısa zaman aşımı
            val client = StreamRepository.okHttpClient.newBuilder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .callTimeout(10, TimeUnit.SECONDS)
                .build()
            val call = client.newCall(req)
            currentPeekCall = call
            call.execute().use { resp ->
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

        val dataSourceFactory = OkHttpDataSource.Factory(playbackClient)
            .setDefaultRequestProperties(headers)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 2_500, 5_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(dataSourceFactory)
                    .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(6))
            )
            .setLoadControl(loadControl)
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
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
                        mainHandler.removeCallbacks(stallRunnable)
                        mainHandler.postDelayed(stallRunnable, STALL_TIMEOUT_MS)
                    }
                    Player.STATE_READY -> {
                        binding.playerLoading.visibility = View.GONE
                        binding.tvResolvingHint.visibility = View.GONE
                        hideTopBar()
                        mainHandler.removeCallbacks(stallRunnable)
                        retryCount = 0
                        stallRetries = 0
                    }
                    Player.STATE_ENDED -> {
                        binding.playerLoading.visibility = View.GONE
                        mainHandler.removeCallbacks(stallRunnable)
                    }
                    else -> Unit
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                mainHandler.removeCallbacks(stallRunnable)
                handlePlayerError(error)
            }
        })

        exoPlayer.prepare()
        startProgressWatchdog()
    }

    private fun isRetryableError(error: PlaybackException): Boolean {
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_TIMEOUT -> true
            else -> false
        }
    }

    private fun handlePlayerError(error: PlaybackException) {
        val p = player ?: return

        // Canlı yayında geride kalma: canlı noktaya dön
        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            p.seekToDefaultPosition()
            p.prepare()
            p.play()
            return
        }

        // Uzantısız adreslerde format tanınmadı: önce HLS, sonra DASH olarak dene
        if (error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED &&
            mimeFallbackStep < 2
        ) {
            val mime = if (mimeFallbackStep == 0) MimeTypes.APPLICATION_M3U8 else MimeTypes.APPLICATION_MPD
            mimeFallbackStep++
            val current = p.currentMediaItem
            if (current != null) {
                p.setMediaItem(current.buildUpon().setMimeType(mime).build())
                p.prepare()
                p.play()
                return
            }
        }

        // Geçici ağ kopmalarında otomatik yeniden bağlan
        if (isRetryableError(error) && retryCount < MAX_RETRIES) {
            retryCount++
            binding.playerLoading.visibility = View.VISIBLE
            showOsd("Bağlantı koptu, yeniden deneniyor ($retryCount/$MAX_RETRIES)...", 2_500L)
            mainHandler.removeCallbacks(retryRunnable)
            mainHandler.postDelayed(retryRunnable, 1_500L * retryCount)
            return
        }

        binding.playerLoading.visibility = View.GONE
        binding.tvResolvingHint.visibility = View.GONE
        Toast.makeText(
            this,
            "Yayın açılamadı (${error.errorCodeName}). Başka bir kanala geçebilirsiniz.",
            Toast.LENGTH_LONG
        ).show()
    }

    /** Yayın uzun süre tamponda takılırsa donma yerine yeniden bağlan. */
    private fun onStallDetected() {
        val p = player ?: return
        if (p.playbackState != Player.STATE_BUFFERING) return
        if (stallRetries < 4) {
            stallRetries++
            reconnectCurrent("Yayın takıldı, yeniden bağlanılıyor...")
        } else {
            showOsd("Yayın yanıt vermiyor. Başka bir kanalı deneyin.", 3_500L)
        }
    }

    /** Aynı yayını (canlıda canlı uca, filmde kaldığı yere) yeniden bağlar. */
    private fun reconnectCurrent(message: String) {
        val p = player ?: return
        showOsd(message, 2_500L)
        binding.playerLoading.visibility = View.VISIBLE
        val isLive = p.isCurrentMediaItemLive
        val resumeAt = p.currentPosition
        p.stop()
        if (!isLive && resumeAt > 0L) p.seekTo(resumeAt)
        p.prepare()
        p.play()
    }

    private fun startProgressWatchdog() {
        lastProgressPos = -1L
        frozenTicks = 0
        mainHandler.removeCallbacks(progressRunnable)
        mainHandler.postDelayed(progressRunnable, PROGRESS_CHECK_MS)
    }

    private fun stopProgressWatchdog() {
        mainHandler.removeCallbacks(progressRunnable)
        lastProgressPos = -1L
        frozenTicks = 0
    }

    /** Oynuyor görünüp görüntü ilerlemiyorsa (donma) yayını yeniden bağlar. */
    private fun checkPlaybackProgress() {
        val p = player ?: return
        if (!p.isPlaying) {
            lastProgressPos = -1L
            frozenTicks = 0
            return
        }
        val pos = p.currentPosition
        if (pos != lastProgressPos) {
            lastProgressPos = pos
            frozenTicks = 0
            return
        }
        frozenTicks++
        if (frozenTicks >= FROZEN_TICKS_LIMIT) {
            frozenTicks = 0
            reconnectCurrent("Görüntü dondu, yeniden bağlanılıyor...")
        }
    }

    // ---- Ekranın uyumaması -------------------------------------------------
    @Suppress("DEPRECATION")
    private fun acquireScreenLock() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding.root.keepScreenOn = true
        try {
            if (screenWakeLock?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            screenWakeLock = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ON_AFTER_RELEASE,
                "SerkanHocamTV:player"
            ).apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
            // İzin/yetki sorunu olsa bile FLAG_KEEP_SCREEN_ON zaten aktif
        }
    }

    private fun releaseScreenLock() {
        try {
            screenWakeLock?.takeIf { it.isHeld }?.release()
        } catch (_: Exception) {
        }
        screenWakeLock = null
    }

    // ---- İnternet geri gelince otomatik devam ------------------------------
    private fun registerNetworkWatcher() {
        if (networkCallback != null) return
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    mainHandler.post {
                        val p = player ?: return@post
                        if (p.playerError != null) {
                            retryCount = 0
                            p.prepare()
                            p.play()
                        }
                    }
                }
            }
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, callback)
            networkCallback = callback
        } catch (_: Exception) {
        }
    }

    private fun unregisterNetworkWatcher() {
        val callback = networkCallback ?: return
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
        }
        networkCallback = null
    }

    // ---------------------------------------------------------------------
    // Kumanda desteği (Android TV box / Smart TV)
    //
    //  Canlı yayın : Yukarı / CH+ = sonraki kanal, Aşağı / CH- = önceki kanal,
    //                rakam tuşları = kanal numarası, Sol/Sağ = sarma YOK
    //  Film / VOD  : Sol/Sağ (veya ⏪ ⏩) = 10 sn geri/ileri (basılı tutunca hızlanır),
    //                Yukarı/Aşağı = sadece kontrolleri gösterir (kanal DEĞİŞMEZ),
    //                CH+ / CH- / ⏭ ⏮ = sonraki / önceki içerik
    //  Ortak       : OK / Play-Pause = durdur-oynat, Geri = çıkış
    // ---------------------------------------------------------------------
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val isRemoteKey = when (code) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_MEDIA_STOP,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN,
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND,
            KeyEvent.KEYCODE_MEDIA_STEP_FORWARD, KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD,
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9,
            in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> true
            else -> false
        }
        if (!isRemoteKey) return super.dispatchKeyEvent(event)

        if (event.action == KeyEvent.ACTION_DOWN) {
            if (code != KeyEvent.KEYCODE_BACK && code != KeyEvent.KEYCODE_ESCAPE) showTopBar()
            handleRemoteKey(code, event.repeatCount)
        }
        return true
    }

    private fun handleRemoteKey(code: Int, repeat: Int) {
        val vod = isVodMode()
        when (code) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_MEDIA_STOP -> {
                if (repeat == 0) finish()
            }

            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (repeat == 0) togglePlayPause()
            }
            KeyEvent.KEYCODE_MEDIA_PLAY -> player?.play()
            KeyEvent.KEYCODE_MEDIA_PAUSE -> player?.pause()

            KeyEvent.KEYCODE_DPAD_UP -> {
                if (vod) binding.playerView.showController()
                else if (repeat == 0) switchChannel(next = true)
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (vod) binding.playerView.showController()
                else if (repeat == 0) switchChannel(next = false)
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (vod) seekBy(+1, repeat) else if (repeat == 0) showChannelInfo()
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (vod) seekBy(-1, repeat) else if (repeat == 0) showChannelInfo()
            }

            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> {
                if (repeat == 0) switchChannel(next = true)
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                if (repeat == 0) switchChannel(next = false)
            }

            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_STEP_FORWARD -> {
                if (vod) seekBy(+1, repeat) else if (repeat == 0) showOsd("Canlı yayında sarma yok")
            }
            KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD -> {
                if (vod) seekBy(-1, repeat) else if (repeat == 0) showOsd("Canlı yayında sarma yok")
            }

            else -> {
                val digit = when (code) {
                    in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> code - KeyEvent.KEYCODE_0
                    in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> code - KeyEvent.KEYCODE_NUMPAD_0
                    else -> -1
                }
                if (digit >= 0 && repeat == 0) appendNumberDigit(digit)
            }
        }
    }

    /**
     * Film / dizi gibi sarılabilir içerikte true döner. Canlı yayında false döner;
     * böylece ileri-geri sarma ile kanal geçişi birbirine karışmaz.
     */
    private fun isVodMode(): Boolean {
        if (PlaybackQueue.current()?.section == SectionType.MOVIES_SERIES) return true
        val p = player ?: return false
        return p.playbackState != Player.STATE_IDLE &&
            !p.isCurrentMediaItemLive &&
            p.isCurrentMediaItemSeekable &&
            p.duration != C.TIME_UNSET &&
            p.duration > 0
    }

    private fun togglePlayPause() {
        player?.let { p ->
            if (p.isPlaying) p.pause() else p.play()
        }
        binding.playerView.showController()
    }

    private fun seekBy(direction: Int, repeat: Int) {
        val p = player ?: return
        if (!p.isCurrentMediaItemSeekable) {
            if (repeat == 0) showOsd("Bu içerikte sarma desteklenmiyor")
            return
        }
        // Tuşa basılı tutuldukça adım büyür: 10 sn → 30 sn → 60 sn
        val stepMs = when {
            repeat < 3 -> 10_000L
            repeat < 12 -> 30_000L
            else -> 60_000L
        }
        val duration = p.duration
        var target = p.currentPosition + direction * stepMs
        target = target.coerceAtLeast(0L)
        if (duration != C.TIME_UNSET && duration > 0) {
            target = target.coerceAtMost((duration - 1_000L).coerceAtLeast(0L))
        }
        p.seekTo(target)
        val arrow = if (direction > 0) "⏩ +" else "⏪ -"
        showOsd("$arrow${stepMs / 1000} sn    ${formatTime(target)} / ${formatTime(duration)}")
        binding.playerView.showController()
    }

    private fun switchChannel(next: Boolean) {
        val item = (if (next) PlaybackQueue.next() else PlaybackQueue.previous())
        if (item == null) {
            showOsd("Başka kanal yok")
            return
        }
        // Kanal adı hemen görünür; yayın, tuşa basmayı bıraktıktan kısa süre sonra açılır
        showChannelBanner(item)
        showTopBar()
        binding.tvPlayerTitle.text = "${item.title}  •  ${item.category}"
        binding.playerLoading.visibility = View.VISIBLE
        pendingItem = item
        mainHandler.removeCallbacks(pendingSwitchRunnable)
        mainHandler.postDelayed(pendingSwitchRunnable, SWITCH_DEBOUNCE_MS)
    }

    private fun playQueueItem(item: ChannelItem) {
        showChannelBanner(item)
        showTopBar()
        startPlayback(
            title = item.title,
            rawUrl = item.streamUrl,
            category = item.category,
            referer = item.referer,
            userAgent = item.userAgent ?: StreamRepository.DEFAULT_USER_AGENT
        )
    }

    /** Ekranın solunda büyük, okunaklı kanal numarası ve adı bandı. */
    private fun showChannelBanner(item: ChannelItem) {
        val position = PlaybackQueue.index + 1
        val total = PlaybackQueue.items.size
        binding.tvBannerNumber.text = if (position > 0) position.toString() else ""
        binding.tvBannerName.text = item.title
        binding.tvBannerCategory.text =
            if (total > 1) "${item.category}   •   $position / $total" else item.category
        binding.channelBanner.visibility = View.VISIBLE
        mainHandler.removeCallbacks(bannerHideRunnable)
        mainHandler.postDelayed(bannerHideRunnable, BANNER_VISIBLE_MS)
    }

    private fun showChannelInfo() {
        PlaybackQueue.current()?.let { showChannelBanner(it) }
    }

    private fun appendNumberDigit(digit: Int) {
        if (!PlaybackQueue.hasMultiple()) return
        numberBuffer = (numberBuffer + digit).takeLast(4)
        showOsd("Kanal: $numberBuffer", 1_800L)
        mainHandler.removeCallbacks(numberCommitRunnable)
        mainHandler.postDelayed(numberCommitRunnable, 1_500L)
    }

    private fun commitNumberEntry() {
        val number = numberBuffer.toIntOrNull()
        numberBuffer = ""
        if (number == null) return
        val item = PlaybackQueue.jumpTo(number - 1)
        if (item == null) {
            showOsd("Kanal $number bulunamadı")
        } else {
            playQueueItem(item)
        }
    }

    private fun showOsd(text: String, durationMs: Long = 2_000L) {
        binding.tvOsd.text = text
        binding.tvOsd.visibility = View.VISIBLE
        mainHandler.removeCallbacks(osdHideRunnable)
        mainHandler.postDelayed(osdHideRunnable, durationMs)
    }

    private fun formatTime(ms: Long): String {
        if (ms == C.TIME_UNSET || ms < 0) return "--:--"
        val totalSec = ms / 1000
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val sec = totalSec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
        else String.format(Locale.US, "%02d:%02d", m, sec)
    }

    override fun onStart() {
        super.onStart()
        acquireScreenLock()
        registerNetworkWatcher()
        player?.play()
    }

    override fun onResume() {
        super.onResume()
        acquireScreenLock()
    }

    override fun onStop() {
        super.onStop()
        releaseScreenLock()
        unregisterNetworkWatcher()
        player?.pause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(osdHideRunnable)
        mainHandler.removeCallbacks(numberCommitRunnable)
        mainHandler.removeCallbacks(pendingSwitchRunnable)
        mainHandler.removeCallbacks(bannerHideRunnable)
        mainHandler.removeCallbacks(hideTopBarRunnable)
        mainHandler.removeCallbacks(retryRunnable)
        mainHandler.removeCallbacks(stallRunnable)
        stopProgressWatchdog()
        releaseScreenLock()
        unregisterNetworkWatcher()
        currentPeekCall?.cancel()
        resolveJob?.cancel()
        cleanupWebView()
        player?.release()
        player = null
        super.onDestroy()
    }
}
