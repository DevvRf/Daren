package com.gamespace.app

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback

/** Branded Public Edition lock screen. A reward is granted only from Google's reward callback. */
class RewardedUnlockActivity : Activity() {
    companion object {
        const val EXTRA_FEATURE_KEY = "com.gamespace.app.extra.REWARDED_FEATURE"
        private const val TEST_REWARDED_UNIT_ID = "ca-app-pub-3940256099942544/5224354917"
    }

    private val handler = Handler(Looper.getMainLooper())
    private var feature: PublicLockedFeature? = null
    private var rewardedAd: RewardedAd? = null
    private var loading = false
    private var rewardEarned = false
    private lateinit var statusText: TextView
    private lateinit var actionButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(5, 8, 14)
        window.navigationBarColor = Color.rgb(5, 8, 14)

        feature = PublicLockedFeature.fromKey(intent.getStringExtra(EXTRA_FEATURE_KEY))
        val currentFeature = feature
        if (currentFeature == null || BuildConfig.DEVELOPER_EDITION ||
            PublicFeatureAccess.isUnlocked(this, currentFeature)) {
            finish()
            return
        }
        setContentView(buildScreen(currentFeature))

        val adUnitId = resolveAdUnitId()
        if (adUnitId == null) {
            statusText.text = "REWARDED ADS BELUM DIATUR UNTUK BUILD INI"
            actionButton.text = "AD UNIT BELUM DIKONFIGURASI"
            actionButton.isEnabled = false
        } else {
            loadRewardedAd(adUnitId)
        }
    }

    private fun resolveAdUnitId(): String? {
        val configured = BuildConfig.REWARDED_AD_UNIT_ID.trim()
        if (configured.isNotEmpty()) return configured
        return if (BuildConfig.DEBUG) TEST_REWARDED_UNIT_ID else null
    }

    private fun loadRewardedAd(adUnitId: String? = resolveAdUnitId()) {
        val unitId = adUnitId ?: return
        if (loading) return
        loading = true
        rewardedAd = null
        actionButton.isEnabled = false
        actionButton.text = "MENYIAPKAN REWARDED AD…"
        statusText.text = "MENGHUBUNGKAN KE REWARD NETWORK"
        MobileAds.initialize(this) {
            RewardedAd.load(
                this,
                unitId,
                AdRequest.Builder().build(),
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedAd) {
                        loading = false
                        rewardedAd = ad
                        statusText.text = "REWARD AVAILABLE · SECURE ACCESS"
                        actionButton.text = "WATCH VIDEO · UNLOCK 24H"
                        actionButton.isEnabled = true
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        loading = false
                        rewardedAd = null
                        statusText.text = "IKLAN BELUM TERSEDIA · ${error.message.take(90)}"
                        actionButton.text = "TRY AGAIN"
                        actionButton.isEnabled = true
                    }
                }
            )
        }
    }

    private fun showRewardedAd() {
        val ad = rewardedAd ?: run {
            loadRewardedAd()
            return
        }
        rewardedAd = null
        actionButton.isEnabled = false
        actionButton.text = "REWARD IN PROGRESS…"
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                loading = false
                if (rewardEarned) {
                    statusText.text = "ACCESS GRANTED · VALID FOR 24 HOURS"
                    actionButton.text = "ACCESS GRANTED"
                    Toast.makeText(
                        this@RewardedUnlockActivity,
                        "${feature?.title ?: "Module"} terbuka selama 24 jam.",
                        Toast.LENGTH_LONG
                    ).show()
                    handler.postDelayed({ finish() }, 750L)
                } else {
                    statusText.text = "REWARD BELUM DITERIMA · TONTON VIDEO SAMPAI SELESAI"
                    actionButton.text = "TRY AGAIN"
                    actionButton.isEnabled = true
                }
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                loading = false
                statusText.text = "IKLAN GAGAL DITAMPILKAN · COBA LAGI"
                actionButton.text = "TRY AGAIN"
                actionButton.isEnabled = true
            }
        }
        ad.show(this) {
            rewardEarned = true
            feature?.let { PublicFeatureAccess.grant(this, it) }
        }
    }

    private fun buildScreen(currentFeature: PublicLockedFeature): View {
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density + 0.5f).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(28), dp(22), dp(28))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(5, 8, 14), Color.rgb(13, 10, 18), Color.rgb(5, 8, 14))
            )
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(21), dp(24), dp(21), dp(22))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(24, 18, 27), Color.rgb(9, 15, 24))
            ).apply {
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), Color.argb(190, 255, 49, 91))
            }
            elevation = dp(8).toFloat()
        }
        panel.addView(TextView(this).apply {
            text = "▣"
            textSize = 44f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(255, 72, 112))
            typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(dp(17).toFloat(), 0f, 0f, Color.argb(180, 255, 42, 86))
        }, LinearLayout.LayoutParams(-1, dp(68)))
        panel.addView(TextView(this).apply {
            text = "ARKCUBE  /  PUBLIC ACCESS"
            textSize = 9f
            letterSpacing = 0.20f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(255, 133, 157))
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(-1, dp(24)))
        panel.addView(TextView(this).apply {
            text = currentFeature.title
            textSize = 22f
            letterSpacing = 0.015f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }, LinearLayout.LayoutParams(-1, dp(55)))
        panel.addView(TextView(this).apply {
            text = currentFeature.detail
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(171, 184, 201))
            setLineSpacing(dp(3).toFloat(), 1f)
        }, LinearLayout.LayoutParams(-1, dp(54)))
        panel.addView(View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.TRANSPARENT, Color.rgb(255, 58, 100), Color.TRANSPARENT)
            )
        }, LinearLayout.LayoutParams(-1, dp(2)).apply {
            topMargin = dp(17)
            bottomMargin = dp(15)
        })
        panel.addView(TextView(this).apply {
            text = "1 rewarded video membuka fitur ini selama 24 jam. Reward hanya diberikan setelah video selesai sesuai callback iklan."
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(206, 211, 222))
            setLineSpacing(dp(4).toFloat(), 1f)
        }, LinearLayout.LayoutParams(-1, dp(64)))
        statusText = TextView(this).apply {
            text = "MENYIAPKAN REWARD NETWORK…"
            textSize = 8.5f
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(129, 199, 231))
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
        }
        panel.addView(statusText, LinearLayout.LayoutParams(-1, dp(43)))
        actionButton = Button(this).apply {
            text = "WATCH REWARDED AD"
            isAllCaps = false
            textSize = 11f
            letterSpacing = 0.06f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            isEnabled = false
            stateListAnimator = null
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(190, 25, 66), Color.rgb(255, 55, 95))
            ).apply { cornerRadius = dp(13).toFloat() }
            setOnClickListener { showRewardedAd() }
        }
        panel.addView(actionButton, LinearLayout.LayoutParams(-1, dp(50)).apply {
            topMargin = dp(7)
        })
        panel.addView(TextView(this).apply {
            text = "SHIZUKU TIDAK DIPAKAI UNTUK MEMBUKA KUNCI IKLAN"
            textSize = 7.5f
            letterSpacing = 0.035f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(119, 135, 154))
        }, LinearLayout.LayoutParams(-1, dp(38)).apply { topMargin = dp(9) })

        val close = TextView(this).apply {
            text = "NANTI SAJA"
            textSize = 9f
            letterSpacing = 0.15f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(173, 185, 202))
            setPadding(0, dp(15), 0, 0)
            setOnClickListener { finish() }
        }
        root.addView(panel, LinearLayout.LayoutParams(-1, -2).apply {
            gravity = Gravity.CENTER
        })
        root.addView(close, LinearLayout.LayoutParams(-1, dp(55)))
        return root
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
