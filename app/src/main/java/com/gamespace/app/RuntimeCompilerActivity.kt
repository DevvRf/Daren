package com.gamespace.app

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import kotlin.concurrent.thread

class RuntimeCompilerActivity : GameSuiteActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_runtime_compiler)

        val edtPackage = findViewById<EditText>(R.id.edtTargetPackage)
        val modeGroup = findViewById<RadioGroup>(R.id.modeGroup)
        val txtOutput = findViewById<TextView>(R.id.txtCompileOutput)

        // Runtime Compiler can be opened directly from GameListActivity.
        // Do not depend on MainActivity having been opened first.
        ShizukuManager.ensureServiceBound(this)

        findViewById<Button>(R.id.btnCheckStatus).setOnClickListener {
            val pkg = edtPackage.text.toString().trim()

            txtOutput.text = "Checking privileged access..."

            ShizukuManager.ensureServiceBound(this)

            thread {
                val accessError = waitForPrivilegedAccess()

                val result = if (accessError != null) {
                    accessError
                } else {
                    RuntimeCompilerManager.currentStatus(pkg)
                        ?: "Tidak bisa membaca status ART. Periksa package name atau output dumpsys."
                }

                runOnUiThread {
                    txtOutput.text = result
                }
            }
        }

        findViewById<Button>(R.id.btnCompile).setOnClickListener {
            val pkg = edtPackage.text.toString().trim()

            if (pkg.isEmpty()) {
                txtOutput.text = "Isi package name dulu."
                return@setOnClickListener
            }

            val mode = when (modeGroup.checkedRadioButtonId) {
                R.id.radioSpeed -> RuntimeCompilerManager.CompileMode.SPEED
                R.id.radioSpeedProfile -> RuntimeCompilerManager.CompileMode.SPEED_PROFILE
                else -> RuntimeCompilerManager.CompileMode.VERIFY
            }

            AlertDialog.Builder(this)
                .setTitle("Konfirmasi kompilasi")
                .setMessage(
                    "Target: $pkg\nMode: ${mode.label}\n${mode.note}\n\n" +
                        "Ini TIDAK menjamin kenaikan FPS otomatis dan butuh akses privileged " +
                        "(Shizuku/root). Lanjutkan?"
                )
                .setPositiveButton("Jalankan") { _, _ ->
                    txtOutput.text = "Connecting to privileged service..."

                    ShizukuManager.ensureServiceBound(this)

                    thread {
                        val accessError = waitForPrivilegedAccess()

                        if (accessError != null) {
                            runOnUiThread {
                                txtOutput.text = accessError
                            }
                            return@thread
                        }

                        runOnUiThread {
                            txtOutput.text = "Running ART compilation..."
                        }

                        val result = RuntimeCompilerManager.compile(pkg, mode)

                        runOnUiThread {
                            txtOutput.text =
                                "Success: ${result.success}\nOutput: ${result.rawOutput}"
                        }
                    }
                }
                .setNegativeButton("Batal", null)
                .show()
        }
    }

    /**
     * Called only from a worker thread.
     * Shizuku permission and UserService readiness are different states.
     */
    private fun waitForPrivilegedAccess(): String? {

        if (ShizukuManager.hasPermission() &&
            !ShizukuManager.isServiceReady()
        ) {
            val ready = ShizukuManager.awaitServiceReady(6000L)

            // Keep the existing root fallback.
            if (!ready && !RootUtils.isRootAvailable()) {
                val detail = ShizukuManager.lastBindError()

                return buildString {
                    append("Shizuku permission is granted, but UserService did not connect.")
                    append("\nWaited 6 seconds.")

                    if (!detail.isNullOrBlank()) {
                        append("\nBinding error: ")
                        append(detail)
                    }

                    append("\nCheck that Shizuku is running, then reopen this screen.")
                }
            }
        }

        if (!PrivilegedExec.isAvailable()) {
            val shizukuStatus = ShizukuManager.refreshStatus(this, autoBind = false)
            return when (shizukuStatus.state) {
                ShizukuManager.ConnectionState.NOT_INSTALLED ->
                    "Shizuku is not installed. Install and start Shizuku first."
                ShizukuManager.ConnectionState.NOT_RUNNING ->
                    "Shizuku is installed but not running. Start its service, then return to Game Suite."
                ShizukuManager.ConnectionState.PERMISSION_REQUIRED ->
                    "Shizuku is running, but Game Suite has not been granted permission."
                ShizukuManager.ConnectionState.CONNECTING ->
                    "Shizuku UserService is still connecting. Try again after the connection check completes."
                ShizukuManager.ConnectionState.ERROR ->
                    "Shizuku connection failed: ${shizukuStatus.message}"
                ShizukuManager.ConnectionState.READY ->
                    "No privileged backend available. Recheck the Shizuku or root connection."
            }
        }

        return null
    }
}
