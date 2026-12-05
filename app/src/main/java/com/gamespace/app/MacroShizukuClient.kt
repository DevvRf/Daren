package com.gamespace.app

import android.content.Context
import android.graphics.Point
import android.view.WindowManager
import org.json.JSONObject
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Persistent JSON-RPC connection to MacroShellMain hosted by Shizuku app_process. */
object MacroShizukuClient {
    private const val RESPONSE_TIMEOUT_MS = 4_000L
    private val lock = Any()
    private val ids = AtomicLong(1L)
    @Volatile private var process: Process? = null
    @Volatile private var writer: BufferedWriter? = null
    @Volatile private var responses: LinkedBlockingQueue<String>? = null
    @Volatile private var lastStderr: String = ""

    private val newProcessMethod by lazy {
        Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        ).apply { isAccessible = true }
    }

    private fun ensureProcess(context: Context): String? {
        // ShizukuRemoteProcess.isAlive delegates to exitValue(); on some Shizuku
        // versions exitValue() throws IllegalArgumentException while the process
        // is still running. Treat the RPC channels as our local handle instead.
        // If the remote process has died, the next write/read fails and request()
        // tears down the stale handles safely.
        if (process != null && writer != null && responses != null) return null
        stopProcessLocked()
        if (!ShizukuManager.hasBinder()) return "ERROR: Shizuku belum berjalan."
        if (!ShizukuManager.hasPermission()) return "ERROR: Izin Shizuku untuk Game Suite belum diberikan."

        return try {
            val apkPath = context.applicationContext.applicationInfo.sourceDir
            val command = "CLASSPATH=${shellQuote(apkPath)} exec /system/bin/app_process /system/bin com.gamespace.app.MacroShellMain"
            val started = newProcessMethod.invoke(
                null,
                arrayOf("sh", "-c", command),
                null,
                null
            ) as? Process ?: return "ERROR: Shizuku tidak mengembalikan proses Macro."

            val queue = LinkedBlockingQueue<String>()
            process = started
            writer = BufferedWriter(OutputStreamWriter(started.outputStream, Charsets.UTF_8))
            responses = queue
            lastStderr = ""

            Thread({
                try {
                    BufferedReader(InputStreamReader(started.inputStream, Charsets.UTF_8)).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isNotBlank()) queue.offer(line)
                        }
                    }
                } catch (_: Exception) { }
                queue.offer(JSONObject().put("id", -1).put("ok", false)
                    .put("error", "Proses Macro app_process berhenti.").toString())
            }, "GameSuite-Macro-RPC-stdout").apply { isDaemon = true; start() }

            Thread({
                try {
                    BufferedReader(InputStreamReader(started.errorStream, Charsets.UTF_8)).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            lastStderr = line.take(300)
                        }
                    }
                } catch (_: Exception) { }
            }, "GameSuite-Macro-RPC-stderr").apply { isDaemon = true; start() }
            null
        } catch (error: Throwable) {
            stopProcessLocked()
            "ERROR: Gagal menjalankan Macro melalui Shizuku: ${error.cause?.message ?: error.message ?: error.javaClass.simpleName}"
        }
    }

    private fun request(context: Context, action: String, fields: JSONObject = JSONObject()): JSONObject {
        synchronized(lock) {
            val startError = ensureProcess(context)
            if (startError != null) return errorObject(startError)
            val id = ids.getAndIncrement()
            val message = JSONObject(fields.toString()).put("id", id).put("action", action)
            return try {
                val activeWriter = writer ?: return errorObject("ERROR: Kanal Macro belum siap.")
                val queue = responses ?: return errorObject("ERROR: Respons Macro belum siap.")
                activeWriter.write(message.toString())
                activeWriter.newLine()
                activeWriter.flush()
                val line = queue.poll(RESPONSE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                if (line == null) {
                    val detail = lastStderr.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                    val error = "ERROR: app_process tidak merespons dalam ${RESPONSE_TIMEOUT_MS / 1000} detik$detail"
                    stopProcessLocked()
                    return errorObject(error)
                }
                val response = JSONObject(line)
                if (response.optLong("id", -2L) != id) {
                    val error = "ERROR: Urutan respons Macro tidak cocok. ${lastStderr.take(180)}"
                    stopProcessLocked()
                    return errorObject(error)
                }
                if (!response.optBoolean("ok", false)) {
                    errorObject("ERROR: ${response.optString("error", "Input injection gagal.")}")
                } else response
            } catch (error: Throwable) {
                stopProcessLocked()
                errorObject("ERROR: ${error.message ?: "Koneksi Macro terputus."}")
            }
        }
    }

    fun runtimeInfo(context: Context): String = request(context, "ping").let { response ->
        if (!response.optBoolean("ok", false)) response.optString("error")
        else response.optJSONObject("value")?.toString() ?: "ERROR: Runtime Macro tidak valid."
    }

    /** Checks touchscreen read access and InputManager availability before showing Drag ON. */
    fun checkDragSupport(context: Context): String {
        val response = request(context, "checkDragSupport")
        return if (response.optBoolean("ok", false)) response.optString("value")
        else response.optString("error", "ERROR: Dukungan Drag tidak tersedia.")
    }

    /** Prepare a Drag hold while the indicator still receives the physical DOWN. */
    fun prepareDrag(
        context: Context,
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
        val response = request(context, "prepareDrag", JSONObject().apply {
            put("sessionId", sessionId)
            put("startX", startX); put("startY", startY)
            put("bubbleLeft", bubbleLeft); put("bubbleTop", bubbleTop)
            put("bubbleRight", bubbleRight); put("bubbleBottom", bubbleBottom)
            put("displayWidth", displayWidth); put("displayHeight", displayHeight)
            put("displayRotation", displayRotation)
        })
        return if (response.optBoolean("ok", false)) response.optString("value")
        else response.optString("error", "ERROR: Drag gagal disiapkan.")
    }

    /** Begin the repeated upward gesture after the bubble window is pass-through. */
    fun startDrag(context: Context, sessionId: Long, endY: Float, durationMs: Int): String {
        val response = request(context, "startDrag", JSONObject().apply {
            put("sessionId", sessionId); put("endY", endY); put("durationMs", durationMs)
        })
        return if (response.optBoolean("ok", false)) response.optString("value")
        else response.optString("error", "ERROR: Drag gagal dimulai.")
    }

    fun dragState(context: Context, sessionId: Long): String {
        val response = request(context, "dragState", JSONObject().put("sessionId", sessionId))
        return if (response.optBoolean("ok", false)) response.optString("value")
        else response.optString("error", "ERROR: Status Drag tidak tersedia.")
    }

    fun stopDrag(context: Context, sessionId: Long): String {
        val response = request(context, "stopDrag", JSONObject().put("sessionId", sessionId))
        return if (response.optBoolean("ok", false)) response.optString("value")
        else response.optString("error", "ERROR: Drag gagal dihentikan.")
    }

    /** Trigger down: TAP and DOUBLE execute immediately; REPEAT starts until Trigger up. */
    fun triggerDown(context: Context, trigger: MacroTrigger): String? {
        if (trigger.mode == MacroTriggerMode.RELEASE) return null
        val point = targetPixels(context, trigger) ?: return "Trigger belum memiliki Target."
        val response = when (trigger.mode) {
            MacroTriggerMode.TAP -> request(context, "tap", JSONObject().apply {
                put("x", point.x); put("y", point.y); put("durationMs", trigger.tapPressDurationMs)
            })
            MacroTriggerMode.REPEAT -> request(context, "startRepeat", JSONObject().apply {
                val interval = trigger.repeatIntervalMs.coerceIn(80, 1000)
                val duration = trigger.repeatPressDurationMs.coerceIn(30, minOf(65, interval - 12).coerceAtLeast(30))
                put("triggerId", trigger.id)
                put("x", point.x); put("y", point.y)
                put("intervalMs", interval)
                put("durationMs", duration)
            })
            MacroTriggerMode.DOUBLE -> request(context, "double", JSONObject().apply {
                put("x", point.x); put("y", point.y)
                put("durationMs", trigger.doublePressDurationMs.coerceAtMost((trigger.doubleDelayMs - 5).coerceAtLeast(1)))
                put("delayMs", trigger.doubleDelayMs)
            })
            MacroTriggerMode.RELEASE -> return null
        }
        return responseError(response)
    }

    /** Repeat stops on Trigger up/cancel; RELEASE fires only on a normal finger release. */
    fun triggerUp(context: Context, trigger: MacroTrigger, cancelled: Boolean = false): String? {
        if (cancelled && trigger.mode != MacroTriggerMode.REPEAT) return null
        if (trigger.mode == MacroTriggerMode.TAP || trigger.mode == MacroTriggerMode.DOUBLE) return null
        val response = when (trigger.mode) {
            MacroTriggerMode.REPEAT -> request(context, "stopRepeat", JSONObject().put("triggerId", trigger.id))
            MacroTriggerMode.RELEASE -> {
                val point = targetPixels(context, trigger) ?: return "Trigger belum memiliki Target."
                request(context, "delayedTap", JSONObject().apply {
                    put("x", point.x); put("y", point.y)
                    put("durationMs", trigger.releasePressDurationMs); put("delayMs", trigger.releaseDelayMs)
                })
            }
            MacroTriggerMode.TAP, MacroTriggerMode.DOUBLE -> return null
        }
        return responseError(response)
    }

    fun stopAll(context: Context) {
        synchronized(lock) {
            try {
                if (process == null || writer == null || responses == null) {
                    stopProcessLocked()
                    return
                }
                val response = request(context, "stopAll")
                if (!response.optBoolean("ok", false)) stopProcessLocked()
            } catch (_: Throwable) {
                // Cleanup must never crash OverlayService or Macro Editor.
                stopProcessLocked()
            }
        }
    }

    fun shutdown() {
        synchronized(lock) {
            try {
                if (process != null && writer != null && responses != null) requestForShutdown()
            } catch (_: Throwable) { }
            stopProcessLocked()
        }
    }

    private fun requestForShutdown() {
        val id = ids.getAndIncrement()
        val activeWriter = writer ?: return
        val queue = responses ?: return
        activeWriter.write(JSONObject().put("id", id).put("action", "shutdown").toString())
        activeWriter.newLine()
        activeWriter.flush()
        val line = queue.poll(RESPONSE_TIMEOUT_MS, TimeUnit.MILLISECONDS) ?: return
        val response = JSONObject(line)
        if (response.optLong("id", -2L) != id || !response.optBoolean("ok", false)) return
    }

    private fun targetPixels(context: Context, trigger: MacroTrigger): Point? {
        val nx = trigger.targetX ?: return null
        val ny = trigger.targetY ?: return null
        val size = screenSize(context)
        return Point(
            (nx * (size.x - 1).coerceAtLeast(1)).toInt().coerceIn(0, size.x - 1),
            (ny * (size.y - 1).coerceAtLeast(1)).toInt().coerceIn(0, size.y - 1)
        )
    }

    fun screenSize(context: Context): Point {
        val point = Point()
        try {
            @Suppress("DEPRECATION")
            (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealSize(point)
        } catch (_: Exception) {
            point.x = context.resources.displayMetrics.widthPixels
            point.y = context.resources.displayMetrics.heightPixels
        }
        return Point(point.x.coerceAtLeast(1), point.y.coerceAtLeast(1))
    }

    private fun responseError(response: JSONObject): String? =
        if (response.optBoolean("ok", false)) null else response.optString("error", "Input Macro gagal.")

    private fun errorObject(message: String): JSONObject = JSONObject().put("ok", false).put("error", message)

    private fun stopProcessLocked() {
        try { writer?.close() } catch (_: Exception) { }
        try { process?.destroy() } catch (_: Exception) { }
        writer = null
        responses = null
        process = null
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
