package com.gamespace.app

import android.content.Context

/** Real Android radio controls executed through Shizuku shell UID or root. */
object QuickSystemController {

    fun readWifiEnabled(context: Context): Boolean? {
        val output = run(context, "cmd wifi status; dumpsys wifi") ?: return null
        val patterns = listOf(
            Regex("(?i)wi[- ]?fi\\s+is\\s+(enabled|disabled)"),
            Regex("(?i)mWifiEnabled\\s*[=:]\\s*(true|false)"),
            Regex("(?i)mWifiState\\s*[=:]\\s*(ENABLED|DISABLED)")
        )
        for (pattern in patterns) {
            val value = pattern.find(output)?.groupValues?.getOrNull(1) ?: continue
            return value.equals("enabled", true) || value.equals("true", true)
        }
        return when (run(context, "settings get global wifi_on")?.trim()) {
            "1" -> true
            "0" -> false
            else -> null
        }
    }

    fun readBluetoothEnabled(context: Context): Boolean? {
        val output = run(context, "dumpsys bluetooth_manager") ?: return null
        val patterns = listOf(
            Regex("(?im)^\\s*enabled\\s*:\\s*(true|false)\\s*$"),
            Regex("(?im)^.*(?:mEnable|mAdapterEnabled)\\s*[=:]\\s*(true|false).*$"),
            Regex("(?im)^\\s*(?:state|mState|mBluetoothState)\\s*:\\s*(ON|OFF)\\s*$")
        )
        for (pattern in patterns) {
            val value = pattern.find(output)?.groupValues?.getOrNull(1) ?: continue
            return value.equals("true", true) || value.equals("ON", true)
        }
        return when (run(context, "settings get global bluetooth_on")?.trim()) {
            "1" -> true
            "0" -> false
            else -> null
        }
    }

    fun setEnabled(context: Context, radio: String, enabled: Boolean): Boolean {
        val command = when (radio.lowercase()) {
            "wifi" -> "/system/bin/svc wifi ${if (enabled) "enable" else "disable"}"
            "bluetooth" -> "/system/bin/svc bluetooth ${if (enabled) "enable" else "disable"}"
            else -> return false
        }
        val output = run(context, command) ?: return false
        if (listOf("ERROR:", "Exception", "Permission Denial", "not allowed", "Unknown command")
                .any { output.contains(it, ignoreCase = true) }) return false

        // Radio state transitions are asynchronous; only report success after the system reflects it.
        repeat(24) {
            try {
                Thread.sleep(500L)
            } catch (_: InterruptedException) {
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
        } catch (_: Exception) {
            null
        }
    }
}
