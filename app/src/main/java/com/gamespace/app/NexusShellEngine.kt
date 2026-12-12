package com.gamespace.app

import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import androidx.annotation.Keep
import org.json.JSONArray
import org.json.JSONObject

/** Independent serial touch engine. One accepted sequence runs in its own cancellable worker. */
@Keep
class NexusShellEngine {
    private val injectionLock = Any()
    private val stateLock = Any()
    @Volatile private var cancelRequested = false
    @Volatile private var sequenceRunning = false
    @Volatile private var sequenceFinished = true
    @Volatile private var sequenceError: String? = null
    @Volatile private var completedTargets = 0
    @Volatile private var sequenceId = 0L
    @Volatile private var sequenceThread: Thread? = null

    fun handle(request: JSONObject): JSONObject {
        val id = request.optLong("id", -1L)
        if (Process.myUid() != SHELL_UID) {
            return response(id, false, error = "Nexus membutuhkan proses Shizuku ADB shell (UID 2000).")
        }
        return try {
            when (request.optString("action")) {
                "ping" -> response(id, true, JSONObject()
                    .put("uid", Process.myUid()).put("pid", Process.myPid()).put("engine", "NEXUS"))
                "sequence" -> startSequence(id, request.optJSONArray("targets"))
                "status" -> response(id, true, statusJson())
                "cancel" -> {
                    synchronized(stateLock) {
                        if (sequenceRunning) cancelRequested = true
                    }
                    response(id, true, statusJson())
                }
                "shutdown" -> {
                    synchronized(stateLock) {
                        cancelRequested = true
                    }
                    response(id, true, "BYE").put("exit", true)
                }
                else -> response(id, false, error = "Perintah Nexus tidak dikenal.")
            }
        } catch (error: Throwable) {
            response(id, false, error = error.message ?: error.javaClass.simpleName)
        }
    }

    private fun startSequence(requestId: Long, targets: JSONArray?): JSONObject {
        val input = targets ?: return response(requestId, false, error = "Daftar Target tidak ditemukan.")
        if (input.length() !in 1..NexusLimits.MAX_TARGETS) {
            return response(requestId, false, error = "Jumlah Target Nexus harus 1–${NexusLimits.MAX_TARGETS}.")
        }
        val ordered = (0 until input.length()).map { index ->
            val item = input.getJSONObject(index)
            val x = item.optInt("x", -1)
            val y = item.optInt("y", -1)
            val delay = item.optInt("delayBeforeMs", -1)
            val type = item.optString("actionType", NexusTarget.ACTION_TAP)
            val endX = item.optInt("endX", x)
            val endY = item.optInt("endY", y)
            val duration = item.optInt("slideDurationMs", 220)
            validateTarget(x, y)
            validateTarget(endX, endY)
            require(delay in 0..NexusLimits.MAX_DELAY_MS) { "Delay Target ${index + 1} tidak valid." }
            require(type == NexusTarget.ACTION_TAP || type == NexusTarget.ACTION_SLIDE) { "Jenis aksi Target ${index + 1} tidak valid." }
            require(duration in 60..2000) { "Durasi Slide Target ${index + 1} tidak valid." }
            Action(x, y, endX, endY, delay, type, duration)
        }

        synchronized(stateLock) {
            if (sequenceRunning) return response(requestId, false, error = "Nexus sedang menjalankan sequence sebelumnya.")
            cancelRequested = false
            sequenceRunning = true
            sequenceFinished = false
            sequenceError = null
            completedTargets = 0
            sequenceId += 1L
            val thisSequence = sequenceId
            sequenceThread = Thread({
                try {
                    // The array order is authoritative. Delays never reorder targets.
                    ordered.forEachIndexed { index, target ->
                        waitBeforeTarget(target.delayBeforeMs)
                        checkCancelled()
                        if (target.actionType == NexusTarget.ACTION_SLIDE) {
                            slide(target.x, target.y, target.endX, target.endY, target.slideDurationMs)
                        } else {
                            tap(target.x, target.y)
                        }
                        completedTargets = index + 1
                        if (index < ordered.lastIndex) {
                            Thread.sleep(NexusLimits.INTER_TARGET_GAP_MS.toLong())
                            checkCancelled()
                        }
                    }
                } catch (_: InterruptedException) {
                    sequenceError = "Sequence dibatalkan."
                } catch (error: Throwable) {
                    sequenceError = "Target ${completedTargets + 1} gagal: ${error.message ?: error.javaClass.simpleName}".take(500)
                } finally {
                    synchronized(stateLock) {
                        if (sequenceId == thisSequence) {
                            sequenceRunning = false
                            sequenceFinished = true
                            sequenceThread = null
                        }
                    }
                }
            }, "GameSuite-Nexus-Sequence").apply {
                isDaemon = true
                start()
            }
        }
        return response(requestId, true, statusJson())
    }

    private data class Action(
        val x: Int, val y: Int, val endX: Int, val endY: Int,
        val delayBeforeMs: Int, val actionType: String, val slideDurationMs: Int
    )

    @Throws(InterruptedException::class)
    private fun waitBeforeTarget(delayMs: Int) {
        var remaining = delayMs.toLong()
        while (remaining > 0L) {
            checkCancelled()
            val slice = minOf(remaining, 20L)
            Thread.sleep(slice)
            remaining -= slice
        }
    }

    private fun checkCancelled() {
        if (cancelRequested || Thread.currentThread().isInterrupted) {
            throw InterruptedException("Nexus sequence cancelled")
        }
    }

    private fun statusJson() = JSONObject().apply {
        put("sequenceId", sequenceId)
        put("running", sequenceRunning)
        put("finished", sequenceFinished)
        put("completedTargets", completedTargets)
        put("error", sequenceError ?: JSONObject.NULL)
    }

    /** One discrete DOWN/UP gesture; cancellation is checked only between complete taps. */
    @Throws(InterruptedException::class)
    private fun tap(x: Int, y: Int) {
        validateTarget(x, y)
        synchronized(injectionLock) {
            val downTime = SystemClock.uptimeMillis()
            inject(MotionEvent.ACTION_DOWN, x.toFloat(), y.toFloat(), downTime)
            try {
                Thread.sleep(NexusLimits.TAP_HOLD_MS.toLong())
            } finally {
                inject(MotionEvent.ACTION_UP, x.toFloat(), y.toFloat(), downTime)
            }
        }
    }

    /** One continuous swipe gesture. Always releases the pointer, including on cancellation. */
    @Throws(InterruptedException::class)
    private fun slide(startX: Int, startY: Int, endX: Int, endY: Int, durationMs: Int) {
        validateTarget(startX, startY)
        validateTarget(endX, endY)
        require(durationMs in 60..2000) { "Durasi Slide tidak valid." }
        synchronized(injectionLock) {
            val downTime = SystemClock.uptimeMillis()
            inject(MotionEvent.ACTION_DOWN, startX.toFloat(), startY.toFloat(), downTime)
            var released = false
            try {
                val steps = (durationMs / 16).coerceIn(4, 80)
                for (step in 1..steps) {
                    checkCancelled()
                    val fraction = step.toFloat() / steps
                    val x = startX + (endX - startX) * fraction
                    val y = startY + (endY - startY) * fraction
                    inject(MotionEvent.ACTION_MOVE, x, y, downTime)
                    Thread.sleep((durationMs.toLong() / steps).coerceAtLeast(1L))
                }
                inject(MotionEvent.ACTION_UP, endX.toFloat(), endY.toFloat(), downTime)
                released = true
            } finally {
                if (!released) {
                    runCatching { inject(MotionEvent.ACTION_UP, endX.toFloat(), endY.toFloat(), downTime) }
                }
            }
        }
    }

    private fun validateTarget(x: Int, y: Int) {
        require(x in 0..MAX_COORDINATE && y in 0..MAX_COORDINATE) { "Koordinat Nexus di luar batas." }
    }

    private fun inject(action: Int, x: Float, y: Float, downTime: Long) {
        val now = SystemClock.uptimeMillis()
        val properties = arrayOf(MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_FINGER
        })
        val coordinates = arrayOf(MotionEvent.PointerCoords().apply {
            this.x = x
            this.y = y
            pressure = if (action == MotionEvent.ACTION_UP) 0f else 1f
            size = 0.08f
        })
        val event = MotionEvent.obtain(
            downTime, now, action, 1, properties, coordinates,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0
        )
        try {
            val managerClass = Class.forName("android.hardware.input.InputManager")
            val manager = managerClass.getDeclaredMethod("getInstance")
                .apply { isAccessible = true }.invoke(null)
            val twoArg = managerClass.methods.firstOrNull {
                it.name == "injectInputEvent" && it.parameterTypes.size == 2
            }
            val threeArg = managerClass.methods.firstOrNull {
                it.name == "injectInputEvent" && it.parameterTypes.size == 3
            }
            val accepted = when {
                twoArg != null -> twoArg.invoke(manager, event as InputEvent, INJECT_MODE_WAIT_FOR_RESULT) as? Boolean ?: false
                threeArg != null -> threeArg.invoke(manager, event as InputEvent, INJECT_MODE_WAIT_FOR_RESULT, INJECT_TIMEOUT_MS) as? Boolean ?: false
                else -> throw IllegalStateException("InputManager.injectInputEvent tidak tersedia di firmware ini.")
            }
            if (!accepted) throw SecurityException("Sistem menolak input Nexus. Periksa izin Shizuku ADB shell.")
        } finally {
            event.recycle()
        }
    }

    private fun response(id: Long, ok: Boolean, value: Any? = null, error: String? = null) = JSONObject().apply {
        put("id", id)
        put("ok", ok)
        if (value is JSONObject) put("value", value) else if (value != null) put("value", value.toString())
        if (error != null) put("error", error.take(500))
    }

    companion object {
        private const val SHELL_UID = 2000
        private const val MAX_COORDINATE = 20_000
        private const val INJECT_MODE_WAIT_FOR_RESULT = 1
        private const val INJECT_TIMEOUT_MS = 1_000
    }
}
