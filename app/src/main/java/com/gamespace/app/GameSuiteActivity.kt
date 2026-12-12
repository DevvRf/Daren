package com.gamespace.app

import android.graphics.Color
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Shared Activity shell: all standard screens use the lifecycle-paused ArcCube industrial reactor; Ambient Space opts out. */
abstract class GameSuiteActivity : AppCompatActivity() {
    /** Set false only for the dedicated full-screen startup scene, which renders its own reactor view. */
    protected open val repeatAmbientBackground: Boolean = true
    protected open val useArkCubeBackground: Boolean = true
    protected open val usePermissionGateBackdrop: Boolean = false
    private var wrappedContent = false
    private var ambientBackground: SpaceshipBackgroundView? = null
    private var arkCubeReactorBackground: ArkCubePlasmaOverlayView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyImmersiveFullscreen()
    }

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        GameSuiteTheme.install(this)
    }

    override fun onPostResume() {
        super.onPostResume()
        GameSuiteTheme.install(this)
    }

    override fun onResume() {
        super.onResume()
        ambientBackground?.resumeAnimation()
        arkCubeReactorBackground?.resumeAnimation()
    }

    override fun onPause() {
        ambientBackground?.pauseAnimation()
        arkCubeReactorBackground?.pauseAnimation()
        super.onPause()
    }

    /** Starts a transition whose visual is already rendered by the source/destination screens. */
    protected fun startActivityWithoutDefaultTransition(intent: Intent) {
        super.startActivity(intent)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.decorView.post {
            applyImmersiveFullscreen()
            findViewById<ViewGroup>(android.R.id.content)?.let(SmoothMotionFeedback::bindTree)
        }
    }

    /** Keep every ArkCube Activity immersive; bars are transiently revealed by swipe. */
    protected fun applyImmersiveFullscreen() {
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

    /** One shared ArcCube/scene background layer, inserted beneath interactive screen content. */
    override fun onContentChanged() {
        super.onContentChanged()
        val content = findViewById<FrameLayout>(android.R.id.content) ?: return
        if (!repeatAmbientBackground || wrappedContent) {
            SmoothMotionFeedback.bindTree(content)
            return
        }
        if (content.childCount != 1) {
            SmoothMotionFeedback.bindTree(content)
            return
        }
        val original = content.getChildAt(0) ?: run {
            SmoothMotionFeedback.bindTree(content)
            return
        }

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
        val backgroundView: View = when {
            useArkCubeBackground -> ArkCubePlasmaOverlayView(this).also { arkCubeReactorBackground = it }
            usePermissionGateBackdrop -> PermissionGateBackgroundView(this)
            else -> SpaceshipBackgroundView(this).also { ambientBackground = it }
        }
        shell.addView(
            backgroundView,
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
        SmoothMotionFeedback.bindTree(shell)
    }

    override fun startActivity(intent: Intent) {
        super.startActivity(intent)
        @Suppress("DEPRECATION")
        overridePendingTransition(R.anim.gs_smooth_enter, R.anim.gs_smooth_exit)
    }

    override fun startActivity(intent: Intent, options: Bundle?) {
        super.startActivity(intent, options)
        @Suppress("DEPRECATION")
        overridePendingTransition(R.anim.gs_smooth_enter, R.anim.gs_smooth_exit)
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(R.anim.gs_smooth_back_enter, R.anim.gs_smooth_back_exit)
    }
}
