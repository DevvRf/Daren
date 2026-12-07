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

/**
 * Persistent app_process RPC host for the Drag zone. Reflection is used to inspect Android's
 * InputManager/touchscreen devices, while the single shared native touch owner performs event
 * forwarding so Drag and Sensitivity never compete for EVIOCGRAB.
 */
@Keep
object DragShellMain {
    private const val CONFIG = "/data/local/tmp/com.gamespace.app/drag.json"
    private const val SHELL_UID = 2000
    private val alive = AtomicBoolean(true)

    private fun inputManagerProbe(): JSONObject {
        val result = JSONObject()
        return try {
            // InputDevice enumeration is public on Android. Reflect it deliberately so this
            // shell app_process does not depend on hidden InputManager.getInstance() access.
            val deviceClass = Class.forName("android.view.InputDevice")
            val getIds = deviceClass.getMethod("getDeviceIds")
            val ids = getIds.invoke(null) as? IntArray ?: intArrayOf()
            val getDevice = deviceClass.getMethod("getDevice", Int::class.javaPrimitiveType!!)
            val devices = JSONArray()
            var touchCount = 0
            ids.forEach { id ->
                val device = getDevice.invoke(null, id) ?: return@forEach
                val type = device.javaClass
                val name = runCatching { type.getMethod("getName").invoke(device) as? String }.getOrNull().orEmpty()
                val sources = runCatching { type.getMethod("getSources").invoke(device) as? Int ?: 0 }.getOrDefault(0)
                val supportsTouch = runCatching {
                    type.getMethod("supportsSource", Int::class.javaPrimitiveType!!)
                        .invoke(device, InputDevice.SOURCE_TOUCHSCREEN) as? Boolean
                }.getOrNull() ?: ((sources and InputDevice.SOURCE_TOUCHSCREEN) == InputDevice.SOURCE_TOUCHSCREEN)
                if (supportsTouch) touchCount++
                devices.put(JSONObject().put("id", id).put("name", name.take(80)).put("touchscreen", supportsTouch))
            }
            result.put("reflection", "OK")
                .put("inputDeviceCount", ids.size)
                .put("touchscreenCount", touchCount)
                .put("devices", devices)
        } catch (error: Throwable) {
            result.put("reflection", "UNAVAILABLE")
                .put("reflectionError", (error.cause?.message ?: error.message ?: error.javaClass.simpleName).take(240))
                .put("inputDeviceCount", 0)
                .put("touchscreenCount", 0)
        }
    }

    private fun readConfig(): JSONObject = try {
        if (File(CONFIG).isFile) JSONObject(File(CONFIG).readText(StandardCharsets.UTF_8)) else JSONObject().put("enabled", false)
    } catch (_: Throwable) { JSONObject().put("enabled", false) }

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
            put("x", config.optDouble("x", 0.5).coerceIn(0.02, 0.98))
            put("y", config.optDouble("y", 0.5).coerceIn(0.02, 0.98))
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
        if (android.os.Process.myUid() != SHELL_UID) {
            return JSONObject().put("id", id).put("ok", false)
                .put("error", "Drag membutuhkan Shizuku ADB shell UID 2000; UID saat ini ${android.os.Process.myUid()}.")
        }
        return try {
            val value = when (request.optString("action")) {
                "ping" -> inputManagerProbe().put("uid", android.os.Process.myUid())
                    .put("pid", android.os.Process.myPid())
                    .put("enabled", readConfig().optBoolean("enabled", false))
                "configure" -> {
                    val config = request.optJSONObject("config") ?: throw IllegalArgumentException("Konfigurasi Drag kosong.")
                    writeConfig(config)
                    JSONObject().put("saved", true).put("enabled", config.optBoolean("enabled", false))
                }
                "status" -> inputManagerProbe().put("config", readConfig())
                "stop" -> {
                    writeConfig(JSONObject().put("enabled", false))
                    JSONObject().put("stopped", true)
                }
                "shutdown" -> {
                    alive.set(false)
                    JSONObject().put("stopped", true).put("exit", true)
                }
                else -> throw IllegalArgumentException("Perintah Drag tidak dikenal: ${request.optString("action")}")
            }
            JSONObject().put("id", id).put("ok", true).put("value", value).apply {
                if (request.optString("action") == "shutdown") put("exit", true)
            }
        } catch (error: Throwable) {
            JSONObject().put("id", id).put("ok", false)
                .put("error", error.message ?: error.javaClass.simpleName)
        }
    }

    @JvmStatic
    fun main(args: Array<String>) {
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
            try { input.close() } catch (_: Throwable) { }
            try { output.flush() } catch (_: Throwable) { }
        }
    }
}
