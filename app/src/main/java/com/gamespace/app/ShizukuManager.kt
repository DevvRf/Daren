package com.gamespace.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import rikka.shizuku.Shizuku
import java.io.ByteArrayOutputStream
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/**
 * Shizuku sederhana: cukup aktifkan Shizuku, beri izin Game Suite, selesai.
 *
 * Tidak ada service binder tambahan atau AIDL. Perintah shell dijalankan langsung lewat
 * proses remote Shizuku (Shizuku.newProcess), yang berjalan dengan hak shell (adb) atau root.
 * READY berarti: Binder/izin valid dan proses RPC Macro serta Sensitivity sudah menjawab ping.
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

    private const val REQUEST_CODE_BASE = 9_100
    private const val TAG = "GameSuite/Shizuku"
    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val EXEC_TIMEOUT_MS = 5_000L
    private const val EXEC_OUTPUT_LIMIT_BYTES = 64 * 1024
    private const val PERMISSION_REQUEST_TIMEOUT_MS = 45_000L
    private val PERMISSION_VERIFY_DELAYS_MS = longArrayOf(180L, 350L, 700L, 1_200L)

    @Volatile private var appContext: Context? = null
    @Volatile private var bindError: String? = null
    @Volatile private var listenersRegistered = false
    @Volatile private var permissionListenerRegistered = false
    @Volatile private var permissionRequestInFlight = false
    @Volatile private var permissionRequestGeneration = 0
    @Volatile private var activePermissionRequestCode = REQUEST_CODE_BASE

    private val listeners = CopyOnWriteArraySet<(ConnectionStatus) -> Unit>()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var currentStatus = ConnectionStatus(
        ConnectionState.NOT_RUNNING,
        "Shizuku belum berjalan."
    )
    private val runtimePrewarmLock = Any()
    private val runtimePrewarmExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "GameSuite-Shizuku-Gate-Prewarm").apply { isDaemon = true }
    }
    @Volatile private var runtimeProcessesReady = false
    @Volatile private var runtimePrewarmInFlight = false
    @Volatile private var runtimePrewarmAttempted = false
    @Volatile private var runtimePrewarmError: String? = null
    private var runtimePrewarmGeneration = 0

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        bindError = null
        appContext?.let { refreshStatus(it) }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        bindError = null
        synchronized(this) {
            permissionRequestInFlight = false
            permissionRequestGeneration += 1
        }
        Log.w(TAG, "Shizuku Binder disconnected")
        publishStatus(ConnectionState.NOT_RUNNING, "Shizuku berhenti atau Binder terputus.")
    }

    /**
     * Process-lifetime listener: the Shizuku confirmation UI can outlive/recreate the Gate
     * Activity. Keeping this listener in the Application-scoped manager prevents losing the
     * permission result when Android recreates or backgrounds PermissionGateActivity.
     */
    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode != activePermissionRequestCode || !permissionRequestInFlight) {
            Log.d(TAG, "Ignoring stale permission callback: requestCode=$requestCode")
            return@OnRequestPermissionResultListener
        }

        if (grantResult != PackageManager.PERMISSION_GRANTED) {
            synchronized(this) {
                permissionRequestInFlight = false
                permissionRequestGeneration += 1
            }
            Log.w(TAG, "Shizuku permission was denied by the user/service")
            publishStatus(ConnectionState.PERMISSION_REQUIRED, "Izin Shizuku belum diberikan ke Game Suite.")
            return@OnRequestPermissionResultListener
        }

        // Keep the request gate in CONNECTING until checkSelfPermission confirms the grant.
        // This prevents a fast second tap from opening another request while Shizuku updates state.
        val verifyGeneration = synchronized(this) {
            permissionRequestGeneration += 1 // invalidates the request timeout
            permissionRequestGeneration
        }
        Log.i(TAG, "Permission callback granted; verifying app permission")
        val context = appContext
        if (context != null) {
            mainHandler.post { verifyPermissionAfterGrant(context, 0, verifyGeneration) }
        } else {
            synchronized(this) {
                if (permissionRequestGeneration == verifyGeneration) permissionRequestInFlight = false
            }
            publishStatus(ConnectionState.CONNECTING, "Izin diterima; menunggu status Shizuku.")
        }
    }

    /** Dipanggil sekali dari GameSuiteApplication; aman dipanggil berulang. */
    fun initialize(context: Context) {
        appContext = context.applicationContext
        synchronized(this) {
            if (!listenersRegistered) {
                try {
                    Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
                    Shizuku.addBinderDeadListener(binderDeadListener)
                    listenersRegistered = true
                } catch (e: Exception) {
                    bindError = e.message ?: e.javaClass.simpleName
                }
            }
            if (!permissionListenerRegistered) {
                try {
                    Shizuku.addRequestPermissionResultListener(permissionResultListener)
                    permissionListenerRegistered = true
                } catch (e: Exception) {
                    bindError = "Permission listener: ${e.message ?: e.javaClass.simpleName}"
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
        return try {
            val granted = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            lastPermissionError = null
            granted
        } catch (e: Throwable) {
            lastPermissionError = "${e.javaClass.simpleName}: ${e.message}"
            false
        }
    }

    fun permissionErrorDetail(): String? = lastPermissionError

    fun isPermissionRequestInFlight(): Boolean = permissionRequestInFlight

    /**
     * Requests Shizuku access once per pending dialog. The listener is registered for the whole
     * app process in initialize(), not attached to a short-lived Activity.
     */
    fun requestPermission(): Boolean {
        val context = appContext
        if (!hasBinder()) {
            lastPermissionError = "Binder Shizuku tidak aktif. Mulai layanan Shizuku lalu coba lagi."
            context?.let { refreshStatus(it) }
            return false
        }
        if (hasPermission()) {
            synchronized(this) {
                permissionRequestInFlight = false
                permissionRequestGeneration += 1
            }
            context?.let { refreshStatus(it) }
            return true
        }

        try {
            if (Shizuku.isPreV11()) {
                bindError = "Versi layanan Shizuku terlalu lama. Perbarui Shizuku lalu mulai ulang layanannya."
                publishStatus(ConnectionState.ERROR, bindError!!)
                return false
            }
        } catch (e: Throwable) {
            lastPermissionError = "${e.javaClass.simpleName}: ${e.message}"
            bindError = "Binder Shizuku belum siap: ${e.message ?: e.javaClass.simpleName}"
            context?.let { refreshStatus(it) }
            return false
        }

        val generation: Int
        val requestCode: Int
        synchronized(this) {
            if (permissionRequestInFlight) return false
            permissionRequestInFlight = true
            permissionRequestGeneration += 1
            generation = permissionRequestGeneration
            requestCode = REQUEST_CODE_BASE + (generation % 20_000)
            activePermissionRequestCode = requestCode
        }
        bindError = null
        lastPermissionError = null
        publishStatus(ConnectionState.CONNECTING, "Menunggu konfirmasi izin dari Shizuku…")
        Log.i(TAG, "Requesting Shizuku permission: requestCode=$requestCode")

        return try {
            Shizuku.requestPermission(requestCode)
            mainHandler.postDelayed({
                val isCurrent = synchronized(this) {
                    permissionRequestInFlight && permissionRequestGeneration == generation
                }
                if (isCurrent) {
                    synchronized(this) {
                        if (permissionRequestGeneration == generation) permissionRequestInFlight = false
                    }
                    val current = appContext
                    Log.w(TAG, "Permission request timed out: requestCode=$requestCode")
                    if (current != null) {
                        refreshStatus(current)
                        if (!hasPermission()) {
                            publishStatus(
                                ConnectionState.PERMISSION_REQUIRED,
                                "Konfirmasi Shizuku belum diterima. Tekan tombol Shizuku untuk mencoba lagi."
                            )
                        }
                    }
                }
            }, PERMISSION_REQUEST_TIMEOUT_MS)
            true
        } catch (e: Throwable) {
            synchronized(this) {
                if (permissionRequestGeneration == generation) {
                    permissionRequestInFlight = false
                    permissionRequestGeneration += 1
                }
            }
            lastPermissionError = "${e.javaClass.simpleName}: ${e.message}"
            bindError = "Gagal meminta izin Shizuku: ${e.message ?: e.javaClass.simpleName}"
            Log.e(TAG, bindError!!, e)
            publishStatus(ConnectionState.ERROR, bindError!!)
            false
        }
    }

    private fun verifyPermissionAfterGrant(context: Context, attempt: Int, generation: Int) {
        if (permissionRequestGeneration != generation || !permissionRequestInFlight) return
        if (hasPermission()) {
            synchronized(this) {
                if (permissionRequestGeneration == generation) {
                    permissionRequestInFlight = false
                    permissionRequestGeneration += 1
                }
            }
            bindError = null
            Log.i(TAG, "Shizuku permission verified for this app")
            publishStatus(ConnectionState.READY, "Shizuku aktif dan izin Game Suite sudah diberikan.")
            return
        }
        if (!hasBinder()) {
            synchronized(this) {
                if (permissionRequestGeneration == generation) {
                    permissionRequestInFlight = false
                    permissionRequestGeneration += 1
                }
            }
            Log.w(TAG, "Binder disconnected while verifying permission")
            refreshStatus(context)
            return
        }
        if (attempt < PERMISSION_VERIFY_DELAYS_MS.size) {
            val delay = PERMISSION_VERIFY_DELAYS_MS[attempt]
            mainHandler.postDelayed({ verifyPermissionAfterGrant(context, attempt + 1, generation) }, delay)
        } else {
            synchronized(this) {
                if (permissionRequestGeneration == generation) {
                    permissionRequestInFlight = false
                    permissionRequestGeneration += 1
                }
            }
            bindError = lastPermissionError
            Log.e(TAG, "Shizuku callback reported grant, but app permission is still not verifiable: ${lastPermissionError ?: "no exception detail"}")
            publishStatus(
                ConnectionState.PERMISSION_REQUIRED,
                "Shizuku memberi hasil izin, tetapi Game Suite belum dapat memverifikasinya. Coba ulang dari Gate."
            )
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
            !hasPermission() -> if (permissionRequestInFlight) {
                publishStatus(ConnectionState.CONNECTING, "Menunggu konfirmasi izin dari Shizuku…")
            } else {
                publishStatus(ConnectionState.PERMISSION_REQUIRED, "Shizuku aktif, tetapi izin Game Suite belum diberikan.")
            }
            else ->
                publishStatus(ConnectionState.READY, "Shizuku aktif dan izin Game Suite sudah diberikan.")
        }
        return currentStatus
    }

    /** Refresh Shizuku availability; no remote service binding is used. */
    fun ensureReady(context: Context) {
        refreshStatus(context.applicationContext)
    }

    /** Permission alone is not enough for the initial Gate: both RPC hosts must answer ping. */
    fun areRuntimeProcessesReady(): Boolean = hasPermission() && runtimeProcessesReady

    fun runtimePrewarmErrorDetail(): String? = runtimePrewarmError

    /** Explicit retry action used by the Gate if either app_process failed to start. */
    fun retryRuntimePrewarm(context: Context? = appContext): Boolean {
        val app = context?.applicationContext ?: return false
        if (!hasBinder() || !hasPermission()) {
            refreshStatus(app)
            return false
        }
        synchronized(runtimePrewarmLock) {
            if (runtimePrewarmInFlight) return false
            runtimeProcessesReady = false
            runtimePrewarmAttempted = false
            runtimePrewarmError = null
        }
        bindError = null
        publishStatus(ConnectionState.READY, "Mengulang persiapan proses Game Suite…")
        return true
    }

    fun isReady(): Boolean = hasPermission()

    fun lastError(): String? = bindError ?: runtimePrewarmError

    /** Harus dipanggil dari worker thread, bukan UI thread. */
    fun awaitReady(timeoutMs: Long = 6_000L): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (isReady()) return true
            val remaining = deadline - SystemClock.elapsedRealtime()
            try {
                Thread.sleep(minOf(100L, remaining.coerceAtLeast(1L)))
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return isReady()
    }

    @Suppress("UNUSED_PARAMETER")
    fun execWhenReady(context: Context, command: String, timeoutMs: Long = 7_000L): String? {
        if (!areRuntimeProcessesReady()) {
            bindError = runtimePrewarmError ?: "Shizuku belum READY; proses Macro dan Sensitivity belum selesai disiapkan."
            return null
        }
        if (!awaitReady(minOf(timeoutMs, 2_500L))) {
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
        if (state == ConnectionState.READY) {
            val context = appContext
            var action = 0 // 1=ready, 2=preparing, 3=failed, 4=start worker
            var generation = 0
            var failure: String? = null
            synchronized(runtimePrewarmLock) {
                when {
                    runtimeProcessesReady -> action = 1
                    runtimePrewarmInFlight -> action = 2
                    runtimePrewarmAttempted && runtimePrewarmError != null -> {
                        action = 3
                        failure = runtimePrewarmError
                    }
                    else -> {
                        bindError = null
                        runtimePrewarmAttempted = true
                        runtimePrewarmInFlight = true
                        runtimePrewarmGeneration += 1
                        generation = runtimePrewarmGeneration
                        action = 4
                    }
                }
            }
            when (action) {
                1 -> publishStatusNow(ConnectionState.READY, "Shizuku aktif · NewProcess Reflection + proses Macro dan Sensitivity siap.")
                2 -> publishStatusNow(ConnectionState.CONNECTING, "Izin Shizuku diterima · menyiapkan NewProcess Reflection, Macro, dan Sensitivity…")
                3 -> publishStatusNow(ConnectionState.ERROR, "Izin Shizuku aktif, tetapi persiapan NewProcess Reflection Game Suite gagal: ${failure ?: "error tidak diketahui"}")
                else -> {
                    publishStatusNow(ConnectionState.CONNECTING, "Izin Shizuku diterima · menyiapkan NewProcess Reflection, Macro, dan Sensitivity…")
                    if (context == null) {
                        finishRuntimePrewarm(generation, "Context aplikasi belum siap.")
                    } else {
                        try {
                            runtimePrewarmExecutor.execute {
                                val macroError = MacroShizukuClient.prewarmNow(context)
                                val sensitivityError = SensitivityShizukuClient.prewarmNow(context)
                                val permissionStillValid = hasBinder() && hasPermission()
                                val failures = buildList {
                                    if (macroError != null) add("Macro: $macroError")
                                    if (sensitivityError != null) add("Sensitivity: $sensitivityError")
                                }
                                val error = when {
                                    !permissionStillValid -> "Izin atau Binder Shizuku terputus saat proses disiapkan."
                                    failures.isNotEmpty() -> failures.joinToString(" · ")
                                    else -> null
                                }
                                finishRuntimePrewarm(generation, error)
                            }
                        } catch (error: Throwable) {
                            finishRuntimePrewarm(generation, error.message ?: error.javaClass.simpleName)
                        }
                    }
                }
            }
            return
        }

        // A permission/Binder loss invalidates the previous process-ready result. A runtime
        // prewarm failure while permission remains granted is retained until the user retries.
        if (!hasPermission()) {
            synchronized(runtimePrewarmLock) {
                runtimePrewarmGeneration += 1
                runtimeProcessesReady = false
                runtimePrewarmInFlight = false
                runtimePrewarmAttempted = false
                runtimePrewarmError = null
            }
            MacroShizukuClient.invalidateSession()
            SensitivityShizukuClient.invalidateSession()
        }
        publishStatusNow(state, message)
    }

    private fun finishRuntimePrewarm(generation: Int, error: String?) {
        val accepted = synchronized(runtimePrewarmLock) {
            if (generation != runtimePrewarmGeneration) {
                false
            } else {
                runtimePrewarmInFlight = false
                runtimePrewarmError = error
                runtimeProcessesReady = error == null
                true
            }
        }
        if (!accepted) return
        if (error == null) {
            bindError = null
            Log.i(TAG, "Gate NewProcess Reflection prewarm complete: Macro + Sensitivity READY")
            publishStatusNow(ConnectionState.READY, "Shizuku aktif · NewProcess Reflection + proses Macro dan Sensitivity siap.")
        } else {
            bindError = error
            Log.e(TAG, "Gate RPC prewarm failed: $error")
            publishStatusNow(ConnectionState.ERROR, "Izin Shizuku aktif, tetapi persiapan NewProcess Reflection Game Suite gagal: $error")
        }
    }

    private fun publishStatusNow(state: ConnectionState, message: String) {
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
    /** Installed package ID changes with the product flavor; never hardcode the public ID. */
    val PACKAGE_NAME: String
        get() = BuildConfig.APPLICATION_ID

    /** app_process entrypoint class names still live in this stable Kotlin namespace. */
    const val KOTLIN_NAMESPACE = "com.gamespace.app"
}
