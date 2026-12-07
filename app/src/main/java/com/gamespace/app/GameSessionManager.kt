package com.gamespace.app

import android.content.Context
import android.content.Intent

/**
 * Applies or reverts a GameProfile's overlay/gameplay settings (crosshair and
 * color) in one place, so both the manual
 * preview and the automatic game-detection path (GameMonitorService) use
 * exactly the same logic. Also tracks which game is currently active so
 * the floating panel can (e.g.) open the Crosshair Editor for the right
 * profile without needing it passed through every call.
 */
object GameSessionManager {

    /** Set whenever a profile is applied, cleared on revert. Read by the floating panel. */
    @Volatile
    var currentProfileId: String? = null
        private set

    fun applyProfile(context: Context, profile: GameProfile, launchOverlay: Boolean = true) {
        currentProfileId = profile.id

        // Keep game display grading active while honoring an intentional panel close.
        if (!launchOverlay) {
            // Keep the display matrix single-owner: release Thermal Filter before
            // applying a profile preview, and fail closed if its restore is unresolved.
            val thermalReleased = if (ThermalFilterManager.isEnabled(context)) {
                ThermalFilterManager.disable(context).success
            } else true
            if (thermalReleased) {
                ColorFilterManager.apply(context, profile.colorPreset)
            } else {
                android.util.Log.w("GameSuiteThermalFilter", "Profile preview skipped because Thermal Filter restore was not verified")
            }
            return
        }
        OverlayRecoveryStore.allowRecoveryForCurrentGame(context)

        val crosshairIntent = Intent(context, OverlayService::class.java)
        if (profile.crosshairEnabled) {
            crosshairIntent.action = OverlayService.ACTION_SET_CROSSHAIR
            crosshairIntent.putExtra(
                OverlayService.EXTRA_CROSSHAIR_STYLE_JSON,
                profile.crosshairStyle.toJson().toString()
            )
        } else {
            crosshairIntent.action = OverlayService.ACTION_CLEAR_CROSSHAIR
        }
        context.startService(crosshairIntent)

        context.startService(Intent(context, OverlayService::class.java).apply {
            action = OverlayService.ACTION_SET_COLOR_PRESET
            putExtra(OverlayService.EXTRA_PRESET_NAME, profile.colorPreset)
        })
        context.startService(Intent(context, OverlayService::class.java).apply {
            action = OverlayService.ACTION_MACRO_REFRESH_TRIGGERS
        })
        context.startService(Intent(context, OverlayService::class.java).apply {
            action = OverlayService.ACTION_DRAG_REFRESH
        })

        // Performance tuning is intentionally handled only by GamePerformanceActivity
        // through Shizuku shell. Do not apply legacy wm-size or root-fallback tweaks here.
    }

    /** Reverts everything to defaults — called when the detected foreground game changes away. */
    fun revertAll(context: Context) {
        currentProfileId = null

        // Only talk to the overlay if it is actually alive; startService() on a
        // dead service would recreate it (and its floating bubble) just to clear it.
        if (OverlayService.isRunning) {
            context.startService(Intent(context, OverlayService::class.java).apply {
                action = OverlayService.ACTION_MACRO_REFRESH_TRIGGERS
            })
            context.startService(Intent(context, OverlayService::class.java).apply {
                action = OverlayService.ACTION_DRAG_REFRESH
            })
            context.startService(Intent(context, OverlayService::class.java).apply {
                action = OverlayService.ACTION_CLEAR_CROSSHAIR
            })
            context.startService(Intent(context, OverlayService::class.java).apply {
                action = OverlayService.ACTION_SET_COLOR_PRESET
                putExtra(OverlayService.EXTRA_PRESET_NAME, "off")
            })
            context.startService(Intent(context, OverlayService::class.java).apply {
                action = OverlayService.ACTION_SET_STATS_VISIBLE
                putExtra(OverlayService.EXTRA_VISIBLE, false)
            })
        }
        else {
            // If the overlay service is already gone, restore Thermal Filter directly
            // before clearing the profile preset. Never overwrite its recovery backup.
            val thermalReleased = if (ThermalFilterManager.isEnabled(context)) {
                ThermalFilterManager.disable(context).success
            } else true
            if (thermalReleased) ColorFilterManager.clear(context)
            else android.util.Log.w("GameSuiteThermalFilter", "Profile revert skipped colour clear because restore was not verified")
        }
        // Do not reset global performance settings here: the dedicated tuner owns
        // its Shizuku-only state and must not silently alter another game's profile.
    }


}
