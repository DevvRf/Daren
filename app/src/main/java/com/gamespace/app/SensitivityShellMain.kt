package com.gamespace.app

import androidx.annotation.Keep
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.zip.ZipFile
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Long-lived Shizuku app_process host. stdin/stdout are reserved exclusively for one-line JSON RPC;
 * diagnostics are written to stderr so they can never corrupt protocol responses.
 */
@Keep
object SensitivityShellMain {
    private const val DEFAULT_CONFIG = "/data/local/tmp/com.cubecore.dr/gscore_touch.json"
    private val allowedPackages = setOf("com.cubecore.dr", "com.cubecore.dr.developer")
    @Volatile private var configPath = DEFAULT_CONFIG
    private val running = AtomicBoolean(false)
    @Volatile private var engineThread: Thread? = null

    private fun stopEngine() {
        val thread = engineThread
        if (thread != null && thread.isAlive) {
            SensitivityNative.nativeStop()
            try {
                thread.join(2_500L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IllegalStateException("Menunggu Sensitivity melepas touchscreen terinterupsi.")
            }
            if (thread.isAlive) {
                throw IllegalStateException("Engine Sensitivity masih hidup dan belum mengonfirmasi pelepasan touchscreen; owner baru tidak akan dimulai.")
            }
        }
        running.set(false)
        engineThread = null
    }

    private const val NATIVE_LIBRARY_NAME = "libgscore_touch.so"
    private const val NATIVE_LIBRARY_DIR = "/data/local/tmp/gscore_touch_"

    /**
     * Android can keep native .so files inside the APK when extractNativeLibs is disabled.
     * The Shizuku app_process runs as shell/root, outside the app's nativeLibraryDir contract,
     * so nativeLibraryDir may exist while the .so file itself does not. Extract the correct ABI
     * directly from the installed APK into shell-accessible /data/local/tmp before System.load.
     */
    private fun loadNativeLibrary(args: Array<String>): Boolean {
        if (args.isEmpty()) {
            System.err.println("SENS_INIT_ERROR:Path APK aplikasi tidak diberikan")
            return false
        }
        return try {
            val packageName = args.getOrNull(1)
            require(packageName != null && packageName in allowedPackages) { "Application ID CubeReactor tidak valid untuk proses Sensitivity" }
            val apk = File(args[0]).absoluteFile
            val canonicalPath = apk.canonicalPath
            require(
                apk.isFile &&
                    (canonicalPath.startsWith("/data/app/") || canonicalPath.startsWith("/mnt/expand/")) &&
                    canonicalPath.contains("/${packageName}-")
            ) {
                "Path APK aplikasi tidak valid atau tidak dapat dibaca: $canonicalPath"
            }

            val supportedAbis = if (android.os.Process.is64Bit()) {
                android.os.Build.SUPPORTED_64_BIT_ABIS
            } else {
                android.os.Build.SUPPORTED_32_BIT_ABIS
            }
            require(supportedAbis.isNotEmpty()) { "ABI proses app_process tidak dapat ditentukan" }

            // Keep root and shell sessions in separate owner-controlled directories.
            val directory = File(NATIVE_LIBRARY_DIR + android.os.Process.myUid())
            require(directory.exists() || directory.mkdirs()) {
                "Folder ekstraksi native tidak dapat dibuat: ${directory.path}"
            }
            require(directory.setReadable(true, true) && directory.setWritable(true, true) && directory.setExecutable(true, true)) {
                "Izin folder ekstraksi native tidak dapat diatur: ${directory.path}"
            }

            val extracted = File(directory, NATIVE_LIBRARY_NAME)
            val temporary = File(directory, "$NATIVE_LIBRARY_NAME.${android.os.Process.myPid()}.tmp")
            if (temporary.exists()) temporary.delete()

            var selectedAbi: String? = null
            ZipFile(apk).use { archive ->
                var selectedEntry: java.util.zip.ZipEntry? = null
                for (abi in supportedAbis) {
                    val entry = archive.getEntry("lib/$abi/$NATIVE_LIBRARY_NAME")
                    if (entry != null && !entry.isDirectory) {
                        selectedAbi = abi
                        selectedEntry = entry
                        break
                    }
                }
                val entry = selectedEntry ?: throw IllegalStateException(
                    "APK tidak memuat $NATIVE_LIBRARY_NAME untuk ABI proses (${supportedAbis.joinToString()})"
                )
                archive.getInputStream(entry).use { input ->
                    temporary.outputStream().use { output ->
                        input.copyTo(output)
                        output.fd.sync()
                    }
                }
            }

            require(temporary.isFile && temporary.length() > 0L) {
                "Ekstraksi native gagal atau menghasilkan file kosong"
            }
            require(temporary.setReadable(true, true)) {
                "Izin baca library native hasil ekstraksi gagal diatur"
            }
            if (extracted.exists() && !extracted.delete()) {
                throw IllegalStateException("Library native lama tidak dapat diganti: ${extracted.path}")
            }
            require(temporary.renameTo(extracted)) {
                "Library native hasil ekstraksi tidak dapat dipindahkan ke lokasi final"
            }
            require(extracted.isFile && extracted.length() > 0L) {
                "Library native hasil ekstraksi tidak valid"
            }

            System.err.println("SENS_NATIVE_LIBRARY_READY:abi=$selectedAbi size=${extracted.length()}")
            System.load(extracted.absolutePath)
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
                    val target = File(configPath)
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
                    if (existing != null && existing.isAlive) {
                        require(SensitivityNative.nativeStatusCode() == 2) {
                            "Engine Sensitivity sebelumnya masih dalam proses berhenti; tunggu sampai touchscreen dilepas."
                        }
                    } else {
                        // Clear a previous native failure code before a new start attempt;
                        // otherwise the polling loop could mistake the old failure for a new one.
                        SensitivityNative.nativePrepare()
                        running.set(true)
                        val thread = Thread({
                            try {
                                SensitivityNative.nativeRun(configPath)
                            } catch (error: Throwable) {
                                System.err.println("SENS_ENGINE_ERROR:${error.message ?: error.javaClass.simpleName}")
                            } finally {
                                running.set(false)
                            }
                        }, "GS-Core-TouchEngine").apply { isDaemon = true }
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
        val packageName = args.getOrNull(1)
        if (packageName == null || packageName !in allowedPackages) {
            System.err.println("SENS_INIT_ERROR:Application ID CubeReactor tidak valid")
            return
        }
        configPath = "/data/local/tmp/$packageName/gscore_touch.json"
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
            runCatching { stopEngine() }.onFailure {
                System.err.println("SENS_STOP_ERROR:${it.message ?: it.javaClass.simpleName}")
            }
            try { input.close() } catch (_: Throwable) { }
            try { output.flush() } catch (_: Throwable) { }
        }
    }
}
