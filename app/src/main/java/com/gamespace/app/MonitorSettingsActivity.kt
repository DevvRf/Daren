package com.gamespace.app

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MonitorSettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_monitor_settings)

        val checks = mapOf(
            "fps" to findViewById<CheckBox>(R.id.checkMonitorFps),
            "cpu" to findViewById<CheckBox>(R.id.checkMonitorCpu),
            "gpu" to findViewById<CheckBox>(R.id.checkMonitorGpu),
            "ram" to findViewById<CheckBox>(R.id.checkMonitorRam),
            "temperature" to findViewById<CheckBox>(R.id.checkMonitorTemperature),
            "battery" to findViewById<CheckBox>(R.id.checkMonitorBattery),
            "clock" to findViewById<CheckBox>(R.id.checkMonitorClock)
        )

        val saved = MonitorSettingsStore.load(this)
        checks["fps"]?.isChecked = saved.fps
        checks["cpu"]?.isChecked = saved.cpu
        checks["gpu"]?.isChecked = saved.gpu
        checks["ram"]?.isChecked = saved.ram
        checks["temperature"]?.isChecked = saved.temperature
        checks["battery"]?.isChecked = saved.battery
        checks["clock"]?.isChecked = saved.clock

        findViewById<Button>(R.id.btnSaveMonitorSettings).setOnClickListener {
            val selected = MonitorMetrics(
                fps = checks.getValue("fps").isChecked,
                cpu = checks.getValue("cpu").isChecked,
                gpu = checks.getValue("gpu").isChecked,
                ram = checks.getValue("ram").isChecked,
                temperature = checks.getValue("temperature").isChecked,
                battery = checks.getValue("battery").isChecked,
                clock = checks.getValue("clock").isChecked
            )
            MonitorSettingsStore.save(this, selected)
            if (OverlayService.isRunning) {
                startService(Intent(this, OverlayService::class.java).apply {
                    action = OverlayService.ACTION_SET_MONITOR_METRICS
                    putExtra(OverlayService.EXTRA_METRICS_JSON, org.json.JSONObject().apply {
                        put("fps", selected.fps)
                        put("cpu", selected.cpu)
                        put("gpu", selected.gpu)
                        put("ram", selected.ram)
                        put("temperature", selected.temperature)
                        put("battery", selected.battery)
                        put("clock", selected.clock)
                    }.toString())
                })
            }
            Toast.makeText(
                this,
                if (selected.hasAnyEnabled) "Monitor settings tersimpan" else "Pilihan kosong · Monitor tidak dapat dinyalakan sebelum memilih metrik",
                Toast.LENGTH_LONG
            ).show()
            finish()
        }
    }
}
