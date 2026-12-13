package com.gamespace.app

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

/** Explicit opt-in reward screen. No ads are shown automatically. */
class RewardedUnlockActivity : GameSuiteActivity() {
    override val repeatAmbientBackground = false

    private lateinit var feature: PremiumFeature
    private lateinit var status: TextView
    private lateinit var watchButton: Button
    private lateinit var closeButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        window.statusBarColor = Color.rgb(5, 8, 14)
        window.navigationBarColor = Color.rgb(5, 8, 14)

        feature = PremiumFeature.fromKey(intent.getStringExtra(EXTRA_FEATURE_KEY)) ?: run {
            finish()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(28), dp(24), dp(28))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(5, 10, 18), Color.rgb(16, 22, 34), Color.rgb(6, 8, 15))
            )
        }

        root.addView(label("CUBEREACTOR  /  PUBLIC ACCESS", 9f, ACCENT, true).apply {
            letterSpacing = 0.16f
        }, LinearLayout.LayoutParams(-1, dp(28)))
        root.addView(label("UNLOCK CORE MODULE", 23f, Color.WHITE, true).apply {
            letterSpacing = 0.035f
            setPadding(0, dp(14), 0, dp(5))
        }, LinearLayout.LayoutParams(-1, -2))
        root.addView(label(feature.title.uppercase(Locale.getDefault()), 14f, CYAN, true).apply {
            setPadding(0, dp(3), 0, dp(12))
        }, LinearLayout.LayoutParams(-1, -2))

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(17), dp(17), dp(17), dp(17))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.argb(215, 12, 18, 28))
                setStroke(dp(1), Color.argb(140, 79, 112, 139))
            }
        }
        card.addView(label(feature.description, 12f, TEXT, false).apply {
            setLineSpacing(dp(4).toFloat(), 1f)
        })
        card.addView(label("1 COMPLETED REWARDED AD  →  30 MINUTES ACCESS", 10f, CYAN, true).apply {
            setPadding(0, dp(15), 0, dp(5))
        })
        card.addView(label("Reward is granted only after the ad provider confirms completion. Closing or skipping the ad does not unlock the feature.", 9f, MUTED, false).apply {
            setLineSpacing(dp(3).toFloat(), 1f)
        })
        root.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(14)
            bottomMargin = dp(15)
        })

        status = label("", 10f, MUTED, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(8), dp(8), dp(10))
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2))

        watchButton = actionButton("WATCH REWARDED AD  ·  UNLOCK", true)
        watchButton.setOnClickListener { watchRewardedAd() }
        root.addView(watchButton, LinearLayout.LayoutParams(-1, dp(52)).apply {
            topMargin = dp(8)
        })

        closeButton = actionButton("RETURN", false)
        closeButton.setOnClickListener { finish() }
        root.addView(closeButton, LinearLayout.LayoutParams(-1, dp(46)).apply {
            topMargin = dp(8)
        })

        setContentView(root)
        renderAccessState()
        RewardedUnlockManager.initialize(this)
    }

    private fun renderAccessState() {
        when {
            BuildConfig.IS_DEVELOPER_EDITION -> {
                status.text = "DEVELOPER EDITION  ·  FULL ACCESS  ·  NO ADS"
                watchButton.visibility = View.GONE
            }
            RewardedUnlockManager.isUnlocked(this, feature) -> {
                val minutes = (RewardedUnlockManager.remainingMillis(this, feature) / 60_000L).coerceAtLeast(1L)
                status.text = "ACCESS ACTIVE  ·  ABOUT " + minutes + " MINUTES REMAINING"
                watchButton.text = "ACCESS ALREADY UNLOCKED"
                watchButton.isEnabled = false
            }
            else -> {
                status.text = "LOCKED  ·  REWARDED ACCESS AVAILABLE"
                watchButton.isEnabled = true
            }
        }
    }

    private fun watchRewardedAd() {
        if (BuildConfig.IS_DEVELOPER_EDITION) {
            renderAccessState()
            return
        }
        watchButton.isEnabled = false
        watchButton.text = "CHECKING REWARDED AD…"
        status.text = "Waiting for a verified rewarded ad. No reward is granted yet."
        RewardedUnlockManager.showRewardedUnlock(this, feature) { success, message ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                status.text = message.uppercase(Locale.getDefault())
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                watchButton.text = if (success) "ACCESS UNLOCKED" else "TRY AGAIN"
                watchButton.isEnabled = !success
                if (success) closeButton.text = "RETURN TO CUBEREACTOR"
            }
        }
    }

    private fun label(textValue: String, size: Float, color: Int, bold: Boolean) =
        TextView(this).apply {
            text = textValue
            textSize = size
            setTextColor(color)
            includeFontPadding = false
            if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }

    private fun actionButton(textValue: String, primary: Boolean) = Button(this).apply {
        text = textValue
        isAllCaps = false
        textSize = 11f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = dp(11).toFloat()
            setColor(if (primary) Color.rgb(166, 18, 48) else Color.rgb(24, 34, 48))
            setStroke(dp(1), if (primary) ACCENT else Color.rgb(77, 96, 119))
        }
    }

    override fun onDestroy() {
        OverlayService.restorePanelAfterPremiumGate()
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        const val EXTRA_FEATURE_KEY = "com.gamespace.app.extra.PREMIUM_FEATURE_KEY"
        private val ACCENT = Color.rgb(255, 47, 86)
        private val CYAN = Color.rgb(100, 211, 235)
        private val TEXT = Color.rgb(222, 231, 242)
        private val MUTED = Color.rgb(148, 160, 177)
    }
}
