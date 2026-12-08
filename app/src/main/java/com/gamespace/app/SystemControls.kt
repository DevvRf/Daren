package com.gamespace.app

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings

/** Do Not Disturb — real toggle via NotificationManager, requires Notification Policy Access. */
object DndController {
    fun isGranted(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return nm.isNotificationPolicyAccessGranted
    }

    fun isDndOn(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
    }

    /** Returns false (no-op) if permission isn't granted — never silently pretends to succeed. */
    fun setDndOn(context: Context, on: Boolean): Boolean {
        if (!isGranted(context)) return false
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.setInterruptionFilter(
            if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY
            else NotificationManager.INTERRUPTION_FILTER_ALL
        )
        return true
    }
    /** Current filter used to restore the user's exact policy after a game session. */
    fun currentInterruptionFilter(context: Context): Int? = runCatching {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.currentInterruptionFilter
    }.getOrNull()

    /** Full silence for Game Mode; distinct from the ordinary Priority-only DND quick toggle. */
    fun setGameDndOn(context: Context, on: Boolean): Boolean {
        if (!isGranted(context)) return false
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val expected = if (on) NotificationManager.INTERRUPTION_FILTER_NONE
            else NotificationManager.INTERRUPTION_FILTER_ALL
        return runCatching {
            nm.setInterruptionFilter(expected)
            nm.currentInterruptionFilter == expected
        }.getOrDefault(false)
    }

    /** Restores a previously captured Android interruption-filter value. */
    fun restoreInterruptionFilter(context: Context, filter: Int): Boolean {
        if (!isGranted(context)) return false
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return runCatching {
            nm.setInterruptionFilter(filter)
            nm.currentInterruptionFilter == filter
        }.getOrDefault(false)
    }


    fun requestAccessIntent(): android.content.Intent =
        android.content.Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
}

/** Screen brightness — real read/write via Settings.System, requires WRITE_SETTINGS. */
object BrightnessController {
    fun isGranted(context: Context): Boolean = Settings.System.canWrite(context)

    /** 0-255 raw Android brightness scale. Null if it couldn't be read. */
    fun getCurrent(context: Context): Int? = try {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
    } catch (e: Settings.SettingNotFoundException) {
        null
    }

    fun setCurrent(context: Context, value0to255: Int): Boolean {
        if (!isGranted(context)) return false
        return try {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                value0to255.coerceIn(0, 255)
            )
            true
        } catch (e: Exception) {
            false
        }
    }

    fun requestAccessIntent(context: Context): android.content.Intent =
        android.content.Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))
}

/**
 * Volume — only the streams the master prompt explicitly allows: media,
 * notification, alarm. Ringtone/call volume are intentionally NOT exposed
 * here (changing those has different system implications and wasn't
 * asked for).
 */
object VolumeController {
    enum class Stream(val androidStream: Int, val label: String) {
        MEDIA(AudioManager.STREAM_MUSIC, "Media"),
        NOTIFICATION(AudioManager.STREAM_NOTIFICATION, "Notification"),
        ALARM(AudioManager.STREAM_ALARM, "Alarm")
    }

    fun getMax(context: Context, stream: Stream): Int {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return am.getStreamMaxVolume(stream.androidStream)
    }

    fun getCurrent(context: Context, stream: Stream): Int {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return am.getStreamVolume(stream.androidStream)
    }

    fun setVolume(context: Context, stream: Stream, value: Int): Boolean {
        return try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.setStreamVolume(stream.androidStream, value.coerceIn(0, getMax(context, stream)), 0)
            true
        } catch (e: Exception) {
            false
        }
    }
}
