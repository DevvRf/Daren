package com.gamespace.app

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.graphics.Point
import android.os.IBinder
import rikka.shizuku.Shizuku
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Binds the Macro UserService through Shizuku; no Accessibility or root fallback is used. */
object MacroShizukuClient {
    private val lock = Any()
    @Volatile private var remote: IMacroRemote? = null
    @Volatile private var args: Shizuku.UserServiceArgs? = null
    @Volatile private var connection: ServiceConnection? = null
    @Volatile private var pendingLatch: CountDownLatch? = null
    @Volatile private var binding = false

    private fun aliveRemote(): IMacroRemote? {
        val r = remote ?: return null
        return if (r.asBinder().pingBinder()) r else { remote = null; null }
    }

    private fun getRemote(context: Context, timeoutMs: Long = 7_000L): IMacroRemote? {
        if (!ShizukuManager.hasPermission()) return null
        if (Shizuku.isPreV11()) return null
        aliveRemote()?.let { return it }
        val latch: CountDownLatch
        synchronized(lock) {
            aliveRemote()?.let { return it }
            if (!binding) {
                binding = true
                latch = CountDownLatch(1)
                pendingLatch = latch
                val userServiceArgs = Shizuku.UserServiceArgs(
                    ComponentName(context.applicationContext, MacroUserService::class.java)
                ).processNameSuffix("macro").tag("gamesuite-macro-user-service").version(2).daemon(false)
                val serviceConnection = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                        synchronized(lock) {
                            remote = service?.let { IMacroRemote.Stub.asInterface(it) }
                            binding = false
                            pendingLatch?.countDown()
                        }
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {
                        synchronized(lock) {
                            remote = null
                            binding = false
                            pendingLatch?.countDown()
                        }
                    }
                }
                args = userServiceArgs
                connection = serviceConnection
                try {
                    Shizuku.bindUserService(userServiceArgs, serviceConnection)
                } catch (_: Throwable) {
                    binding = false
                    pendingLatch?.countDown()
                    remote = null
                }
            } else {
                latch = pendingLatch ?: CountDownLatch(1).also { pendingLatch = it }
            }
        }
        try { latch.await(timeoutMs, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        val result = aliveRemote()
        if (result == null) {
            synchronized(lock) { if (pendingLatch === latch) binding = false }
        }
        return result
    }

    fun runtimeInfo(context: Context): String {
        val service = getRemote(context) ?: return permissionOrBindError()
        return try { service.getRuntimeInfo() } catch (error: Throwable) { "ERROR: ${error.message ?: "Shizuku UserService tidak merespons"}" }
    }

    fun discoverTouchDevices(context: Context): Pair<List<MacroTouchDevice>, String?> {
        val service = getRemote(context) ?: return emptyList<MacroTouchDevice>() to permissionOrBindError()
        return try {
            val response = org.json.JSONObject(service.discoverTouchDevices())
            val array = response.optJSONArray("devices") ?: org.json.JSONArray()
            val devices = (0 until array.length()).mapNotNull { index ->
                try { MacroTouchDevice.fromJson(array.getJSONObject(index)) } catch (_: Exception) { null }
            }
            devices to if (devices.isEmpty()) response.optString("error", "Touchscreen tidak ditemukan.") else null
        } catch (error: Throwable) {
            emptyList<MacroTouchDevice>() to (error.message ?: "Gagal memeriksa touchscreen.")
        }
    }

    fun startRecording(context: Context, device: MacroTouchDevice): String {
        val service = getRemote(context) ?: return permissionOrBindError()
        return try {
            service.startRecording(device.path, device.minX, device.maxX, device.minY, device.maxY)
        } catch (error: Throwable) { "ERROR: ${error.message ?: "Gagal memulai perekaman"}" }
    }

    fun consumeRecordingCommand(context: Context): Int {
        val service = getRemote(context) ?: return 0
        return try { service.consumeRecordingCommand() } catch (_: Throwable) { 0 }
    }

    fun stopRecording(context: Context): String {
        val service = getRemote(context) ?: return permissionOrBindError()
        return try { service.stopRecording() } catch (error: Throwable) { "ERROR: ${error.message ?: "Gagal menghentikan perekaman"}" }
    }

    fun startPlayback(context: Context, macro: SavedMacro, settings: MacroPlaybackSettings): String {
        val service = getRemote(context) ?: return permissionOrBindError()
        val size = Point()
        try {
            val manager = context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
            @Suppress("DEPRECATION")
            manager.defaultDisplay.getRealSize(size)
        } catch (_: Exception) {
            size.x = context.resources.displayMetrics.widthPixels
            size.y = context.resources.displayMetrics.heightPixels
        }
        return try {
            service.startPlayback(
                macro.payload,
                size.x.coerceAtLeast(1),
                size.y.coerceAtLeast(1),
                settings.speed,
                settings.repeatCount,
                settings.loopDelayMs
            )
        } catch (error: Throwable) { "ERROR: ${error.message ?: "Gagal menjalankan Macro"}" }
    }

    fun pausePlayback(context: Context): String? {
        val service = getRemote(context) ?: return permissionOrBindError()
        return try {
            if (!service.isPlaying()) return "Tidak ada Macro yang sedang berjalan."
            if (service.isPaused()) return "Macro sudah dijeda."
            service.pausePlayback()
            null
        } catch (error: Throwable) { error.message ?: "Gagal menjeda Macro" }
    }

    fun resumePlayback(context: Context): String? {
        val service = getRemote(context) ?: return permissionOrBindError()
        return try {
            if (!service.isPlaying()) return "Tidak ada Macro yang sedang berjalan."
            if (!service.isPaused()) return "Macro tidak sedang dijeda."
            service.resumePlayback()
            null
        } catch (error: Throwable) { error.message ?: "Gagal melanjutkan Macro" }
    }

    fun stopPlayback(context: Context): String? {
        val service = getRemote(context) ?: return permissionOrBindError()
        return try { service.stopPlayback(); null } catch (error: Throwable) { error.message ?: "Gagal menghentikan Macro" }
    }

    fun isRecording(context: Context): Boolean = try { getRemote(context, 900L)?.isRecording() == true } catch (_: Exception) { false }
    fun isPlaying(context: Context): Boolean = try { getRemote(context, 900L)?.isPlaying() == true } catch (_: Exception) { false }
    fun isPaused(context: Context): Boolean = try { getRemote(context, 900L)?.isPaused() == true } catch (_: Exception) { false }
    fun lastPlaybackError(context: Context): String = try { getRemote(context, 900L)?.getLastPlaybackError().orEmpty() } catch (_: Exception) { "" }

    fun shutdown() {
        val oldArgs = args
        val oldConnection = connection
        remote = null
        args = null
        connection = null
        pendingLatch = null
        binding = false
        if (oldArgs != null && oldConnection != null && ShizukuManager.hasPermission()) {
            try { Shizuku.unbindUserService(oldArgs, oldConnection, true) } catch (_: Throwable) { }
        }
    }

    private fun permissionOrBindError(): String = when {
        !ShizukuManager.hasBinder() -> "ERROR: Shizuku belum berjalan."
        !ShizukuManager.hasPermission() -> {
            val detail = ShizukuManager.permissionErrorDetail()
            if (detail != null) {
                "ERROR: Gagal membaca izin Shizuku ($detail). Tekan CHECK lagi atau restart Shizuku."
            } else {
                ShizukuManager.requestPermission()
                "ERROR: Izin Shizuku untuk Game Suite belum diberikan. Dialog izin diminta ulang; kalau tidak muncul, cek Shizuku > Authorized apps."
            }
        }
        Shizuku.isPreV11() -> "ERROR: UserService membutuhkan Shizuku API v11 atau lebih baru."
        else -> "ERROR: Gagal menghubungkan Shizuku Macro UserService (timeout bind). Coba lagi."
    }
}
