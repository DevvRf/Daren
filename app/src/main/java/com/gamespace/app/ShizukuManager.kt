package com.gamespace.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import rikka.shizuku.Shizuku
import java.io.ByteArrayOutputStream
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Shizuku sederhana: cukup aktifkan Shizuku, beri izin Game Suite, selesai.
 *
 * Tidak ada UserService / AIDL / proses terpisah. Perintah shell dijalankan langsung lewat
 * proses remote Shizuku (Shizuku.newProcess), yang berjalan dengan hak shell (adb) atau root.
 * READY berarti: Binder Shizuku hidup DAN izin Game Suite sudah diberikan.
 */
object ShizukuManager {

    enum class ConnectionState {
        NOT_INSTALLED,
        NOT_RUNNING,
        PERMISSION_REQUIRED,
        CONNECTING,
        READY,
        ERROR
    }

    data class ConnectionStatus(
        val state: ConnectionState,
        val message: String,
        val serviceUid: Int? = null
    )

    private const val REQUEST_CODE = 9100
    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val EXEC_TIMEOUT_MS = 5_000L
    private const val EXEC_OUTPUT_LIMIT_BYTES = 64 * 1024

    @Volatile private var appContext: Context? = null
    @Volatile private var bindError: String? = null
    @Volatile private var listenersRegistered = false

    private val listeners = CopyOnWriteArraySet<(ConnectionStatus) -> Unit>()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var currentStatus = ConnectionStatus(
        ConnectionState.NOT_RUNNING,
        "Shizuku belum berjalan."
    )

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        bindError = null
        appContext?.let { refreshStatus(it) }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        bindError = null
        publishStatus(ConnectionState.NOT_RUNNING, "Shizuku berhenti atau Binder terputus.")
    }

    /** Dipanggil sekali dari GameSuiteApplication; aman dipanggil berulang. */
    fun initialize(context: Context) {
        appContext = context.applicationContext
        synchronized(this) {
            if (!listenersRegistered) {
                listenersRegistered = true
                try {
                    Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
                    Shizuku.addBinderDeadListener(binderDeadListener)
                } catch (e: Exception) {
                    listenersRegistered = false
                    bindError = e.message ?: e.javaClass.simpleName
                }
            }
        }
        refreshStatus(context.applicationContext)
    }

    fun addStatusListener(listener: (ConnectionStatus) -> Unit) {
        listeners.add(listener)
        mainHandler.post {
            if (listeners.contains(listener)) listener(currentStatus)
        }
    }

    fun removeStatusListener(listener: (ConnectionStatus) -> Unit) {
        listeners.remove(listener)
    }

    fun isShizukuInstalled(): Boolean {
        if (hasBinder()) return true
        val context = appContext ?: return false
        return try {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                context.packageManager.getPackageInfo(
                    SHIZUKU_PACKAGE,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openShizukuApp(context: Context): Boolean {
        return try {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
                ?: return false
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun hasBinder(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Exception) {
        false
    }

    @Volatile private var lastPermissionError: String? = null

    fun hasPermission(): Boolean {
        if (!hasBinder()) return false
        repeat(2) {
            try {
                val granted = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
                lastPermissionError = null
                return granted
            } catch (e: Throwable) {
                lastPermissionError = "${e.javaClass.simpleName}: ${e.message}"
            }
        }
        return false
    }

    fun permissionErrorDetail(): String? = lastPermissionError

    fun requestPermission() {
        if (!hasBinder()) {
            appContext?.let { refreshStatus(it) }
            return
        }
        if (!hasPermission()) {
            try {
                Shizuku.requestPermission(REQUEST_CODE)
            } catch (e: Exception) {
                bindError = e.message ?: e.javaClass.simpleName
                publishStatus(ConnectionState.ERROR, "Gagal meminta izin Shizuku: $bindError")
            }
        } else {
            appContext?.let { refreshStatus(it) }
        }
    }

    fun addPermissionResultListener(listener: Shizuku.OnRequestPermissionResultListener) {
        Shizuku.addRequestPermissionResultListener(listener)
    }

    fun removePermissionResultListener(listener: Shizuku.OnRequestPermissionResultListener) {
        Shizuku.removeRequestPermissionResultListener(listener)
    }

    /** Menghitung status terkini dari kondisi Shizuku dan izin. Parameter autoBind dipertahankan demi kompatibilitas. */
    @Suppress("UNUSED_PARAMETER")
    fun refreshStatus(context: Context? = null, autoBind: Boolean = true): ConnectionStatus {
        if (context != null) appContext = context.applicationContext
        when {
            !isShizukuInstalled() ->
                publishStatus(ConnectionState.NOT_INSTALLED, "Shizuku belum terpasang.")
            !hasBinder() ->
                publishStatus(ConnectionState.NOT_RUNNING, "Shizuku terpasang tetapi belum berjalan.")
            !hasPermission() ->
                publishStatus(ConnectionState.PERMISSION_REQUIRED, "Shizuku aktif, tetapi izin Game Suite belum diberikan.")
            else ->
                publishStatus(ConnectionState.READY, "Shizuku aktif dan izin Game Suite sudah diberikan.")
        }
        return currentStatus
    }

    /** Kompatibilitas: dulu mengikat UserService, sekarang cukup menyegarkan status. */
    fun ensureServiceBound(context: Context) {
        refreshStatus(context.applicationContext)
    }

    /** Kompatibilitas: dulu mengikat ulang UserService, sekarang menyegarkan status. */
    fun rebindUserService(context: Context) {
        bindError = null
        refreshStatus(context.applicationContext)
    }

    fun unbindService() {
        appContext?.let { refreshStatus(it) }
    }

    fun isServiceReady(): Boolean = hasPermission()

    fun lastBindError(): String? = bindError

    /** Harus dipanggil dari worker thread, bukan UI thread. */
    fun awaitServiceReady(timeoutMs: Long = 6_000L): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (isServiceReady()) return true
            val remaining = deadline - SystemClock.elapsedRealtime()
            try {
                Thread.sleep(minOf(100L, remaining.coerceAtLeast(1L)))
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return isServiceReady()
    }

    @Suppress("UNUSED_PARAMETER")
    fun execWhenReady(context: Context, command: String, timeoutMs: Long = 7_000L): String? {
        if (!awaitServiceReady(minOf(timeoutMs, 2_500L))) {
            bindError = if (isShizukuInstalled()) {
                "Izin Shizuku belum diberikan ke Game Suite, atau Shizuku belum berjalan."
            } else {
                "Shizuku belum terpasang."
            }
            return null
        }
        return exec(command)
    }

    private val newProcessMethod by lazy {
        // Shizuku API 13 menyembunyikan newProcess (private) tetapi masih ada dan berfungsi.
        Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        ).apply { isAccessible = true }
    }

    /**
     * Menjalankan [command] dengan hak Shizuku (shell/root). Mengembalikan output jika exit 0,
     * "ERROR: ..." jika gagal/timeout, atau null kalau Shizuku tidak siap. Jangan panggil dari UI thread.
     */
    fun exec(command: String): String? {
        if (command.isBlank()) return "ERROR: command is empty"
        if (!hasPermission()) return null

        var process: Process? = null
        try {
            process = newProcessMethod.invoke(
                null,
                arrayOf("sh", "-c", "($command) 2>&1"),
                null,
                null
            ) as Process

            val captured = ByteArrayOutputStream()
            var truncated = false
            val stream = process.inputStream
            val reader = Thread({
                try {
                    val buffer = ByteArray(8 * 1024)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        synchronized(captured) {
                            val remaining = EXEC_OUTPUT_LIMIT_BYTES - captured.size()
                            if (remaining > 0) captured.write(buffer, 0, minOf(count, remaining))
                            if (count > remaining) truncated = true
                        }
                    }
                } catch (_: Exception) {
                }
            }, "GameSuite-ShizukuExec").apply {
                isDaemon = true
                start()
            }

            reader.join(EXEC_TIMEOUT_MS)
            if (reader.isAlive) {
                try { process.destroy() } catch (_: Exception) { }
                try { stream.close() } catch (_: Exception) { }
                reader.join(300L)
                return "ERROR: command timed out after ${EXEC_TIMEOUT_MS / 1000} seconds"
            }

            val exitCode = try { process.waitFor() } catch (_: Exception) { 0 }
            val text = synchronized(captured) { String(captured.toByteArray(), Charsets.UTF_8) } +
                if (truncated) "\n[output truncated at $EXEC_OUTPUT_LIMIT_BYTES bytes]" else ""
            return if (exitCode == 0) {
                text
            } else {
                "ERROR: ${text.take(500).trim().ifBlank { "command exited with $exitCode" }}"
            }
        } catch (e: InvocationTargetException) {
            val cause = e.targetException ?: e
            bindError = cause.message ?: cause.javaClass.simpleName
            return null
        } catch (e: Throwable) {
            bindError = e.message ?: e.javaClass.simpleName
            return null
        } finally {
            try { process?.destroy() } catch (_: Exception) { }
        }
    }

    private fun publishStatus(state: ConnectionState, message: String) {
        val next = ConnectionStatus(state, message, null)
        val changed = currentStatus != next
        currentStatus = next
        if (!changed) return
        mainHandler.post {
            if (currentStatus == next) {
                listeners.forEach { listener ->
                    try { listener(next) } catch (_: Exception) { }
                }
            }
        }
    }
}

object BuildConfigPackage {
    const val PACKAGE_NAME = "com.gamespace.app"
}
