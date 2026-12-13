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

    fun isUnlocked(context: Context, feature: PremiumFeature): Boolean =
        RewardedAdsAdapter.isUnlocked(context, feature)

    fun remainingMillis(context: Context, feature: PremiumFeature): Long =
        RewardedAdsAdapter.remainingMillis(context, feature)

    fun showRewardedUnlock(
        activity: Activity,
        feature: PremiumFeature,
        onResult: (Boolean, String) -> Unit
    ) = RewardedAdsAdapter.showRewardedUnlock(activity, feature, onResult)
}

/** Routes locked Public Edition tools to an explicit, opt-in reward screen. */
object PremiumFeatureAccess {
    fun requireUnlocked(context: Context, feature: PremiumFeature): Boolean {
        if (RewardedUnlockManager.isUnlocked(context, feature)) return true
        OverlayService.hidePanelForPremiumGate()
        val intent = android.content.Intent(context, RewardedUnlockActivity::class.java)
            .putExtra(RewardedUnlockActivity.EXTRA_FEATURE_KEY, feature.key)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        if (context !is Activity) intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            false
        }.getOrElse {
            android.widget.Toast.makeText(
                context,
                "Premium unlock screen could not be opened: ${it.message}",
                android.widget.Toast.LENGTH_LONG
            ).show()
            OverlayService.restorePanelAfterPremiumGate()
            false
        }
    }
}
