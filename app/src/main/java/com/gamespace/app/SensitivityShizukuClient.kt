package com.gamespace.app

import android.content.Context
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Process as AndroidProcess
import org.json.JSONObject
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicLong

/** Shizuku newProcess() Reflection client using a tokenized LocalSocket and peer credentials. */
object SensitivityShizukuClient {
    private const val TIMEOUT_MS = 5000
    private val lock = Any()
    private val ids = AtomicLong(1)
    @Volatile private var process: java.lang.Process? = null
    @Volatile private var socket: LocalSocket? = null
    @Volatile private var writer: BufferedWriter? = null
    @Volatile private var reader: BufferedReader? = null
    private val newProcessMethod by lazy {
        Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java).apply { isAccessible = true }
    }

    private fun ensureProcess(context: Context): String? {
        if (process != null && socket?.isConnected == true && writer != null && reader != null) return null
        stopLocked()
        if (!ShizukuManager.hasBinder()) return "Shizuku belum berjalan."
        if (!ShizukuManager.hasPermission()) return "Izin Shizuku belum diberikan ke Game Suite."
        return try {
            val app = context.applicationContext
            val apk = app.applicationInfo.sourceDir
            val lib = app.applicationInfo.nativeLibraryDir + "/libgamesuite_sensitivity.so"
            val nonce = ByteArray(18).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            val socketName = "gs_sensitivity_${AndroidProcess.myPid()}_$nonce"
            val token = ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            val command = "CLASSPATH=${quote(apk)} exec /system/bin/app_process /system/bin com.gamespace.app.SensitivityShellMain ${quote(lib)} ${quote(socketName)} ${quote(token)} ${AndroidProcess.myUid()}"
            val started = newProcessMethod.invoke(null, arrayOf("sh", "-c", command), null, null) as? Process
                ?: return "Shizuku gagal membuat proses Sensitivity."
            process = started
            Thread({ try { started.inputStream.use { stream -> val b=ByteArray(512); while(stream.read(b)>=0){} } } catch (_:Throwable){} }, "GS-Sensitivity-stdout").apply { isDaemon=true; start() }
            Thread({ try { started.errorStream.use { stream -> val b=ByteArray(512); while(stream.read(b)>=0){} } } catch (_:Throwable){} }, "GS-Sensitivity-stderr").apply { isDaemon=true; start() }

            var connected: LocalSocket? = null
            var lastError: Throwable? = null
            for (attempt in 0 until 40) {
                try {
                    val candidate = LocalSocket()
                    candidate.connect(LocalSocketAddress(socketName, LocalSocketAddress.Namespace.ABSTRACT), 250)
                    val remoteUid = candidate.peerCredentials.uid
                    if (remoteUid != 2000) {
                        candidate.close()
                        throw SecurityException("Sensitivity process bukan ADB shell (UID $remoteUid)")
                    }
                    connected = candidate
                    break
                } catch (t: Throwable) {
                    lastError = t
                    if (attempt < 39) try { Thread.sleep(100) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
                }
            }
            val activeSocket = connected ?: throw IllegalStateException("LocalSocket Sensitivity gagal tersambung: ${lastError?.message ?: "timeout"}")
            activeSocket.soTimeout = TIMEOUT_MS
            socket = activeSocket
            writer = BufferedWriter(OutputStreamWriter(activeSocket.outputStream, Charsets.UTF_8))
            reader = BufferedReader(InputStreamReader(activeSocket.inputStream, Charsets.UTF_8))
            writer?.apply { write(token); newLine(); flush() }
            null
        } catch (t: Throwable) {
            stopLocked()
            "Gagal menjalankan Sensitivity: ${t.cause?.message ?: t.message ?: t.javaClass.simpleName}"
        }
    }

    private fun request(context: Context, action: String, fields: JSONObject = JSONObject()): JSONObject = synchronized(lock) {
        ensureProcess(context)?.let { return@synchronized error(it) }
        val id = ids.getAndIncrement()
        try {
            val w = writer ?: return@synchronized error("Kanal Sensitivity belum siap")
            val r = reader ?: return@synchronized error("Kanal respons Sensitivity belum siap")
            w.write(JSONObject(fields.toString()).put("id", id).put("action", action).toString())
            w.newLine(); w.flush()
            val line = r.readLine() ?: run { stopLocked(); return@synchronized error("Koneksi LocalSocket Sensitivity terputus") }
            val response = JSONObject(line)
            if (response.optLong("id", -1) != id) { stopLocked(); return@synchronized error("Respons Sensitivity tidak cocok") }
            if (!response.optBoolean("ok", false)) error(response.optString("error", "Operasi Sensitivity gagal"))
            else response.optJSONObject("value") ?: JSONObject()
        } catch (t: Throwable) {
            stopLocked(); error(t.message ?: "Koneksi Sensitivity terputus")
        }
    }

    fun apply(context: Context, settings: SensitivitySettings): String? {
        if (!settings.enabled && process == null) return null
        val saved = request(context, "configure", JSONObject().put("config", settings.normalized().toJson()))
        if (saved.has("error")) return saved.optString("error")
        val result = if (settings.enabled) request(context, "start") else request(context, "stop")
        return result.optString("error").takeIf { result.has("error") }
    }
    fun status(context: Context): String = request(context, "ping").let { it.optString("error").ifBlank { it.toString() } }
    fun stop(context: Context) { request(context, "stop") }
    fun shutdown() = synchronized(lock) {
        try {
            if (writer != null) {
                val id = ids.getAndIncrement()
                writer?.apply { write(JSONObject().put("id", id).put("action", "shutdown").toString()); newLine(); flush() }
                reader?.readLine()
            }
        } catch (_: Throwable) { }
        stopLocked()
    }
    private fun stopLocked() {
        try { writer?.close() } catch (_: Throwable) { }
        try { reader?.close() } catch (_: Throwable) { }
        try { socket?.close() } catch (_: Throwable) { }
        try { process?.destroy() } catch (_: Throwable) { }
        writer = null; reader = null; socket = null; process = null
    }
    private fun error(message: String) = JSONObject().put("error", message)
    private fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"
}
