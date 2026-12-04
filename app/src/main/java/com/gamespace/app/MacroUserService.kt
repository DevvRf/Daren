package com.gamespace.app

import android.content.Context
import android.view.InputDevice
import android.os.Process
import android.os.SystemClock
import android.view.InputEvent
import android.view.MotionEvent
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Runs inside Shizuku UserService as UID 2000 (ADB shell). It does not invoke su or libsu.
 * It is intentionally independent of AccessibilityService and the app's overlay process.
 */
class MacroUserService : IMacroRemote.Stub {

    @Suppress("unused")
    constructor(context: Context) : this()

    constructor() : super()

    private data class TouchDevice(
        val path: String,
        val name: String,
        val minX: Int,
        val maxX: Int,
        val minY: Int,
        val maxY: Int
    )
    private data class KeyDevice(val path: String, val name: String)

    private data class RawPointer(var trackingId: Long = -1L, var x: Int? = null, var y: Int? = null)
    private data class NormalPointer(val id: Int, val x: Float, val y: Float)

    @Volatile private var recordingProcess: java.lang.Process? = null
    @Volatile private var recordingThread: Thread? = null
    @Volatile private var keyControlProcess: java.lang.Process? = null
    @Volatile private var keyControlThread: Thread? = null
    private val recordingCommand = AtomicInteger(0)
    @Volatile private var recording = false
    @Volatile private var recordingError: String? = null
    private val recordLock = Any()
    private val recordedFrames = ArrayList<JSONArray>()
    @Volatile private var recordStartSeconds: Double? = null

    @Volatile private var playbackThread: Thread? = null
    @Volatile private var playing = false
    @Volatile private var playbackStopRequested = false
    @Volatile private var playbackPaused = false
    private val playbackPauseLock = java.lang.Object()
    @Volatile private var playbackPauseStartedAt = 0L
    @Volatile private var playbackPausedDurationMs = 0L
    @Volatile private var lastPlaybackError: String? = null
    @Volatile private var activePlaybackPointers: LinkedHashMap<Int, NormalPointer> = LinkedHashMap()
    @Volatile private var playbackDownTime = 0L
    @Volatile private var playbackScreenWidth = 1
    @Volatile private var playbackScreenHeight = 1

    override fun getRuntimeInfo(): String = JSONObject().apply {
        put("uid", Process.myUid())
        put("pid", Process.myPid())
        put("isShell", Process.myUid() == 2000)
        put("accessibilityUsed", false)
    }.toString()

    override fun discoverTouchDevices(): String {
        if (Process.myUid() != 2000) {
            return JSONObject().put("ok", false).put("devices", JSONArray())
                .put("error", "Macro membutuhkan Shizuku ADB shell (UID 2000); root/libsu tidak digunakan.").toString()
        }
        return try {
            val output = runShortCommand(listOf(geteventBinary(), "-lp"), 3_500L)
            val devices = parseTouchDevices(output)
            val keyDevice = parseVolumeKeyDevice(output)
            JSONObject().apply {
                put("ok", devices.isNotEmpty() && keyDevice != null)
                put("devices", JSONArray().apply {
                    if (keyDevice != null) devices.forEach { device -> put(JSONObject().apply {
                        put("path", device.path)
                        put("name", device.name)
                        put("minX", device.minX)
                        put("maxX", device.maxX)
                        put("minY", device.minY)
                        put("maxY", device.maxY)
                    }) }
                })
                if (devices.isEmpty()) put("error", explainGeteventFailure(output))
                else if (keyDevice == null) put("error", "Tombol Volume Up/Down tidak terdeteksi atau tidak dapat dibaca oleh Shizuku. Macro membutuhkan Volume Up untuk SAVE dan Volume Down untuk CANCEL agar sentuhan tombol kontrol tidak ikut direkam.")
                else put("recordControl", "${keyDevice.name} · Volume Up=SAVE · Volume Down=CANCEL")
            }.toString()
        } catch (error: Throwable) {
            JSONObject().put("ok", false).put("devices", JSONArray())
                .put("error", error.message ?: error.javaClass.simpleName).toString()
        }
    }

    override fun startRecording(devicePath: String, minX: Int, maxX: Int, minY: Int, maxY: Int): String {
        if (Process.myUid() != 2000) return "ERROR: Macro membutuhkan Shizuku ADB shell (UID 2000). Root/libsu tidak digunakan."
        if (!DEVICE_PATH.matches(devicePath)) return "ERROR: Jalur touchscreen tidak valid."
        if (maxX <= minX || maxY <= minY) return "ERROR: Rentang koordinat touchscreen tidak valid."
        val keyDevice = try {
            parseVolumeKeyDevice(runShortCommand(listOf(geteventBinary(), "-lp"), 3_500L))
        } catch (_: Exception) { null }
            ?: return "ERROR: Tombol Volume Up/Down tidak dapat dibaca oleh Shizuku; recording aman tidak bisa dimulai."
        synchronized(recordLock) {
            if (recording) return "ERROR: Perekaman Macro sedang berjalan."
            recordedFrames.clear()
            recordingError = null
            recordStartSeconds = null
            recordingCommand.set(0)
            recording = false
        }
        return try {
            val process = ProcessBuilder(geteventBinary(), "-lt", devicePath)
                .redirectErrorStream(true)
                .start()
            recordingProcess = process
            recording = true
            val reader = Thread({ readTouchStream(process, minX, maxX, minY, maxY) }, "GameSuite-MacroRecorder")
                .apply { isDaemon = true; start() }
            recordingThread = reader

            val keyProcess = ProcessBuilder(geteventBinary(), "-lt", keyDevice.path)
                .redirectErrorStream(true)
                .start()
            keyControlProcess = keyProcess
            val keyReader = Thread({ readRecordingControlStream(keyProcess) }, "GameSuite-MacroKeyControl")
                .apply { isDaemon = true; start() }
            keyControlThread = keyReader

            Thread.sleep(180L)
            val touchExit = try { process.exitValue() } catch (_: IllegalThreadStateException) { null }
            val keyExit = try { keyProcess.exitValue() } catch (_: IllegalThreadStateException) { null }
            if (touchExit != null || keyExit != null) {
                recording = false
                try { process.destroy() } catch (_: Exception) { }
                try { keyProcess.destroy() } catch (_: Exception) { }
                reader.join(250L)
                keyReader.join(250L)
                recordingProcess = null
                recordingThread = null
                keyControlProcess = null
                keyControlThread = null
                return "ERROR: getevent gagal membuka touchscreen (exit ${touchExit ?: "OK"}) atau tombol volume (exit ${keyExit ?: "OK"}). Periksa akses input Shizuku."
            }
            "OK"
        } catch (error: Throwable) {
            recording = false
            try { recordingProcess?.destroy() } catch (_: Exception) { }
            try { keyControlProcess?.destroy() } catch (_: Exception) { }
            recordingProcess = null
            recordingThread = null
            keyControlProcess = null
            keyControlThread = null
            "ERROR: ${error.message ?: error.javaClass.simpleName}"
        }
    }

    override fun consumeRecordingCommand(): Int = recordingCommand.getAndSet(0)

    override fun stopRecording(): String {
        val process = recordingProcess
        val keyProcess = keyControlProcess
        recording = false
        try { process?.destroy() } catch (_: Exception) { }
        try { keyProcess?.destroy() } catch (_: Exception) { }
        try { process?.inputStream?.close() } catch (_: Exception) { }
        try { keyProcess?.inputStream?.close() } catch (_: Exception) { }
        try { recordingThread?.join(1_200L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        try { keyControlThread?.join(1_200L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        if (recordingThread?.isAlive == true || keyControlThread?.isAlive == true) {
            try { process?.destroyForcibly() } catch (_: Exception) { }
            try { keyProcess?.destroyForcibly() } catch (_: Exception) { }
            try { recordingThread?.join(500L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
            try { keyControlThread?.join(500L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        }
        val readerStillAlive = recordingThread?.isAlive == true || keyControlThread?.isAlive == true
        recordingProcess = null
        recordingThread = null
        keyControlProcess = null
        keyControlThread = null
        if (readerStillAlive) return "ERROR: Proses perekaman atau kontrol tombol tidak berhenti dengan aman. Coba mulai ulang Macro."
        val error = recordingError
        if (!error.isNullOrBlank()) return "ERROR: $error"
        val frameCopy = synchronized(recordLock) { recordedFrames.toList() }
        if (frameCopy.size < 2) return "ERROR: Sentuhan yang terekam belum cukup. Coba rekam tap atau swipe lagi."
        val duration = try { frameCopy.last().optLong(0) } catch (_: Exception) { 0L }
        val result = JSONObject().apply {
            put("v", 1)
            put("d", duration.coerceAtLeast(0L))
            put("f", JSONArray().apply { frameCopy.forEach { put(it) } })
        }.toString()
        if (result.toByteArray(Charsets.UTF_8).size > MAX_BINDER_PAYLOAD_BYTES) {
            return "ERROR: Rekaman terlalu besar untuk dikirim aman. Buat Macro lebih singkat."
        }
        return result
    }

    override fun startPlayback(
        macroJson: String,
        screenWidth: Int,
        screenHeight: Int,
        speed: Float,
        repeatCount: Int,
        loopDelayMs: Long
    ): String {
        if (Process.myUid() != 2000) return "ERROR: Macro membutuhkan Shizuku ADB shell (UID 2000). Root/libsu tidak digunakan."
        if (screenWidth <= 0 || screenHeight <= 0) return "ERROR: Ukuran layar tidak valid."
        if (macroJson.toByteArray(Charsets.UTF_8).size > MAX_BINDER_PAYLOAD_BYTES) return "ERROR: Data Macro terlalu besar."
        val frames = try {
            JSONObject(macroJson).optJSONArray("f") ?: return "ERROR: Format Macro tidak valid."
        } catch (_: Exception) { return "ERROR: Data Macro rusak." }
        if (frames.length() < 2) return "ERROR: Macro tidak memiliki frame yang cukup."
        synchronized(this) {
            if (playing) return "ERROR: Macro lain masih berjalan."
            playbackStopRequested = false
            playbackPaused = false
            playbackPauseStartedAt = 0L
            playbackPausedDurationMs = 0L
            lastPlaybackError = null
            playbackScreenWidth = screenWidth
            playbackScreenHeight = screenHeight
            playbackDownTime = 0L
            playing = true
            val thread = Thread({
                try {
                    val safeSpeed = speed.coerceIn(0.5f, 2.0f)
                    val safeRepeat = repeatCount.coerceIn(0, 20)
                    val safeDelay = loopDelayMs.coerceIn(0L, 2_000L)
                    var runIndex = 0
                    while (!playbackStopRequested && (safeRepeat == 0 || runIndex < safeRepeat)) {
                        // Each loop iteration gets its own timeline origin.
                        synchronized(playbackPauseLock) { playbackPausedDurationMs = 0L }
                        playFrames(frames, screenWidth, screenHeight, safeSpeed)
                        if (playbackStopRequested) break
                        runIndex += 1
                        if (safeRepeat == 0 || runIndex < safeRepeat) sleepInterruptibly(safeDelay)
                    }
                } catch (error: Throwable) {
                    lastPlaybackError = error.cause?.message ?: error.message ?: error.javaClass.simpleName
                } finally {
                    synchronized(playbackPauseLock) {
                        playbackPaused = false
                        playbackPauseLock.notifyAll()
                    }
                    releaseAllPointers()
                    playing = false
                    playbackThread = null
                }
            }, "GameSuite-MacroPlayback").apply { isDaemon = true }
            playbackThread = thread
            thread.start()
        }
        return "PLAYBACK_STARTED"
    }

    override fun pausePlayback() {
        synchronized(playbackPauseLock) {
            if (!playing || playbackPaused || playbackStopRequested) return
            playbackPaused = true
            playbackPauseStartedAt = SystemClock.uptimeMillis()
        }
    }

    override fun resumePlayback() {
        synchronized(playbackPauseLock) {
            if (!playbackPaused) return
            val now = SystemClock.uptimeMillis()
            if (playbackPauseStartedAt > 0L) playbackPausedDurationMs += (now - playbackPauseStartedAt).coerceAtLeast(0L)
            playbackPauseStartedAt = 0L
            playbackPaused = false
            playbackPauseLock.notifyAll()
        }
    }

    override fun stopPlayback() {
        playbackStopRequested = true
        synchronized(playbackPauseLock) {
            playbackPaused = false
            playbackPauseLock.notifyAll()
        }
        val thread = playbackThread
        thread?.interrupt()
        if (thread != null && thread !== Thread.currentThread()) {
            try { thread.join(1_500L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        }
        // The playback thread releases its own pointers in finally. Only release here if
        // it has already exited; doing both concurrently can inject duplicate UP events.
        if (thread == null || !thread.isAlive) releaseAllPointers()
    }

    override fun isRecording(): Boolean = recording
    override fun isPlaying(): Boolean = playing
    override fun isPaused(): Boolean = playbackPaused
    override fun getLastPlaybackError(): String = lastPlaybackError.orEmpty()

    private fun readTouchStream(
        process: java.lang.Process,
        minX: Int,
        maxX: Int,
        minY: Int,
        maxY: Int
    ) {
        val slots = HashMap<Int, RawPointer>()
        var currentSlot = 0
        var lastSignature = ""
        try {
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                while (recording) {
                    val line = reader.readLine() ?: break
                    val value = EVENT_VALUE.find(line)?.groupValues?.get(1) ?: continue
                    when {
                        line.contains("ABS_MT_SLOT") -> currentSlot = parseEventValue(value).toInt().coerceIn(0, 31)
                        line.contains("ABS_MT_TRACKING_ID") -> {
                            val tracking = parseEventValue(value)
                            if (tracking < 0L || value.equals("ffffffff", true) || value.equals("ffff", true)) {
                                slots.remove(currentSlot)
                            } else {
                                val pointer = slots.getOrPut(currentSlot) { RawPointer() }
                                pointer.trackingId = tracking
                            }
                        }
                        line.contains("ABS_MT_POSITION_X") -> slots.getOrPut(currentSlot) { RawPointer() }.x = parseEventValue(value).toInt()
                        line.contains("ABS_MT_POSITION_Y") -> slots.getOrPut(currentSlot) { RawPointer() }.y = parseEventValue(value).toInt()
                        line.contains("SYN_REPORT") -> {
                            val active = slots.entries
                                .filter { it.value.trackingId >= 0L && it.value.x != null && it.value.y != null }
                                .sortedBy { it.key }
                                .map { entry ->
                                    val x = ((entry.value.x!! - minX).toFloat() / (maxX - minX).toFloat()).coerceIn(0f, 1f)
                                    val y = ((entry.value.y!! - minY).toFloat() / (maxY - minY).toFloat()).coerceIn(0f, 1f)
                                    NormalPointer(entry.key, x, y)
                                }
                            val signature = active.joinToString(";") { "${it.id}:${(it.x * 10000).toInt()}:${(it.y * 10000).toInt()}" }
                            if (signature != lastSignature) {
                                val timestamp = EVENT_TIMESTAMP.find(line)?.groupValues?.get(1)?.toDoubleOrNull()
                                val origin = recordStartSeconds ?: timestamp.also { if (it != null) recordStartSeconds = it }
                                val timeMs = if (timestamp != null && origin != null) ((timestamp - origin) * 1000.0).toLong().coerceAtLeast(0L)
                                    else SystemClock.elapsedRealtime()
                                val frame = JSONArray().put(timeMs).put(JSONArray().apply {
                                    active.forEach { put(it.id); put(it.x.toDouble()); put(it.y.toDouble()) }
                                })
                                synchronized(recordLock) {
                                    if (recordedFrames.size < MAX_RECORDED_FRAMES) recordedFrames.add(frame)
                                }
                                if (recordedFrames.size >= MAX_RECORDED_FRAMES) {
                                    recordingError = "Batas frame rekaman tercapai."
                                    recording = false
                                    try { process.destroy() } catch (_: Exception) { }
                                    break
                                }
                            }
                            lastSignature = signature
                        }
                    }
                }
            }
        } catch (error: Throwable) {
            if (recording) recordingError = error.message ?: error.javaClass.simpleName
        } finally {
            recording = false
            try { keyControlProcess?.destroy() } catch (_: Exception) { }
        }
    }

    private fun readRecordingControlStream(process: java.lang.Process) {
        try {
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                while (recording) {
                    val line = reader.readLine() ?: break
                    if (!line.contains("EV_KEY")) continue
                    // getevent versions differ: some print a numeric value (00000001),
                    // others render symbolic values (DOWN/UP/REPEAT).
                    val symbolicDown = line.trimEnd().endsWith(" DOWN", ignoreCase = true)
                    val numericDown = EVENT_VALUE.find(line)?.groupValues?.get(1)
                        ?.let { parseEventValue(it) == 1L } == true
                    if (!symbolicDown && !numericDown) continue // ignore key-up/repeat
                    when {
                        line.contains("KEY_VOLUMEUP") || Regex("\\b0073\\b", RegexOption.IGNORE_CASE).containsMatchIn(line) ->
                            recordingCommand.compareAndSet(0, COMMAND_SAVE)
                        line.contains("KEY_VOLUMEDOWN") || Regex("\\b0072\\b", RegexOption.IGNORE_CASE).containsMatchIn(line) ->
                            recordingCommand.compareAndSet(0, COMMAND_CANCEL)
                    }
                }
            }
        } catch (error: Throwable) {
            if (recording) {
                recordingError = "Kontrol Volume Up/Down terputus: ${error.message ?: error.javaClass.simpleName}"
                recording = false
                try { recordingProcess?.destroy() } catch (_: Exception) { }
            }
        } finally {
            if (recording && process.isAlive.not()) {
                recordingError = recordingError ?: "Perangkat tombol volume berhenti mengirim event."
                recording = false
                try { recordingProcess?.destroy() } catch (_: Exception) { }
            }
        }
    }

    private fun playFrames(frames: JSONArray, screenWidth: Int, screenHeight: Int, speed: Float) {
        var active = LinkedHashMap<Int, NormalPointer>()
        activePlaybackPointers = active
        var downTime = 0L
        val firstFrameTime = frames.optJSONArray(0)?.optLong(0) ?: 0L
        val playbackStart = SystemClock.uptimeMillis()
        var previousFrameTime = firstFrameTime

        for (index in 0 until frames.length()) {
            if (playbackStopRequested || Thread.currentThread().isInterrupted) break
            val frame = frames.optJSONArray(index) ?: continue
            val frameTime = frame.optLong(0, previousFrameTime)
            sleepUntil(playbackStart + ((frameTime - firstFrameTime).coerceAtLeast(0L) / speed).toLong())
            previousFrameTime = frameTime
            val flat = frame.optJSONArray(1) ?: JSONArray()
            val target = LinkedHashMap<Int, NormalPointer>()
            var offset = 0
            while (offset + 2 < flat.length()) {
                val id = flat.optInt(offset, -1)
                val nx = flat.optDouble(offset + 1, 0.0).toFloat().coerceIn(0f, 1f)
                val ny = flat.optDouble(offset + 2, 0.0).toFloat().coerceIn(0f, 1f)
                if (id in 0..31) target[id] = NormalPointer(id, nx, ny)
                offset += 3
            }

            val removed = active.keys.filter { it !in target.keys }
            for (id in removed) {
                val keys = active.keys.sorted()
                val pointerIndex = keys.indexOf(id)
                val action = if (active.size == 1) MotionEvent.ACTION_UP
                    else MotionEvent.ACTION_POINTER_UP or (pointerIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                injectMotion(action, active.values.toList(), screenWidth, screenHeight, downTime)
                active.remove(id)
                if (active.isEmpty()) downTime = 0L
                activePlaybackPointers = LinkedHashMap(active)
            }

            val added = target.values.filter { it.id !in active.keys }
            for (pointer in added) {
                if (active.isEmpty()) downTime = SystemClock.uptimeMillis()
                val combined = LinkedHashMap(active)
                combined[pointer.id] = pointer
                val pointerIndex = combined.keys.sorted().indexOf(pointer.id)
                val action = if (active.isEmpty()) MotionEvent.ACTION_DOWN
                    else MotionEvent.ACTION_POINTER_DOWN or (pointerIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                injectMotion(action, combined.values.toList(), screenWidth, screenHeight, downTime)
                active = combined
                activePlaybackPointers = LinkedHashMap(active)
            }

            var moved = false
            for ((id, newPointer) in target) {
                val old = active[id]
                if (old != null && (abs(old.x - newPointer.x) > 0.0001f || abs(old.y - newPointer.y) > 0.0001f)) moved = true
            }
            if (active.isNotEmpty() && target.isNotEmpty()) {
                if (moved || target.size != active.size) {
                    active = LinkedHashMap(target)
                    injectMotion(MotionEvent.ACTION_MOVE, active.values.toList(), screenWidth, screenHeight, downTime)
                } else {
                    active = LinkedHashMap(target)
                }
                activePlaybackPointers = LinkedHashMap(active)
            }
        }
        // The last recorded frame is expected to contain no pointers. This is a safety release.
        if (active.isNotEmpty()) {
            while (active.isNotEmpty()) {
                val currentKeys = active.keys.toList()
                val id = currentKeys.last()
                val index = currentKeys.indexOf(id)
                val action = if (active.size == 1) MotionEvent.ACTION_UP
                    else MotionEvent.ACTION_POINTER_UP or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                injectMotion(action, active.values.toList(), screenWidth, screenHeight, downTime)
                active.remove(id)
            }
        }
        activePlaybackPointers = LinkedHashMap()
    }

    private fun injectMotion(
        action: Int,
        pointers: List<NormalPointer>,
        screenWidth: Int,
        screenHeight: Int,
        downTime: Long
    ) {
        if (pointers.isEmpty()) return
        val sorted = pointers.sortedBy { it.id }
        val properties = Array(sorted.size) { index ->
            MotionEvent.PointerProperties().apply {
                id = sorted[index].id
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coordinates = Array(sorted.size) { index ->
            MotionEvent.PointerCoords().apply {
                x = sorted[index].x * (screenWidth - 1).coerceAtLeast(1)
                y = sorted[index].y * (screenHeight - 1).coerceAtLeast(1)
                pressure = 1f
                size = 0.08f
            }
        }
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) playbackDownTime = downTime
        val event = MotionEvent.obtain(
            if (downTime > 0L) downTime else now,
            now,
            action,
            sorted.size,
            properties,
            coordinates,
            0,
            0,
            1f,
            1f,
            0,
            0,
            InputDevice.SOURCE_TOUCHSCREEN,
            0
        )
        try {
            injectInputEvent(event)
            if (action == MotionEvent.ACTION_UP) playbackDownTime = 0L
        } finally {
            event.recycle()
        }
    }

    private fun injectInputEvent(event: MotionEvent) {
        val managerClass = Class.forName("android.hardware.input.InputManager")
        val manager = managerClass.getDeclaredMethod("getInstance").apply { isAccessible = true }.invoke(null)
        // Prefer the long-standing two-argument API. Some newer frameworks expose a
        // three-argument overload as well, but its targetUid semantics differ by release.
        val twoArg = managerClass.methods.firstOrNull { method ->
            method.name == "injectInputEvent" && method.parameterTypes.size == 2
        }
        val threeArg = managerClass.methods.firstOrNull { method ->
            method.name == "injectInputEvent" && method.parameterTypes.size == 3
        }
        val accepted = when {
            twoArg != null -> twoArg.invoke(manager, event as InputEvent, 0) as? Boolean ?: false
            threeArg != null -> threeArg.invoke(manager, event as InputEvent, 0, -1) as? Boolean ?: false
            else -> throw IllegalStateException("InputManager.injectInputEvent tidak tersedia pada firmware ini.")
        }
        if (!accepted) throw SecurityException("Sistem menolak injeksi sentuhan. Pastikan backend Shizuku berjalan sebagai ADB shell.")
    }

    private fun releaseAllPointers() {
        val active = LinkedHashMap(activePlaybackPointers)
        if (active.isEmpty()) return
        try {
            while (active.isNotEmpty()) {
                val keys = active.keys.sorted()
                val id = keys.last()
                val index = keys.indexOf(id)
                val action = if (active.size == 1) MotionEvent.ACTION_UP
                    else MotionEvent.ACTION_POINTER_UP or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                injectMotion(action, active.values.toList(), playbackScreenWidth, playbackScreenHeight, playbackDownTime.takeIf { it > 0L } ?: SystemClock.uptimeMillis())
                active.remove(id)
            }
        } catch (_: Exception) { }
        activePlaybackPointers = LinkedHashMap()
    }

    private fun sleepUntil(targetUptime: Long) {
        while (!playbackStopRequested) {
            val effectiveTarget = synchronized(playbackPauseLock) {
                while (playbackPaused && !playbackStopRequested) {
                    try { playbackPauseLock.wait(100L) } catch (_: InterruptedException) {
                        if (playbackStopRequested) return
                    }
                }
                targetUptime + playbackPausedDurationMs
            }
            val remaining = effectiveTarget - SystemClock.uptimeMillis()
            if (remaining <= 0L) return
            sleepInterruptibly(minOf(remaining, 50L))
        }
    }

    private fun sleepInterruptibly(delayMs: Long) {
        var remaining = delayMs.coerceAtMost(30_000L)
        while (remaining > 0L && !playbackStopRequested) {
            val slice = minOf(remaining, 50L)
            try { Thread.sleep(slice) } catch (_: InterruptedException) {
                if (playbackStopRequested) return
            }
            remaining -= slice
        }
    }

    private fun runShortCommand(command: List<String>, timeoutMs: Long): String {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val builder = StringBuilder()
        val reader = Thread {
            try { BufferedReader(InputStreamReader(process.inputStream)).useLines { lines -> lines.forEach { builder.append(it).append('\n') } } }
            catch (_: Exception) { }
        }.apply { isDaemon = true; start() }
        if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
            process.destroy()
            reader.join(200L)
            return builder.toString() + "\nERROR: getevent timeout"
        }
        reader.join(350L)
        return builder.toString()
    }

    private fun parseVolumeKeyDevice(output: String): KeyDevice? {
        var path: String? = null
        var name = "Volume keys"
        var hasUp = false
        var hasDown = false
        var found: KeyDevice? = null
        fun flush() {
            val devicePath = path
            if (found == null && devicePath != null && hasUp && hasDown) {
                found = KeyDevice(devicePath, name)
            }
        }
        output.lineSequence().forEach { line ->
            val match = DEVICE_PATH.find(line)
            if (line.contains("add device") && match != null) {
                flush()
                if (found == null) {
                    path = match.value
                    name = "Volume keys"
                    hasUp = false
                    hasDown = false
                }
            }
            if (path != null && line.contains("name:")) name = line.substringAfter("name:").trim().trim('"')
            if (path != null && line.contains("KEY (0001)")) {
                if (line.contains("KEY_VOLUMEUP") || Regex("\\b0073\\b", RegexOption.IGNORE_CASE).containsMatchIn(line)) hasUp = true
                if (line.contains("KEY_VOLUMEDOWN") || Regex("\\b0072\\b", RegexOption.IGNORE_CASE).containsMatchIn(line)) hasDown = true
            }
        }
        flush()
        return found
    }

    private fun parseTouchDevices(output: String): List<TouchDevice> {
        val result = ArrayList<TouchDevice>()
        var path: String? = null
        var name = "Touchscreen"
        var minX: Int? = null
        var maxX: Int? = null
        var minY: Int? = null
        var maxY: Int? = null
        var hasSlot = false
        fun flush() {
            val p = path
            if (p != null && hasSlot && minX != null && maxX != null && minY != null && maxY != null &&
                maxX!! > minX!! && maxY!! > minY!!) {
                result.add(TouchDevice(p, name, minX!!, maxX!!, minY!!, maxY!!))
            }
        }
        output.lineSequence().forEach { line ->
            val deviceMatch = DEVICE_PATH.find(line)
            if (line.contains("add device") && deviceMatch != null) {
                flush()
                path = deviceMatch.value
                name = "Touchscreen"
                minX = null; maxX = null; minY = null; maxY = null; hasSlot = false
            }
            if (line.contains("name:")) name = line.substringAfter("name:").trim().trim('"')
            if (line.contains("ABS_MT_SLOT")) hasSlot = true
            val range = RANGE.find(line)
            if (range != null) {
                val low = range.groupValues[1].toIntOrNull()
                val high = range.groupValues[2].toIntOrNull()
                when {
                    line.contains("ABS_MT_POSITION_X") -> { minX = low; maxX = high }
                    line.contains("ABS_MT_POSITION_Y") -> { minY = low; maxY = high }
                }
            }
            // Numeric aliases for the standard Linux multitouch Type-B axes.
            if (range == null) {
                val numeric = NUMERIC_RANGE.find(line)
                if (numeric != null) {
                    val low = numeric.groupValues[2].toIntOrNull()
                    val high = numeric.groupValues[3].toIntOrNull()
                    when (numeric.groupValues[1].lowercase()) {
                        "0035" -> { minX = low; maxX = high }
                        "0036" -> { minY = low; maxY = high }
                        "002f" -> hasSlot = true
                    }
                }
            }
        }
        flush()
        return result.sortedWith(compareBy<TouchDevice>({
            val lower = it.name.lowercase()
            if (lower.contains("touch") || lower.contains("screen")) 0 else 1
        }, { it.path }))
    }

    private fun explainGeteventFailure(output: String): String {
        val lower = output.lowercase()
        return when {
            lower.contains("permission denied") || lower.contains("operation not permitted") ->
                "Firmware menolak akses baca /dev/input untuk Shizuku. Recording tidak tersedia pada konfigurasi perangkat ini; Game Suite tidak akan meminta Accessibility atau beralih ke root."
            lower.contains("not found") || lower.contains("no such file") -> "Binary getevent tidak ditemukan pada firmware."
            else -> "Tidak ditemukan perangkat multitouch Type-B yang dapat dibaca oleh Shizuku shell."
        }
    }

    private fun geteventBinary(): String = if (File("/system/bin/getevent").exists()) "/system/bin/getevent" else "getevent"

    private fun parseEventValue(value: String): Long = try {
        if (value.startsWith("-")) value.toLong() else value.toLong(16).let { if (it and 0x80000000L != 0L) it - 0x1_0000_0000L else it }
    } catch (_: Exception) { -1L }

    private fun cleanup() {
        recording = false
        try { recordingProcess?.destroy() } catch (_: Exception) { }
        try { keyControlProcess?.destroy() } catch (_: Exception) { }
        playbackStopRequested = true
        synchronized(playbackPauseLock) {
            playbackPaused = false
            playbackPauseLock.notifyAll()
        }
        try { recordingThread?.join(500L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        try { keyControlThread?.join(500L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        val thread = playbackThread
        try { thread?.interrupt() } catch (_: Exception) { }
        if (thread != null && thread !== Thread.currentThread()) {
            try { thread.join(1_500L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        }
        if (thread == null || !thread.isAlive) releaseAllPointers()
    }

    override fun onTransact(code: Int, data: android.os.Parcel?, reply: android.os.Parcel?, flags: Int): Boolean {
        // Shizuku's reserved UserService destroy transaction; tolerate both documented IDs.
        if (code == 16777114 || code == 16777115) {
            cleanup()
            reply?.writeNoException()
            Thread { try { Thread.sleep(80L) } catch (_: Exception) { }; System.exit(0) }.start()
            return true
        }
        return super.onTransact(code, data, reply, flags)
    }

    companion object {
        private const val MAX_RECORDED_FRAMES = 9_000
        private const val MAX_BINDER_PAYLOAD_BYTES = 760 * 1024
        private const val COMMAND_SAVE = 1
        private const val COMMAND_CANCEL = -1
        private val DEVICE_PATH = Regex("/dev/input/event[0-9]+")
        private val PACKAGE_NAME = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")
        private val EVENT_VALUE = Regex("(?:EV_ABS|EV_KEY|EV_SYN)\\s+[^\\s]+\\s+([0-9a-fA-F-]+)$")
        private val EVENT_TIMESTAMP = Regex("^\\[\\s*([0-9]+\\.[0-9]+)\\]")
        private val RANGE = Regex("min\\s+(-?[0-9]+),\\s*max\\s+(-?[0-9]+)")
        private val NUMERIC_RANGE = Regex("(?:ABS\\s*\\(0003\\):\\s*)?([0-9a-fA-F]{4})\\s*:\\s*value\\s+-?[0-9]+,\\s*min\\s+(-?[0-9]+),\\s*max\\s+(-?[0-9]+)")
    }
}
