package com.gamespace.app

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Shared Activity shell: every non-splash Game Suite screen receives the same animated spaceship-observation background. */
abstract class GameSuiteActivity : AppCompatActivity() {
    /** Set false only for the original splash/intro scene, which must remain untouched. */
    protected open val repeatAmbientBackground: Boolean = true
    private var wrappedContent = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyImmersiveFullscreen()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.decorView.post { applyImmersiveFullscreen() }
    }

    /** Keep every Game Suite Activity immersive; bars are transiently revealed by swipe. */
    private fun applyImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    /** One shared spaceship background layer, inserted beneath the existing interactive screen content. */
    override fun onContentChanged() {
        super.onContentChanged()
        if (!repeatAmbientBackground || wrappedContent) return
        val content = findViewById<FrameLayout>(android.R.id.content) ?: return
        if (content.childCount != 1) return
        val original = content.getChildAt(0) as? ViewGroup ?: return

        val originalBackground = original.background
        original.background = null
        content.removeView(original)

        val shell = FrameLayout(this).apply {
            background = originalBackground
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        shell.addView(
            SpaceshipBackgroundView(this),
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        shell.addView(
            original,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        content.addView(shell)
        wrappedContent = true
    }
}
