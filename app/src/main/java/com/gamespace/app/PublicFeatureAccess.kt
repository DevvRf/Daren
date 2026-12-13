package com.gamespace.app

import android.content.Context
import android.content.Intent

/** Public-only rewarded access passes. Developer Edition bypasses all locks. */
enum class PublicLockedFeature(
    val key: String,
    val title: String,
    val detail: String
) {
    SENSITIVITY(
        "sensitivity",
        "SENSITIVITY ENGINE",
        "Touch response · X/Y scaling · acceleration · smoothing"
    ),
    THEME_STUDIO(
        "theme_studio",
        "THEME STUDIO",
        "ArkCube Spectrum · accent colors · interface appearance"
    );

    companion object {
        fun fromKey(value: String?): PublicLockedFeature? =
            entries.firstOrNull { it.key == value }
    }
}

object PublicFeatureAccess {
    const val ACCESS_DURATION_MS = 24L * 60L * 60L * 1000L
    private const val PREFS = "arkcube_public_reward_access"

    fun isUnlocked(context: Context, feature: PublicLockedFeature): Boolean {
        if (BuildConfig.DEVELOPER_EDITION) return true
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong("expires_${feature.key}", 0L) > System.currentTimeMillis()
    }

    /** Returns true when the feature is available; otherwise opens the branded reward screen. */
    fun requireAccess(context: Context, feature: PublicLockedFeature): Boolean {
        if (isUnlocked(context, feature)) return true
        return try {
            val intent = Intent(context, RewardedUnlockActivity::class.java)
                .putExtra(RewardedUnlockActivity.EXTRA_FEATURE_KEY, feature.key)
            if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            false
        } catch (error: Exception) {
            android.widget.Toast.makeText(
                context,
                "Layar akses Rewarded tidak dapat dibuka: ${error.message ?: "coba lagi"}",
                android.widget.Toast.LENGTH_LONG
            ).show()
            false
        }
    }

    fun grant(context: Context, feature: PublicLockedFeature): Long {
        val expiry = System.currentTimeMillis() + ACCESS_DURATION_MS
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong("expires_${feature.key}", expiry)
            .apply()
        return expiry
    }
}
