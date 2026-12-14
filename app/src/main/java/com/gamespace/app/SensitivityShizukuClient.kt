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

/** Persistent Sensitivity JSON-RPC session over Shizuku Process stdin/stdout. */
object SensitivityShizukuClient {
    private const val TAG = "GameSuite/Sensitivity"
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

    /** Synchronous Gate probe. Called only on ShizukuManager's worker thread. */
    fun prewarmNow(context: Context): String? {
        if (!ShizukuManager.hasBinder()) return "Shizuku Binder belum aktif."
        if (!ShizukuManager.hasPermission()) return "Izin Shizuku Game Suite belum diberikan."
        return try {
            val result = request(context.applicationContext, "ping")
            if (result.optBoolean("ok", false)) null
            else result.optString("error").ifBlank { "Proses RPC tidak memberi respons READY." }
        } catch (error: Throwable) {
            error.message ?: error.javaClass.simpleName
        }
    }

    private fun ensureProcess(context: Context): String? {
        if (process != null && writer != null && responses != null) return null
        stopProcessLocked()
        if (!ShizukuManager.hasBinder()) return "Shizuku belum berjalan."
        if (!ShizukuManager.hasPermission()) return "Izin Shizuku belum diberikan ke Game Suite."

        return try {
            val app = context.applicationContext
            // Pass the installed APK so the app_process host can extract the ABI-matched
            // .so even when Android keeps native libraries unextracted inside the APK.
            val apkPath = app.applicationInfo.sourceDir
            val applicationId = app.packageName
            require(applicationId == BuildConfig.APPLICATION_ID) {
                "Package terpasang tidak cocok dengan BuildConfig varian ini."
            }
            // The class name uses the Kotlin namespace; the second argument is the installed app ID.
            val command = "CLASSPATH=${shellQuote(apkPath)} exec /system/bin/app_process /system/bin com.gamespace.app.SensitivityShellMain ${shellQuote(apkPath)} ${shellQuote(applicationId)}"
            val started = newProcessMethod.invoke(
                null,
                arrayOf("sh", "-c", command),
                null,
                null
            ) as? Process ?: return "Shizuku tidak mengembalikan proses Sensitivity."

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
                    Log.w(TAG, "Sensitivity stdout reader stopped", error)
                } finally {
                    queue.offer(JSONObject().put("id", -1).put("ok", false)
                        .put("error", "Proses Sensitivity app_process berhenti. ${lastStderr.take(240)}").toString())
                }
            }, "GameSuite-Sensitivity-RPC-stdout").apply { isDaemon = true; start() }

            Thread({
                try {
                    BufferedReader(InputStreamReader(started.errorStream, Charsets.UTF_8)).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            val cleaned = line.trim().take(500)
                            if (cleaned.isNotEmpty()) {
                                lastStderr = (lastStderr + "\n" + cleaned).takeLast(1600)
                                Log.w(TAG, cleaned)
                            }
                        }
                    }
                } catch (_: Throwable) { }
            }, "GameSuite-Sensitivity-RPC-stderr").apply { isDaemon = true; start() }
            null
        } catch (error: Throwable) {
            stopProcessLocked()
            val cause = error.cause ?: error
            "Gagal menjalankan Sensitivity melalui Shizuku: ${cause.message ?: cause.javaClass.simpleName}${lastStderr.takeLast(300).let { if (it.isBlank()) "" else " · $it" }}"
        }
    }

    private fun request(context: Context, action: String, fields: JSONObject = JSONObject()): JSONObject {
        synchronized(lock) {
            val startError = ensureProcess(context)
            if (startError != null) return errorObject(startError)
            val id = ids.getAndIncrement()
            val request = JSONObject(fields.toString()).put("id", id).put("action", action)
            return try {
                val activeWriter = writer ?: return errorObject("Kanal Sensitivity belum siap")
                val queue = responses ?: return errorObject("Antrean respons Sensitivity belum siap")
                activeWriter.write(request.toString())
                activeWriter.newLine()
                activeWriter.flush()
                val line = queue.poll(RESPONSE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                if (line == null) {
                    val detail = lastStderr.takeLast(500)
                    stopProcessLocked()
                    return errorObject("Sensitivity tidak merespons dalam ${RESPONSE_TIMEOUT_MS / 1000} detik${if (detail.isBlank()) "" else ": $detail"}")
                }
                val response = JSONObject(line)
                if (response.optLong("id", -2L) != id) {
                    val error = "Respons Sensitivity tidak cocok atau proses berhenti${lastStderr.takeLast(400).let { if (it.isBlank()) "" else ": $it" }}"
                    stopProcessLocked()
                    return errorObject(error)
                }
                response
            } catch (error: Throwable) {
                val detail = error.message ?: error.javaClass.simpleName
                stopProcessLocked()
                errorObject("Koneksi Sensitivity terputus: $detail${lastStderr.takeLast(300).let { if (it.isBlank()) "" else " · $it" }}")
            }
        }
    }

    /**
     * Ensure the shared physical-touch owner is active before a REPEAT overlay is shown.
     * Macro and Sensitivity must never start separate EVIOCGRAB owners.
     */
    fun ensureMacroRuntime(context: Context): String? {
        val ping = request(context, "ping")
        if (!ping.optBoolean("ok", false)) {
            return ping.optString("error", "GS-Core Touch runtime tidak merespons.")
        }
        val state = ping.optJSONObject("value")
        if (state?.optInt("nativeCode", 0) == 2 && state.optBoolean("running", false)) return null

        val settings = TouchRuntimeSettings.load(context)
        val configure = request(context, "configure", JSONObject().put("config", settings.toJson()))
        if (!configure.optBoolean("ok", false)) {
            return configure.optString("error", "Konfigurasi native touch relay gagal.")
        }
        val started = request(context, "start")
        return if (started.optBoolean("ok", false)) null
        else started.optString("error", "GS-Core Touch native relay gagal dimulai.")
    }

    /** Queue a held REPEAT contact on the same virtual multitouch device as physical input. */
    fun macroStart(context: Context, trigger: MacroTrigger): String? {
        val targetX = trigger.targetX ?: return "Macro Trigger belum memiliki koordinat Target X."
        val targetY = trigger.targetY ?: return "Macro Trigger belum memiliki koordinat Target Y."
        val engineError = ensureMacroRuntime(context)
        if (engineError != null) return engineError

        val screen = MacroShizukuClient.screenSize(context)
        val x = (targetX * (screen.x - 1).coerceAtLeast(1)).toInt().coerceIn(0, screen.x - 1)
        val y = (targetY * (screen.y - 1).coerceAtLeast(1)).toInt().coerceIn(0, screen.y - 1)
        val response = request(context, "macroStart", JSONObject().apply {
            put("triggerId", trigger.id)
            put("x", x)
            put("y", y)
            put("intervalMs", trigger.repeatIntervalMs)
            put("durationMs", trigger.repeatPressDurationMs)
        })
        return response.optString("error").takeIf { !response.optBoolean("ok", false) }
    }

    /** Stop only the requested held contact; the native scheduler emits the matching UP. */
    fun macroStop(context: Context, trigger: MacroTrigger): String? {
        val response = request(context, "macroStop", JSONObject().put("triggerId", trigger.id))
        return response.optString("error").takeIf { !response.optBoolean("ok", false) }
    }

    /** Stop all Macro contacts and optionally release the shared engine when Sensitivity is OFF. */
    fun macroStopAll(context: Context, stopEngineWhenIdle: Boolean): String? {
        val stopped = request(context, "macroStopAll")
        if (!stopped.optBoolean("ok", false)) {
            return stopped.optString("error", "Native Macro STOP ALL gagal.")
        }
        if (stopEngineWhenIdle && !SensitivitySettingsStore.load(context).enabled) {
            return stop(context)
        }
        return null
    }

    /**
     * One native transport hosts three independently configured features.
     * Their ownership and persistence remain separate in TouchRuntimeSettings.
     */
    fun apply(context: Context, settings: TouchRuntimeSettings): String? {
        val normalized = settings.normalized()
        val configure = request(context, "configure", JSONObject().put("config", normalized.toJson()))
        if (!configure.optBoolean("ok", false)) return configure.optString("error", "Konfigurasi GS-Core Touch gagal")
        if (!normalized.engineRequired) {
            val stopped = request(context, "stop")
            return stopped.optString("error").takeIf { !stopped.optBoolean("ok", false) }
        }
        val started = request(context, "start")
        return if (started.optBoolean("ok", false)) null
        else started.optString("error", "GS-Core Touch Engine gagal diaktifkan")
    }

    fun status(context: Context): String = request(context, "ping").let { response ->
        if (!response.optBoolean("ok", false)) "ERROR: ${response.optString("error")}" else response.optJSONObject("value")?.toString() ?: "ERROR: Respons Sensitivity tidak valid"
    }

    fun stop(context: Context): String? {
        val response = request(context, "stop")
        return response.optString("error").takeIf { !response.optBoolean("ok", false) }
    }

    fun shutdown() = synchronized(lock) {
        try {
            if (process != null && writer != null && responses != null) {
                val id = ids.getAndIncrement()
                writer?.apply {
                    write(JSONObject().put("id", id).put("action", "shutdown").toString())
                    newLine()
                    flush()
                }
                responses?.poll(RESPONSE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            }
        } catch (_: Throwable) { }
        stopProcessLocked()
    }

    /** Drop stale remote handles after Shizuku Binder/permission loss. */
    fun invalidateSession() = synchronized(lock) {
        stopProcessLocked()
    }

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
