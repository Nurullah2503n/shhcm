package com.serkanhocam.tv.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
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
        binding.introVideoView.apply {
            setVideoURI(videoUri)
            setOnCompletionListener { navigateToMain() }
            setOnErrorListener { _, _, _ ->
                navigateToMain()
                true
            }
            start()
        }

        // Video açılmazsa takılı kalmasın
        handler.postDelayed(goNextRunnable, 5200L)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            navigateToMain()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean {
        if (event?.action == MotionEvent.ACTION_DOWN) {
            navigateToMain()
            return true
        }
        return super.onTouchEvent(event)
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
