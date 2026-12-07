package com.gamespace.app

import android.content.Context
import android.util.Log
import org.json.JSONObject
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Third persistent Shizuku app_process session, dedicated to Drag zone settings and input reflection. */
object DragShizukuClient {
    private const val TAG = "GameSuite/Drag"
    private const val RESPONSE_TIMEOUT_MS = 5_000L
    private val lock = Any()
    private val ids = AtomicLong(1L)
    @Volatile private var process: Process? = null
    @Volatile private var writer: BufferedWriter? = null
    @Volatile private var responses: LinkedBlockingQueue<String>? = null
    @Volatile private var lastStderr = ""

    private val newProcessMethod by lazy {
        Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
        ).apply { isAccessible = true }
    }

    /** Gate prewarm: launch the dedicated app_process and verify its Reflection probe responds. */
    fun prewarmNow(context: Context): String? {
        if (!ShizukuManager.hasBinder()) return "Shizuku Binder belum aktif."
        if (!ShizukuManager.hasPermission()) return "Izin Shizuku Game Suite belum diberikan."
        val response = request(context.applicationContext, "ping")
        if (!response.optBoolean("ok", false)) {
            return response.optString("error").ifBlank { "Proses RPC Drag tidak memberi respons READY." }
        }
        val probe = response.optJSONObject("value")
        if (probe?.optString("reflection") != "OK") {
            return "Reflection InputManager gagal: ${probe?.optString("reflectionError", "status tidak tersedia") ?: "respons probe kosong"}"
        }
        return null
    }

    private fun ensureProcess(context: Context): String? {
        if (process != null && writer != null && responses != null) return null
        stopProcessLocked()
        if (!ShizukuManager.hasBinder()) return "Shizuku belum berjalan."
        if (!ShizukuManager.hasPermission()) return "Izin Shizuku belum diberikan."
        return try {
            val apkPath = context.applicationInfo.sourceDir
            val command = "CLASSPATH=${shellQuote(apkPath)} exec /system/bin/app_process /system/bin com.gamespace.app.DragShellMain"
            val started = newProcessMethod.invoke(null, arrayOf("sh", "-c", command), null, null) as? Process
                ?: return "Shizuku tidak mengembalikan proses Drag."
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
                } catch (error: Throwable) {
                    Log.w(TAG, "Drag stdout reader stopped", error)
                } finally {
                    queue.offer(JSONObject().put("id", -1).put("ok", false)
                        .put("error", "Proses Drag app_process berhenti. ${lastStderr.take(240)}").toString())
                }
            }, "GameSuite-Drag-RPC-stdout").apply { isDaemon = true; start() }

            Thread({
                try {
                    BufferedReader(InputStreamReader(started.errorStream, Charsets.UTF_8)).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            val cleaned = line.trim().take(400)
                            if (cleaned.isNotEmpty()) {
                                lastStderr = (lastStderr + "\n" + cleaned).takeLast(1200)
                                Log.w(TAG, cleaned)
                            }
                        }
                    }
                } catch (_: Throwable) { }
            }, "GameSuite-Drag-RPC-stderr").apply { isDaemon = true; start() }
            null
        } catch (error: Throwable) {
            stopProcessLocked()
            val cause = error.cause ?: error
            "Gagal menjalankan Drag melalui Shizuku: ${cause.message ?: cause.javaClass.simpleName}"
        }
    }

    private fun request(context: Context, action: String, fields: JSONObject = JSONObject()): JSONObject {
        synchronized(lock) {
            val error = ensureProcess(context)
            if (error != null) return errorObject(error)
            val id = ids.getAndIncrement()
            return try {
                val activeWriter = writer ?: return errorObject("Kanal Drag belum siap.")
                val queue = responses ?: return errorObject("Antrean respons Drag belum siap.")
                val message = JSONObject(fields.toString()).put("id", id).put("action", action)
                activeWriter.write(message.toString())
                activeWriter.newLine()
                activeWriter.flush()
                val line = queue.poll(RESPONSE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                    ?: run {
                        val detail = lastStderr.takeLast(400)
                        stopProcessLocked()
                        return errorObject("Proses Drag tidak merespons dalam ${RESPONSE_TIMEOUT_MS / 1000} detik${if (detail.isBlank()) "" else ": $detail"}")
                    }
                val response = JSONObject(line)
                if (response.optLong("id", -2L) != id) {
                    stopProcessLocked()
                    errorObject("Urutan respons Drag tidak cocok. ${lastStderr.takeLast(240)}")
                } else response
            } catch (error: Throwable) {
                stopProcessLocked()
                errorObject("Koneksi Drag terputus: ${error.message ?: error.javaClass.simpleName}")
            }
        }
    }

    fun apply(context: Context, settings: DragSettings): String? {
        val config = settings.normalized().toRuntimeJson(context)
        val response = request(context.applicationContext, "configure", JSONObject().put("config", config))
        return if (response.optBoolean("ok", false)) null else response.optString("error", "Konfigurasi Drag gagal.")
    }

    fun runtimeInfo(context: Context): JSONObject? = request(context.applicationContext, "ping")
        .takeIf { it.optBoolean("ok", false) }?.optJSONObject("value")

    fun disable(context: Context): String? = apply(context, DragSettings(enabled = false))

    fun shutdown() = synchronized(lock) {
        try {
            if (process != null && writer != null && responses != null) {
                val id = ids.getAndIncrement()
                writer?.apply {
                    write(JSONObject().put("id", id).put("action", "shutdown").toString())
                    newLine(); flush()
                }
                responses?.poll(RESPONSE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            }
        } catch (_: Throwable) { }
        stopProcessLocked()
    }

    fun invalidateSession() = synchronized(lock) { stopProcessLocked() }

    private fun stopProcessLocked() {
        try { writer?.close() } catch (_: Throwable) { }
        try { process?.destroy() } catch (_: Throwable) { }
        writer = null
        responses = null
        process = null
    }

    private fun errorObject(message: String) = JSONObject().put("ok", false).put("error", message)
    private fun shellQuote(value: String) = "'" + value.replace("'", "'\\''") + "'"
}
