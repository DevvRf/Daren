package com.gamespace.app

import androidx.annotation.Keep
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Long-lived Shizuku app_process host. stdin/stdout are reserved exclusively for one-line JSON RPC;
 * diagnostics are written to stderr so they can never corrupt protocol responses.
 */
@Keep
object SensitivityShellMain {
    private const val CONFIG = "/data/local/tmp/com.gamespace.app/sens.json"
    private val running = AtomicBoolean(false)
    @Volatile private var engineThread: Thread? = null

    private fun stopEngine() {
        val thread = engineThread
        if (thread != null && thread.isAlive) {
            SensitivityNative.nativeStop()
            try {
                thread.join(2_000L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        running.set(false)
        engineThread = null
    }

    private fun loadNativeLibrary(args: Array<String>): Boolean {
        if (args.isEmpty()) {
            System.err.println("SENS_INIT_ERROR:Path library native tidak diberikan")
            return false
        }
        return try {
            val library = File(args[0]).canonicalFile
            val path = library.path
            require(
                (path.startsWith("/data/app/") || path.startsWith("/mnt/expand/")) &&
                    !path.contains("..") && path.contains("com.gamespace.app") && library.isFile
            ) { "Path library native tidak valid: $path" }
            System.load(path)
            true
        } catch (error: Throwable) {
            System.err.println("SENS_INIT_ERROR:${error.message ?: error.javaClass.simpleName}")
            false
        }
    }

    private fun handle(request: JSONObject): JSONObject {
        val id = request.optLong("id", -1L)
        return try {
            val action = request.optString("action")
            val value = when (action) {
                "ping" -> JSONObject()
                    .put("running", running.get())
                    .put("native", SensitivityNative.nativeStatus())
                    .put("nativeCode", SensitivityNative.nativeStatusCode())
                    .put("uid", android.os.Process.myUid())
                "configure" -> {
                    val config = request.optJSONObject("config")
                        ?: throw IllegalArgumentException("Konfigurasi Sensitivity kosong")
                    val bytes = config.toString().toByteArray(StandardCharsets.UTF_8)
                    require(bytes.size <= 4096) { "Konfigurasi Sensitivity terlalu besar" }
                    val target = File(CONFIG)
                    val parent = target.parentFile ?: throw IllegalStateException("Folder konfigurasi tidak valid")
                    require(parent.exists() || parent.mkdirs()) { "Folder konfigurasi tidak dapat dibuat" }
                    val temp = File(parent, target.name + ".tmp")
                    temp.writeBytes(bytes)
                    if (!temp.renameTo(target)) {
                        temp.delete()
                        throw IllegalStateException("Gagal menyimpan konfigurasi Sensitivity secara atomik")
                    }
                    JSONObject().put("saved", true)
                }
                "start" -> {
                    val existing = engineThread
                    if (existing == null || !existing.isAlive) {
                        // Clear a previous native failure code before a new start attempt;
                        // otherwise the polling loop could mistake the old failure for a new one.
                        SensitivityNative.nativePrepare()
                        running.set(true)
                        val thread = Thread({
                            try {
                                SensitivityNative.nativeRun(CONFIG)
                            } catch (error: Throwable) {
                                System.err.println("SENS_ENGINE_ERROR:${error.message ?: error.javaClass.simpleName}")
                            } finally {
                                running.set(false)
                            }
                        }, "GameSuite-SensitivityEngine").apply { isDaemon = true }
                        engineThread = thread
                        thread.start()

                        // Do not report ON until the native engine confirms that it has grabbed
                        // the physical touchscreen and prepared the virtual uinput device.
                        val deadline = System.nanoTime() + 2_500_000_000L
                        var nativeCode: Int
                        do {
                            nativeCode = SensitivityNative.nativeStatusCode()
                            if (nativeCode == 2) break
                            if (nativeCode < 0) throw IllegalStateException(SensitivityNative.nativeStatus())
                            if (!thread.isAlive) throw IllegalStateException(SensitivityNative.nativeStatus())
                            Thread.sleep(35L)
                        } while (System.nanoTime() < deadline)
                        nativeCode = SensitivityNative.nativeStatusCode()
                        if (nativeCode != 2) {
                            val detail = SensitivityNative.nativeStatus().ifBlank { "Mesin tidak mencapai status running" }
                            stopEngine()
                            throw IllegalStateException("Inisialisasi Sensitivity gagal: $detail")
                        }
                    }
                    JSONObject().put("started", true).put("native", SensitivityNative.nativeStatus())
                }
                "stop" -> {
                    stopEngine()
                    JSONObject().put("stopped", true)
                }
                "shutdown" -> {
                    stopEngine()
                    JSONObject().put("stopped", true).put("exit", true)
                }
                else -> throw IllegalArgumentException("Perintah Sensitivity tidak dikenal: $action")
            }
            JSONObject().put("id", id).put("ok", true).put("value", value).apply {
                if (action == "shutdown") put("exit", true)
            }
        } catch (error: Throwable) {
            JSONObject().put("id", id).put("ok", false)
                .put("error", error.message ?: error.javaClass.simpleName)
        }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        if (!loadNativeLibrary(args)) return
        val input = BufferedReader(InputStreamReader(System.`in`, StandardCharsets.UTF_8))
        val output = BufferedWriter(OutputStreamWriter(System.out, StandardCharsets.UTF_8))
        try {
            while (true) {
                val line = input.readLine() ?: break
                if (line.isBlank()) continue
                val response = try {
                    handle(JSONObject(line))
                } catch (error: Throwable) {
                    JSONObject().put("id", -1).put("ok", false)
                        .put("error", error.message ?: error.javaClass.simpleName)
                }
                output.write(response.toString())
                output.newLine()
                output.flush()
                if (response.optBoolean("exit", false)) break
            }
        } catch (error: Throwable) {
            System.err.println("SENS_RPC_ERROR:${error.message ?: error.javaClass.simpleName}")
        } finally {
            stopEngine()
            try { input.close() } catch (_: Throwable) { }
            try { output.flush() } catch (_: Throwable) { }
        }
    }
}
