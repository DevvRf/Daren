package com.gamespace.app

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.SystemClock
import rikka.shizuku.Shizuku

object ShizukuManager {

    private const val REQUEST_CODE = 9100

    @Volatile
    private var userService: IUserService? = null

    @Volatile
    private var bound = false

    @Volatile
    private var binding = false

    @Volatile
    private var bindError: String? = null

    private val userServiceArgs = Shizuku.UserServiceArgs(
        ComponentName(BuildConfigPackage.PACKAGE_NAME, UserServiceImpl::class.java.name)
    )
        .daemon(false)
        .processNameSuffix("privileged")
        .debuggable(false)
        .version(8)

    private val connection = object : ServiceConnection {

        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val connectedService = service?.let {
                IUserService.Stub.asInterface(it)
            }

            userService = connectedService
            bound = connectedService != null
            binding = false

            bindError = if (connectedService == null) {
                "Shizuku connected without a valid UserService binder."
            } else {
                null
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            userService = null
            bound = false
            binding = false
            bindError = "Shizuku UserService disconnected."
        }
    }

    fun isShizukuInstalled(): Boolean {
        return try {
            Shizuku.pingBinder()
        } catch (e: Exception) {
            false
        }
    }

    fun hasPermission(): Boolean {
        return try {
            Shizuku.pingBinder() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (e: Exception) {
            false
        }
    }

    fun requestPermission() {
        if (!isShizukuInstalled()) return

        if (!hasPermission()) {
            try {
                Shizuku.requestPermission(REQUEST_CODE)
            } catch (e: Exception) {
                bindError = e.message ?: "Unable to request Shizuku permission."
            }
        }
    }

    fun addPermissionResultListener(
        listener: Shizuku.OnRequestPermissionResultListener
    ) {
        Shizuku.addRequestPermissionResultListener(listener)
    }

    fun removePermissionResultListener(
        listener: Shizuku.OnRequestPermissionResultListener
    ) {
        Shizuku.removeRequestPermissionResultListener(listener)
    }

    @Suppress("UNUSED_PARAMETER")
    fun ensureServiceBound(context: Context) {
        if (isServiceReady() || binding || !hasPermission()) return

        binding = true
        bindError = null
        try {
            Shizuku.bindUserService(userServiceArgs, connection)
        } catch (e: Exception) {
            binding = false
            bindError = e.message ?: e.javaClass.simpleName
        }
    }


    /** Opens the raw touchscreen monitor while the bubble still owns the physical DOWN. */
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

    /** Starts injection after the app has made the same bubble window pass-through. */
    fun startPreparedContinuousDrag(sessionId: Long, endY: Float, durationMs: Int): String {
        val service = userService
            ?: return "ERROR: Shizuku UserService is disconnected."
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

    /** Sends ACTION_UP immediately and closes the current synthetic touch stream. */
    fun stopContinuousDrag(sessionId: Long): String {
        val service = userService ?: return "ERROR: Shizuku UserService is disconnected."
        return try {
            service.stopDrag(sessionId)
        } catch (e: Exception) {
            "ERROR: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    /**
     * Clears a stale/incomplete UserService binding and starts a fresh bind.
     * Call from a worker thread when retrying a privileged operation.
     */
    fun rebindUserService(context: Context) {
        try {
            Shizuku.unbindUserService(userServiceArgs, connection, true)
        } catch (e: Exception) {
            bindError = e.message ?: "Unable to reset Shizuku UserService binding."
        } finally {
            userService = null
            bound = false
            binding = false
        }
        ensureServiceBound(context.applicationContext)
    }

    /**
     * Bind and execute through the same Shizuku UserService used by the rest of Game Suite.
     * This deliberately does not consult PrivilegedExec.activeMode(), which can report NONE
     * during the short asynchronous interval between permission grant and service connection.
     */
    fun execWhenReady(context: Context, command: String, timeoutMs: Long = 7000L): String? {
        // Binder attachment can complete shortly after the app's first frame. Poll briefly
        // before treating an otherwise active Shizuku session as unavailable.
        if (!awaitPermissionReady(2500L)) {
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

        // A binder may become stale after the readiness check. Rebind once and retry the command.
        rebindUserService(context.applicationContext)
        if (!awaitServiceReady(timeoutMs)) return null
        return exec(command)
    }


    private fun awaitPermissionReady(timeoutMs: Long): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (hasPermission()) return true
            val binderConnected = try { Shizuku.pingBinder() } catch (_: Exception) { false }
            // If Shizuku is connected and has explicitly denied the app, do not wait the full timeout.
            if (binderConnected) return false
            try {
                Thread.sleep(100L)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return hasPermission()
    }

    /**
     * Must be called from a worker thread, never the main UI thread.
     */
    fun awaitServiceReady(timeoutMs: Long = 6000L): Boolean {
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

    fun isServiceReady(): Boolean {
        return bound && userService != null
    }

    fun lastBindError(): String? = bindError

    fun exec(command: String): String? {
        return try {
            userService?.exec(command)
        } catch (e: Exception) {
            null
        }
    }

    fun unbindService() {
        try {
            Shizuku.unbindUserService(userServiceArgs, connection, true)
        } catch (e: Exception) {
            bindError = e.message ?: "Unable to unbind UserService."
        }

        bound = false
        binding = false
        userService = null
    }
}

object BuildConfigPackage {
    const val PACKAGE_NAME = "com.gamespace.app"
}
