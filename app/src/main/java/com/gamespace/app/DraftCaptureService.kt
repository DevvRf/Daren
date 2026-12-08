package com.gamespace.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import androidx.core.app.NotificationCompat
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One-shot MediaProjection capture. The user chooses the delay before granting screen-capture consent. */
class DraftCaptureService : Service() {
    companion object {
        const val ACTION_START = "com.gamespace.app.draftcapture.START"
        const val ACTION_PROGRESS = "com.gamespace.app.draftcapture.PROGRESS"
        const val ACTION_SAVED = "com.gamespace.app.draftcapture.SAVED"
        const val ACTION_ERROR = "com.gamespace.app.draftcapture.ERROR"
        const val EXTRA_RESULT_CODE = "capture_result_code"
        const val EXTRA_RESULT_DATA = "capture_result_data"
        const val EXTRA_DELAY_SECONDS = "capture_delay_seconds"
        const val EXTRA_REMAINING = "capture_remaining"
        const val EXTRA_PATH = "capture_path"
        const val EXTRA_ERROR = "capture_error"
        private const val CHANNEL_ID = "draft_helper_capture"
        private const val NOTIFICATION_ID = 8421
    }

    private val handler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var remainingSeconds = 3
    private var captureStarted = false

    private val tick = object : Runnable {
        override fun run() {
            if (captureStarted) return
            sendPackageBroadcast(ACTION_PROGRESS) { putExtra(EXTRA_REMAINING, remainingSeconds) }
            if (remainingSeconds <= 0) {
                captureStarted = true
                captureFrame()
            } else {
                remainingSeconds -= 1
                handler.postDelayed(this, 1000L)
            }
        }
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
        try {
            startCaptureForeground(remainingSeconds)
            startProjection(intent)
            handler.removeCallbacks(tick)
            handler.post(tick)
        } catch (error: Exception) {
            sendError(error.message ?: "Tidak dapat memulai screen capture")
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun startCaptureForeground(delay: Int) {
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("Game Suite · Draft Helper")
            .setContentText("Screenshot draft akan diambil dalam $delay detik")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @Suppress("DEPRECATION")
    private fun startProjection(startIntent: Intent) {
        val resultCode = startIntent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val permissionData: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            startIntent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            startIntent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        require(resultCode != 0 && permissionData != null) { "Izin screen capture tidak valid" }

        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val activeProjection = manager.getMediaProjection(resultCode, permissionData)
        projection = activeProjection
        activeProjection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                handler.removeCallbacks(tick)
                releaseCaptureResources()
                stopSelf()
            }
        }, handler)

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager)
            .defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels.coerceAtLeast(1)
        val height = metrics.heightPixels.coerceAtLeast(1)
        val density = metrics.densityDpi.coerceAtLeast(1)

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
        imageReader = reader
        virtualDisplay = activeProjection.createVirtualDisplay(
            "GameSuiteDraftCapture",
            width,
            height,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )
        require(virtualDisplay != null) { "Virtual display gagal dibuat" }
    }

    private fun captureFrame() {
        try {
            val reader = imageReader ?: error("ImageReader tidak siap")
            val image = reader.acquireLatestImage() ?: error("Frame belum tersedia; ulangi screenshot")
            val bitmap = image.use { frame ->
                val plane = frame.planes.firstOrNull() ?: error("Data screenshot kosong")
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                require(pixelStride > 0) { "Format pixel screenshot tidak didukung" }
                val rowPadding = (rowStride - pixelStride * frame.width).coerceAtLeast(0)
                val paddedWidth = frame.width + rowPadding / pixelStride
                val padded = Bitmap.createBitmap(paddedWidth, frame.height, Bitmap.Config.ARGB_8888)
                padded.copyPixelsFromBuffer(plane.buffer)
                val cropped = if (paddedWidth == frame.width) padded else
                    Bitmap.createBitmap(padded, 0, 0, frame.width, frame.height)
                if (cropped !== padded) padded.recycle()
                cropped
            }

            val pictures = getExternalFilesDir(Environment.DIRECTORY_PICTURES)
                ?: File(filesDir, "captures")
            if (!pictures.exists() && !pictures.mkdirs()) error("Folder screenshot tidak dapat dibuat")
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val output = File(pictures, "GameSuite-Draft-$stamp.jpg")
            FileOutputStream(output).use { stream ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, stream)) error("Gagal menyimpan JPEG")
                stream.flush()
            }
            bitmap.recycle()

            getSharedPreferences("draft_helper", MODE_PRIVATE).edit()
                .putString("last_capture_path", output.absolutePath)
                .apply()
            sendPackageBroadcast(ACTION_SAVED) { putExtra(EXTRA_PATH, output.absolutePath) }
        } catch (error: Exception) {
            sendError(error.message ?: "Screenshot gagal disimpan")
        } finally {
            releaseCaptureResources()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun sendError(message: String) {
        sendPackageBroadcast(ACTION_ERROR) { putExtra(EXTRA_ERROR, message) }
    }

    private fun sendPackageBroadcast(action: String, fill: Intent.() -> Unit = {}) {
        val message = Intent(action).setPackage(packageName).apply(fill)
        sendBroadcast(message)
    }

    private fun releaseCaptureResources() {
        try { virtualDisplay?.release() } catch (_: Exception) { }
        virtualDisplay = null
        try { imageReader?.close() } catch (_: Exception) { }
        imageReader = null
        val activeProjection = projection
        projection = null
        try { activeProjection?.stop() } catch (_: Exception) { }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Draft Helper screen capture",
            NotificationManager.IMPORTANCE_LOW
        ).apply { description = "Status screen capture untuk Draft Helper" }
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(channel)
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        releaseCaptureResources()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
