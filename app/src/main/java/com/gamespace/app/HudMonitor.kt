package com.gamespace.app

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import java.io.File

/**
 * Snapshot data HUD. Semua nilai null = TIDAK tersedia (ditampilkan "N/A"), tidak pernah dikarang.
 * tempIsCpu = true  -> suhu dari sensor thermal bernama "cpu"
 * tempIsCpu = false -> suhu dari baterai (diberi label BAT di UI)
 */
data class HudStats(
    val fps: Int?,
    val tempC: Float?,
    val tempIsCpu: Boolean,
    val cpuPercent: Float?,
    val ramUsedMb: Long,
    val ramTotalMb: Long,
    val refreshHz: Float,
    val thermalStatus: Int?
)

/**
 * Sampler ringan yang berjalan di thread background (bukan main thread) dan hanya aktif
 * saat HUD terbuka. Hasil dikirim ke main thread lewat [onUpdate].
 */
class HudMonitor(
    private val context: Context,
    private val onUpdate: (HudStats) -> Unit
) {
    companion object {
        private const val INTERVAL_MS = 1500L
        private val ZONE_PATH = Regex("^/sys/class/thermal/thermal_zone\\d+$")
    }

    private val main = Handler(Looper.getMainLooper())
    private var thread: HandlerThread? = null
    private var bg: Handler? = null
    @Volatile private var running = false

    // CPU
    private var prevTotal = 0L
    private var prevIdle = 0L
    private var cpuViaShell = false

    // Suhu CPU
    private var cpuZonePath: String? = null
    private var zoneScanTick = 0

    // FPS (hanya untuk game aktif)
    private var fpsProfileId: String? = null
    private var fpsPackage: String? = null
    private var tick = 0

    fun start() {
        if (running) return
        running = true
        val t = HandlerThread("gs-hud-monitor")
        t.start()
        thread = t
        val h = Handler(t.looper)
        bg = h
        h.post(sampler)
    }

    fun stop() {
        running = false
        bg?.removeCallbacksAndMessages(null)
        thread?.quitSafely()
        thread = null
        bg = null
        main.removeCallbacksAndMessages(null)
        prevTotal = 0L
        prevIdle = 0L
    }

    private val sampler = object : Runnable {
        override fun run() {
            if (!running) return
            val stats = try { sample() } catch (e: Exception) { null }
            if (stats != null && running) main.post { if (running) onUpdate(stats) }
            if (running) bg?.postDelayed(this, INTERVAL_MS)
        }
    }

    private fun sample(): HudStats {
        tick++

        // RAM perangkat (bukan RAM aplikasi)
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val totalMb = mi.totalMem / (1024 * 1024)
        val usedMb = (mi.totalMem - mi.availMem) / (1024 * 1024)

        // Baterai (sticky intent, tanpa receiver)
        val batt = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val battTemp = batt?.getIntExtra("temperature", Int.MIN_VALUE)
            ?.takeIf { it != Int.MIN_VALUE }?.let { it / 10f }

        val cpuTemp = readCpuTemp()
        val thermal = if (Build.VERSION.SDK_INT >= 29) {
            try {
                (context.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus
            } catch (e: Exception) { null }
        } else null

        return HudStats(
            fps = readFps(),
            tempC = cpuTemp ?: battTemp,
            tempIsCpu = cpuTemp != null,
            cpuPercent = readCpuPercent(),
            ramUsedMb = usedMb,
            ramTotalMb = totalMb,
            refreshHz = DisplayController.currentRefreshRate(context),
            thermalStatus = thermal
        )
    }

    // ---------- CPU ----------

    private fun readStatLine(): String? {
        if (!cpuViaShell) {
            val direct = try {
                File("/proc/stat").bufferedReader().use { it.readLine() }
            } catch (e: Exception) { null }
            if (direct != null && direct.startsWith("cpu")) return direct
            cpuViaShell = true
        }
        if (!PrivilegedExec.isAvailable()) return null
        return PrivilegedExec.run("head -n 1 /proc/stat")?.lineSequence()?.firstOrNull { it.startsWith("cpu") }
    }

    private fun readCpuPercent(): Float? {
        val line = readStatLine() ?: return null
        val parts = line.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
        if (parts.size < 5) return null
        val idle = parts[3] + parts[4]
        val total = parts.take(8).sum()
        val dTotal = total - prevTotal
        val dIdle = idle - prevIdle
        val first = prevTotal == 0L
        prevTotal = total
        prevIdle = idle
        if (first || dTotal <= 0L) return null
        return ((dTotal - dIdle).toFloat() / dTotal * 100f).coerceIn(0f, 100f)
    }

    // ---------- Suhu CPU (sensor thermal bernama "cpu") ----------

    private fun readCpuTemp(): Float? {
        if (cpuZonePath == null && (zoneScanTick == 0 || tick - zoneScanTick >= 20)) {
            zoneScanTick = tick
            cpuZonePath = findCpuZone()
        }
        val path = cpuZonePath ?: return null
        val raw = readFileText("$path/temp")?.trim()?.toFloatOrNull() ?: return null
        val c = when {
            raw > 1000f -> raw / 1000f
            raw > 150f -> raw / 10f
            else -> raw
        }
        return if (c in 5f..125f) c else null
    }

    private fun findCpuZone(): String? {
        val names = try {
            File("/sys/class/thermal").listFiles()?.map { it.absolutePath }
                ?.filter { ZONE_PATH.matches(it) }
        } catch (e: Exception) { null }
        val zones = if (!names.isNullOrEmpty()) names else {
            if (!PrivilegedExec.isAvailable()) return null
            PrivilegedExec.run("ls -d /sys/class/thermal/thermal_zone*")
                ?.lineSequence()?.map { it.trim() }?.filter { ZONE_PATH.matches(it) }?.toList()
        } ?: return null
        for (z in zones) {
            val type = readFileText("$z/type")?.trim() ?: continue
            if (type.contains("cpu", ignoreCase = true)) return z
        }
        return null
    }

    private fun readFileText(path: String): String? {
        val direct = try { File(path).readText() } catch (e: Exception) { null }
        if (direct != null) return direct
        if (!PrivilegedExec.isAvailable()) return null
        if (!path.startsWith("/sys/class/thermal/thermal_zone")) return null
        return PrivilegedExec.run("cat $path")
    }

    // ---------- FPS (estimasi, hanya game aktif + butuh Shizuku/root) ----------

    private fun readFps(): Int? {
        val pid = GameSessionManager.currentProfileId
        if (pid == null) { fpsProfileId = null; fpsPackage = null; return null }
        if (!PrivilegedExec.isAvailable()) return null
        if (pid != fpsProfileId) {
            fpsProfileId = pid
            fpsPackage = GameProfileStore(context).loadAll().firstOrNull { it.id == pid }?.packageName
        }
        val pkg = fpsPackage ?: return null
        return PrivilegedExec.estimateFps(pkg)
    }
}
