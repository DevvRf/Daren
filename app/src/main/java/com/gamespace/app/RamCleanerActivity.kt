package com.gamespace.app

import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.concurrent.thread

class RamCleanerActivity : GameSuiteActivity() {

    private lateinit var adapter: BackgroundAppAdapter
    private lateinit var txtRamUsage: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ram_cleaner)

        txtRamUsage = findViewById(R.id.txtRamUsage)
        val recycler = findViewById<RecyclerView>(R.id.recyclerBackgroundApps)
        val cleanAllButton = findViewById<Button>(R.id.btnCleanAll)
        recycler.layoutManager = LinearLayoutManager(this)
        cleanAllButton.isEnabled = RamCleaner.canCleanThirdPartyApps()
        adapter = BackgroundAppAdapter(emptyList(), packageManager) { app ->
            thread(name = "gamesuite-stop-background-app") {
                val stopped = RamCleaner.killBackground(this, app.packageName)
                runOnUiThread {
                    Toast.makeText(
                        this,
                        if (stopped) "Permintaan menghentikan ${app.label} dikirim" else "Android tidak mengizinkan proses ini dihentikan",
                        Toast.LENGTH_SHORT
                    ).show()
                    refresh()
                }
            }
        }
        recycler.adapter = adapter

        cleanAllButton.setOnClickListener {
            thread {
                val result = RamCleaner.cleanAllDetailed(this)
                runOnUiThread {
                    val message = when {
                        result.restrictedByAndroid -> "Android 14+ membatasi API pembersihan aplikasi lain. CUBEREACTOR tidak akan memalsukan hasil atau memaksa menghentikan aplikasi."
                        result.attemptedApps == 0 -> "Tidak ada aplikasi cached yang aman untuk dihentikan"
                        else ->
                        "${result.attemptedApps} aplikasi diproses · perubahan RAM tersedia terukur: ${result.freedMb} MB"
                    }
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                    refresh()
                }
            }
        }

        refresh()
    }

    private fun refresh() {
        thread(name = "gamesuite-ram-refresh") {
            val available = RamCleaner.availableMb(this)
            val restricted = RamCleaner.isThirdPartyCleanupRestricted()
            val canClean = RamCleaner.canCleanThirdPartyApps()
            val apps = RamCleaner.listBackgroundApps(this)
            val status = when {
                restricted && !canClean ->
                    "$available MB tersedia\nAndroid 14+ memerlukan Shizuku/root untuk menghentikan aplikasi lain secara aman."
                restricted ->
                    "$available MB tersedia\nMode Android 14+: aplikasi latar dihentikan satu per satu melalui Shizuku/root."
                else -> "$available MB tersedia"
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                txtRamUsage.text = status
                adapter.submitList(apps)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }
}
