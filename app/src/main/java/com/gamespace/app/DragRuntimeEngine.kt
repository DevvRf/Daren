package com.gamespace.app

import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.annotation.Keep
import org.json.JSONObject
import java.lang.reflect.InvocationTargetException

private fun dragRuntimeError(error: Throwable): String {
    var current = error
    while (current is InvocationTargetException && current.targetException != null) {
        current = current.targetException
    }
    return current.message ?: current.javaClass.simpleName
}

/** Independent one-pointer input runtime. It runs only in Shizuku's ADB-shell app_process. */
@Keep
class DragRuntimeEngine {
    companion object {
        private const val MODE_WAIT_FOR_RESULT = 1
        private const val MODE_ASYNC = 0
        private const val SOURCE_TOUCHSCREEN = InputDevice.SOURCE_TOUCHSCREEN
        private const val RELEASE_RETRIES = 3
    }

    private val lock = Any()
    private val injector by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { InputEventInjector() }
    @Volatile private var active: ActivePointer? = null

    fun handle(request: JSONObject): JSONObject {
        val id = request.optLong("id", -1L)
        if (Process.myUid() != 2000) {
            return response(id, false, error = "Drag membutuhkan Shizuku ADB shell (UID 2000). Root/libsu tidak digunakan.")
        }
        return try {
            when (request.optString("action")) {
                "ping" -> response(id, true, JSONObject().put("uid", Process.myUid()).put("pid", Process.myPid()))
                "checkSupport" -> response(id, true, checkSupport())
                "pointerDown" -> response(id, true, pointerDown(
                    request.optLong("sessionId"), request.optDouble("x").toFloat(), request.optDouble("y").toFloat()
                ))
                "pointerMove" -> response(id, true, pointerMove(
                    request.optLong("sessionId"), request.optDouble("x").toFloat(), request.optDouble("y").toFloat()
                ))
                "pointerUp" -> response(id, true, pointerUp(request.optLong("sessionId")))
                "releaseAll" -> {
                    val result = releaseAll()
                    if (result.startsWith("ERROR:")) response(id, false, error = result)
                    else response(id, true, result)
                }
                "shutdown" -> {
                    val result = releaseAll()
                    if (result.startsWith("ERROR:")) response(id, false, error = result)
                    else response(id, true, "BYE").put("exit", true)
                }
                else -> response(id, false, error = "Perintah Drag Runtime tidak dikenal.")
            }
        } catch (error: Throwable) {
            response(id, false, error = dragRuntimeError(error))
        }
    }

    private fun checkSupport(): String {
        return try {
            injector
            "OK:ready"
        } catch (error: Throwable) {
            "ERROR: InputManager menolak jalur injeksi: ${dragRuntimeError(error)}"
        }
    }

    private fun pointerDown(sessionId: Long, x: Float, y: Float): String = synchronized(lock) {
        if (sessionId <= 0L || !validPoint(x, y)) return@synchronized "ERROR: koordinat Trigger/Target tidak valid."
        if (active != null) return@synchronized "ERROR: satu Drag mapping lain masih aktif; lepaskan dulu."
        val now = SystemClock.uptimeMillis()
        val sendError = injector.send(MotionEvent.ACTION_DOWN, now, now, x, y, MODE_WAIT_FOR_RESULT)
        if (sendError != null) return@synchronized "ERROR: ACTION_DOWN ditolak: $sendError"
        active = ActivePointer(sessionId, now, x, y)
        "OK:down"
    }

    private fun pointerMove(sessionId: Long, x: Float, y: Float): String = synchronized(lock) {
        val pointer = active ?: return@synchronized "ERROR: tidak ada pointer Drag aktif."
        if (pointer.sessionId != sessionId) return@synchronized "ERROR: sesi Drag tidak cocok."
        if (!validPoint(x, y)) return@synchronized "ERROR: koordinat MOVE tidak valid."
        val now = SystemClock.uptimeMillis()
        val sendError = injector.send(MotionEvent.ACTION_MOVE, pointer.downTime, now, x, y, MODE_ASYNC)
        if (sendError != null) return@synchronized "ERROR: ACTION_MOVE ditolak: $sendError"
        pointer.lastX = x
        pointer.lastY = y
        "OK:move"
    }

    private fun pointerUp(sessionId: Long): String = synchronized(lock) {
        val pointer = active ?: return@synchronized "OK:not-active"
        if (pointer.sessionId != sessionId) return@synchronized "ERROR: sesi Drag tidak cocok."
        releaseLocked(pointer)
    }

    private fun releaseAll(): String = synchronized(lock) {
        val pointer = active ?: return@synchronized "OK:released"
        releaseLocked(pointer)
    }

    private fun releaseLocked(pointer: ActivePointer): String {
        var lastError: String? = null
        repeat(RELEASE_RETRIES) { attempt ->
            val now = SystemClock.uptimeMillis()
            val action = if (attempt == 0) MotionEvent.ACTION_UP else MotionEvent.ACTION_CANCEL
            val error = injector.send(action, pointer.downTime, now, pointer.lastX, pointer.lastY, MODE_WAIT_FOR_RESULT)
            if (error == null) {
                if (active === pointer) active = null
                return "OK:released"
            }
            lastError = error
            SystemClock.sleep(24L)
        }
        return "ERROR: ACTION_UP/ACTION_CANCEL belum diterima: ${lastError ?: "unknown"}"
    }

    private fun validPoint(x: Float, y: Float): Boolean =
        x.isFinite() && y.isFinite() && x in 0f..16000f && y in 0f..16000f

    private data class ActivePointer(
        val sessionId: Long,
        val downTime: Long,
        @Volatile var lastX: Float,
        @Volatile var lastY: Float
    )

    /** Uses InputManager from the Shizuku shell process; no root or libsu path exists. */
    private class InputEventInjector {
        private val managerClass = Class.forName("android.hardware.input.InputManager")
        private val manager: Any = managerClass.getDeclaredMethod("getInstance")
            .apply { isAccessible = true }.invoke(null)
            ?: throw IllegalStateException("Android InputManager tidak tersedia")
        private val twoArg = managerClass.methods.firstOrNull {
            it.name == "injectInputEvent" && it.parameterTypes.size == 2
        }
        private val threeArg = managerClass.methods.firstOrNull {
            it.name == "injectInputEvent" && it.parameterTypes.size == 3
        }

        init {
            if (twoArg == null && threeArg == null) {
                throw IllegalStateException("InputManager.injectInputEvent tidak tersedia pada firmware ini.")
            }
        }

        fun send(action: Int, downTime: Long, eventTime: Long, x: Float, y: Float, mode: Int): String? {
            val properties = arrayOf(MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_FINGER
            })
            val coordinates = arrayOf(MotionEvent.PointerCoords().apply {
                this.x = x
                this.y = y
                pressure = if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) 0f else 1f
                size = 0.08f
            })
            val event = MotionEvent.obtain(
                downTime, eventTime, action, 1, properties, coordinates,
                0, 0, 1f, 1f, 0, 0, SOURCE_TOUCHSCREEN, 0
            )
            return try {
                val accepted = when {
                    twoArg != null -> twoArg.invoke(manager, event, mode) as? Boolean ?: false
                    threeArg != null -> threeArg.invoke(manager, event, mode, 1_000) as? Boolean ?: false
                    else -> false
                }
                if (accepted) null else "injectInputEvent returned false (action=$action, mode=$mode)"
            } catch (error: Throwable) {
                dragRuntimeError(error)
            } finally {
                event.recycle()
            }
        }
    }

    private fun response(id: Long, ok: Boolean, value: Any? = null, error: String? = null): JSONObject = JSONObject().apply {
        put("id", id)
        put("ok", ok)
        if (value != null) put("value", value.toString())
        if (error != null) put("error", error.take(500))
    }
}
