package com.gamespace.app

import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import rikka.shizuku.SystemServiceHelper
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Shizuku UserService. Raw touch is monitored only while a user is holding the
 * Drag bubble. No touch coordinates are persisted or written to logs.
 */
class UserServiceImpl : IUserService.Stub() {

    companion object {
        private const val MODE_ASYNC = 0
        private const val MODE_WAIT_FOR_RESULT = 1
        private const val SOURCE_TOUCHSCREEN = InputDevice.SOURCE_TOUCHSCREEN
        private const val EXEC_TIMEOUT_SECONDS = 5L
        private const val EXEC_OUTPUT_LIMIT_BYTES = 64 * 1024
        private const val EXEC_READER_JOIN_MS = 500L
    }

    private val dragLock = Any()
    @Volatile private var activeDrag: DragSession? = null
    private val preparedSessions = ConcurrentHashMap<Long, DragSession>()
    private val cancelledSessions = ConcurrentHashMap.newKeySet<Long>()
    private val sessionStates = ConcurrentHashMap<Long, String>()

    /** AIDL handshake used by the app to prove this process is alive and privileged. */
    override fun getServiceStatus(): String = "READY:${Process.myUid()}:${Process.myPid()}"

    override fun exec(command: String): String {
        if (command.isBlank()) return "ERROR: command is empty"

        var process: java.lang.Process? = null
        var outputReader: Thread? = null
        val capturedOutput = ByteArrayOutputStream()
        val outputLock = Any()
        val outputTruncated = AtomicBoolean(false)
        val readerFailure = AtomicReference<Throwable?>(null)

        fun capturedText(): String {
            val bytes = synchronized(outputLock) { capturedOutput.toByteArray() }
            val text = String(bytes, Charsets.UTF_8)
            return if (outputTruncated.get()) {
                text + "\n[output truncated at ${EXEC_OUTPUT_LIMIT_BYTES} bytes]"
            } else {
                text
            }
        }

        fun stopProcess(target: java.lang.Process) {
            try {
                if (target.isAlive) {
                    target.destroy()
                    if (!target.waitFor(250L, TimeUnit.MILLISECONDS)) {
                        target.destroyForcibly()
                        target.waitFor(500L, TimeUnit.MILLISECONDS)
                    }
                }
            } catch (_: Exception) {
                try { target.destroyForcibly() } catch (_: Exception) { }
            }
        }

        try {
            val startedProcess = ProcessBuilder("/system/bin/sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            process = startedProcess

            // Drain stdout/stderr concurrently. Reading it on this Binder thread before
            // waitFor() would deadlock the timeout whenever the command hangs or fills a pipe.
            outputReader = Thread({
                try {
                    startedProcess.inputStream.use { input ->
                        val buffer = ByteArray(8 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            synchronized(outputLock) {
                                val remaining = EXEC_OUTPUT_LIMIT_BYTES - capturedOutput.size()
                                if (remaining > 0) {
                                    val accepted = minOf(count, remaining)
                                    capturedOutput.write(buffer, 0, accepted)
                                    if (accepted < count) outputTruncated.set(true)
                                } else {
                                    outputTruncated.set(true)
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    // Closing the stream after timeout/cleanup is expected; only preserve
                    // unexpected reader failures while the command process is still alive.
                    if (startedProcess.isAlive) readerFailure.compareAndSet(null, e)
                }
            }, "GameSuite-ShellOutputReader").apply {
                isDaemon = true
                start()
            }

            val completed = startedProcess.waitFor(EXEC_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!completed) {
                stopProcess(startedProcess)
                try { startedProcess.inputStream.close() } catch (_: Exception) { }
                outputReader.join(EXEC_READER_JOIN_MS)
                if (outputReader.isAlive) outputReader.interrupt()
                val partialOutput = capturedText()
                return buildString {
                    append("ERROR: command timed out after ${EXEC_TIMEOUT_SECONDS} seconds")
                    if (partialOutput.isNotBlank()) append('\n').append(partialOutput)
                }
            }

            // A child process may inherit stdout after the shell exits. Do not let that
            // inherited pipe hold the Binder call open indefinitely.
            outputReader.join(EXEC_READER_JOIN_MS)
            if (outputReader.isAlive) {
                try { startedProcess.inputStream.close() } catch (_: Exception) { }
                outputReader.join(250L)
            }
            if (outputReader.isAlive) outputReader.interrupt()

            readerFailure.get()?.let {
                return "ERROR: failed to read command output: ${rootMessage(it)}"
            }

            val output = capturedText()
            val exitCode = startedProcess.exitValue()
            return if (exitCode == 0) {
                output
            } else {
                "ERROR: ${output.take(500).trim().ifBlank { "command exited with $exitCode" }}"
            }
        } catch (e: InterruptedException) {
            process?.let { stopProcess(it) }
            Thread.currentThread().interrupt()
            return "ERROR: command interrupted"
        } catch (e: Exception) {
            process?.let { stopProcess(it) }
            return "ERROR: ${rootMessage(e)}"
        } finally {
            process?.let { target ->
                try { target.inputStream.close() } catch (_: Exception) { }
                try { target.errorStream.close() } catch (_: Exception) { }
                try { target.outputStream.close() } catch (_: Exception) { }
                if (target.isAlive) stopProcess(target)
            }
            outputReader?.let { reader ->
                if (reader.isAlive) {
                    reader.interrupt()
                    try { reader.join(100L) } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                }
            }
        }
    }

    /**
     * Opens the raw touchscreen reader BEFORE the overlay becomes pass-through.
     * That closes the previous race where a short tap could finish while Shizuku
     * was still binding and the delayed synthetic stream would start afterward.
     */
    override fun prepareDrag(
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
            "Shizuku UserService UID is ${Process.myUid()}; expected shell 2000 or root 0.")
        if (cancelledSessions.contains(sessionId)) {
            sessionStates[sessionId] = "STOPPED"
            return "OK:CANCELLED"
        }

        val bounds = RawTouchscreenMonitor.BubbleBounds(
            bubbleLeft, bubbleTop, bubbleRight, bubbleBottom,
            displayWidth, displayHeight, displayRotation
        )
        if (!startX.isFinite() || !startY.isFinite() || startX < 0f || startY < 0f ||
            startX > 12000f || startY > 12000f || !bounds.isValid() ||
            !bounds.containsScreenPoint(startX, startY)
        ) return fail(sessionId, "the physical touch did not begin inside the Drag bubble.")

        val (discoverStatus, device) = RawTouchscreenMonitor.discover()
        if (cancelledSessions.remove(sessionId)) {
            sessionStates[sessionId] = "STOPPED"
            return "OK:CANCELLED"
        }
        if (!discoverStatus.startsWith("OK") || device == null) {
            return fail(sessionId, discoverStatus.removePrefix("ERROR:").trim())
        }
        val rawStart = RawTouchscreenMonitor.screenToRaw(device, bounds, startX, startY)
        val readerProcess = try {
            RawTouchscreenMonitor.startReader(device)
        } catch (e: Exception) {
            return fail(sessionId, "cannot start touchscreen monitor: ${rootMessage(e)}")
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
            return fail(sessionId, "Android refused input injection: ${rootMessage(e)}")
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
    override fun startPreparedDrag(sessionId: Long, endY: Float, durationMs: Int): String {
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

    override fun getDragState(sessionId: Long): String =
        sessionStates[sessionId] ?: if (activeDrag?.sessionId == sessionId) "ACTIVE" else "UNKNOWN"

    override fun stopDrag(sessionId: Long): String {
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

    override fun destroy() {
        try {
            synchronized(dragLock) {
                preparedSessions.values.toList().forEach { stopPreparedLocked(it, "service-destroyed") }
                activeDrag?.let { stopActiveDragLocked(it.sessionId, "service-destroyed") }
            }
        } catch (_: Exception) {
        }
        System.exit(0)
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
                val event = RawTouchscreenMonitor.parseLine(line)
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
                    if (RawTouchscreenMonitor.hasMovedOutside(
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
                stopFromMonitor(session, "ERROR: touchscreen monitor failed: ${rootMessage(e)}")
            }
        }
    }

    private fun stopFromMonitor(session: DragSession, reason: String) {
        synchronized(dragLock) {
            if (activeDrag === session) {
                if (reason.startsWith("ERROR:")) session.failure = reason
                val stopResult = stopActiveDragLocked(session.sessionId, reason)
                sessionStates[session.sessionId] = when {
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

    /** Repeats short upward swipes while raw input confirms the physical hold. */
    private fun runDragStream(session: DragSession) {
        try {
            while (!session.stopped) {
                val cycleStarted = SystemClock.uptimeMillis()
                while (!session.stopped) {
                    val now = SystemClock.uptimeMillis()
                    val fraction = ((now - cycleStarted).toFloat() / session.durationMs.toFloat())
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

                val upError = sendCycleUp(session)
                if (upError != null) {
                    failAndRelease(session, "ACTION_UP injection failed: $upError")
                    return
                }
                if (session.stopped) break
                Thread.sleep(45L)
                val downError = sendCycleDown(session)
                if (downError != null) {
                    failAndRelease(session, "next ACTION_DOWN injection failed: $downError")
                    return
                }
            }
            finishSession(session, if (session.failure == null) "STOPPED" else "ERROR: ${session.failure}")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            finishSession(session, if (session.failure == null) "STOPPED" else "ERROR: ${session.failure}")
        } catch (e: Exception) {
            failAndRelease(session, "Drag stream failed: ${rootMessage(e)}")
        }
    }

    private fun sendCycleUp(session: DragSession): String? = synchronized(session.eventLock) {
        if (session.stopped || !session.pointerDown) return@synchronized null
        session.injector.send(
            MotionEvent.ACTION_UP, session.downTime, SystemClock.uptimeMillis(),
            session.startX, session.lastY, MODE_WAIT_FOR_RESULT
        ).also { if (it == null) session.pointerDown = false }
    }

    private fun sendCycleDown(session: DragSession): String? = synchronized(session.eventLock) {
        if (session.stopped) return@synchronized null
        val now = SystemClock.uptimeMillis()
        session.injector.send(
            MotionEvent.ACTION_DOWN, now, now,
            session.startX, session.startY, MODE_WAIT_FOR_RESULT
        ).also {
            if (it == null) {
                session.downTime = now
                session.lastY = session.startY
                session.pointerDown = true
            }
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

    private fun isPrivilegedUid(): Boolean = Process.myUid() == 2000 || Process.myUid() == 0

    private fun trimSessionStates() {
        if (sessionStates.size > 64) {
            val keep = sessionStates.keys.sortedDescending().take(32).toSet()
            sessionStates.keys.removeIf { it !in keep && it != activeDrag?.sessionId && !preparedSessions.containsKey(it) }
        }
    }

    private fun rootMessage(error: Throwable): String {
        var current = error
        while (current is InvocationTargetException && current.targetException != null) {
            current = current.targetException
        }
        return current.message ?: current.javaClass.simpleName
    }

    private data class DragSession(
        val sessionId: Long,
        val injector: InputEventInjector,
        val device: RawTouchscreenMonitor.Device,
        val bounds: RawTouchscreenMonitor.BubbleBounds,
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

    /** Uses the shell UserService's INJECT_EVENTS permission and normal hit testing. */
    private class InputEventInjector {
        private val inputManager: Any
        private val injectMethod: java.lang.reflect.Method

        init {
            val serviceBinder: IBinder = SystemServiceHelper.getSystemService("input")
                ?: throw IllegalStateException("Android input service is unavailable")
            val stubClass = Class.forName("android.hardware.input.IInputManager\$Stub")
            val interfaceClass = Class.forName("android.hardware.input.IInputManager")
            inputManager = stubClass.getMethod("asInterface", IBinder::class.java)
                .invoke(null, serviceBinder)
                ?: throw IllegalStateException("IInputManager binder could not be created")
            injectMethod = interfaceClass.getMethod(
                "injectInputEvent", InputEvent::class.java, Integer.TYPE
            )
        }

        fun send(
            action: Int,
            downTime: Long,
            eventTime: Long,
            x: Float,
            y: Float,
            mode: Int
        ): String? {
            val event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
            return try {
                event.setSource(SOURCE_TOUCHSCREEN)
                val accepted = injectMethod.invoke(inputManager, event, mode) as? Boolean ?: false
                if (accepted) null else "InputManager rejected the event (no touch target or injection denied)"
            } catch (e: Exception) {
                rootMessageStatic(e)
            } finally {
                event.recycle()
            }
        }

        private fun rootMessageStatic(error: Throwable): String {
            var current = error
            while (current is InvocationTargetException && current.targetException != null) {
                current = current.targetException
            }
            return "${current.javaClass.simpleName}: ${current.message ?: "input injection failed"}"
        }
    }
}
