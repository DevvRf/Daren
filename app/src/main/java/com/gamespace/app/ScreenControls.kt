package com.gamespace.app

import android.content.Context
import android.provider.Settings

/**
 * Auto-brightness toggle — real Settings.System write. Requires
 * WRITE_SETTINGS, same permission BrightnessController already uses.
 */
object AutoBrightnessController {
    fun isAutoOn(context: Context): Boolean {
        return try {
            Settings.System.getInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE
            ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        } catch (e: Exception) {
            false
        }
    }

    fun setAutoOn(context: Context, on: Boolean): Boolean {
        if (!Settings.System.canWrite(context)) return false
        return try {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                if (on) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            true
        } catch (e: Exception) {
            false
        }
    }
}

/**
 * Keep Awake — real screen wake lock, held only while the overlay service
 * is alive. Uses FLAG_KEEP_SCREEN_ON semantics via PowerManager, scoped so
 * it's always released (no battery-drain leak) when toggled off or when
 * the service is destroyed.
 */
object KeepAwakeController {
    private var wakeLock: android.os.PowerManager.WakeLock? = null

    fun isHeld(): Boolean = wakeLock?.isHeld == true

    fun setKeepAwake(context: Context, on: Boolean) {
        if (on) {
            if (wakeLock?.isHeld == true) return
            val pm = context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
            wakeLock = pm.newWakeLock(
                android.os.PowerManager.SCREEN_DIM_WAKE_LOCK,
                "GameSuite:KeepAwake"
            ).apply { setReferenceCounted(false); acquire(10 * 60 * 60 * 1000L) } // safety cap: 10h max
        } else {
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
        }
    }

    /** Must be called when the overlay stops, so the lock never outlives the game session. */
    fun releaseAll() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }
}

/**
 * Screen rotation lock/unlock — real Settings.System write
 * (ACCELEROMETER_ROTATION), the same setting the Quick Settings rotation
 * tile controls.
 */
object RotationController {
    fun isAutoRotateOn(context: Context): Boolean {
        return try {
            Settings.System.getInt(
                context.contentResolver,
                Settings.System.ACCELEROMETER_ROTATION
            ) == 1
        } catch (e: Exception) {
            false
        }
    }

    fun setAutoRotate(context: Context, on: Boolean): Boolean {
        if (!Settings.System.canWrite(context)) return false
        return try {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.ACCELEROMETER_ROTATION,
                if (on) 1 else 0
            )
            true
        } catch (e: Exception) {
            false
        }
    }
}
