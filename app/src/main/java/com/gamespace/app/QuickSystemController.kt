package com.gamespace.app

import android.content.Context

/**
 * Real system radio controls executed through Shizuku's shell UID (preferred)
 * or root. It intentionally returns null/false when the device refuses a
 * command; the Floating Panel must never display a fabricated ON/OFF state.
 */
object QuickSystemController {

    fun readWifiEnabled(context: Context): Boolean? {
        val output = run(context, "cmd wifi status") ?: return null
        Regex("(?i)wifi\\s+is\\s+(enabled|disabled)").find(output)?.let {
            return it.groupValues[1].equals("enabled", ignoreCase = true)
        }
        val fallback = run(context, "settings get global wifi_on")?.trim()
        return when (fallback) {
            "1" -> true
            "0" -> false
            else -> null
        }
    }

    fun readBluetoothEnabled(context: Context): Boolean? {
        val output = run(context, "dumpsys bluetooth_manager") ?: return null
        Regex("(?im)^\\s*enabled\\s*:\\s*(true|false)\\s*$").find(output)?.let {
            return it.groupValues[1].equals("true", ignoreCase = true)
        }
        Regex("(?im)^.*(?:mEnable|enabled)\\s*[=:]\\s*(true|false).*$").find(output)?.let {
            return it.groupValues[1].equals("true", ignoreCase = true)
        }
        Regex("(?im)^\\s*state\\s*:\\s*(ON|OFF)\\s*$").find(output)?.let {
            return it.groupValues[1].equals("ON", ignoreCase = true)
        }
        val fallback = run(context, "settings get global bluetooth_on")?.trim()
        return when (fallback) {
            "1" -> true
            "0" -> false
            else -> null
        }
    }

    fun setEnabled(context: Context, radio: String, enabled: Boolean): Boolean {
        // Android 13 shell commands (also used by newer svc wrappers): these are
        // real system service calls, not changes to a local UI flag.
        val command = when (radio.lowercase()) {
            "wifi" -> "cmd wifi set-wifi-enabled ${if (enabled) "enabled" else "disabled"}"
            "bluetooth" -> "cmd bluetooth_manager ${if (enabled) "enable" else "disable"}"
            else -> return false
        }
        val output = run(context, command) ?: return false
        if (output.contains("ERROR:", true) || output.contains("Exception", true) ||
            output.contains("Permission Denial", true) || output.contains("not allowed", true)) return false

        // Radio state changes are asynchronous. Verify the actual state rather than trusting the command text.
        repeat(8) {
            try { Thread.sleep(350L) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
            val actual = if (radio.equals("wifi", true)) readWifiEnabled(context)
                else readBluetoothEnabled(context)
            if (actual == enabled) return true
        }
        return false
    }

    private fun run(context: Context, command: String): String? {
        return try {
            when {
                ShizukuManager.hasPermission() -> ShizukuManager.execWhenReady(context.applicationContext, command, 6500L)
                RootUtils.isRootAvailable() -> RootUtils.runAsRoot(command)
                else -> null
            }
        } catch (_: Exception) { null }
    }
}
