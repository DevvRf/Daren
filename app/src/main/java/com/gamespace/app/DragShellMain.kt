package com.gamespace.app

import android.view.InputDevice
import androidx.annotation.Keep
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

/**
 * Dedicated Shizuku app_process host for Drag. This process loads its own JNI library and owns
 * its own native Drag engine and configuration, without sharing Sensitivity's native library.
 */
@Keep
object DragShellMain {
    private const val CONFIG = "/data/local/tmp/com.gamespace.app/drag.json"
    private const val SHELL_UID = 2000
    private const val ROOT_UID = 0
    private const val NATIVE_LIBRARY_NAME = "libgamesuite_drag.so"
    private const val NATIVE_LIBRARY_DIR = "/data/local/tmp/gamesuite_drag_"
    private val alive = AtomicBoolean(true)
    private val running = AtomicBoolean(false)
    @Volatile private var engineThread: Thread? = null

    private fun stopEngine() {
        val thread = engineThread
        if (thread != null && thread.isAlive) {
            DragNative.nativeStop()
            try {
                thread.join(2_500L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IllegalStateException("Menunggu Drag melepas touchscreen terinterupsi.")
            }
            if (thread.isAlive) {
                throw IllegalStateException("Engine Drag masih hidup dan belum mengonfirmasi pelepasan touchscreen; owner baru tidak akan dimulai.")
            }
        }
        running.set(false)
        engineThread = null
    }

    private fun loadNativeLibrary(args: Array<String>): Boolean {
        if (args.isEmpty()) {
            System.err.println("DRAG_INIT_ERROR:Path APK aplikasi tidak diberikan")
            return false
        }
        return try {
            val apk = File(args[0]).absoluteFile
            require(apk.isFile &&
                (apk.path.startsWith("/data/app/") || apk.path.startsWith("/mnt/expand/")) &&
                apk.path.contains("com.gamespace.app")) {
                "Path APK aplikasi tidak valid atau tidak dapat dibaca: ${apk.path}"
            }
            val supportedAbis = if (android.os.Process.is64Bit()) {
                android.os.Build.SUPPORTED_64_BIT_ABIS
            } else {
                android.os.Build.SUPPORTED_32_BIT_ABIS
            }
            require(supportedAbis.isNotEmpty()) { "ABI proses Drag app_process tidak dapat ditentukan" }

            val directory = File(NATIVE_LIBRARY_DIR + android.os.Process.myUid())
            require(directory.exists() || directory.mkdirs()) {
                "Folder ekstraksi native Drag tidak dapat dibuat: ${directory.path}"
            }
            require(directory.setReadable(true, true) && directory.setWritable(true, true) && directory.setExecutable(true, true)) {
                "Izin folder native Drag tidak dapat diatur"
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
            require(temporary.isFile && temporary.length() > 0L) { "Library native Drag hasil ekstraksi kosong" }
            require(temporary.setReadable(true, true)) { "Izin baca library Drag gagal diatur" }
            if (extracted.exists() && !extracted.delete()) {
                throw IllegalStateException("Library native Drag lama tidak dapat diganti")
            }
            require(temporary.renameTo(extracted)) { "Library native Drag tidak dapat dipindahkan" }
            System.err.println("DRAG_NATIVE_LIBRARY_READY:abi=$selectedAbi size=${extracted.length()}")
            System.load(extracted.absolutePath)
            DragNative.nativePrepare()
            true
        } catch (error: Throwable) {
            System.err.println("DRAG_INIT_ERROR:${error.message ?: error.javaClass.simpleName}")
            false
        }
    }

    private fun inputManagerProbe(): JSONObject {
        val result = JSONObject()
        return try {
            val deviceClass = Class.forName("android.view.InputDevice")
            val getIds = deviceClass.getMethod("getDeviceIds")
            val ids = getIds.invoke(null) as? IntArray ?: intArrayOf()
            val getDevice = deviceClass.getMethod("getDevice", Int::class.javaPrimitiveType!!)
            val devices = JSONArray()
            var touchscreenCount = 0
            ids.forEach { id ->
                val device = getDevice.invoke(null, id) ?: return@forEach
                val type = device.javaClass
                val name = runCatching { type.getMethod("getName").invoke(device) as? String }.getOrNull().orEmpty()
                val sources = runCatching { type.getMethod("getSources").invoke(device) as? Int ?: 0 }.getOrDefault(0)
                val supportsTouch = runCatching {
                    type.getMethod("supportsSource", Int::class.javaPrimitiveType!!)
                        .invoke(device, InputDevice.SOURCE_TOUCHSCREEN) as? Boolean
                }.getOrNull() ?: ((sources and InputDevice.SOURCE_TOUCHSCREEN) == InputDevice.SOURCE_TOUCHSCREEN)
                if (supportsTouch) touchscreenCount++
                devices.put(JSONObject().put("id", id).put("name", name.take(80)).put("touchscreen", supportsTouch))
            }
            result.put("reflection", "OK")
                .put("inputDeviceCount", ids.size)
                .put("touchscreenCount", touchscreenCount)
                .put("devices", devices)
        } catch (error: Throwable) {
            result.put("reflection", "UNAVAILABLE")
                .put("reflectionError", (error.cause?.message ?: error.message ?: error.javaClass.simpleName).take(240))
                .put("inputDeviceCount", 0)
                .put("touchscreenCount", 0)
        }
    }

    private fun readConfig(): JSONObject = try {
        if (File(CONFIG).isFile) JSONObject(File(CONFIG).readText(StandardCharsets.UTF_8))
        else JSONObject().put("version", 1).put("enabled", false)
    } catch (_: Throwable) { JSONObject().put("version", 1).put("enabled", false) }

    private fun writeConfig(config: JSONObject) {
        require(config.toString().toByteArray(StandardCharsets.UTF_8).size <= 4096) { "Konfigurasi Drag terlalu besar." }
        val target = File(CONFIG)
        val parent = target.parentFile ?: throw IllegalStateException("Direktori konfigurasi Drag tidak valid.")
        require(parent.exists() || parent.mkdirs()) { "Folder konfigurasi Drag tidak dapat dibuat." }
        val clean = JSONObject().apply {
            put("version", 1)
            put("enabled", config.optBoolean("enabled", false))
            put("strength", config.optInt("strength", 3).coerceIn(1, 100))
            put("sizeDp", config.optInt("sizeDp", 120).coerceIn(80, 500))
            put("sizePx", config.optDouble("sizePx", 120.0).coerceIn(20.0, 3000.0))
            put("opacity", config.optInt("opacity", 40).coerceIn(0, 100))
            put("x", config.optDouble("x", 0.5).coerceIn(0.001, 0.999))
            put("y", config.optDouble("y", 0.5).coerceIn(0.001, 0.999))
            put("screenW", config.optInt("screenW", 1080).coerceIn(1, 20000))
            put("screenH", config.optInt("screenH", 2400).coerceIn(1, 20000))
            put("rotation", config.optInt("rotation", 0).coerceIn(0, 3))
            put("density", config.optDouble("density", 1.0).coerceIn(0.5, 5.0))
        }
        val temp = File(parent, target.name + ".tmp")
        temp.writeText(clean.toString(), StandardCharsets.UTF_8)
        if (!temp.renameTo(target)) {
            temp.delete()
            throw IllegalStateException("Gagal mengganti konfigurasi Drag secara atomik.")
        }
    }

    private fun handle(request: JSONObject): JSONObject {
        val id = request.optLong("id", -1L)
        val callerUid = android.os.Process.myUid()
        if (callerUid != SHELL_UID && callerUid != ROOT_UID) {
            return JSONObject().put("id", id).put("ok", false)
                .put("error", "Drag membutuhkan proses Shizuku shell (UID 2000) atau root (UID 0); UID saat ini $callerUid.")
        }
        return try {
            val action = request.optString("action")
            val value = when (action) {
                "ping" -> inputManagerProbe()
                    .put("uid", android.os.Process.myUid())
                    .put("pid", android.os.Process.myPid())
                    .put("nativeLoaded", true)
                    .put("native", DragNative.nativeStatus())
                    .put("nativeCode", DragNative.nativeStatusCode())
                    .put("running", running.get())
                    .put("enabled", readConfig().optBoolean("enabled", false))
                "configure" -> {
                    val config = request.optJSONObject("config") ?: throw IllegalArgumentException("Konfigurasi Drag kosong.")
                    writeConfig(config)
                    JSONObject().put("saved", true).put("enabled", config.optBoolean("enabled", false))
                }
                "start" -> {
                    require(readConfig().optBoolean("enabled", false)) { "Drag belum diaktifkan pada konfigurasi runtime." }
                    val existing = engineThread
                    if (existing != null && existing.isAlive) {
                        require(DragNative.nativeStatusCode() == 2) {
                            "Engine Drag sebelumnya masih dalam proses berhenti; tunggu sampai touchscreen dilepas."
                        }
                    } else {
                        DragNative.nativePrepare()
                        running.set(true)
                        val thread = Thread({
                            try {
                                DragNative.nativeRun(CONFIG)
                            } catch (error: Throwable) {
                                System.err.println("DRAG_ENGINE_ERROR:${error.message ?: error.javaClass.simpleName}")
                            } finally {
                                running.set(false)
                            }
                        }, "GameSuite-Dedicated-DragEngine").apply { isDaemon = true }
                        engineThread = thread
                        thread.start()

                        val deadline = System.nanoTime() + 2_800_000_000L
                        var code: Int
                        do {
                            code = DragNative.nativeStatusCode()
                            if (code == 2) break
                            if (code < 0) throw IllegalStateException(DragNative.nativeStatus())
                            if (!thread.isAlive) throw IllegalStateException(DragNative.nativeStatus())
                            Thread.sleep(20L)
                        } while (System.nanoTime() < deadline)
                        code = DragNative.nativeStatusCode()
                        if (code != 2) {
                            val detail = DragNative.nativeStatus().ifBlank { "Engine Drag tidak mencapai status running" }
                            stopEngine()
                            throw IllegalStateException("Engine Drag gagal diaktifkan: $detail")
                        }
                    }
                    JSONObject().put("started", true).put("native", DragNative.nativeStatus())
                }
                "stop" -> {
                    writeConfig(JSONObject().put("enabled", false))
                    stopEngine()
                    JSONObject().put("stopped", true).put("native", DragNative.nativeStatus())
                }
                "status" -> inputManagerProbe()
                    .put("config", readConfig())
                    .put("native", DragNative.nativeStatus())
                    .put("nativeCode", DragNative.nativeStatusCode())
                    .put("running", running.get())
                "shutdown" -> {
                    writeConfig(JSONObject().put("enabled", false))
                    stopEngine()
                    alive.set(false)
                    JSONObject().put("stopped", true).put("exit", true)
                }
                else -> throw IllegalArgumentException("Perintah Drag tidak dikenal: $action")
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
            while (alive.get()) {
                val line = input.readLine() ?: break
                if (line.isBlank()) continue
                val response = try { handle(JSONObject(line)) } catch (error: Throwable) {
                    JSONObject().put("id", -1).put("ok", false).put("error", error.message ?: error.javaClass.simpleName)
                }
                output.write(response.toString())
                output.newLine()
                output.flush()
                if (response.optBoolean("exit", false)) break
            }
        } catch (error: Throwable) {
            System.err.println("DRAG_RPC_ERROR:${error.message ?: error.javaClass.simpleName}")
        } finally {
            runCatching { stopEngine() }.onFailure {
                System.err.println("DRAG_STOP_ERROR:${it.message ?: it.javaClass.simpleName}")
            }
            try { input.close() } catch (_: Throwable) { }
            try { output.flush() } catch (_: Throwable) { }
        }
    }
}
