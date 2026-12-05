package com.serkanhocam.tv.ui

import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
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
import com.serkanhocam.tv.model.ChannelItem
import com.serkanhocam.tv.model.SectionType
import com.serkanhocam.tv.network.StreamRepository
import kotlinx.coroutines.launch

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Serkan Hocam TV"
        val rawUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        val category = intent.getStringExtra(EXTRA_CATEGORY) ?: "Canlı Yayın"
        val referer = intent.getStringExtra(EXTRA_REFERER)
        val userAgent = intent.getStringExtra(EXTRA_USER_AGENT) ?: StreamRepository.DEFAULT_USER_AGENT
        val webResolve = intent.getBooleanExtra(EXTRA_WEB_RESOLVE, false)

        binding.tvPlayerTitle.text = "$title  •  $category"
        binding.btnBackPlayer.setOnClickListener { finish() }

        if (rawUrl.isBlank()) {
            Toast.makeText(this, "Yayın adresi bulunamadı.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        lifecycleScope.launch {
            binding.playerLoading.visibility = View.VISIBLE
            binding.tvResolvingHint.visibility = View.VISIBLE

            val tempChannel = ChannelItem(
                id = "play",
                title = title,
                streamUrl = rawUrl,
                category = category,
                section = SectionType.LIVE_TV,
                referer = referer,
                userAgent = userAgent,
                requiresWebResolve = webResolve
            )

            val resolved = StreamRepository.resolveWebStreamToExo(tempChannel)
            initializeExoPlayer(resolved.playableUrl, resolved.referer, resolved.userAgent)
        }
    }

    private fun initializeExoPlayer(streamUrl: String, referer: String, userAgent: String) {
        val headers = mutableMapOf(
            "User-Agent" to userAgent,
            "Referer" to referer,
            "Origin" to referer.trimEnd('/')
        )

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
        val lower = streamUrl.lowercase()
        when {
            lower.contains(".m3u8") || lower.contains(".m3u") -> {
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            }
            lower.contains(".mpd") -> {
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
            }
            lower.contains(".ism") -> {
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_SS)
            }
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
                    else -> {}
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                binding.playerLoading.visibility = View.GONE
                binding.tvResolvingHint.visibility = View.GONE
                Toast.makeText(
                    this@PlayerActivity,
                    "Yayın açılamadı (${error.errorCodeName}). Alternatif yayını deneyin.",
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
        super.onDestroy()
        player?.release()
        player = null
    }
}
