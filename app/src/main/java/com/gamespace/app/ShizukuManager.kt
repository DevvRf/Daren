package com.gamespace.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import rikka.shizuku.Shizuku
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Legacy Game Suite Shizuku lifecycle.
 * Keep the original, direct bindUserService flow: a non-null AIDL interface returned by
 * onServiceConnected is the readiness signal. No UID/AIDL health handshake, polling monitor,
 * notification layer, or automatic retry loop is used here.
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
    // Shizuku's server gives a new UserService process 30 seconds to start.
    // Keep a small margin so a slow device does not get disconnected prematurely.
    private const val USER_SERVICE_BIND_TIMEOUT_MS = 35_000L

    @Volatile private var appContext: Context? = null
    @Volatile private var userService: IUserService? = null
    @Volatile private var bound = false
    @Volatile private var binding = false
    @Volatile private var bindError: String? = null
    @Volatile private var listenersRegistered = false
    @Volatile private var bindTimeout: Runnable? = null

    private val listeners = CopyOnWriteArraySet<(ConnectionStatus) -> Unit>()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var currentStatus = ConnectionStatus(
        ConnectionState.NOT_RUNNING,
        "Shizuku belum berjalan."
    )

    @Volatile private var cachedArgs: Shizuku.UserServiceArgs? = null

    /**
     * Versi UserService diturunkan dari waktu install APK (lastUpdateTime). Setiap kali APK
     * dipasang ulang, versinya naik otomatis, sehingga Shizuku membuang proses UserService
     * lama (yang masih memuat dex APK lama) dan memulai yang baru. Dengan versi tetap,
     * Shizuku bisa memakai ulang proses lama sehingga Binder tidak pernah sampai.
     */
    private fun userServiceArgs(context: Context? = appContext): Shizuku.UserServiceArgs {
        cachedArgs?.let { return it }
        synchronized(this) {
            cachedArgs?.let { return it }
            val args = Shizuku.UserServiceArgs(
                ComponentName(BuildConfigPackage.PACKAGE_NAME, UserServiceImpl::class.java.name)
            )
                .daemon(false)
                .processNameSuffix("privileged")
                .debuggable(false)
                .version(installVersion(context))
            cachedArgs = args
            return args
        }
    }

    private fun installVersion(context: Context?): Int {
        val fallback = 10
        val ctx = context ?: return fallback
        return try {
            val info = if (android.os.Build.VERSION.SDK_INT >= 33) {
                ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            }
            val seconds = (info.lastUpdateTime / 1000L).toInt()
            if (seconds > fallback) seconds else fallback
        } catch (_: Exception) {
            fallback
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            cancelBindTimeout()
            val connectedService = service?.let { IUserService.Stub.asInterface(it) }
            userService = connectedService
            bound = connectedService != null
            binding = false
            bindError = if (connectedService == null) {
                "Shizuku connected without a valid UserService binder."
            } else null

            if (connectedService != null) {
                publishStatus(ConnectionState.READY, "Shizuku dan UserService sudah tersambung.")
            } else {
                publishStatus(ConnectionState.ERROR, bindError ?: "Binder UserService tidak valid.")
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            cancelBindTimeout()
            userService = null
            bound = false
            binding = false
            bindError = "Shizuku UserService disconnected."
            publishStatus(ConnectionState.ERROR, "Shizuku UserService terputus. Sambungkan ulang dari Game Suite.")
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        // A restarted Shizuku server must be allowed to start a fresh UserService.
        // Do not let an error from the previous Binder session block auto-binding.
        bindError = null
        appContext?.let { refreshStatus(it, autoBind = true) }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        cancelBindTimeout()
        userService = null
        bound = false
        binding = false
        bindError = null
        publishStatus(ConnectionState.NOT_RUNNING, "Shizuku berhenti atau Binder terputus.")
    }

    /** Call once from GameSuiteApplication; repeated calls are safe. */
    fun initialize(context: Context) {
        appContext = context.applicationContext
        synchronized(this) {
            if (!listenersRegistered) {
                // Set before sticky registration because Shizuku may invoke the callback inline.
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
        refreshStatus(context.applicationContext, autoBind = true)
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

    fun hasPermission(): Boolean = try {
        hasBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Exception) {
        false
    }

    fun requestPermission() {
        if (!hasBinder()) {
            appContext?.let { refreshStatus(it, autoBind = false) }
            return
        }
        if (!hasPermission()) {
            try {
                Shizuku.requestPermission(REQUEST_CODE)
            } catch (e: Exception) {
                bindError = e.message ?: e.javaClass.simpleName
                publishStatus(ConnectionState.ERROR, "Gagal meminta izin Shizuku: ${bindError}")
            }
        } else {
            appContext?.let { ensureServiceBound(it) }
        }
    }

    fun addPermissionResultListener(listener: Shizuku.OnRequestPermissionResultListener) {
        Shizuku.addRequestPermissionResultListener(listener)
    }

    fun removePermissionResultListener(listener: Shizuku.OnRequestPermissionResultListener) {
        Shizuku.removeRequestPermissionResultListener(listener)
    }

    /** Status adapter for existing UI; actual readiness follows the legacy bound + AIDL rule. */
    fun refreshStatus(context: Context? = null, autoBind: Boolean = true): ConnectionStatus {
        if (context != null) appContext = context.applicationContext
        val ctx = appContext
        when {
            !isShizukuInstalled() -> {
                clearLocalConnection()
                publishStatus(ConnectionState.NOT_INSTALLED, "Shizuku belum terpasang.")
            }
            !hasBinder() -> {
                clearLocalConnection()
                publishStatus(ConnectionState.NOT_RUNNING, "Shizuku terpasang tetapi belum berjalan.")
            }
            !hasPermission() -> {
                publishStatus(ConnectionState.PERMISSION_REQUIRED, "Shizuku aktif, tetapi izin Game Suite belum diberikan.")
            }
            isServiceReady() -> {
                publishStatus(ConnectionState.READY, "Shizuku dan UserService sudah tersambung.")
            }
            binding -> {
                publishStatus(ConnectionState.CONNECTING, "Menghubungkan Game Suite ke Shizuku UserService…")
            }
            !bindError.isNullOrBlank() -> {
                publishStatus(ConnectionState.ERROR, bindError ?: "Koneksi Shizuku gagal.")
            }
            autoBind && ctx != null -> {
                ensureServiceBound(ctx)
            }
            else -> {
                publishStatus(ConnectionState.CONNECTING, "Izin Shizuku aktif; UserService belum tersambung.")
            }
        }
        return currentStatus
    }

    /** Original direct bind path. It is called once per connection attempt, not by a poller. */
    @Synchronized
    fun ensureServiceBound(context: Context) {
        appContext = context.applicationContext
        if (isServiceReady() || binding || !hasPermission()) {
            if (!hasPermission()) refreshStatus(context.applicationContext, autoBind = false)
            return
        }

        binding = true
        bindError = null
        publishStatus(ConnectionState.CONNECTING, "Menghubungkan Game Suite ke Shizuku UserService…")
        scheduleBindTimeout()
        try {
            Shizuku.bindUserService(userServiceArgs(context), connection)
        } catch (e: Exception) {
            cancelBindTimeout()
            binding = false
            bindError = e.message ?: e.javaClass.simpleName
            publishStatus(ConnectionState.ERROR, "Gagal menghubungkan Shizuku UserService: ${bindError}")
        }
    }

    /** Opens the raw touchscreen reader before the bubble becomes pass-through. */
    fun prepareContinuousDrag(
        sessionId: Long,
        startX: Float,
        startY: Float,
        bubbleLeft: Float,
        bubbleTop: Float,
        bubbleRight: Float,
        bubbleBottom: Float,
        displayWidth: Int,
        displayHeight: Int,
        displayRotation: Int
    ): String {
        if (!hasPermission()) return "ERROR: Shizuku permission is not granted."
        val service = userService
            ?: return "ERROR: Shizuku UserService is not ready. Turn Drag OFF and ON again."
        return try {
            service.prepareDrag(
                sessionId, startX, startY,
                bubbleLeft, bubbleTop, bubbleRight, bubbleBottom,
                displayWidth, displayHeight, displayRotation
            )
        } catch (e: Exception) {
            "ERROR: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun startPreparedContinuousDrag(sessionId: Long, endY: Float, durationMs: Int): String {
        val service = userService ?: return "ERROR: Shizuku UserService is disconnected."
        return try {
            service.startPreparedDrag(sessionId, endY, durationMs)
        } catch (e: Exception) {
            "ERROR: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun getDragState(sessionId: Long): String {
        val service = userService ?: return "ERROR: Shizuku UserService is disconnected."
        return try {
            service.getDragState(sessionId)
        } catch (e: Exception) {
            "ERROR: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun stopContinuousDrag(sessionId: Long): String {
        val service = userService ?: return "ERROR: Shizuku UserService is disconnected."
        return try {
            service.stopDrag(sessionId)
        } catch (e: Exception) {
            "ERROR: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    /** Legacy rebind behavior, invoked only on explicit retry or a failed operation. */
    fun rebindUserService(context: Context) {
        cancelBindTimeout()
        try {
            Shizuku.unbindUserService(userServiceArgs(), connection, true)
        } catch (e: Exception) {
            bindError = e.message ?: "Unable to reset Shizuku UserService binding."
        } finally {
            userService = null
            bound = false
            binding = false
            bindError = null
        }
        ensureServiceBound(context.applicationContext)
    }

    fun execWhenReady(context: Context, command: String, timeoutMs: Long = 7_000L): String? {
        if (!awaitPermissionReady(2_500L)) {
            bindError = if (isShizukuInstalled()) {
                "Shizuku permission is not granted to Game Suite."
            } else {
                "Shizuku Binder is not connected. Start Shizuku and grant Game Suite access."
            }
            return null
        }
        if (!isServiceReady()) {
            ensureServiceBound(context.applicationContext)
            if (!awaitServiceReady(timeoutMs)) {
                rebindUserService(context.applicationContext)
                if (!awaitServiceReady(timeoutMs)) {
                    if (bindError.isNullOrBlank()) bindError = "Shizuku UserService did not connect before timeout."
                    return null
                }
            }
        }
        val firstResult = exec(command)
        if (firstResult != null) return firstResult
        rebindUserService(context.applicationContext)
        if (!awaitServiceReady(timeoutMs)) return null
        return exec(command)
    }

    private fun awaitPermissionReady(timeoutMs: Long): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (hasPermission()) return true
            if (hasBinder()) return false
            try {
                Thread.sleep(100L)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return hasPermission()
    }

    /** Must be called from a worker thread, never the main UI thread. */
    fun awaitServiceReady(timeoutMs: Long = 6_000L): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (isServiceReady()) return true
            if (!hasPermission()) return false
            val remaining = deadline - SystemClock.elapsedRealtime()
            try {
                Thread.sleep(minOf(100L, remaining.coerceAtLeast(1L)))
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return isServiceReady()
    }

    fun isServiceReady(): Boolean = bound && userService != null

    fun lastBindError(): String? = bindError

    fun exec(command: String): String? {
        return try {
            userService?.exec(command)
        } catch (_: Exception) {
            null
        }
    }

    fun unbindService() {
        cancelBindTimeout()
        try {
            Shizuku.unbindUserService(userServiceArgs(), connection, true)
        } catch (e: Exception) {
            bindError = e.message ?: "Unable to unbind UserService."
        }
        userService = null
        bound = false
        binding = false
        publishStatus(ConnectionState.CONNECTING, "Shizuku UserService dilepas.")
    }

    /**
     * Shizuku's bind API reports startup failures asynchronously and may never call
     * ServiceConnection when the privileged process fails before publishing its Binder.
     * Bound the CONNECTING state so the UI can expose a retry instead of hanging forever.
     */
    private fun scheduleBindTimeout() {
        cancelBindTimeout()
        val timeout = Runnable {
            if (!binding || isServiceReady()) return@Runnable

            binding = false
            val message = "UserService tidak mengirim Binder dalam 35 detik. " +
                "Pastikan APK Game Suite sudah terpasang ulang, lalu coba sambungkan lagi. " +
                "[${serverDiagnostics()}]"
            bindError = message

            // Best-effort cleanup of a process that may have started but never connected.
            try {
                if (hasBinder() && hasPermission()) {
                    Shizuku.unbindUserService(userServiceArgs(), connection, true)
                }
            } catch (_: Exception) {
                // Keep the original timeout as the visible failure; cleanup is optional.
            }
            publishStatus(ConnectionState.ERROR, message)
        }
        bindTimeout = timeout
        mainHandler.postDelayed(timeout, USER_SERVICE_BIND_TIMEOUT_MS)
    }

    /** Info singkat server Shizuku untuk membantu debug (versi, UID shell/root). */
    private fun serverDiagnostics(): String = try {
        if (!Shizuku.pingBinder()) "server mati" else {
            val uid = Shizuku.getUid()
            val mode = when (uid) { 0 -> "root"; 2000 -> "adb"; else -> "uid=$uid" }
            "Shizuku server v${Shizuku.getVersion()}, mode $mode, versi-service ${installVersion(appContext)}"
        }
    } catch (e: Throwable) {
        "diagnostik gagal: ${e.javaClass.simpleName}"
    }

    private fun cancelBindTimeout() {
        bindTimeout?.let { mainHandler.removeCallbacks(it) }
        bindTimeout = null
    }

    private fun clearLocalConnection() {
        cancelBindTimeout()
        userService = null
        bound = false
        binding = false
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
