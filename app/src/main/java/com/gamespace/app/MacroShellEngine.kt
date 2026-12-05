package com.gamespace.app

import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import androidx.annotation.Keep
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Persistent touch-mapping engine hosted by Shizuku app_process (ADB shell UID 2000). */
@Keep
class MacroShellEngine {
    private data class RepeatTask(val running: AtomicBoolean, val thread: Thread)

    private val repeatTasks = ConcurrentHashMap<String, RepeatTask>()
    private val injectionLock = Any()

    fun handle(request: JSONObject): JSONObject {
        val id = request.optLong("id", -1L)
        if (Process.myUid() != SHELL_UID) {
            return response(id, false, error = "Macro memerlukan Shizuku ADB shell (UID 2000). Root/libsu tidak digunakan.")
        }
        return try {
            when (request.optString("action")) {
                "ping" -> response(id, true, JSONObject().put("uid", Process.myUid()).put("pid", Process.myPid()))
                "tap" -> {
                    tap(request.optInt("x"), request.optInt("y"), request.optInt("durationMs", 40))
                    response(id, true, "TAP_OK")
                }
                "double" -> {
                    val x = request.optInt("x")
                    val y = request.optInt("y")
                    val delay = request.optInt("delayMs", 120).coerceIn(30, 500)
                    val duration = request.optInt("durationMs", 30).coerceIn(1, minOf(115, delay - 5).coerceAtLeast(1))
                    tap(x, y, duration)
                    Thread.sleep(delay.toLong())
                    tap(x, y, duration)
                    response(id, true, "DOUBLE_OK")
                }
                "delayedTap" -> {
                    val delay = request.optInt("delayMs", 0).coerceIn(0, 1000)
                    if (delay > 0) Thread.sleep(delay.toLong())
                    tap(request.optInt("x"), request.optInt("y"), request.optInt("durationMs", 40))
                    response(id, true, "DELAYED_TAP_OK")
                }
                "startRepeat" -> {
                    startRepeat(
                        request.optString("triggerId"),
                        request.optInt("x"), request.optInt("y"),
                        request.optInt("intervalMs", 70), request.optInt("durationMs", 7)
                    )
                    response(id, true, "REPEAT_STARTED")
                }
                "stopRepeat" -> {
                    stopRepeat(request.optString("triggerId"))
                    response(id, true, "REPEAT_STOPPED")
                }
                "stopAll" -> {
                    stopAll()
                    response(id, true, "ALL_STOPPED")
                }
                "shutdown" -> {
                    stopAll()
                    response(id, true, "BYE").put("exit", true)
                }
                else -> response(id, false, error = "Perintah Macro tidak dikenal.")
            }
        } catch (error: Throwable) {
            response(id, false, error = error.message ?: error.javaClass.simpleName)
        }
    }

    private fun startRepeat(triggerId: String, x: Int, y: Int, intervalMs: Int, durationMs: Int) {
        require(triggerId.isNotBlank() && triggerId.length <= 80) { "ID Trigger tidak valid." }
        validateTarget(x, y)
        stopRepeat(triggerId)
        val interval = intervalMs.coerceIn(10, 1000)
        val duration = durationMs.coerceIn(1, minOf(65, interval - 5).coerceAtLeast(1))
        val running = AtomicBoolean(true)
        val thread = Thread({
            try {
                while (running.get() && !Thread.currentThread().isInterrupted) {
                    val startedAt = SystemClock.uptimeMillis()
                    try {
                        tap(x, y, duration)
                    } catch (_: InterruptedException) {
                        break
                    } catch (_: Throwable) {
                        running.set(false)
                        break
                    }
                    val remaining = interval - (SystemClock.uptimeMillis() - startedAt).toInt()
                    if (remaining > 0) {
                        try { Thread.sleep(remaining.toLong()) } catch (_: InterruptedException) { break }
                    }
                }
            } finally {
                val current = repeatTasks[triggerId]
                if (current?.thread === Thread.currentThread()) repeatTasks.remove(triggerId, current)
            }
        }, "GameSuite-MacroRepeat-${triggerId.take(8)}").apply { isDaemon = true }
        repeatTasks[triggerId] = RepeatTask(running, thread)
        thread.start()
    }

    private fun stopRepeat(triggerId: String) {
        val task = repeatTasks.remove(triggerId) ?: return
        task.running.set(false)
        task.thread.interrupt()
        if (task.thread !== Thread.currentThread()) {
            try { task.thread.join(500L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        }
    }

    private fun stopAll() {
        repeatTasks.keys.toList().forEach(::stopRepeat)
    }

    /** One complete DOWN → timed hold → UP gesture; UP is guaranteed after a successful DOWN. */
    @Throws(InterruptedException::class)
    private fun tap(x: Int, y: Int, durationMs: Int) {
        validateTarget(x, y)
        synchronized(injectionLock) {
            val downTime = SystemClock.uptimeMillis()
            inject(MotionEvent.ACTION_DOWN, x.toFloat(), y.toFloat(), downTime)
            try {
                Thread.sleep(durationMs.coerceIn(1, 500).toLong())
            } finally {
                inject(MotionEvent.ACTION_UP, x.toFloat(), y.toFloat(), downTime)
            }
        }
    }

    private fun validateTarget(x: Int, y: Int) {
        require(x in 0..MAX_COORDINATE && y in 0..MAX_COORDINATE) { "Koordinat Target tidak valid." }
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
            // Shell's Shizuku app_process is exempt from application hidden-API restrictions.
            val managerClass = Class.forName("android.hardware.input.InputManager")
            val manager = managerClass.getDeclaredMethod("getInstance").apply { isAccessible = true }.invoke(null)
            val twoArg = managerClass.methods.firstOrNull {
                it.name == "injectInputEvent" && it.parameterTypes.size == 2
            }
            val threeArg = managerClass.methods.firstOrNull {
                it.name == "injectInputEvent" && it.parameterTypes.size == 3
            }
            val accepted = when {
                twoArg != null -> twoArg.invoke(manager, event as InputEvent, 0) as? Boolean ?: false
                threeArg != null -> threeArg.invoke(manager, event as InputEvent, 0, -1) as? Boolean ?: false
                else -> throw IllegalStateException("InputManager.injectInputEvent tidak tersedia pada firmware ini.")
            }
            if (!accepted) throw SecurityException("Sistem menolak injeksi sentuhan. Pastikan Shizuku berjalan sebagai ADB shell.")
        } finally {
            event.recycle()
        }
    }

    private fun response(id: Long, ok: Boolean, value: Any? = null, error: String? = null): JSONObject = JSONObject().apply {
        put("id", id)
        put("ok", ok)
        if (value is JSONObject) put("value", value) else if (value != null) put("value", value.toString())
        if (error != null) put("error", error.take(500))
    }

    companion object {
        private const val SHELL_UID = 2000
        private const val MAX_COORDINATE = 20_000
    }
}
