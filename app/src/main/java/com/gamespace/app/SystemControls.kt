package com.gamespace.app

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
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

    /** Reads the complete notification policy so Game Mode can restore the user's settings. */
    fun currentNotificationPolicy(context: Context): NotificationManager.Policy? = runCatching {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notificationPolicy
    }.getOrNull()

    /**
     * Uses Priority DND with media/game as the only allowed category.
     * Avoid the global no-interruptions filter here: Android mutes media streams when every category is blocked.
     */
    fun setGameDndOn(context: Context, on: Boolean): Boolean {
        if (!isGranted(context)) return false
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return runCatching {
            if (!on) {
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL
            } else {
                val current = nm.notificationPolicy
                val mediaCategory = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA
                } else {
                    0
                }
                val policy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    NotificationManager.Policy(
                        mediaCategory,
                        NotificationManager.Policy.PRIORITY_SENDERS_ANY,
                        NotificationManager.Policy.PRIORITY_SENDERS_ANY,
                        current.suppressedVisualEffects,
                        NotificationManager.Policy.CONVERSATION_SENDERS_NONE
                    )
                } else {
                    NotificationManager.Policy(
                        mediaCategory,
                        NotificationManager.Policy.PRIORITY_SENDERS_ANY,
                        NotificationManager.Policy.PRIORITY_SENDERS_ANY,
                        current.suppressedVisualEffects
                    )
                }
                nm.setNotificationPolicy(policy)
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                val actual = nm.notificationPolicy
                val mediaAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                    (actual.priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA) != 0
                nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY &&
                    mediaAllowed &&
                    (actual.priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_CALLS) == 0 &&
                    (actual.priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_MESSAGES) == 0
            }
        }.getOrDefault(false)
    }

    /** Restores the user's saved notification categories/senders before restoring the filter. */
    fun restoreNotificationPolicy(
        context: Context,
        categories: Int,
        callSenders: Int,
        messageSenders: Int,
        suppressedEffects: Int,
        conversationSenders: Int? = null
    ): Boolean {
        if (!isGranted(context)) return false
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return runCatching {
            val policy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && conversationSenders != null) {
                NotificationManager.Policy(
                    categories, callSenders, messageSenders, suppressedEffects, conversationSenders
                )
            } else {
                NotificationManager.Policy(categories, callSenders, messageSenders, suppressedEffects)
            }
            nm.setNotificationPolicy(policy)
            val actual = nm.notificationPolicy
            actual.priorityCategories == categories &&
                actual.priorityCallSenders == callSenders &&
                actual.priorityMessageSenders == messageSenders &&
                actual.suppressedVisualEffects == suppressedEffects &&
                (conversationSenders == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
                    actual.priorityConversationSenders == conversationSenders)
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
            val resolver = context.contentResolver
            val manual = Settings.System.putInt(
                resolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            if (!manual) return false
            val requested = value0to255.coerceIn(0, 255)
            val written = Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, requested)
            written && getCurrent(context) == requested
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
