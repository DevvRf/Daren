package com.gamespace.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import rikka.shizuku.Shizuku
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns the complete Shizuku connection lifecycle for Game Suite.
 * A service is READY only after its AIDL handshake succeeds and its process UID
 * is verified as shell (2000) or root (0). Binder receipt or permission alone
 * are deliberately not treated as a usable privileged connection.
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
    private const val NOTIFICATION_CHANNEL_ID = "gamesuite_shizuku_status"
    private const val NOTIFICATION_ID = 6201
    private const val MONITOR_INTERVAL_MS = 5_000L
    private const val HEALTH_CHECK_INTERVAL_MS = 15_000L
    private const val HEALTH_CHECK_TIMEOUT_MS = 10_000L
    private const val BIND_TIMEOUT_MS = 15_000L

    @Volatile private var appContext: Context? = null
    @Volatile private var listenersRegistered = false
    @Volatile private var binding = false
    @Volatile private var bindRequested = false
    @Volatile private var serviceReady = false
    @Volatile private var serviceUid: Int? = null
    @Volatile private var userService: IUserService? = null
    @Volatile private var serviceBinder: IBinder? = null
    @Volatile private var activeConnection: ServiceConnection? = null
    @Volatile private var bindError: String? = null
    @Volatile private var lastHealthCheckAt = 0L
    @Volatile private var healthCheckStartedAt = 0L
    @Volatile private var bindingStartedAt = 0L
    @Volatile private var lastNotifiedState: ConnectionState? = null
    @Volatile private var currentStatus = ConnectionStatus(
        ConnectionState.NOT_RUNNING,
        "Shizuku belum berjalan."
    )

    private val lock = Any()
    private val healthCheckRunning = AtomicBoolean(false)
    private val healthCheckGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private val retryScheduled = AtomicBoolean(false)
    // Use a pool so a stuck Binder call cannot permanently block every future handshake.
    private val handshakeExecutor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "GameSuite-Shizuku-Handshake").apply { isDaemon = true }
    }
    private val listeners = CopyOnWriteArraySet<(ConnectionStatus) -> Unit>()
    private val mainHandler = Handler(android.os.Looper.getMainLooper())

    private val userServiceArgs = Shizuku.UserServiceArgs(
        ComponentName("com.gamespace.app", UserServiceImpl::class.java.name)
    )
        .daemon(false)
        .processNameSuffix("privileged")
        .tag("gamesuite-shizuku-user-service")
        .debuggable(false)
        // Increment when IUserService.aidl changes so Shizuku replaces an older remote process.
        .version(10)

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        // A newly received Shizuku Binder invalidates the old "not running" error.
        bindError = null
        appContext?.let { refreshStatus(it, autoBind = true) }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        bindRequested = false
        clearServiceConnection("Shizuku Binder terputus.")
        publishStatus(ConnectionState.NOT_RUNNING, "Shizuku berhenti atau Binder terputus.")
    }

    @Volatile private var linkedDeathBinder: IBinder? = null
    @Volatile private var serviceDeathRecipient: IBinder.DeathRecipient? = null

    private fun onUserServiceBinderDied(deadBinder: IBinder) {
        // A late death callback from an older binding must never clear a newer Binder.
        if (deadBinder !== serviceBinder) return
        clearServiceConnection("Shizuku UserService Binder terputus.")
        publishStatus(ConnectionState.ERROR, "Proses Shizuku UserService terputus. Menghubungkan ulang…")
        scheduleRebind()
    }

    private fun createServiceConnection(): ServiceConnection = object : ServiceConnection {
        private fun isCurrentConnection(): Boolean = activeConnection === this

        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (!isCurrentConnection()) return
            if (service == null) {
                failBinding("Shizuku mengirim Binder UserService kosong.")
                return
            }

            val candidate = IUserService.Stub.asInterface(service)
            if (candidate == null || !service.isBinderAlive) {
                failBinding("Binder UserService tidak valid atau sudah mati.")
                return
            }

            val deathRecipient = IBinder.DeathRecipient { onUserServiceBinderDied(service) }
            synchronized(lock) {
                if (!isCurrentConnection()) return
                linkedDeathBinder?.let { oldBinder ->
                    serviceDeathRecipient?.let { oldRecipient ->
                        try { oldBinder.unlinkToDeath(oldRecipient, 0) } catch (_: Exception) { }
                    }
                }
                serviceReady = false
                serviceUid = null
                userService = candidate
                serviceBinder = service
                linkedDeathBinder = service
                serviceDeathRecipient = deathRecipient
                binding = true
                bindingStartedAt = SystemClock.elapsedRealtime()
                bindRequested = true
            }

            try {
                service.linkToDeath(deathRecipient, 0)
            } catch (e: Exception) {
                if (isCurrentConnection()) {
                    failBinding("Gagal memantau Binder UserService: ${rootMessage(e)}")
                }
                return
            }

            publishStatus(ConnectionState.CONNECTING, "Binder diterima; memverifikasi proses privileged…")
            handshakeExecutor.execute { verifyUserService(candidate, service) }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            if (!isCurrentConnection()) return
            clearServiceConnection("Shizuku UserService terputus.")
            publishStatus(ConnectionState.ERROR, "Shizuku UserService terputus. Menghubungkan ulang…")
            scheduleRebind()
        }

        override fun onBindingDied(name: ComponentName?) {
            if (!isCurrentConnection()) return
            clearServiceConnection("Binding Shizuku UserService mati.")
            publishStatus(ConnectionState.ERROR, "Binding Shizuku mati. Mencoba menyambungkan ulang…")
            scheduleRebind()
        }

        override fun onNullBinding(name: ComponentName?) {
            if (isCurrentConnection()) failBinding("Shizuku tidak menyediakan Binder untuk UserService.")
        }
    }

    private val monitorRunnable = object : Runnable {
        override fun run() {
            val context = appContext ?: return
            val now = SystemClock.elapsedRealtime()
            val bindTimedOut = binding && !serviceReady && bindingStartedAt > 0L &&
                now - bindingStartedAt > BIND_TIMEOUT_MS
            if (bindTimedOut) {
                failBinding("Timeout: Shizuku tidak menyelesaikan koneksi/handshake UserService dalam ${BIND_TIMEOUT_MS / 1000} detik.")
            } else {
                refreshStatus(context, autoBind = true)
            }

            val healthTimedOut = healthCheckRunning.get() && healthCheckStartedAt > 0L &&
                now - healthCheckStartedAt > HEALTH_CHECK_TIMEOUT_MS
            if (healthTimedOut) {
                healthCheckGeneration.incrementAndGet()
                healthCheckRunning.set(false)
                healthCheckStartedAt = 0L
                clearServiceConnection("Health-check Shizuku melewati batas ${HEALTH_CHECK_TIMEOUT_MS / 1000} detik.", unbindRemote = true)
                publishStatus(ConnectionState.ERROR, "Shizuku UserService tidak merespons health-check. Menghubungkan ulang…")
                scheduleRebind()
            }

            if (isServiceReady() &&
                now - lastHealthCheckAt >= HEALTH_CHECK_INTERVAL_MS &&
                healthCheckRunning.compareAndSet(false, true)
            ) {
                val requestGeneration = healthCheckGeneration.incrementAndGet()
                healthCheckStartedAt = now
                val expectedBinder = serviceBinder
                val expectedService = userService
                handshakeExecutor.execute {
                    try {
                        if (expectedBinder == null || expectedService == null) {
                            throw IllegalStateException("UserService reference is missing.")
                        }
                        verifyStatusReply(expectedService.getServiceStatus())
                        if (expectedBinder.isBinderAlive && expectedBinder === serviceBinder &&
                            Shizuku.pingBinder() && hasPermission()
                        ) {
                            lastHealthCheckAt = SystemClock.elapsedRealtime()
                        } else {
                            throw IllegalStateException("Shizuku connection is no longer alive.")
                        }
                    } catch (e: Exception) {
                        if (expectedBinder === serviceBinder) {
                            clearServiceConnection("Health-check Shizuku gagal: ${rootMessage(e)}", unbindRemote = true)
                            publishStatus(ConnectionState.ERROR, "Koneksi Shizuku tidak merespons. Menghubungkan ulang…")
                            scheduleRebind()
                        }
                    } finally {
                        if (requestGeneration == healthCheckGeneration.get()) {
                            healthCheckStartedAt = 0L
                            healthCheckRunning.set(false)
                        }
                    }
                }
            }
            mainHandler.postDelayed(this, MONITOR_INTERVAL_MS)
        }
    }

    /** Call once from GameSuiteApplication. Safe to call again from an Activity or Service. */
    fun initialize(context: Context) {
        appContext = context.applicationContext
        synchronized(lock) {
            if (!listenersRegistered) {
                // Set before the sticky registration: it may synchronously invoke the listener
                // when Shizuku is already connected.
                listenersRegistered = true
                try {
                    Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
                    Shizuku.addBinderDeadListener(binderDeadListener)
                } catch (e: Exception) {
                    listenersRegistered = false
                    bindError = "Gagal memasang listener Shizuku: ${rootMessage(e)}"
                }
            }
        }
        mainHandler.removeCallbacks(monitorRunnable)
        mainHandler.post(monitorRunnable)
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
        if (Shizuku.pingBinder()) return true
        val context = appContext ?: return false
        return try {
            if (Build.VERSION.SDK_INT >= 33) {
                context.packageManager.getPackageInfo(
                    SHIZUKU_PACKAGE,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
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

    fun hasPermission(): Boolean {
        return try {
            hasBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }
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
                bindError = rootMessage(e)
                publishStatus(ConnectionState.ERROR, "Gagal meminta izin Shizuku: ${rootMessage(e)}")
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

    /** Re-evaluates all connection layers. Permission alone is never reported as READY. */
    fun refreshStatus(context: Context? = null, autoBind: Boolean = true): ConnectionStatus {
        if (context != null) appContext = context.applicationContext
        val ctx = appContext
        val installed = isShizukuInstalled()
        val binderAlive = hasBinder()
        val permissionGranted = binderAlive && hasPermission()

        // The permission-required branch records a diagnostic in bindError. Once the
        // user grants permission, that blocker is no longer a connection failure and
        // must not prevent the first UserService bind.
        if (installed && binderAlive && permissionGranted &&
            currentStatus.state == ConnectionState.PERMISSION_REQUIRED
        ) {
            bindError = null
        }

        when {
            !installed -> {
                clearServiceConnection("Aplikasi Shizuku tidak ditemukan.")
                bindRequested = false
                publishStatus(ConnectionState.NOT_INSTALLED, "Shizuku belum terpasang. Instal dan jalankan Shizuku terlebih dahulu.")
            }
            !binderAlive -> {
                clearServiceConnection("Shizuku Binder belum tersambung.")
                bindRequested = false
                publishStatus(ConnectionState.NOT_RUNNING, "Shizuku terpasang tetapi belum berjalan. Mulai Shizuku lalu kembali ke Game Suite.")
            }
            !permissionGranted -> {
                clearServiceConnection("Izin Game Suite belum diberikan oleh Shizuku.", unbindRemote = true)
                publishStatus(ConnectionState.PERMISSION_REQUIRED, "Shizuku aktif, tetapi izin untuk Game Suite belum diberikan.")
            }
            isServiceReady() -> {
                publishStatus(ConnectionState.READY, "Shizuku terhubung · UserService terverifikasi (UID ${serviceUid ?: "?"}).", serviceUid)
            }
            binding -> {
                publishStatus(ConnectionState.CONNECTING, "Izin Shizuku aktif; sedang menghubungkan UserService…")
            }
            !bindError.isNullOrBlank() -> {
                publishStatus(ConnectionState.ERROR, bindError ?: "Koneksi Shizuku gagal.")
                if (autoBind) scheduleRebind()
            }
            else -> {
                publishStatus(ConnectionState.CONNECTING, "Izin Shizuku aktif; menyiapkan UserService privileged…")
                if (autoBind && ctx != null) ensureServiceBound(ctx)
            }
        }
        return currentStatus
    }

    fun ensureServiceBound(context: Context) {
        initializeIfNeeded(context)
        if (!hasPermission()) {
            refreshStatus(context.applicationContext, autoBind = false)
            return
        }
        if (isServiceReady()) return

        val newConnection = createServiceConnection()
        synchronized(lock) {
            if (binding || isServiceReady()) return
            binding = true
            bindingStartedAt = SystemClock.elapsedRealtime()
            bindError = null
            activeConnection = newConnection
            bindRequested = false
        }
        publishStatus(ConnectionState.CONNECTING, "Menghubungkan Game Suite ke Shizuku UserService…")

        try {
            Shizuku.bindUserService(userServiceArgs, newConnection)
            synchronized(lock) {
                if (activeConnection === newConnection) bindRequested = true
            }
        } catch (e: Exception) {
            synchronized(lock) {
                if (activeConnection === newConnection) {
                    binding = false
                    bindingStartedAt = 0L
                    activeConnection = null
                    bindRequested = false
                    bindError = rootMessage(e)
                }
            }
            publishStatus(ConnectionState.ERROR, "Gagal menghubungkan Shizuku UserService: ${rootMessage(e)}")
            scheduleRebind(3_000L)
        }
    }

    private fun initializeIfNeeded(context: Context) {
        if (appContext == null || !listenersRegistered) initialize(context)
    }

    private fun verifyUserService(candidate: IUserService, binder: IBinder) {
        try {
            if (!binder.isBinderAlive || !Shizuku.pingBinder() || !hasPermission()) {
                throw IllegalStateException("Shizuku permission/Binder tidak aktif saat handshake.")
            }
            val uid = verifyStatusReply(candidate.getServiceStatus())
            if (!binder.isBinderAlive || binder !== serviceBinder || !Shizuku.pingBinder() || !hasPermission()) {
                throw IllegalStateException("Koneksi berubah saat handshake berlangsung.")
            }
            synchronized(lock) {
                if (binder !== serviceBinder) return
                serviceUid = uid
                serviceReady = true
                binding = false
                bindingStartedAt = 0L
                bindRequested = true
                bindError = null
                lastHealthCheckAt = SystemClock.elapsedRealtime()
            }
            publishStatus(ConnectionState.READY, "Shizuku terhubung · UserService terverifikasi (UID $uid).", uid)
        } catch (e: Exception) {
            if (binder === serviceBinder) {
                failBinding("Verifikasi UserService gagal: ${rootMessage(e)}")
            }
        }
    }

    private fun verifyStatusReply(reply: String): Int {
        val parts = reply.split(':')
        if (parts.size < 2 || parts[0] != "READY") {
            throw IllegalStateException("Respons handshake tidak valid: ${reply.take(160)}")
        }
        val uid = parts[1].toIntOrNull()
            ?: throw IllegalStateException("UID UserService tidak valid.")
        if (uid != 2000 && uid != 0) {
            throw SecurityException("UserService berjalan dengan UID $uid, bukan shell (2000) atau root (0).")
        }
        return uid
    }

    private fun failBinding(message: String) {
        clearServiceConnection(message, unbindRemote = true)
        bindError = message
        publishStatus(ConnectionState.ERROR, message)
        scheduleRebind()
    }

    private fun clearServiceConnection(reason: String, unbindRemote: Boolean = false) {
        val shouldUnbind: Boolean
        val connectionToUnbind: ServiceConnection?
        synchronized(lock) {
            connectionToUnbind = activeConnection
            // A bind may be in flight before bindUserService() returns and marks
            // bindRequested=true. Unbind whenever a connection attempt exists so a
            // late callback cannot leave an orphaned privileged process behind.
            shouldUnbind = unbindRemote && connectionToUnbind != null
            activeConnection = null
            serviceReady = false
            serviceUid = null
            binding = false
            bindingStartedAt = 0L
            healthCheckGeneration.incrementAndGet()
            healthCheckStartedAt = 0L
            healthCheckRunning.set(false)
            userService = null
            linkedDeathBinder?.let { binder ->
                serviceDeathRecipient?.let { recipient ->
                    try { binder.unlinkToDeath(recipient, 0) } catch (_: Exception) { }
                }
            }
            linkedDeathBinder = null
            serviceDeathRecipient = null
            serviceBinder = null
            bindError = reason
            if (unbindRemote) bindRequested = false
        }
        if (shouldUnbind && hasBinder()) {
            try {
                Shizuku.unbindUserService(userServiceArgs, connectionToUnbind, true)
            } catch (_: Exception) {
                // The remote service may already have died; local state is still invalidated.
            }
        }
    }

    private fun scheduleRebind(delayMs: Long = 2_000L) {
        if (!retryScheduled.compareAndSet(false, true)) return
        mainHandler.postDelayed({
            retryScheduled.set(false)
            val context = appContext ?: return@postDelayed
            if (hasBinder() && hasPermission()) {
                rebindUserService(context)
            } else {
                refreshStatus(context, autoBind = false)
            }
        }, delayMs)
    }

    private fun publishStatus(state: ConnectionState, message: String, uid: Int? = null) {
        val next = ConnectionStatus(state, message, uid)
        val shouldNotify = synchronized(lock) {
            val previous = currentStatus
            currentStatus = next
            previous.state != next.state || previous.message != next.message ||
                previous.serviceUid != next.serviceUid
        }
        if (shouldNotify) {
            mainHandler.post {
                // Drop stale callbacks if a newer connection event arrived before delivery.
                if (currentStatus == next) {
                    listeners.forEach { listener ->
                        try { listener(next) } catch (_: Exception) { }
                    }
                }
            }
        }
        if (currentStatus == next) updateNotification(next)
    }

    private fun updateNotification(status: ConnectionStatus) {
        val context = appContext ?: return
        if (status.state == ConnectionState.READY || status.state == ConnectionState.CONNECTING) {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
            lastNotifiedState = if (status.state == ConnectionState.READY) ConnectionState.READY else null
            return
        }
        if (lastNotifiedState == status.state) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        val notificationManager = NotificationManagerCompat.from(context)
        if (!notificationManager.areNotificationsEnabled()) return

        ensureNotificationChannel(context)
        val contentIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title: String
        val body: String
        when (status.state) {
            ConnectionState.NOT_INSTALLED -> {
                title = "Game Suite · Shizuku belum terpasang"
                body = "Instal Shizuku, jalankan layanannya, lalu hubungkan Game Suite."
            }
            ConnectionState.NOT_RUNNING -> {
                title = "Game Suite · Shizuku belum berjalan"
                body = "Buka Shizuku dan mulai layanannya sebelum memakai fitur privileged."
            }
            ConnectionState.PERMISSION_REQUIRED -> {
                title = "Game Suite · Izin Shizuku diperlukan"
                body = "Shizuku aktif, tetapi Game Suite belum diberi izin. Ketuk untuk menghubungkan."
            }
            ConnectionState.ERROR -> {
                title = "Game Suite · Koneksi Shizuku gagal"
                body = status.message
            }
            else -> return
        }
        val notification = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            notificationManager.notify(NOTIFICATION_ID, notification)
            lastNotifiedState = status.state
        } catch (_: SecurityException) {
            // Notification permission may be revoked while the app is running.
        }
    }

    private fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    "Status koneksi Shizuku",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Peringatan saat Shizuku belum terhubung ke Game Suite."
                }
            )
        }
    }

    /** True only while both binders are alive, permission remains granted, and the UID handshake passed. */
    fun isServiceReady(): Boolean {
        val binder = serviceBinder
        return serviceReady && binder != null && binder.isBinderAlive && hasBinder() && hasPermission()
    }

    fun lastBindError(): String? = bindError

    fun rebindUserService(context: Context) {
        clearServiceConnection("Binding UserService diulang.", unbindRemote = true)
        ensureServiceBound(context.applicationContext)
    }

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

    fun execWhenReady(context: Context, command: String, timeoutMs: Long = 7_000L): String? {
        if (!awaitPermissionReady(2_500L)) {
            refreshStatus(context.applicationContext, autoBind = false)
            return null
        }
        if (!isServiceReady()) {
            ensureServiceBound(context.applicationContext)
            if (!awaitServiceReady(timeoutMs)) {
                rebindUserService(context.applicationContext)
                if (!awaitServiceReady(timeoutMs)) return null
            }
        }
        val result = exec(command)
        if (result != null) return result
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

    fun exec(command: String): String? {
        if (!isServiceReady()) return null
        val service = userService ?: return null
        return try {
            // Recheck immediately before the Binder transaction to avoid using a stale
            // UserService reference after a disconnect/rebind race.
            if (!isServiceReady() || service !== userService) return null
            service.exec(command)
        } catch (e: Exception) {
            invalidateIfBinderDead(e)
            null
        }
    }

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
        if (!isServiceReady()) return "ERROR: Shizuku UserService is not ready."
        val service = userService ?: return "ERROR: Shizuku UserService is not ready."
        return try {
            if (!isServiceReady() || service !== userService) {
                return "ERROR: Shizuku UserService disconnected before Drag preparation."
            }
            service.prepareDrag(
                sessionId, startX, startY,
                bubbleLeft, bubbleTop, bubbleRight, bubbleBottom,
                displayWidth, displayHeight, displayRotation
            )
        } catch (e: Exception) {
            invalidateIfBinderDead(e)
            "ERROR: ${rootMessage(e)}"
        }
    }

    fun startPreparedContinuousDrag(sessionId: Long, endY: Float, durationMs: Int): String {
        if (!isServiceReady()) return "ERROR: Shizuku UserService is disconnected."
        val service = userService ?: return "ERROR: Shizuku UserService is disconnected."
        return try {
            if (!isServiceReady() || service !== userService) {
                return "ERROR: Shizuku UserService disconnected before Drag start."
            }
            service.startPreparedDrag(sessionId, endY, durationMs)
        } catch (e: Exception) {
            invalidateIfBinderDead(e)
            "ERROR: ${rootMessage(e)}"
        }
    }

    fun getDragState(sessionId: Long): String {
        if (!isServiceReady()) return "ERROR: Shizuku UserService is disconnected."
        val service = userService ?: return "ERROR: Shizuku UserService is disconnected."
        return try {
            if (!isServiceReady() || service !== userService) {
                return "ERROR: Shizuku UserService disconnected before Drag state query."
            }
            service.getDragState(sessionId)
        } catch (e: Exception) {
            invalidateIfBinderDead(e)
            "ERROR: ${rootMessage(e)}"
        }
    }

    fun stopContinuousDrag(sessionId: Long): String {
        // Stop is a cleanup operation: allow a best-effort ACTION_UP even while the
        // READY flag is transitioning, provided the exact stored Binder is still alive.
        val binder = serviceBinder
        val service = userService
        if (binder == null || service == null || !binder.isBinderAlive ||
            !hasBinder() || !hasPermission()
        ) return "ERROR: Shizuku UserService is disconnected."
        return try {
            if (binder !== serviceBinder || service !== userService || !binder.isBinderAlive) {
                return "ERROR: Shizuku UserService disconnected before Drag stop."
            }
            service.stopDrag(sessionId)
        } catch (e: Exception) {
            invalidateIfBinderDead(e)
            "ERROR: ${rootMessage(e)}"
        }
    }

    private fun invalidateIfBinderDead(error: Exception) {
        if (serviceBinder?.isBinderAlive != true || !hasBinder()) {
            clearServiceConnection("Panggilan UserService gagal: ${rootMessage(error)}")
            publishStatus(ConnectionState.ERROR, "Panggilan ke Shizuku gagal. Menghubungkan ulang…")
            scheduleRebind()
        }
    }

    private fun rootMessage(error: Throwable): String {
        var current: Throwable = error
        while (current.cause != null && current.cause !== current) current = current.cause!!
        return current.message ?: current.javaClass.simpleName
    }
}

object BuildConfigPackage {
    const val PACKAGE_NAME = "com.gamespace.app"
}
