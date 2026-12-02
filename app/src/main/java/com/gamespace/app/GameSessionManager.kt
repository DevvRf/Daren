package com.gamespace.app

import android.content.Context
import android.content.Intent

/**
 * Applies or reverts a GameProfile's full settings (crosshair, color,
 * downscale, renderer, monitor metrics) in one place, so both the manual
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

    fun applyProfile(context: Context, profile: GameProfile) {
        currentProfileId = profile.id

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
            action = OverlayService.ACTION_SET_MONITOR_METRICS
            putExtra(OverlayService.EXTRA_METRICS_JSON, metricsToJson(profile.monitorMetrics))
        })

        DisplayScaler.apply(context, profile.downscalePercent)

        if (profile.rendererKey.isNotEmpty() && PrivilegedExec.isAvailable()) {
            RenderingManager.applyRenderer(RenderingManager.rendererByKey(profile.rendererKey))
        }
    }

    /** Reverts everything to defaults — called when the detected foreground game changes away. */
    fun revertAll(context: Context) {
        currentProfileId = null

        // Only talk to the overlay if it is actually alive; startService() on a
        // dead service would recreate it (and its floating bubble) just to clear it.
        if (OverlayService.isRunning) {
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
        DisplayScaler.reset(context)
        if (PrivilegedExec.isAvailable()) {
            RenderingManager.resetAll()
        }
    }

    private fun metricsToJson(m: MonitorMetrics): String {
        return org.json.JSONObject().apply {
            put("fps", m.fps)
            put("cpu", m.cpu)
            put("ram", m.ram)
            put("gpu", m.gpu)
            put("temperature", m.temperature)
            put("battery", m.battery)
            put("clock", m.clock)
        }.toString()
    }
}
