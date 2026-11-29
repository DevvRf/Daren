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
        .version(1)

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
        if (bound || binding) {
            try {
                Shizuku.unbindUserService(userServiceArgs, connection, true)
            } catch (e: Exception) {
                bindError = e.message ?: "Unable to unbind UserService."
            }
        }

        bound = false
        binding = false
        userService = null
    }
}

object BuildConfigPackage {
    const val PACKAGE_NAME = "com.gamespace.app"
}
