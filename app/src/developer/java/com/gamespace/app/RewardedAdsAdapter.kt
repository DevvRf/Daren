package com.gamespace.app

import android.app.Activity
import android.content.Context

/**
 * Developer Edition adapter. The GMA dependency is intentionally absent from this flavor:
 * all app premium gates are open, and no ad SDK is packaged or initialized.
 */
internal object RewardedAdsAdapter {
    fun initialize(context: Context) = Unit

    fun isUnlocked(context: Context, feature: PremiumFeature): Boolean = true

    fun remainingMillis(context: Context, feature: PremiumFeature): Long = Long.MAX_VALUE

    fun showRewardedUnlock(
        activity: Activity,
        feature: PremiumFeature,
        onResult: (Boolean, String) -> Unit
    ) = onResult(true, "Developer Edition · full app access · no advertising.")

    fun showEnergyRefill(
        activity: Activity,
        onResult: (Boolean, String) -> Unit
    ) = onResult(false, "Developer Edition does not require Energy Core refills.")
}
