package com.gamespace.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

class PermissionGateActivity : GameSuiteActivity() {

    private var navigatedToLibrary = false

    private val shizukuStatusListener: (ShizukuManager.ConnectionStatus) -> Unit = {
        if (!isFinishing && !isDestroyed) refreshAll()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_permission_gate)
        NotificationPermissionHelper.requestOnce(this)
        ShizukuManager.addStatusListener(shizukuStatusListener)

        findViewById<Button>(R.id.btnOverlay).setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        findViewById<Button>(R.id.btnShizuku).setOnClickListener {
            when (ShizukuManager.refreshStatus(this, autoBind = false).state) {
                ShizukuManager.ConnectionState.NOT_INSTALLED -> android.widget.Toast.makeText(
                    this, "Install aplikasi Shizuku terlebih dahulu.", android.widget.Toast.LENGTH_LONG
                ).show()
                ShizukuManager.ConnectionState.NOT_RUNNING -> {
                    val launched = ShizukuManager.openShizukuApp(this)
                    android.widget.Toast.makeText(
                        this,
                        if (launched) "Mulai layanan Shizuku, lalu kembali ke Game Suite."
                        else "Jalankan Shizuku melalui Wireless debugging atau root.",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
                ShizukuManager.ConnectionState.PERMISSION_REQUIRED -> {
                    val requested = ShizukuManager.requestPermission()
                    if (!requested && ShizukuManager.isPermissionRequestInFlight()) {
                        android.widget.Toast.makeText(
                            this, "Menunggu konfirmasi Shizuku…", android.widget.Toast.LENGTH_SHORT
                        ).show()
                    } else if (!requested && !ShizukuManager.hasPermission()) {
                        android.widget.Toast.makeText(
                            this,
                            ShizukuManager.permissionErrorDetail() ?: "Permintaan izin belum dapat dikirim. Periksa layanan Shizuku lalu coba lagi.",
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                }
                ShizukuManager.ConnectionState.CONNECTING -> android.widget.Toast.makeText(
                    this, "Menunggu konfirmasi Shizuku…", android.widget.Toast.LENGTH_SHORT
                ).show()
                ShizukuManager.ConnectionState.READY -> refreshAll()
                ShizukuManager.ConnectionState.ERROR -> {
                    if (ShizukuManager.hasPermission() && !ShizukuManager.areRuntimeProcessesReady()) {
                        ShizukuManager.retryRuntimePrewarm(this)
                        android.widget.Toast.makeText(this, "Mengulang persiapan proses Shizuku Game Suite…", android.widget.Toast.LENGTH_SHORT).show()
                    } else {
                        val message = ShizukuManager.lastError() ?: "Koneksi Shizuku perlu diperiksa."
                        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        findViewById<Button>(R.id.btnUsage).setOnClickListener {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
        findViewById<Button>(R.id.btnDnd).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
        findViewById<Button>(R.id.btnWriteSettings).setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        }
        findViewById<Button>(R.id.btnMic).setOnClickListener {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 77)
        }
        findViewById<Button>(R.id.btnContinue).setOnClickListener {
            openCodexOrLibrary()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshAll()
    }

    override fun onResume() {
        super.onResume()
        refreshAll()
    }

    private fun micGranted(): Boolean =
        ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun refreshAll() {
        val overlayOk = Settings.canDrawOverlays(this)
        val shizukuStatus = ShizukuManager.refreshStatus(this, autoBind = true)
        val shizukuOk = ShizukuManager.areRuntimeProcessesReady()
        val usageOk = ForegroundAppDetector.hasUsageAccess(this)
        val dndOk = DndController.isGranted(this)
        val writeSettingsOk = BrightnessController.isGranted(this)
        val micOk = micGranted()
        setStatus(R.id.txtOverlayStatus, "Overlay", overlayOk)
        findViewById<TextView>(R.id.txtShizukuStatus).apply {
            text = "Shizuku / NewProcess Reflection - ${shizukuStatus.message}"
            setTextColor(resources.getColor(
                if (shizukuOk) R.color.accent else R.color.text_secondary,
                theme
            ))
        }
        setStatus(R.id.txtUsageStatus, "Usage Access", usageOk)
        setStatus(R.id.txtDndStatus, "DND", dndOk)
        setStatus(R.id.txtWriteSettingsStatus, "Brightness", writeSettingsOk)
        setStatus(R.id.txtMicStatus, "Mikrofon", micOk)
        val allOk = overlayOk && shizukuOk && usageOk && dndOk && writeSettingsOk && micOk
        findViewById<Button>(R.id.btnContinue).isEnabled = allOk

        if (allOk && !navigatedToLibrary) {
            getSharedPreferences("gamesuite_first_run", MODE_PRIVATE)
                .edit().putBoolean("access_setup_complete", true).apply()
            openCodexOrLibrary()
        }
    }

    private fun openCodexOrLibrary() {
        if (navigatedToLibrary || isFinishing || isDestroyed) return
        navigatedToLibrary = true
        val prefs = getSharedPreferences("gamesuite_first_run", MODE_PRIVATE)
        val guideComplete = prefs.getBoolean("library_codex_complete", false)
        val destination = if (guideComplete) GameListActivity::class.java else LibraryAboutActivity::class.java
        val intent = Intent(this, destination)
        if (!guideComplete) intent.putExtra(LibraryAboutActivity.EXTRA_ONBOARDING, true)
        startActivity(intent)
        overridePendingTransition(R.anim.gs_smooth_enter, R.anim.gs_smooth_exit)
        finish()
    }

    private fun setStatus(viewId: Int, label: String, ok: Boolean) {
        findViewById<TextView>(viewId).apply {
            text = if (ok) "$label - OK" else "$label - belum"
            setTextColor(resources.getColor(if (ok) R.color.accent else R.color.text_primary, theme))
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        ShizukuManager.removeStatusListener(shizukuStatusListener)
    }
}
