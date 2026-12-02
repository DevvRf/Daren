package com.gamespace.app

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class SplashActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var continueRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        val logo = findViewById<ImageView>(R.id.logoSplash)
        val brand = findViewById<TextView>(R.id.brandSplash)
        val subtitle = findViewById<TextView>(R.id.subtitleSplash)
        val progress = findViewById<View>(R.id.splashProgress)

        logo.alpha = 0f
        logo.scaleX = 0.72f
        logo.scaleY = 0.72f
        logo.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(680L).setInterpolator(DecelerateInterpolator()).start()

        brand.alpha = 0f
        brand.translationY = dp(12).toFloat()
        brand.animate().alpha(1f).translationY(0f).setStartDelay(180L)
            .setDuration(520L).setInterpolator(DecelerateInterpolator()).start()

        subtitle.alpha = 0f
        subtitle.animate().alpha(1f).setStartDelay(360L).setDuration(500L).start()

        progress.scaleX = 0f
        progress.pivotX = 0f
        progress.animate().scaleX(1f).setStartDelay(260L).setDuration(1050L)
            .setInterpolator(DecelerateInterpolator()).start()

        GameSuiteSfx.play(this)
        continueRunnable = Runnable {
            if (!isFinishing && !isDestroyed) {
                startActivity(Intent(this, PermissionGateActivity::class.java))
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                finish()
            }
        }.also { handler.postDelayed(it, 1550L) }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    override fun onDestroy() {
        continueRunnable?.let(handler::removeCallbacks)
        continueRunnable = null
        super.onDestroy()
    }
}
