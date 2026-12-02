package com.gamespace.app

import android.os.Bundle
import android.widget.Button
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread
import kotlin.math.abs
import androidx.appcompat.app.AppCompatActivity

class DisplayControllerActivity : AppCompatActivity() {
    private lateinit var currentRateText: TextView
    private lateinit var rateGroup: RadioGroup
    private var rates: List<Float> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_display_controller)

        currentRateText = findViewById(R.id.txtCurrentRate)
        rateGroup = findViewById(R.id.rateGroup)
        rates = DisplayController.supportedRefreshRates(this)
        refreshCurrentRateLabel()

        rates.forEachIndexed { index, hz ->
            val radio = RadioButton(this).apply {
                text = "${hz.toInt()} Hz"
                id = index + 1000
                setTextColor(resources.getColor(R.color.text_primary, theme))
            }
            rateGroup.addView(radio)
        }
        if (rates.isNotEmpty()) {
            val current = DisplayController.currentRefreshRate(this)
            val selectedIndex = rates.indices.minByOrNull { abs(rates[it] - current) } ?: 0
            (rateGroup.getChildAt(selectedIndex) as? RadioButton)?.isChecked = true
        }
        findViewById<Button>(R.id.btnApplyRate).isEnabled = rates.isNotEmpty()
        findViewById<TextView>(R.id.txtSupportedInfo).text = if (rates.isEmpty()) {
            "Tidak ada mode refresh rate yang dilaporkan layar."
        } else {
            "Pilihan berasal dari mode layar yang benar-benar dilaporkan perangkat. Pengaturan sistem memerlukan Shizuku/root dan dapat dibatasi firmware."
        }

        findViewById<Button>(R.id.btnApplyRate).setOnClickListener {
            val index = rateGroup.checkedRadioButtonId - 1000
            if (index !in rates.indices) return@setOnClickListener
            if (!PrivilegedExec.isAvailable()) {
                Toast.makeText(this, "Shizuku/root belum siap", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val target = rates[index]
            findViewById<Button>(R.id.btnApplyRate).isEnabled = false
            thread(name = "gamesuite-refresh-rate") {
                val commandAccepted = DisplayController.setSystemWideRefreshRate(target)
                var actual = DisplayController.currentRefreshRate(this)
                for (attempt in 0 until 8) {
                    if (abs(actual - target) <= 1.5f) break
                    try { Thread.sleep(250L) } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                    actual = DisplayController.currentRefreshRate(this)
                }
                runOnUiThread {
                    findViewById<Button>(R.id.btnApplyRate).isEnabled = true
                    refreshCurrentRateLabel()
                    val message = when {
                        !commandAccepted -> "Sistem menolak pengaturan refresh rate."
                        abs(actual - target) <= 1.5f -> "Refresh rate terverifikasi: ${actual.toInt()} Hz"
                        else -> "Perintah tersimpan, tetapi layar masih berjalan ${String.format(java.util.Locale.US, "%.1f", actual)} Hz. Firmware dapat membatasi perubahan."
                    }
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                }
            }
        }

        findViewById<Button>(R.id.btnResetRate).setOnClickListener {
            if (!PrivilegedExec.isAvailable()) {
                Toast.makeText(this, "Shizuku/root belum siap", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            findViewById<Button>(R.id.btnResetRate).isEnabled = false
            thread(name = "gamesuite-refresh-reset") {
                val accepted = DisplayController.resetSystemWideRefreshRate()
                try { Thread.sleep(850L) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
                val actual = DisplayController.currentRefreshRate(this)
                runOnUiThread {
                    findViewById<Button>(R.id.btnResetRate).isEnabled = true
                    refreshCurrentRateLabel()
                    Toast.makeText(
                        this,
                        if (accepted) "Batas refresh rate direset · saat ini ${actual.toInt()} Hz" else "Gagal mereset pengaturan refresh rate",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun refreshCurrentRateLabel() {
        val rate = DisplayController.currentRefreshRate(this)
        currentRateText.text = "Refresh rate terdeteksi sekarang: ${String.format(java.util.Locale.US, "%.1f", rate)} Hz"
    }
}
