package com.gamespace.app

import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import androidx.annotation.Keep
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Unwrap reflection wrappers consistently from both the engine and its nested injector. */
private fun dragRootMessage(error: Throwable): String {
    var current = error
    while (current is InvocationTargetException && current.targetException != null) {
        current = current.targetException
    }
    return current.message ?: current.javaClass.simpleName
}

/** Continuous drag engine hosted inside the existing Shizuku app_process (ADB shell UID 2000). */
@Keep
class MacroDragEngine {
    companion object {
        private const val MODE_ASYNC = 0
        private const val MODE_WAIT_FOR_RESULT = 1
        private const val SOURCE_TOUCHSCREEN = InputDevice.SOURCE_TOUCHSCREEN
        private const val INJECT_TIMEOUT_MS = 1_000
    }

    private val dragLock = Any()
    @Volatile private var activeDrag: DragSession? = null
    private val preparedSessions = ConcurrentHashMap<Long, DragSession>()
    private val cancelledSessions = ConcurrentHashMap.newKeySet<Long>()
    private val sessionStates = ConcurrentHashMap<Long, String>()

    fun handle(request: JSONObject): JSONObject {
        val id = request.optLong("id", -1L)
        if (Process.myUid() != 2000) {
            return response(id, false, error = "Drag memerlukan Shizuku ADB shell (UID 2000). Root/libsu tidak digunakan.")
        }
        return try {
            when (request.optString("action")) {
                "checkDragSupport" -> response(id, true, checkDragSupport())
                "prepareDrag" -> response(id, true, prepareDrag(
                    request.optLong("sessionId"), request.optDouble("startX").toFloat(), request.optDouble("startY").toFloat(),
                    request.optDouble("bubbleLeft").toFloat(), request.optDouble("bubbleTop").toFloat(),
                    request.optDouble("bubbleRight").toFloat(), request.optDouble("bubbleBottom").toFloat(),
                    request.optInt("displayWidth"), request.optInt("displayHeight"), request.optInt("displayRotation")
                ))
                "startDrag" -> response(id, true, startPreparedDrag(
                    request.optLong("sessionId"), request.optDouble("endY").toFloat(), request.optInt("durationMs", 800)
                ))
                "dragState" -> response(id, true, getDragState(request.optLong("sessionId")))
                "stopDrag" -> response(id, true, stopDrag(request.optLong("sessionId")))
                "stopAllDrag" -> { stopAll(); response(id, true, "OK:ALL_STOPPED") }
                else -> response(id, false, error = "Perintah Drag tidak dikenal.")
            }
        } catch (error: Throwable) {
            response(id, false, error = error.message ?: error.javaClass.simpleName)
        }
    }

    fun stopAll() {
        try {
            synchronized(dragLock) {
                preparedSessions.values.toList().forEach { stopPreparedLocked(it, "stop-all") }
                activeDrag?.let { stopActiveDragLocked(it.sessionId, "stop-all") }
            }
            cancelledSessions.clear()
        } catch (_: Exception) { }
    }

    /** Verifies the current Shizuku shell can inspect touch input and load InputManager. */
    fun checkDragSupport(): String {
        if (!isPrivilegedUid()) {
            return "ERROR: Drag memerlukan Shizuku ADB shell (UID 2000)."
        }
        val (status, device) = TouchscreenInputMonitor.discover()
        if (!status.startsWith("OK") || device == null) return status
        return try {
            InputEventInjector()
            "OK:ready"
        } catch (error: Throwable) {
            "ERROR: Android menolak jalur injeksi sentuhan: ${dragRootMessage(error)}"
        }
    }

    /**
     * Opens the raw touchscreen reader BEFORE the overlay becomes pass-through.
     * That closes the previous race where a short tap could finish while Shizuku
     * was still binding and the delayed synthetic stream would start afterward.
     */
    fun prepareDrag(
        sessionId: Long,
        startX: Float,
        startY: Float,
        bubbleLeft: Float,
        bubbleTop: Float,
        bubbleRight: Float,
        bubbleBottom: Float,
        displayWidth: Int,
        displayHeight: Int,
        displayRotation: Int
    ): String {
        sessionStates[sessionId] = "PREPARING"
        if (cancelledSessions.remove(sessionId)) {
            sessionStates[sessionId] = "STOPPED"
            return "OK:CANCELLED"
        }
        if (!isPrivilegedUid()) return fail(sessionId,
            "Shizuku app_process UID is ${Process.myUid()}; expected ADB shell 2000.")
        if (cancelledSessions.contains(sessionId)) {
            sessionStates[sessionId] = "STOPPED"
            return "OK:CANCELLED"
        }

        val bounds = TouchscreenInputMonitor.BubbleBounds(
            bubbleLeft, bubbleTop, bubbleRight, bubbleBottom,
            displayWidth, displayHeight, displayRotation
        )
        if (!startX.isFinite() || !startY.isFinite() || startX < 0f || startY < 0f ||
            startX > 12000f || startY > 12000f || !bounds.isValid() ||
            !bounds.containsScreenPoint(startX, startY)
        ) return fail(sessionId, "the physical touch did not begin inside the Drag bubble.")

        val (discoverStatus, device) = TouchscreenInputMonitor.discover()
        if (cancelledSessions.remove(sessionId)) {
            sessionStates[sessionId] = "STOPPED"
            return "OK:CANCELLED"
        }
        if (!discoverStatus.startsWith("OK") || device == null) {
            return fail(sessionId, discoverStatus.removePrefix("ERROR:").trim())
        }
        val rawStart = TouchscreenInputMonitor.screenToRaw(device, bounds, startX, startY)
        val readerProcess = try {
            TouchscreenInputMonitor.startReader(device)
        } catch (e: Exception) {
            return fail(sessionId, "cannot start touchscreen monitor: ${dragRootMessage(e)}")
        }
        if (cancelledSessions.remove(sessionId)) {
            readerProcess.destroyForcibly()
            sessionStates[sessionId] = "STOPPED"
            return "OK:CANCELLED"
        }
        val injector = try {
            InputEventInjector()
        } catch (e: Exception) {
            readerProcess.destroyForcibly()
            return fail(sessionId, "Android refused input injection: ${dragRootMessage(e)}")
        }

        val session = DragSession(
            sessionId = sessionId,
            injector = injector,
            device = device,
            bounds = bounds,
            readerProcess = readerProcess,
            startX = startX,
            startY = startY,
            startRawX = rawStart.first,
            startRawY = rawStart.second
        )

        synchronized(dragLock) {
            if (cancelledSessions.remove(sessionId)) {
                closeReader(session)
                sessionStates[sessionId] = "STOPPED"
                return "OK:CANCELLED"
            }
            activeDrag?.let { stopActiveDragLocked(it.sessionId, "replaced") }
            preparedSessions.values.toList().forEach { stopPreparedLocked(it, "replaced") }
            preparedSessions[sessionId] = session
            sessionStates[sessionId] = "READY"
            session.monitorThread = Thread(
                { monitorPhysicalTouch(session) },
                "GameSuite-TouchMonitor-$sessionId"
            ).apply {
                isDaemon = true
                start()
            }
        }
        return "OK:ready"
    }

    /** Starts the synthetic stream only after the app confirms pass-through is active. */
    fun startPreparedDrag(sessionId: Long, endY: Float, durationMs: Int): String {
        if (!endY.isFinite() || endY < 0f || endY > 12000f) {
            return fail(sessionId, "invalid swipe endpoint.")
        }
        synchronized(dragLock) {
            if (cancelledSessions.remove(sessionId)) {
                preparedSessions.remove(sessionId)?.let { stopPreparedLocked(it, "cancelled") }
                sessionStates[sessionId] = "STOPPED"
                return "OK:CANCELLED"
            }
            val session = preparedSessions[sessionId]
                ?: return if (sessionStates[sessionId] == "STOPPED") "OK:CANCELLED"
                    else "ERROR: prepared Drag session is missing (${sessionStates[sessionId] ?: "unknown"})."
            if (session.stopped) {
                preparedSessions.remove(sessionId)
                sessionStates[sessionId] = "STOPPED"
                return "OK:CANCELLED"
            }
            if (endY >= session.startY || endY < 0f) {
                stopPreparedLocked(session, "invalid-endpoint")
                return fail(sessionId, "swipe endpoint must be above its start point.")
            }

            activeDrag?.let { stopActiveDragLocked(it.sessionId, "replaced") }
            val now = SystemClock.uptimeMillis()
            val downError = session.injector.send(
                MotionEvent.ACTION_DOWN, now, now,
                session.startX, session.startY, MODE_WAIT_FOR_RESULT
            )
            if (downError != null) {
                stopPreparedLocked(session, "injection-failed")
                return fail(sessionId, "ACTION_DOWN injection failed: $downError")
            }

            session.downTime = now
            session.lastY = session.startY
            session.endY = endY
            session.durationMs = durationMs.coerceIn(150, 1800)
            session.pointerDown = true
            preparedSessions.remove(sessionId)
            activeDrag = session
            sessionStates[sessionId] = "ACTIVE"
            session.worker = Thread(
                { runDragStream(session) },
                "GameSuite-DragStream-$sessionId"
            ).apply {
                isDaemon = true
                start()
            }
        }
        return "OK:started"
    }

    fun getDragState(sessionId: Long): String =
        sessionStates[sessionId] ?: if (activeDrag?.sessionId == sessionId) "ACTIVE" else "UNKNOWN"

    fun stopDrag(sessionId: Long): String {
        cancelledSessions.add(sessionId)
        val result = synchronized(dragLock) {
            val prepared = preparedSessions.remove(sessionId)
            if (prepared != null) {
                stopPreparedLocked(prepared, "user-release")
                cancelledSessions.remove(sessionId)
                "OK:prepared-stopped"
            } else {
                val current = activeDrag
                if (current != null && current.sessionId == sessionId) {
                    val stopped = stopActiveDragLocked(sessionId, "user-release")
                    cancelledSessions.remove(sessionId)
                    stopped
                } else {
                    val state = sessionStates[sessionId]
                    // Keep a cancellation token if prepareDrag has not started yet
                    // or is currently opening getevent; the prepare call consumes it.
                    if (state != null && state != "PREPARING") cancelledSessions.remove(sessionId)
                    sessionStates[sessionId] = "STOPPED"
                    "OK:not-active"
                }
            }
        }
        trimSessionStates()
        return result
    }

    /** Watches the real touchscreen stream while the user's finger remains held. */
    private fun monitorPhysicalTouch(session: DragSession) {
        try {
            val reader = BufferedReader(InputStreamReader(session.readerProcess.inputStream))
            var currentSlot = 0
            var selectedSlot: Int? = null
            var rawX = session.startRawX
            var rawY = session.startRawY
            var sawCoordinate = false

            while (!session.stopped) {
                val line = reader.readLine() ?: break
                val event = TouchscreenInputMonitor.parseLine(line)
                if (event.slot != null) {
                    currentSlot = event.slot
                    // getevent is attached after ACTION_DOWN, so choose the first
                    // slot observed on the held contact rather than assuming slot 0.
                    if (selectedSlot == null) selectedSlot = currentSlot
                    session.activeSlot = currentSlot
                }
                val isActiveSlot = selectedSlot == null || currentSlot == selectedSlot

                if (isActiveSlot) {
                    if (event.x != null) {
                        rawX = event.x
                        sawCoordinate = true
                    }
                    if (event.y != null) {
                        rawY = event.y
                        sawCoordinate = true
                    }
                }

                val activeSlotReleased = event.trackingId != null && event.trackingId < 0 &&
                    (selectedSlot == null || currentSlot == selectedSlot)
                if (event.touchButton == false || activeSlotReleased) {
                    stopFromMonitor(session, "STOPPED")
                    return
                }

                if (event.syncReport && sawCoordinate && isActiveSlot) {
                    if (TouchscreenInputMonitor.hasMovedOutside(
                            session.device, session.bounds,
                            session.startX, session.startY,
                            session.startRawX, session.startRawY,
                            rawX, rawY
                        )) {
                        stopFromMonitor(session, "STOPPED")
                        return
                    }
                }
            }
            if (!session.stopped) {
                stopFromMonitor(session, "ERROR: touchscreen monitor ended unexpectedly")
            }
        } catch (e: Exception) {
            if (!session.stopped) {
                stopFromMonitor(session, "ERROR: touchscreen monitor failed: ${dragRootMessage(e)}")
            }
        }
    }

    private fun stopFromMonitor(session: DragSession, reason: String) {
        synchronized(dragLock) {
            if (activeDrag === session) {
                if (reason.startsWith("ERROR:")) session.failure = reason
                stopActiveDragLocked(session.sessionId, reason)
                sessionStates[session.sessionId] = if (reason.startsWith("ERROR:")) reason else "STOPPED"
            } else if (preparedSessions[session.sessionId] === session) {
                if (reason.startsWith("ERROR:")) session.failure = reason
                stopPreparedLocked(session, reason)
                sessionStates[session.sessionId] = if (reason.startsWith("ERROR:")) reason else "STOPPED"
            }
        }
    }

    /**
     * Sends one continuous upward gesture. Once it reaches the upper endpoint,
     * the virtual pointer remains DOWN there until the physical hold is released.
     */
    private fun runDragStream(session: DragSession) {
        try {
            val gestureStartedAt = SystemClock.uptimeMillis()
            while (!session.stopped) {
                val now = SystemClock.uptimeMillis()
                val fraction = ((now - gestureStartedAt).toFloat() / session.durationMs.toFloat())
                    .coerceIn(0f, 1f)
                val y = session.startY + (session.endY - session.startY) * fraction
                val sendError = synchronized(session.eventLock) {
                    if (session.stopped || !session.pointerDown) return
                    session.injector.send(
                        MotionEvent.ACTION_MOVE,
                        session.downTime,
                        now,
                        session.startX,
                        y,
                        MODE_ASYNC
                    ).also { if (it == null) session.lastY = y }
                }
                if (sendError != null) {
                    failAndRelease(session, "ACTION_MOVE injection failed: $sendError")
                    return
                }
                if (fraction >= 1f) break
                Thread.sleep(16L)
            }

            // Do not auto-release at the endpoint. The raw touchscreen monitor
            // ends the session only when the real finger lifts or leaves the bubble.
            while (!session.stopped) Thread.sleep(24L)
            finishSession(session, if (session.failure == null) "STOPPED" else "ERROR: ${session.failure}")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            finishSession(session, if (session.failure == null) "STOPPED" else "ERROR: ${session.failure}")
        } catch (e: Exception) {
            failAndRelease(session, "Drag stream failed: ${dragRootMessage(e)}")
        }
    }

    private fun failAndRelease(session: DragSession, reason: String) {
        val releaseError = synchronized(session.eventLock) {
            session.failure = reason
            if (!session.pointerDown) null else session.injector.send(
                MotionEvent.ACTION_UP,
                session.downTime,
                SystemClock.uptimeMillis(),
                session.startX,
                session.lastY,
                MODE_WAIT_FOR_RESULT
            ).also { if (it == null) session.pointerDown = false }
        }
        val state = if (releaseError == null) "ERROR: $reason"
            else "ERROR: $reason; release failed: $releaseError"
        finishSession(session, state)
    }

    private fun finishSession(session: DragSession, state: String) {
        session.stopped = true
        closeReader(session)
        synchronized(dragLock) {
            if (activeDrag === session) activeDrag = null
        }
        sessionStates[session.sessionId] = session.failure?.let { "ERROR: $it" } ?: state
        trimSessionStates()
    }

    /** Must be called while holding dragLock. */
    private fun stopActiveDragLocked(sessionId: Long, reason: String): String {
        val session = activeDrag ?: return "OK:not-active"
        if (session.sessionId != sessionId) return "OK:not-active"
        activeDrag = null
        session.stopped = true
        val releaseError = synchronized(session.eventLock) {
            if (!session.pointerDown) null else session.injector.send(
                MotionEvent.ACTION_UP,
                session.downTime,
                SystemClock.uptimeMillis(),
                session.startX,
                session.lastY,
                MODE_WAIT_FOR_RESULT
            ).also { if (it == null) session.pointerDown = false }
        }
        session.worker?.interrupt()
        session.monitorThread?.interrupt()
        closeReader(session)
        val result = releaseError?.let { "ERROR: ACTION_UP failed: $it" } ?: "OK:$reason"
        if (releaseError != null) session.failure = result
        sessionStates[sessionId] = if (releaseError == null) "STOPPED" else result
        return result
    }

    /** Must be called while holding dragLock. */
    private fun stopPreparedLocked(session: DragSession, @Suppress("UNUSED_PARAMETER") reason: String) {
        preparedSessions.remove(session.sessionId)
        session.stopped = true
        session.monitorThread?.interrupt()
        closeReader(session)
        sessionStates[session.sessionId] = "STOPPED"
    }

    private fun closeReader(session: DragSession) {
        try {
            session.readerProcess.destroyForcibly()
            session.readerProcess.waitFor(250L, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
        }
    }

    private fun fail(sessionId: Long, message: String): String {
        val state = "ERROR: $message"
        sessionStates[sessionId] = state
        trimSessionStates()
        return state
    }

    private fun isPrivilegedUid(): Boolean = Process.myUid() == 2000

    private fun trimSessionStates() {
        if (sessionStates.size > 64) {
            val keep = sessionStates.keys.sortedDescending().take(32).toSet()
            sessionStates.keys.removeIf { it !in keep && it != activeDrag?.sessionId && !preparedSessions.containsKey(it) }
        }
    }

    private data class DragSession(
        val sessionId: Long,
        val injector: InputEventInjector,
        val device: TouchscreenInputMonitor.Device,
        val bounds: TouchscreenInputMonitor.BubbleBounds,
        val readerProcess: java.lang.Process,
        val startX: Float,
        val startY: Float,
        val startRawX: Int,
        val startRawY: Int
    ) {
        val eventLock = Any()
        @Volatile var activeSlot: Int = 0
        @Volatile var stopped = false
        @Volatile var pointerDown = false
        @Volatile var downTime = 0L
        @Volatile var lastY = startY
        @Volatile var endY = startY
        @Volatile var durationMs = 800
        @Volatile var failure: String? = null
        @Volatile var worker: Thread? = null
        @Volatile var monitorThread: Thread? = null
    }


    /** Uses the app_process shell UID's InputManager injection permission. */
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
            val event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0).apply {
                setSource(SOURCE_TOUCHSCREEN)
            }
            return try {
                val accepted = when {
                    twoArg != null -> twoArg.invoke(manager, event, mode) as? Boolean ?: false
                    threeArg != null -> threeArg.invoke(manager, event, mode, INJECT_TIMEOUT_MS) as? Boolean ?: false
                    else -> false
                }
                if (accepted) null else "InputManager menolak event sentuhan."
            } catch (error: Throwable) {
                dragRootMessage(error)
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
