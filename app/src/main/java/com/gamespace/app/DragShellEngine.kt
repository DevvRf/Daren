package com.gamespace.app

import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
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

/** Continuous drag engine hosted in its own Shizuku app_process (ADB shell UID 2000). */
@Keep
class DragShellEngine {
    companion object {
        private const val MODE_ASYNC = 0
        private const val MODE_WAIT_FOR_RESULT = 1
        private const val SOURCE_TOUCHSCREEN = InputDevice.SOURCE_TOUCHSCREEN
        private const val INJECT_TIMEOUT_MS = 1_000
        private const val HOLD_KEEPALIVE_INTERVAL_MS = 48L
    }

    private val dragLock = Any()
    @Volatile private var activeDrag: DragSession? = null
    private val preparedSessions = ConcurrentHashMap<Long, DragSession>()
    private val cancelledSessions = ConcurrentHashMap.newKeySet<Long>()
    private val sessionStates = ConcurrentHashMap<Long, String>()
    /** New UI session IDs temporarily wait for the old shell pointer to release. */
    private val waitingSessionAliases = ConcurrentHashMap<Long, Long>()
    private val inputInjector: InputEventInjector by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { InputEventInjector() }

    fun handle(request: JSONObject): JSONObject {
        val id = request.optLong("id", -1L)
        if (Process.myUid() != 2000) {
            return response(id, false, error = "Drag memerlukan Shizuku ADB shell (UID 2000). Root/libsu tidak digunakan.")
        }
        return try {
            when (request.optString("action")) {
                "ping" -> response(id, true, JSONObject().put("uid", Process.myUid()).put("pid", Process.myPid()))
                "shutdown" -> {
                    stopAll()
                    if (hasUnreleasedPointer()) {
                        response(id, false, error = "Drag belum dapat menutup proses karena ACTION_UP dan ACTION_CANCEL masih ditolak sistem.")
                    } else response(id, true, "BYE").put("exit", true)
                }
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
                "stopAllDrag" -> {
                    stopAll()
                    if (hasUnreleasedPointer()) response(id, false, error = "Pointer Drag belum terlepas; coba hentikan lagi sebelum memulai Drag baru.")
                    else response(id, true, "OK:ALL_STOPPED")
                }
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
                activeDrag?.let { session ->
                    stopActiveDragLocked(session.sessionId, "stop-all")
                    if (session.pointerDown) {
                        // A second attempt helps on firmware where the dispatcher
                        // is still completing the last MOVE when the physical UP arrives.
                        SystemClock.sleep(32L)
                        stopActiveDragLocked(session.sessionId, "stop-all-retry")
                    }
                }
            }
            cancelledSessions.clear()
        } catch (_: Exception) { }
    }

    private fun hasUnreleasedPointer(): Boolean = activeDrag?.pointerDown == true

    /** Verifies the current Shizuku shell can inspect touch input and load InputManager. */
    fun checkDragSupport(): String {
        if (!isPrivilegedUid()) {
            return "ERROR: Drag memerlukan Shizuku ADB shell (UID 2000)."
        }
        val (status, device) = TouchscreenInputMonitor.discoverCached()
        if (!status.startsWith("OK") || device == null) return status
        return try {
            inputInjector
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

        val (discoverStatus, discoveredDevice) = TouchscreenInputMonitor.discoverCached()
        if (cancelledSessions.remove(sessionId)) {
            sessionStates[sessionId] = "STOPPED"
            return "OK:CANCELLED"
        }
        if (!discoverStatus.startsWith("OK") || discoveredDevice == null) {
            return fail(sessionId, discoverStatus.removePrefix("ERROR:").trim())
        }
        var device = discoveredDevice
        var readerProcess = try {
            TouchscreenInputMonitor.startReader(device)
        } catch (firstError: Exception) {
            // Touchscreen nodes can be recreated by the vendor input stack. Refresh
            // the cached node once rather than failing this physical hold immediately.
            val (refreshStatus, refreshedDevice) = TouchscreenInputMonitor.discoverCached(forceRefresh = true)
            if (!refreshStatus.startsWith("OK") || refreshedDevice == null) {
                return fail(sessionId, "cannot start touchscreen monitor: ${dragRootMessage(firstError)}; refresh: $refreshStatus")
            }
            device = refreshedDevice
            try {
                TouchscreenInputMonitor.startReader(device)
            } catch (secondError: Exception) {
                return fail(sessionId, "cannot start touchscreen monitor: ${dragRootMessage(secondError)}")
            }
        }
        if (cancelledSessions.remove(sessionId)) {
            readerProcess.destroyForcibly()
            sessionStates[sessionId] = "STOPPED"
            return "OK:CANCELLED"
        }
        val injector = try {
            inputInjector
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
            startY = startY
        )

        synchronized(dragLock) {
            if (cancelledSessions.remove(sessionId)) {
                closeReader(session)
                sessionStates[sessionId] = "STOPPED"
                return "OK:CANCELLED"
            }
            activeDrag?.let { previous ->
                val previousStop = stopActiveDragLocked(previous.sessionId, "replaced")
                if (previous.pointerDown) {
                    closeReader(session)
                    waitingSessionAliases[sessionId] = previous.sessionId
                    val pending = "RELEASING: prior Drag pointer is still releasing: ${previousStop.removePrefix("RELEASING:").trim()}"
                    sessionStates[sessionId] = pending
                    return pending
                }
            }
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

            activeDrag?.let { previous ->
                val previousStop = stopActiveDragLocked(previous.sessionId, "replaced")
                if (previous.pointerDown) {
                    stopPreparedLocked(session, "prior-release-pending")
                    waitingSessionAliases[sessionId] = previous.sessionId
                    val pending = "RELEASING: prior Drag pointer is still releasing: ${previousStop.removePrefix("RELEASING:").trim()}"
                    sessionStates[sessionId] = pending
                    return pending
                }
            }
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
            session.pointerDown = true
            session.lastY = session.startY
            session.endY = endY
            session.durationMs = durationMs.coerceIn(150, 1800)
            preparedSessions.remove(sessionId)
            activeDrag = session
            sessionStates[sessionId] = "ACTIVE"
            try {
                val worker = Thread(
                    { runDragStream(session) },
                    "GameSuite-DragStream-$sessionId"
                ).apply { isDaemon = true }
                session.worker = worker
                worker.start()
            } catch (error: Throwable) {
                val message = "Drag worker gagal dimulai: ${dragRootMessage(error)}"
                session.failure = message
                session.stopReason = message
                session.stopped = true
                val releaseError = releasePointer(session)
                closeReader(session)
                if (releaseError == null) {
                    if (activeDrag === session) activeDrag = null
                    sessionStates[sessionId] = "ERROR: $message"
                    return "ERROR: $message"
                }
                session.releaseError = releaseError
                session.releasePending = true
                scheduleReleaseRetry(session, "ERROR: $message")
                val pending = "RELEASING: $message; $releaseError"
                sessionStates[sessionId] = pending
                return pending
            }
        }
        return "OK:started"
    }

    fun getDragState(sessionId: Long): String {
        val actualId = waitingSessionAliases[sessionId] ?: sessionId
        val state = sessionStates[actualId] ?: if (activeDrag?.sessionId == actualId) "ACTIVE" else "UNKNOWN"
        if (state == "STOPPED" || state.startsWith("ERROR:") || state.startsWith("OK:")) {
            waitingSessionAliases.remove(sessionId, actualId)
        }
        return state
    }

    fun stopDrag(sessionId: Long): String {
        cancelledSessions.add(sessionId)
        val result = synchronized(dragLock) {
            val waitingFor = waitingSessionAliases[sessionId]
            if (waitingFor != null) {
                cancelledSessions.remove(sessionId)
                val current = activeDrag
                if (current != null && current.sessionId == waitingFor) {
                    stopActiveDragLocked(waitingFor, "user-release-waiting-session")
                } else {
                    val priorState = sessionStates[waitingFor]
                    if (priorState == "STOPPED" || priorState?.startsWith("ERROR:") == true) {
                        waitingSessionAliases.remove(sessionId, waitingFor)
                        sessionStates[sessionId] = priorState
                        "OK:previous-session-finished"
                    } else {
                        "RELEASING: waiting for previous Drag pointer to release"
                    }
                }
            } else {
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
        }
        trimSessionStates()
        return result
    }

    /** Watches the real touchscreen stream while the user's finger remains held. */
    private fun monitorPhysicalTouch(session: DragSession) {
        try {
            val reader = BufferedReader(InputStreamReader(session.readerProcess.inputStream))
            val tracker = TouchscreenInputMonitor.PhysicalTouchTracker(session.device)
            while (!session.stopped) {
                val line = reader.readLine() ?: break
                val event = TouchscreenInputMonitor.parseLine(line)
                val releaseReason = tracker.onEvent(event)
                if (releaseReason != null) {
                    stopFromMonitor(session, "physical-release:$releaseReason")
                    return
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
                val stopResult = stopActiveDragLocked(session.sessionId, reason)
                sessionStates[session.sessionId] = when {
                    stopResult.startsWith("RELEASING:") -> stopResult
                    reason.startsWith("ERROR:") -> reason
                    stopResult.startsWith("ERROR:") -> stopResult
                    else -> "STOPPED"
                }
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
                        // MOVE events are queued asynchronously. A blocking
                        // WAIT_FOR_RESULT here can hold eventLock for up to the
                        // injector timeout and delay the physical finger's UP.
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

            // Do not auto-release at the endpoint. Keep the contact stream alive
            // while the physical trigger finger is still down. Some game input
            // loops drop a stationary drag when no MOVE packets arrive for a while.
            while (!session.stopped && session.pointerDown) {
                val now = SystemClock.uptimeMillis()
                val keepaliveError = synchronized(session.eventLock) {
                    if (session.stopped || !session.pointerDown) return@synchronized null
                    session.injector.send(
                        MotionEvent.ACTION_MOVE,
                        session.downTime,
                        now,
                        session.startX,
                        session.lastY,
                        MODE_ASYNC
                    )
                }
                if (keepaliveError != null) {
                    failAndRelease(session, "Drag hold keepalive failed: $keepaliveError")
                    return
                }
                Thread.sleep(HOLD_KEEPALIVE_INTERVAL_MS)
            }
            finishSession(session, if (session.failure == null) "STOPPED" else "ERROR: ${session.failure}")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            finishSession(session, if (session.failure == null) "STOPPED" else "ERROR: ${session.failure}")
        } catch (e: Exception) {
            failAndRelease(session, "Drag stream failed: ${dragRootMessage(e)}")
        }
    }

    private fun failAndRelease(session: DragSession, reason: String) {
        session.failure = reason
        session.stopReason = reason
        val releaseError = releasePointer(session)
        if (releaseError != null) {
            session.releaseError = releaseError
            session.releasePending = true
            scheduleReleaseRetry(session, "ERROR: $reason")
            finishSession(session, "RELEASING: $reason; trying to release pointer")
        } else {
            finishSession(session, "ERROR: $reason")
        }
    }

    /** Always try UP first, then CANCEL only when Android rejects UP. */
    private fun releasePointer(session: DragSession): String? = synchronized(session.eventLock) {
        if (!session.pointerDown) return@synchronized null
        val now = SystemClock.uptimeMillis()
        val upError = session.injector.send(
            MotionEvent.ACTION_UP, session.downTime, now,
            session.startX, session.lastY, MODE_WAIT_FOR_RESULT
        )
        if (upError == null) {
            session.pointerDown = false
            return@synchronized null
        }
        val cancelError = session.injector.send(
            MotionEvent.ACTION_CANCEL, session.downTime, SystemClock.uptimeMillis(),
            session.startX, session.lastY, MODE_WAIT_FOR_RESULT
        )
        if (cancelError == null) {
            session.pointerDown = false
            return@synchronized null
        }
        "ACTION_UP ditolak: $upError; ACTION_CANCEL pemulihan juga ditolak: $cancelError"
    }

    /**
     * A release failure is a pending cleanup, not a completed stop. Keep the UI
     * polling this state so a transient rejection does not create a fake cooldown.
     */
    private fun scheduleReleaseRetry(session: DragSession, stateAfterRelease: String?) {
        if (!session.releaseRetryScheduled.compareAndSet(false, true)) return
        session.releasePending = true
        sessionStates[session.sessionId] = "RELEASING: stop=${session.stopReason ?: "unknown"}; waiting for Android to accept UP/CANCEL"
        Thread({
            val backoffMs = longArrayOf(45L, 90L, 180L, 320L, 500L, 900L, 1_500L, 2_000L)
            var attempt = 0L
            var lastError = session.releaseError ?: "Android menolak ACTION_UP/ACTION_CANCEL"
            try {
                // Keep recovery alive while the synthetic pointer is still down.
                // A finite retry budget can strand activeDrag forever and make every
                // later DOWN fail with "prior Drag pointer is still releasing".
                while (session.pointerDown) {
                    val delay = backoffMs[minOf(attempt.toInt(), backoffMs.lastIndex)]
                    try {
                        Thread.sleep(delay)
                    } catch (_: InterruptedException) {
                        // A release worker must not abandon a still-down pointer.
                        Thread.interrupted()
                    }
                    if (!session.pointerDown) break
                    val error = releasePointer(session)
                    if (error == null) {
                        synchronized(dragLock) {
                            if (activeDrag === session) activeDrag = null
                            session.releasePending = false
                            session.releaseError = null
                            sessionStates[session.sessionId] = stateAfterRelease
                                ?: session.failure?.let { if (it.startsWith("ERROR:")) it else "ERROR: $it" }
                                ?: "STOPPED"
                        }
                        trimSessionStates()
                        return@Thread
                    }
                    lastError = error
                    session.releaseError = error
                    attempt++
                    sessionStates[session.sessionId] =
                        "RELEASING: recovery attempt $attempt; stop=${session.stopReason ?: "unknown"}; last=$lastError"
                }
            } finally {
                session.releasePending = false
                session.releaseRetryScheduled.set(false)
            }
            if (!session.pointerDown) {
                synchronized(dragLock) {
                    if (activeDrag === session) activeDrag = null
                    sessionStates[session.sessionId] = stateAfterRelease
                        ?: session.failure?.let { if (it.startsWith("ERROR:")) it else "ERROR: $it" }
                        ?: "STOPPED"
                }
                trimSessionStates()
            } else {
                // This should only occur if the process itself is shutting down.
                // Preserve RELEASING and the session reference rather than lying
                // to the UI that the pointer has been released.
                session.releasePending = true
                sessionStates[session.sessionId] =
                    "RELEASING: recovery worker interrupted; stop=${session.stopReason ?: "unknown"}; last=$lastError"
            }
        }, "GameSuite-DragReleaseRetry-${session.sessionId}").apply {
            isDaemon = true
            start()
        }
    }

    private fun finishSession(session: DragSession, state: String) {
        session.stopped = true
        closeReader(session)
        synchronized(dragLock) {
            if (activeDrag === session && !session.pointerDown) activeDrag = null
        }
        sessionStates[session.sessionId] = when {
            session.releasePending -> "RELEASING: stop=${session.stopReason ?: "unknown"}; pointer release is pending"
            session.failure != null -> if (session.failure!!.startsWith("ERROR:")) session.failure!! else "ERROR: ${session.failure}"
            else -> state
        }
        trimSessionStates()
    }

    /** Must be called while holding dragLock. */
    private fun stopActiveDragLocked(sessionId: Long, reason: String): String {
        val session = activeDrag ?: return "OK:not-active"
        if (session.sessionId != sessionId) return "OK:not-active"
        session.stopped = true
        session.stopReason = reason
        val releaseError = releasePointer(session)
        session.worker?.interrupt()
        session.monitorThread?.interrupt()
        closeReader(session)
        if (releaseError == null) {
            if (activeDrag === session) activeDrag = null
            session.releasePending = false
            sessionStates[sessionId] = if (reason.startsWith("ERROR:")) reason else "STOPPED"
            return "OK:$reason"
        }
        session.releaseError = releaseError
        session.releasePending = true
        val result = "RELEASING: stop=$reason; $releaseError"
        sessionStates[sessionId] = result
        scheduleReleaseRetry(session, if (reason.startsWith("ERROR:")) reason else null)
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
            val waitingTargets = waitingSessionAliases.values.toSet()
            sessionStates.keys.removeIf {
                it !in keep && it != activeDrag?.sessionId && !preparedSessions.containsKey(it) && it !in waitingTargets
            }
        }
    }

    private data class DragSession(
        val sessionId: Long,
        val injector: InputEventInjector,
        val device: TouchscreenInputMonitor.Device,
        val bounds: TouchscreenInputMonitor.BubbleBounds,
        val readerProcess: java.lang.Process,
        val startX: Float,
        val startY: Float
    ) {
        val eventLock = Any()
        @Volatile var stopped = false
        @Volatile var pointerDown = false
        @Volatile var downTime = 0L
        @Volatile var lastY = startY
        @Volatile var endY = startY
        @Volatile var durationMs = 800
        @Volatile var failure: String? = null
        @Volatile var stopReason: String? = null
        @Volatile var releaseError: String? = null
        @Volatile var releasePending = false
        @Volatile var worker: Thread? = null
        @Volatile var monitorThread: Thread? = null
        val releaseRetryScheduled = AtomicBoolean(false)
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

        private fun actionName(action: Int): String = when (action) {
            MotionEvent.ACTION_DOWN -> "DOWN"
            MotionEvent.ACTION_MOVE -> "MOVE"
            MotionEvent.ACTION_UP -> "UP"
            MotionEvent.ACTION_CANCEL -> "CANCEL"
            else -> action.toString()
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
                // Match Macro's known-working strategy: use the two-argument
                // WAIT_FOR_RESULT overload first, then the timeout overload only
                // when the firmware does not expose the two-argument method.
                // This avoids selecting an overload based on reflection order.
                val accepted = when {
                    twoArg != null -> twoArg.invoke(manager, event, mode) as? Boolean ?: false
                    threeArg != null -> threeArg.invoke(manager, event, mode, INJECT_TIMEOUT_MS) as? Boolean ?: false
                    else -> false
                }
                if (accepted) null else "injectInputEvent returned false (action=${actionName(action)}, mode=$mode, timeoutMs=${if (threeArg != null) INJECT_TIMEOUT_MS else "unsupported"})"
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
