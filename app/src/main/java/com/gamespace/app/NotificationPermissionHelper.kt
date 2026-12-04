package com.gamespace.app

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/** Requests notification access once so Shizuku connection warnings can be delivered. */
object NotificationPermissionHelper {
    private const val REQUEST_CODE = 6301
    private const val PREFS_NAME = "gamesuite_notification_settings"
    private const val ASKED_KEY = "post_notifications_requested"

    fun requestOnce(activity: Activity) {
        if (Build.VERSION.SDK_INT < 33) return
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return

        val preferences = activity.getSharedPreferences(PREFS_NAME, Activity.MODE_PRIVATE)
        if (preferences.getBoolean(ASKED_KEY, false)) return
        preferences.edit().putBoolean(ASKED_KEY, true).apply()
        ActivityCompat.requestPermissions(
            activity,
            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            REQUEST_CODE
        )
    }
}
