package com.gamespace.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import kotlin.math.max

/**
 * Explicitly user-enabled Android Accessibility service used only to send the
 * single upward swipe requested by the Drag bubble.
 */
class GameSuiteAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        private var activeService: GameSuiteAccessibilityService? = null

        fun isEnabled(context: Context): Boolean {
            val enabledServices = try {
                Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ).orEmpty()
            } catch (_: Exception) {
                ""
            }
            val accessibilityEnabled = Settings.Secure.getInt(
                context.contentResolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                0
            ) == 1
            if (!accessibilityEnabled) return false
            val expected = ComponentName(context, GameSuiteAccessibilityService::class.java)
                .flattenToString()
            return enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
        }

        fun dispatchUpwardSwipe(
            startX: Float,
            startY: Float,
            dragPercent: Int,
            onFinished: (Boolean) -> Unit
        ): Boolean {
            val service = activeService ?: return false
            return service.dispatchSwipe(startX, startY, dragPercent, onFinished)
        }
    }

    private var gestureInProgress = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeService = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        gestureInProgress = false
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (activeService === this) activeService = null
        gestureInProgress = false
        return super.onUnbind(intent)
    }

    private fun dispatchSwipe(
        startX: Float,
        startY: Float,
        dragPercent: Int,
        onFinished: (Boolean) -> Unit
    ): Boolean {
        if (gestureInProgress) return false

        val density = resources.displayMetrics.density
        val travelPx = 150f * density
        val endY = (startY - travelPx).coerceAtLeast(1f)
        if (startY <= endY + 1f || startX < 0f || startX >= resources.displayMetrics.widthPixels) {
            return false
        }

        // A lower percentage is slower; a higher percentage is faster.
        val percent = dragPercent.coerceIn(5, 100)
        val durationMs = (1100L - ((percent - 5) * 10.3f).toLong()).coerceIn(120L, 1100L)
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(startX, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, max(80L, durationMs)))
            .build()

        gestureInProgress = true
        val accepted = try {
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    gestureInProgress = false
                    onFinished(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    gestureInProgress = false
                    onFinished(false)
                }
            }, null)
        } catch (_: Exception) {
            gestureInProgress = false
            false
        }

        if (!accepted) gestureInProgress = false
        return accepted
    }
}
