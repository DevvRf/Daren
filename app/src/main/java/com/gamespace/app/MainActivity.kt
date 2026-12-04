package com.gamespace.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import rikka.shizuku.Shizuku

/**
 * Pure permissions/settings screen. Reached from the home screen
 * (GameListActivity) via the "Izin" button. Per-game crosshair, color
 * preset, downscale and the actual start/stop overlay controls live in
 * GameCustomizeActivity instead.
 */
class MainActivity : GameSuiteActivity() {

    private lateinit var txtPrivilegeStatus: TextView

    private val shizukuPermissionListener =
        Shizuku.OnRequestPermissionResultListener { _, grantResult ->
            if (grantResult == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                ShizukuManager.ensureServiceBound(this)
            }
            refreshPrivilegeStatus()
        }

    private val shizukuStatusListener: (ShizukuManager.ConnectionStatus) -> Unit = {
        if (::txtPrivilegeStatus.isInitialized) refreshPrivilegeStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val btnGrantOverlay = findViewById<Button>(R.id.btnGrantOverlay)
        val btnGrantSettings = findViewById<Button>(R.id.btnGrantSettings)
        val btnGrantShizuku = findViewById<Button>(R.id.btnGrantShizuku)
        txtPrivilegeStatus = findViewById(R.id.txtPrivilegeStatus)

        findViewById<Button>(R.id.btnAccessManager).setOnClickListener {
            startActivity(Intent(this, AccessManagerActivity::class.java))
        }

        ShizukuManager.addPermissionResultListener(shizukuPermissionListener)
        ShizukuManager.addStatusListener(shizukuStatusListener)
        ShizukuManager.refreshStatus(this, autoBind = true)
        refreshPrivilegeStatus()

        btnGrantOverlay.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } else {
                Toast.makeText(this, "Overlay permission already granted", Toast.LENGTH_SHORT).show()
            }
        }

        btnGrantSettings.setOnClickListener {
            Toast.makeText(
                this,
                "Grant via: adb shell pm grant $packageName android.permission.WRITE_SECURE_SETTINGS" +
                    " — or it will fall back to root/Shizuku automatically if available.",
                Toast.LENGTH_LONG
            ).show()
        }

        btnGrantShizuku.setOnClickListener {
            when (ShizukuManager.refreshStatus(this, autoBind = false).state) {
                ShizukuManager.ConnectionState.NOT_INSTALLED -> Toast.makeText(
                    this,
                    "Shizuku belum terpasang. Instal aplikasi Shizuku terlebih dahulu.",
                    Toast.LENGTH_LONG
                ).show()
                ShizukuManager.ConnectionState.NOT_RUNNING -> {
                    val launched = ShizukuManager.openShizukuApp(this)
                    Toast.makeText(
                        this,
                        if (launched) "Mulai layanan Shizuku, lalu kembali ke Game Suite."
                        else "Buka Shizuku dan mulai layanan melalui Wireless debugging atau root.",
                        Toast.LENGTH_LONG
                    ).show()
                }
                ShizukuManager.ConnectionState.PERMISSION_REQUIRED -> ShizukuManager.requestPermission()
                ShizukuManager.ConnectionState.CONNECTING -> Toast.makeText(
                    this, "Game Suite sedang menghubungkan Shizuku…", Toast.LENGTH_SHORT
                ).show()
                ShizukuManager.ConnectionState.READY -> Toast.makeText(
                    this, "Shizuku dan UserService sudah terverifikasi.", Toast.LENGTH_SHORT
                ).show()
                ShizukuManager.ConnectionState.ERROR -> ShizukuManager.rebindUserService(this)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ShizukuManager.refreshStatus(this, autoBind = true)
        refreshPrivilegeStatus()
    }

    private fun refreshPrivilegeStatus() {
        val status = ShizukuManager.refreshStatus(this, autoBind = true)
        val mode = PrivilegedExec.activeMode()
        txtPrivilegeStatus.text = "Shizuku: ${status.message}\nPrivileged mode: ${mode.name.lowercase()}"
    }

    override fun onDestroy() {
        ShizukuManager.removeStatusListener(shizukuStatusListener)
        ShizukuManager.removePermissionResultListener(shizukuPermissionListener)
        super.onDestroy()
    }
}
