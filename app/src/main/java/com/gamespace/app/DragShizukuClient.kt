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

/** Owns a Shizuku.newProcess connection used only by Drag (never Macro). */
object DragShizukuClient {
    private const val RESPONSE_TIMEOUT_MS = 10_000L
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
        if (process != null && writer != null && responses != null) return null
        stopProcessLocked()
        if (!ShizukuManager.hasBinder()) return "ERROR: Shizuku belum berjalan."
        if (!ShizukuManager.hasPermission()) return "ERROR: Izin Shizuku untuk Game Suite belum diberikan."

        return try {
            val apkPath = context.applicationContext.applicationInfo.sourceDir
            val command = "CLASSPATH=${shellQuote(apkPath)} exec /system/bin/app_process /system/bin com.gamespace.app.DragShellMain"
            val started = newProcessMethod.invoke(
                null,
                arrayOf("sh", "-c", command),
                null,
                null
            ) as? Process ?: return "ERROR: Shizuku tidak mengembalikan proses Drag."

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
                    .put("error", "Proses Drag app_process berhenti.").toString())
            }, "GameSuite-Drag-RPC-stdout").apply { isDaemon = true; start() }

            Thread({
                try {
                    BufferedReader(InputStreamReader(started.errorStream, Charsets.UTF_8)).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            lastStderr = line.take(300)
                        }
                    }
                } catch (_: Exception) { }
            }, "GameSuite-Drag-RPC-stderr").apply { isDaemon = true; start() }
            null
        } catch (error: Throwable) {
            stopProcessLocked()
            "ERROR: Gagal menjalankan Drag melalui Shizuku: ${error.cause?.message ?: error.message ?: error.javaClass.simpleName}"
        }
    }

    private fun request(context: Context, action: String, fields: JSONObject = JSONObject()): JSONObject {
        synchronized(lock) {
            val startError = ensureProcess(context)
            if (startError != null) return errorObject(startError)
            val id = ids.getAndIncrement()
            val message = JSONObject(fields.toString()).put("id", id).put("action", action)
            return try {
                val activeWriter = writer ?: return errorObject("ERROR: Kanal Drag belum siap.")
                val queue = responses ?: return errorObject("ERROR: Respons Drag belum siap.")
                activeWriter.write(message.toString())
                activeWriter.newLine()
                activeWriter.flush()
                val line = queue.poll(RESPONSE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                if (line == null) {
                    val detail = lastStderr.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                    val error = "ERROR: Drag app_process tidak merespons dalam ${RESPONSE_TIMEOUT_MS / 1000} detik$detail"
                    stopProcessLocked()
                    return errorObject(error)
                }
                val response = JSONObject(line)
                if (response.optLong("id", -2L) != id) {
                    val error = "ERROR: Urutan respons Drag tidak cocok. ${lastStderr.take(180)}"
                    stopProcessLocked()
                    return errorObject(error)
                }
                if (!response.optBoolean("ok", false)) {
                    errorObject("ERROR: ${response.optString("error", "Input Drag gagal.")}")
                } else response
            } catch (error: Throwable) {
                stopProcessLocked()
                errorObject("ERROR: ${error.message ?: "Koneksi Drag terputus."}")
            }
        }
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

    fun runtimeInfo(context: Context): String = request(context, "ping").let { response ->
        if (!response.optBoolean("ok", false)) response.optString("error")
        else response.optString("value", "ERROR: Runtime Drag tidak valid.")
    }

    fun checkDragSupport(context: Context): String = request(context, "checkDragSupport").let { response ->
        if (response.optBoolean("ok", false)) response.optString("value")
        else response.optString("error", "ERROR: Dukungan Drag tidak tersedia.")
    }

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
        else "RPC_ERROR: ${response.optString("error", "Status Drag tidak tersedia.").removePrefix("ERROR:").trim()}"
    }

    fun stopDrag(context: Context, sessionId: Long): String {
        val response = request(context, "stopDrag", JSONObject().put("sessionId", sessionId))
        return if (response.optBoolean("ok", false)) response.optString("value")
        else response.optString("error", "ERROR: Drag gagal dihentikan.")
    }

    fun stopAll(context: Context) {
        synchronized(lock) {
            try {
                if (process == null || writer == null || responses == null) return
                // Keep the process handle on a failed release so a later stop can retry.
                request(context, "stopAllDrag")
            } catch (_: Throwable) {
                stopProcessLocked()
            }
        }
    }

    fun shutdown(context: Context) {
        synchronized(lock) {
            try {
                if (process != null && writer != null && responses != null) {
                    val response = request(context, "shutdown")
                    if (response.optBoolean("ok", false)) stopProcessLocked()
                } else {
                    stopProcessLocked()
                }
            } catch (_: Throwable) { }
        }
    }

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
