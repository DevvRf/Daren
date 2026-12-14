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
    private val repeatFailures = ConcurrentHashMap<String, String>()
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
                "startRepeat" -> {
                    startRepeat(
                        request.optString("triggerId"),
                        request.optInt("x"), request.optInt("y"),
                        request.optInt("intervalMs", 110), request.optInt("durationMs", 40)
                    )
                    response(id, true, "REPEAT_STARTED")
                }
                "stopRepeat" -> {
                    val triggerId = request.optString("triggerId")
                    val failure = stopRepeat(triggerId)
                    if (failure == null) response(id, true, "REPEAT_STOPPED")
                    else response(id, false, error = "Repeat gagal setelah dimulai: $failure")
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
        repeatFailures.remove(triggerId)

        // A DOWN/UP pulse is emitted immediately, then repeated at a stable
        // cadence until the owning virtual Trigger is released or cancelled.
        val interval = intervalMs.coerceIn(80, 1000)
        val duration = durationMs.coerceIn(30, minOf(65, interval - 12).coerceAtLeast(30))
        val running = AtomicBoolean(true)
        val thread = Thread({
            var nextCycleAt = SystemClock.uptimeMillis()
            try {
                while (running.get() && !Thread.currentThread().isInterrupted) {
                    if (!tapRepeatWhileHeld(x, y, duration, running)) break
                    if (!running.get()) break

                    nextCycleAt += interval
                    val remaining = nextCycleAt - SystemClock.uptimeMillis()
                    if (remaining > 0L) {
                        try {
                            Thread.sleep(remaining)
                        } catch (_: InterruptedException) {
                            break
                        }
                    } else {
                        // Skip missed intervals rather than flooding the input queue.
                        nextCycleAt = SystemClock.uptimeMillis()
                    }
                }
            } catch (_: InterruptedException) {
                // stopRepeat interrupted the worker; the pulse helper always sends UP.
            } catch (error: Throwable) {
                if (running.get()) {
                    repeatFailures[triggerId] =
                        (error.message ?: error.javaClass.simpleName).take(240)
                }
            } finally {
                val active = repeatTasks[triggerId]
                if (active != null && active.thread === Thread.currentThread()) {
                    repeatTasks.remove(triggerId, active)
                }
            }
        }, "CubeReactor-MacroRepeat-${triggerId.take(8)}").apply { isDaemon = true }

        val task = RepeatTask(running, thread)
        // Publish before starting the worker so an immediate UP/CANCEL can stop it.
        repeatTasks[triggerId] = task
        thread.start()
    }

    private fun stopRepeat(triggerId: String): String? {
        val task = repeatTasks[triggerId]
        if (task != null) {
            // Mark inactive before interrupting. The pulse checks this flag again
            // inside the injection lock, preventing a late tap after release.
            task.running.set(false)
            task.thread.interrupt()
            if (task.thread !== Thread.currentThread()) {
                try {
                    task.thread.join(1_200L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
            repeatTasks.remove(triggerId, task)
        }
        return repeatFailures.remove(triggerId)
    }

    private fun stopAll() {
        repeatTasks.keys.toList().forEach { stopRepeat(it) }
        repeatFailures.clear()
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

    /** One DOWN → timed hold → UP pulse, gated by the live held state. */
    @Throws(InterruptedException::class)
    private fun tapRepeatWhileHeld(
        x: Int,
        y: Int,
        durationMs: Int,
        running: AtomicBoolean
    ): Boolean {
        validateTarget(x, y)
        synchronized(injectionLock) {
            if (!running.get()) return false
            val downTime = SystemClock.uptimeMillis()
            inject(MotionEvent.ACTION_DOWN, x.toFloat(), y.toFloat(), downTime)
            try {
                Thread.sleep(durationMs.coerceIn(30, 65).toLong())
            } finally {
                // Always release the injected touch even if stopRepeat interrupts sleep.
                inject(MotionEvent.ACTION_UP, x.toFloat(), y.toFloat(), downTime)
            }
        }
        return running.get()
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
            // WAIT_FOR_RESULT avoids submitting very short DOWN/UP pairs faster
            // than the system input dispatcher can accept them on slower phones.
            val accepted = when {
                twoArg != null -> twoArg.invoke(manager, event as InputEvent, INJECT_MODE_WAIT_FOR_RESULT) as? Boolean ?: false
                threeArg != null -> threeArg.invoke(manager, event as InputEvent, INJECT_MODE_WAIT_FOR_RESULT, INJECT_TIMEOUT_MS) as? Boolean ?: false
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
        private const val INJECT_MODE_WAIT_FOR_RESULT = 1
        private const val INJECT_TIMEOUT_MS = 1_000
    }
}
