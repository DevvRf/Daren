package com.gamespace.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

/**
 * Safety net registered for BOOT_COMPLETED: Android already resets `wm
 * size` to native on every reboot on its own, but if our last recorded
 * state says a downscale was still "active" (e.g. the device lost power
 * mid-write), this verifies and force-resets rather than trusting that
 * record blindly.
 */
class ResolutionBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            DisplayScaler.verifyResetAfterBoot(context)
            if (GameProtectionController.isAutoStartOnBootEnabled(context)) {
                try {
                    val service = Intent(context, GameMonitorService::class.java).apply {
                        action = "com.gamespace.app.ACTION_AUTO_START_ON_BOOT"
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(service)
                    else context.startService(service)
                    Log.i("GameSuiteProtection", "Boot auto-start requested.")
                } catch (error: Exception) {
                    Log.w("GameSuiteProtection", "Boot auto-start was rejected by Android/OEM.", error)
                }
            }
        }
    }
}
