package com.gamespace.app

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.PreloadConfiguration
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardedAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.rewarded.RewardedAdPreloader
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Public Edition only. Uses Google's demo IDs by default. A reward is stored for one feature
 * only after the provider's earned-reward callback confirms it.
 */
internal object RewardedAdsAdapter {
    const val UNLOCK_DURATION_MINUTES = 30

    private val initialized = AtomicBoolean(false)
    private val preloading = AtomicBoolean(false)

    @Volatile private var sdkReady = false
    @Volatile private var initializationFailed = false

    private val appId: String get() = BuildConfig.ADMOB_APP_ID
    private val rewardedUnitId: String get() = BuildConfig.ADMOB_REWARDED_AD_UNIT_ID

    fun initialize(context: Context) {
        if (appId.isBlank() || rewardedUnitId.isBlank()) {
            initializationFailed = true
            Log.w("CubeReactorAds", "Public rewarded unlock disabled: AdMob IDs are not configured.")
            return
        }
        if (!initialized.compareAndSet(false, true)) return
        initializationFailed = false

        val appContext = context.applicationContext
        Thread({
            try {
                MobileAds.initialize(
                    appContext,
                    InitializationConfig.Builder(appId).build()
                ) {
                    sdkReady = true
                    startPreloading()
                }
            } catch (error: Throwable) {
                initializationFailed = true
                initialized.set(false)
                Log.e("CubeReactorAds", "GMA Next-Gen SDK initialization failed.", error)
            }
        }, "CubeReactor-AdsInit").apply {
            isDaemon = true
            start()
        }
    }

    private fun startPreloading() {
        if (!sdkReady || !preloading.compareAndSet(false, true)) return
        runCatching {
            val request = AdRequest.Builder(rewardedUnitId).build()
            RewardedAdPreloader.start(rewardedUnitId, PreloadConfiguration(request))
        }.onFailure {
            preloading.set(false)
            Log.e("CubeReactorAds", "Rewarded ad preloading could not start.", it)
        }
    }

    fun isUnlocked(context: Context, feature: PremiumFeature): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val expiry = prefs.getLong("${feature.key}_expires_elapsed", 0L)
        val savedBoot = prefs.getInt("${feature.key}_boot_count", -1)
        val currentBoot = currentBootCount(context)
        if (savedBoot < 0 || currentBoot < 0 || savedBoot != currentBoot) return false
        return expiry > SystemClock.elapsedRealtime()
    }

    fun remainingMillis(context: Context, feature: PremiumFeature): Long {
        if (!isUnlocked(context, feature)) return 0L
        val expiry = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong("${feature.key}_expires_elapsed", 0L)
        return (expiry - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
    }

    fun showRewardedUnlock(
        activity: Activity,
        feature: PremiumFeature,
        onResult: (Boolean, String) -> Unit
    ) {
        if (isUnlocked(activity, feature)) {
            onResult(true, "Feature access is already active.")
            return
        }
        if (!sdkReady || initializationFailed) {
            initialize(activity)
            onResult(false, "Rewarded ad is not ready yet. Try again when loading is complete.")
            return
        }

        val ad = runCatching { RewardedAdPreloader.pollAd(rewardedUnitId) }.getOrNull()
        if (ad == null) {
            onResult(false, "Rewarded ad is unavailable or still loading. No access was granted.")
            return
        }

        var rewardEarned = false
        var resultDelivered = false
        fun finishResult(success: Boolean, message: String) {
            if (resultDelivered) return
            resultDelivered = true
            onResult(success, message)
        }

        ad.adEventCallback = object : RewardedAdEventCallback {
            override fun onAdDismissedFullScreenContent() {
                if (!rewardEarned) {
                    finishResult(false, "Ad closed before reward completion. The feature remains locked.")
                }
            }

            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                finishResult(false, "Rewarded ad failed to show: ${fullScreenContentError.message}")
            }
        }

        runCatching {
            ad.show(activity) { rewardItem ->
                if (rewardEarned) return@show
                if (rewardItem.amount <= 0) {
                    finishResult(false, "The provider did not return a valid reward. The feature remains locked.")
                    return@show
                }
                rewardEarned = true
                val bootCount = currentBootCount(activity)
                if (bootCount < 0) {
                    finishResult(false, "Android boot state unavailable. The earned reward could not be stored safely.")
                    return@show
                }

                val expiry = SystemClock.elapsedRealtime() + UNLOCK_DURATION_MINUTES * 60_000L
                activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putLong("${feature.key}_expires_elapsed", expiry)
                    .putInt("${feature.key}_boot_count", bootCount)
                    .apply()
                finishResult(true, "${feature.title} unlocked for $UNLOCK_DURATION_MINUTES minutes.")
            }
        }.onFailure {
            finishResult(false, "Rewarded ad could not be shown: ${it.message ?: "unknown error"}")
        }
    }


    fun showEnergyRefill(
        activity: Activity,
        onResult: (Boolean, String) -> Unit
    ) {
        if (!sdkReady || initializationFailed) {
            initialize(activity)
            onResult(false, "Rewarded ad is not ready yet. Try again when loading is complete.")
            return
        }
        val ad = runCatching { RewardedAdPreloader.pollAd(rewardedUnitId) }.getOrNull()
        if (ad == null) {
            onResult(false, "Rewarded ad is unavailable or still loading. No Energy Core was added.")
            return
        }
        var delivered = false
        fun finish(success: Boolean, message: String) {
            if (delivered) return
            delivered = true
            onResult(success, message)
        }
        ad.adEventCallback = object : RewardedAdEventCallback {
            override fun onAdDismissedFullScreenContent() {
                finish(false, "Ad closed before reward completion. No Energy Core was added.")
            }
            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                finish(false, "Rewarded ad failed to show: ${fullScreenContentError.message}")
            }
        }
        runCatching {
            ad.show(activity) { rewardItem ->
                if (rewardItem.amount > 0) finish(true, "")
                else finish(false, "The ad provider did not confirm a valid reward.")
            }
        }.onFailure {
            finish(false, "Rewarded ad could not be shown: ${it.message ?: "unknown error"}")
        }
    }

    private fun currentBootCount(context: Context): Int = runCatching {
        android.provider.Settings.Global.getInt(
            context.contentResolver,
            android.provider.Settings.Global.BOOT_COUNT
        )
    }.getOrDefault(-1)

    private const val PREFS = "premium_feature_unlocks"
}
