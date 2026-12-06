package com.gamespace.app

import android.content.Context
import org.json.JSONObject
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Dedicated Shizuku connection for the new Drag mapper; completely independent from Macro. */
object DragRuntimeClient {
    private const val RESPONSE_TIMEOUT_MS = 5_000L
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
            val command = "CLASSPATH=${shellQuote(apkPath)} exec /system/bin/app_process /system/bin com.gamespace.app.DragRuntimeMain"
            val started = newProcessMethod.invoke(null, arrayOf("sh", "-c", command), null, null) as? Process
                ?: return "ERROR: Shizuku tidak mengembalikan proses Drag Runtime."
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
                    .put("error", "Proses Drag Runtime berhenti.").toString())
            }, "GameSuite-DragRuntime-stdout").apply { isDaemon = true; start() }

            Thread({
                try {
                    BufferedReader(InputStreamReader(started.errorStream, Charsets.UTF_8)).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            lastStderr = line.take(300)
                        }
                    }
                } catch (_: Exception) { }
            }, "GameSuite-DragRuntime-stderr").apply { isDaemon = true; start() }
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
                val activeWriter = writer ?: return errorObject("ERROR: Kanal Drag Runtime belum siap.")
                val queue = responses ?: return errorObject("ERROR: Respons Drag Runtime belum siap.")
                activeWriter.write(message.toString())
                activeWriter.newLine()
                activeWriter.flush()
                val line = queue.poll(RESPONSE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                if (line == null) {
                    val detail = lastStderr.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                    stopProcessLocked()
                    return errorObject("ERROR: Drag Runtime timeout (${RESPONSE_TIMEOUT_MS / 1000}s)$detail")
                }
                val response = JSONObject(line)
                if (response.optLong("id", -2L) != id) {
                    stopProcessLocked()
                    return errorObject("ERROR: Respons Drag Runtime tidak cocok.")
                }
                if (!response.optBoolean("ok", false)) {
                    errorObject("ERROR: ${response.optString("error", "Input Drag gagal.")}")
                } else response
            } catch (error: Throwable) {
                stopProcessLocked()
                errorObject("ERROR: ${error.message ?: "Koneksi Drag Runtime terputus."}")
            }
        }
    }

    fun runtimeInfo(context: Context): String = request(context, "ping").let { response ->
        if (!response.optBoolean("ok", false)) response.optString("error")
        else response.optString("value", "ERROR: Runtime Drag tidak valid.")
    }

    fun checkSupport(context: Context): String = request(context, "checkSupport").let { response ->
        if (response.optBoolean("ok", false)) response.optString("value")
        else response.optString("error", "ERROR: Dukungan input Drag tidak tersedia.")
    }

    fun pointerDown(context: Context, sessionId: Long, x: Float, y: Float): String =
        call(context, "pointerDown", JSONObject().put("sessionId", sessionId).put("x", x).put("y", y))

    fun pointerMove(context: Context, sessionId: Long, x: Float, y: Float): String =
        call(context, "pointerMove", JSONObject().put("sessionId", sessionId).put("x", x).put("y", y))

    fun pointerUp(context: Context, sessionId: Long): String =
        call(context, "pointerUp", JSONObject().put("sessionId", sessionId))

    fun releaseAll(context: Context): String = call(context, "releaseAll")

    private fun call(context: Context, action: String, fields: JSONObject = JSONObject()): String {
        val response = request(context, action, fields)
        return if (response.optBoolean("ok", false)) response.optString("value", "OK")
        else response.optString("error", "ERROR: Perintah Drag gagal.")
    }

    fun shutdown(context: Context) {
        synchronized(lock) {
            try {
                if (process != null && writer != null && responses != null) {
                    val response = request(context, "shutdown")
                    if (response.optBoolean("ok", false)) stopProcessLocked()
                } else stopProcessLocked()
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
