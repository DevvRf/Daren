package com.gamespace.app

import android.content.Context
import android.graphics.Point
import android.view.WindowManager
import org.json.JSONArray
import org.json.JSONObject
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/** Nexus-owned Shizuku transport. It never calls the Macro client or engine. */
object NexusShizukuClient {
    private val lock = Any()
    private val ids = AtomicLong(1L)
    @Volatile private var process: Process? = null
    @Volatile private var writer: BufferedWriter? = null
    @Volatile private var responses: LinkedBlockingQueue<String>? = null
    @Volatile private var stderrTail: String = ""
    @Volatile private var appContext: Context? = null

    private val newProcessMethod by lazy {
        Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        ).apply { isAccessible = true }
    }

    fun ping(context: Context): String? {
        if (!ShizukuManager.hasBinder()) return "Shizuku belum berjalan."
        if (!ShizukuManager.hasPermission()) return "Izin Shizuku Game Suite belum diberikan."
        val response = request(context.applicationContext, "ping")
        if (!response.optBoolean("ok", false)) return response.optString("error", "Nexus engine tidak merespons.")
        val info = response.optJSONObject("value")
        return if (info != null && info.optInt("uid", -1) == 2000 && info.optString("engine") == "NEXUS") null
        else "Nexus membutuhkan Shizuku yang berjalan sebagai ADB shell (UID 2000)."
    }

    fun executeSequence(
        context: Context,
        template: NexusTemplate,
        isTargetForeground: () -> Boolean = { true }
    ): String? {
        if (!ShizukuManager.hasBinder()) return "Shizuku belum berjalan."
        if (!ShizukuManager.hasPermission()) return "Izin Shizuku Game Suite belum diberikan."
        val clean = template.sanitized()
        if (clean.targets.isEmpty()) return "Template Nexus belum memiliki Target."
        val size = screenSize(context)
        val targets = JSONArray()
        clean.targets.forEach { target ->
            targets.put(JSONObject().apply {
                put("x", (target.x * (size.x - 1).coerceAtLeast(1)).toInt().coerceIn(0, size.x - 1))
                put("y", (target.y * (size.y - 1).coerceAtLeast(1)).toInt().coerceIn(0, size.y - 1))
                put("delayBeforeMs", target.delayBeforeMs.coerceIn(0, NexusLimits.MAX_DELAY_MS))
                put("actionType", target.actionType)
                put("slideDurationMs", target.slideDurationMs)
                val distance = (target.slideDistanceDp * context.resources.displayMetrics.density).roundToInt()
                var endX = (target.x * (size.x - 1).coerceAtLeast(1)).toInt()
                var endY = (target.y * (size.y - 1).coerceAtLeast(1)).toInt()
                when (target.slideDirection) {
                    NexusTarget.DIRECTION_UP -> endY -= distance
                    NexusTarget.DIRECTION_DOWN -> endY += distance
                    NexusTarget.DIRECTION_LEFT -> endX -= distance
                    NexusTarget.DIRECTION_RIGHT -> endX += distance
                }
                put("endX", endX.coerceIn(0, size.x - 1))
                put("endY", endY.coerceIn(0, size.y - 1))
            })
        }
        val timeout = (clean.targets.sumOf { it.delayBeforeMs.toLong() } +
            clean.targets.sumOf { if (it.actionType == NexusTarget.ACTION_SLIDE) it.slideDurationMs.toLong() + 120L else NexusLimits.TAP_HOLD_MS + 100L } +
            15_000L).coerceIn(20_000L, 360_000L)
        val started = request(context.applicationContext, "sequence", JSONObject().put("targets", targets))
        if (!started.optBoolean("ok", false)) {
            return started.optString("error", "Nexus sequence gagal dimulai.")
        }
        val sequenceId = started.optJSONObject("value")?.optLong("sequenceId", -1L) ?: -1L
        if (sequenceId < 0L) return "Nexus tidak mengembalikan ID sequence yang valid."

        val deadline = android.os.SystemClock.elapsedRealtime() + timeout
        var lastForegroundCheck = 0L
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastForegroundCheck >= 500L) {
                lastForegroundCheck = now
                val stillOnTarget = runCatching { isTargetForeground() }.getOrDefault(false)
                if (!stillOnTarget) {
                    request(context.applicationContext, "cancel")
                    return "Nexus dihentikan karena Target Software tidak lagi berada di foreground."
                }
            }
            val statusResponse = request(context.applicationContext, "status")
            if (!statusResponse.optBoolean("ok", false)) {
                return statusResponse.optString("error", "Status Nexus tidak dapat dibaca.")
            }
            val state = statusResponse.optJSONObject("value")
                ?: return "Status sequence Nexus tidak valid."
            if (state.optLong("sequenceId", -2L) != sequenceId) {
                return "ID sequence Nexus berubah sebelum selesai."
            }
            if (!state.optBoolean("running", false) && state.optBoolean("finished", false)) {
                return if (state.isNull("error")) null
                else state.optString("error", "Sequence Nexus gagal.")
            }
            Thread.sleep(70L)
        }
        request(context.applicationContext, "cancel")
        return "Nexus timeout; sequence diminta berhenti."
    }

    private fun ensureProcess(context: Context): String? {
        if (process != null && writer != null && responses != null) return null
        stopProcessLocked()
        appContext = context.applicationContext
        if (!ShizukuManager.hasBinder()) return "ERROR: Shizuku belum berjalan."
        if (!ShizukuManager.hasPermission()) return "ERROR: Izin Shizuku Game Suite belum diberikan."
        return try {
            val apkPath = context.applicationContext.applicationInfo.sourceDir
            // NexusShellMain is a class in the stable Kotlin namespace, not the installed application ID.
            val command = "CLASSPATH=${shellQuote(apkPath)} exec /system/bin/app_process /system/bin com.gamespace.app.NexusShellMain"
            val started = newProcessMethod.invoke(
                null, arrayOf("sh", "-c", command), null, null
            ) as? Process ?: return "ERROR: Shizuku tidak mengembalikan proses Nexus."

            val queue = LinkedBlockingQueue<String>()
            process = started
            writer = BufferedWriter(OutputStreamWriter(started.outputStream, Charsets.UTF_8))
            responses = queue
            stderrTail = ""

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
                    .put("error", "Proses Nexus app_process berhenti.").toString())
            }, "GameSuite-Nexus-RPC-stdout").apply { isDaemon = true; start() }

            Thread({
                try {
                    BufferedReader(InputStreamReader(started.errorStream, Charsets.UTF_8)).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            stderrTail = line.take(300)
                        }
                    }
                } catch (_: Exception) { }
            }, "GameSuite-Nexus-RPC-stderr").apply { isDaemon = true; start() }
            null
        } catch (error: Throwable) {
            stopProcessLocked()
            "ERROR: Gagal menjalankan Nexus melalui Shizuku: ${error.cause?.message ?: error.message ?: error.javaClass.simpleName}"
        }
    }

    private fun request(
        context: Context,
        action: String,
        fields: JSONObject = JSONObject(),
        timeoutMs: Long = 12_000L
    ): JSONObject = synchronized(lock) {
        val startError = ensureProcess(context)
        if (startError != null) return@synchronized errorObject(startError)
        val id = ids.getAndIncrement()
        val payload = JSONObject(fields.toString()).put("id", id).put("action", action)
        try {
            val activeWriter = writer ?: return@synchronized errorObject("ERROR: Kanal Nexus belum siap.")
            val queue = responses ?: return@synchronized errorObject("ERROR: Respons Nexus belum siap.")
            activeWriter.write(payload.toString())
            activeWriter.newLine()
            activeWriter.flush()
            val line = queue.poll(timeoutMs, TimeUnit.MILLISECONDS)
            if (line == null) {
                val detail = stderrTail.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                stopProcessLocked()
                return@synchronized errorObject("ERROR: Nexus timeout setelah ${timeoutMs / 1000} detik$detail")
            }
            val response = JSONObject(line)
            if (response.optLong("id", -2L) != id) {
                stopProcessLocked()
                return@synchronized errorObject("ERROR: Respons RPC Nexus tidak sesuai urutan.")
            }
            response
        } catch (error: Throwable) {
            stopProcessLocked()
            errorObject("ERROR: ${error.message ?: "Koneksi Nexus terputus."}")
        }
    }

    fun cancel(context: Context): String? {
        val response = request(context.applicationContext, "cancel")
        return if (response.optBoolean("ok", false)) null
        else response.optString("error", "Nexus tidak dapat dibatalkan.")
    }

    fun stop() {
        val context = appContext
        if (context != null && process != null) {
            runCatching { request(context, "cancel") }
            val deadline = android.os.SystemClock.elapsedRealtime() + 5_000L
            while (android.os.SystemClock.elapsedRealtime() < deadline && process != null) {
                val state = runCatching { request(context, "status").optJSONObject("value") }.getOrNull()
                if (state == null || !state.optBoolean("running", false)) break
                try { Thread.sleep(35L) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); break }
            }
            runCatching { request(context, "shutdown") }
        }
        synchronized(lock) { stopProcessLocked() }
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

    private fun errorObject(message: String) = JSONObject().put("ok", false).put("error", message)

    private fun stopProcessLocked() {
        try { writer?.close() } catch (_: Exception) { }
        try { process?.destroy() } catch (_: Exception) { }
        writer = null
        responses = null
        process = null
    }

    private fun shellQuote(value: String) = "'" + value.replace("'", "'\\''") + "'"
}
