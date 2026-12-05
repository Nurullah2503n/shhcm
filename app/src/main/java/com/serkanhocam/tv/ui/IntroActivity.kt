package com.serkanhocam.tv.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import androidx.appcompat.app.AppCompatActivity
import com.serkanhocam.tv.R
import com.serkanhocam.tv.databinding.ActivityIntroBinding

class IntroActivity : AppCompatActivity() {

    private lateinit var binding: ActivityIntroBinding
    private val handler = Handler(Looper.getMainLooper())
    private var navigated = false

    private val goNextRunnable = Runnable { navigateToMain() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityIntroBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val videoUri = Uri.parse("android.resource://$packageName/${R.raw.intro_video}")
        binding.introVideoView.setVideoURI(videoUri)
        binding.introVideoView.setOnPreparedListener { mp ->
            mp.isLooping = false
            binding.introVideoView.start()
        }
        binding.introVideoView.setOnCompletionListener {
            navigateToMain()
        }
        binding.introVideoView.setOnErrorListener { _, _, _ ->
            handler.postDelayed(goNextRunnable, 5000L)
            true
        }

        handler.postDelayed(goNextRunnable, 5200L)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            navigateToMain()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun navigateToMain() {
        if (navigated) return
        navigated = true
        handler.removeCallbacks(goNextRunnable)
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacks(goNextRunnable)
        super.onDestroy()
    }
}
