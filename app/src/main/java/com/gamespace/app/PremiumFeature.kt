package com.gamespace.app

import android.app.Activity
import android.content.Context

enum class PremiumFeature(val key: String, val title: String, val description: String) {
    SENSITIVITY("sensitivity", "Sensitivity Engine", "Unlock X/Y scale, acceleration, smoothing and focus-area controls."),
    NEXUS("nexus", "Nexus", "Unlock the Trigger → Target sequence editor and runtime controls."),
    THEME_STUDIO("theme_studio", "Theme Studio", "Unlock the complete premium accent palette and live theme preview.");

    companion object {
        fun fromKey(key: String?): PremiumFeature? = values().firstOrNull { it.key == key }
    }
}

/** Edition-neutral API. Each product flavor supplies its own adapter implementation. */
object RewardedUnlockManager {
    const val UNLOCK_DURATION_MINUTES = 30

    fun initialize(context: Context) = RewardedAdsAdapter.initialize(context)

    fun isUnlocked(context: Context, feature: PremiumFeature): Boolean = true

    fun remainingMillis(context: Context, feature: PremiumFeature): Long = Long.MAX_VALUE

    fun showEnergyRefill(
        activity: Activity,
        onResult: (Boolean, String) -> Unit
    ) = RewardedAdsAdapter.showEnergyRefill(activity, onResult)

    fun showRewardedUnlock(
        activity: Activity,
        feature: PremiumFeature,
        onResult: (Boolean, String) -> Unit
    ) = RewardedAdsAdapter.showRewardedUnlock(activity, feature, onResult)
}

/** Routes locked Public Edition tools to an explicit, opt-in reward screen. */
object PremiumFeatureAccess {
    /** Public Edition tools remain open; rewarded ads are used only for Energy Core refills. */
    fun requireUnlocked(context: Context, feature: PremiumFeature): Boolean = true
}
