package com.gamespace.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import rikka.shizuku.Shizuku
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.lang.reflect.Method
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * User-started, one-shot screenshot capture through Shizuku's newProcess() API.
 * It runs `screencap -p` as the Shizuku shell identity and never requests
 * MediaProjection, Accessibility, root, game memory, or game input injection.
 * Screenshot bytes are kept in the app cache only and deleted after preview.
 */
class DraftCaptureService : Service() {
    companion object {
        const val ACTION_START = "com.gamespace.app.draftcapture.START"
        const val ACTION_PROGRESS = "com.gamespace.app.draftcapture.PROGRESS"
        const val ACTION_SAVED = "com.gamespace.app.draftcapture.SAVED"
        const val ACTION_ERROR = "com.gamespace.app.draftcapture.ERROR"
        const val EXTRA_DELAY_SECONDS = "capture_delay_seconds"
        const val EXTRA_REMAINING = "capture_remaining"
        const val EXTRA_PATH = "capture_path"
        const val EXTRA_ERROR = "capture_error"

        private const val CHANNEL_ID = "draft_helper_capture"
        private const val NOTIFICATION_ID = 8421
        private const val CAPTURE_TIMEOUT_MS = 15_000L
        private const val MAX_CAPTURE_BYTES = 24 * 1024 * 1024
        private val PNG_SIGNATURE = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        )
    }

    private val handler = Handler(Looper.getMainLooper())
    private val captureExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "GameSuite-Draft-Shizuku-Capture").apply { isDaemon = true }
    }
    private val captureFinished = AtomicBoolean(false)
    @Volatile private var activeProcess: Process? = null
    private var remainingSeconds = 3
    private var captureStarted = false

    private val tick = object : Runnable {
        override fun run() {
            if (captureStarted || captureFinished.get()) return
            sendPackageBroadcast(ACTION_PROGRESS) {
                putExtra(EXTRA_REMAINING, remainingSeconds)
            }
            if (remainingSeconds <= 0) {
                captureStarted = true
                captureFrame()
            } else {
                remainingSeconds -= 1
                handler.postDelayed(this, 1_000L)
            }
        }
    }

    private val captureTimeout = Runnable {
        if (captureFinished.compareAndSet(false, true)) {
            destroyRemoteProcess()
            sendError("Shizuku screencap melewati batas ${CAPTURE_TIMEOUT_MS / 1000} detik. Periksa layanan Shizuku lalu coba lagi.")
            finishService()
        }
    }

    private val newProcessMethod: Method by lazy {
        Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        ).apply { isAccessible = true }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_START) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        remainingSeconds = intent.getIntExtra(EXTRA_DELAY_SECONDS, 3).coerceIn(1, 5)
        captureStarted = false
        captureFinished.set(false)
        try {
            startCaptureForeground(remainingSeconds)
            clearStaleCaptureCache()
            if (!ShizukuManager.hasBinder()) {
                sendError("Shizuku belum berjalan. Aktifkan Shizuku lalu ulangi capture.")
                finishService(startId)
                return START_NOT_STICKY
            }
            if (!ShizukuManager.hasPermission()) {
                sendError("Izin Shizuku untuk Game Suite belum diberikan. Beri izin dari layar Izin lalu ulangi capture.")
                finishService(startId)
                return START_NOT_STICKY
            }
            handler.removeCallbacks(tick)
            tick.run()
        } catch (error: Throwable) {
            sendError(error.message ?: "Tidak dapat memulai Shizuku screen capture")
            finishService(startId)
        }
        return START_NOT_STICKY
    }

    private fun startCaptureForeground(delay: Int) {
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("Game Suite · Draft Helper")
            .setContentText("Shizuku akan menangkap layar dalam $delay detik")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun captureFrame() {
        captureExecutor.execute {
            var process: Process? = null
            var tempFile: File? = null
            try {
                if (!ShizukuManager.hasBinder() || !ShizukuManager.hasPermission()) {
                    error("Koneksi atau izin Shizuku hilang sebelum capture dimulai.")
                }

                process = newProcessMethod.invoke(
                    null,
                    arrayOf("sh", "-c", "exec /system/bin/screencap -p"),
                    null,
                    null
                ) as? Process ?: error("Shizuku tidak mengembalikan proses screencap.")
                activeProcess = process

                val stderr = StringBuilder()
                val stderrReader = Thread({
                    try {
                        process.errorStream.bufferedReader().useLines { lines ->
                            lines.forEach { line ->
                                synchronized(stderr) {
                                    if (stderr.length < 1_400) stderr.append(line.take(300)).append('\n')
                                }
                            }
                        }
                    } catch (_: Throwable) { }
                }, "GameSuite-Draft-Capture-Stderr").apply { isDaemon = true; start() }

                handler.postDelayed(captureTimeout, CAPTURE_TIMEOUT_MS)
                val png = ByteArrayOutputStream(256 * 1024)
                process.inputStream.use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (png.size() + count > MAX_CAPTURE_BYTES) {
                            error("Screenshot melebihi batas ukuran aman 24 MB.")
                        }
                        png.write(buffer, 0, count)
                    }
                }
                handler.removeCallbacks(captureTimeout)
                stderrReader.join(250L)
                if (captureFinished.get()) return@execute

                val bytes = png.toByteArray()
                if (bytes.size < PNG_SIGNATURE.size || !bytes.copyOfRange(0, PNG_SIGNATURE.size).contentEquals(PNG_SIGNATURE)) {
                    val detail = synchronized(stderr) { stderr.toString().trim().take(500) }
                    error(if (detail.isBlank()) "Output screencap bukan PNG yang valid. Pastikan Shizuku berjalan sebagai ADB shell." else "screencap gagal: $detail")
                }

                val captureDir = File(cacheDir, "draft-capture")
                if (!captureDir.exists() && !captureDir.mkdirs()) error("Cache screenshot tidak dapat dibuat.")
                val output = File(captureDir, "draft-latest.png")
                tempFile = File(captureDir, "draft-latest.tmp")
                tempFile.outputStream().use { stream ->
                    stream.write(bytes)
                    stream.flush()
                }
                if (output.exists() && !output.delete()) error("Screenshot lama di cache tidak dapat dibersihkan.")
                if (!tempFile.renameTo(output)) error("Screenshot baru gagal dipindahkan ke cache.")
                tempFile = null

                if (captureFinished.compareAndSet(false, true)) {
                    getSharedPreferences("draft_helper", MODE_PRIVATE).edit()
                        .putString("last_capture_path", output.absolutePath)
                        .apply()
                    sendPackageBroadcast(ACTION_SAVED) {
                        putExtra(EXTRA_PATH, output.absolutePath)
                    }
                    finishService()
                } else {
                    output.delete()
                }
            } catch (error: Throwable) {
                handler.removeCallbacks(captureTimeout)
                if (captureFinished.compareAndSet(false, true)) {
                    sendError(error.message ?: "Shizuku screen capture gagal.")
                    finishService()
                }
            } finally {
                try { tempFile?.delete() } catch (_: Throwable) { }
                try { process?.destroy() } catch (_: Throwable) { }
                if (activeProcess === process) activeProcess = null
            }
        }
    }

    private fun clearStaleCaptureCache() {
        val dir = File(cacheDir, "draft-capture")
        dir.listFiles()?.forEach { file ->
            try { file.delete() } catch (_: Throwable) { }
        }
        getSharedPreferences("draft_helper", MODE_PRIVATE).edit()
            .remove("last_capture_path").apply()
    }

    private fun destroyRemoteProcess() {
        val process = activeProcess
        activeProcess = null
        try { process?.destroy() } catch (_: Throwable) { }
    }

    private fun finishService(startId: Int? = null) {
        handler.removeCallbacks(tick)
        handler.removeCallbacks(captureTimeout)
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (startId != null) stopSelf(startId) else stopSelf()
    }

    private fun sendError(message: String) {
        sendPackageBroadcast(ACTION_ERROR) { putExtra(EXTRA_ERROR, message) }
    }

    private fun sendPackageBroadcast(action: String, fill: Intent.() -> Unit = {}) {
        sendBroadcast(Intent(action).setPackage(packageName).apply(fill))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Draft Helper Shizuku capture",
            NotificationManager.IMPORTANCE_LOW
        ).apply { description = "Countdown dan status screenshot Draft Helper melalui Shizuku" }
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(channel)
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        handler.removeCallbacks(captureTimeout)
        destroyRemoteProcess()
        captureExecutor.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
