package com.gamespace.app

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.UUID

/** Local app hangar; only launchable installed apps can be added as games. */
class AddGameActivity : GameSuiteActivity() {
    private lateinit var adapter: InstalledGameAdapter
    private lateinit var allApps: List<InstalledGameApp>
    private var selected: InstalledGameApp? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        setContentView(R.layout.activity_add_game)
        val recycler = findViewById<RecyclerView>(R.id.recyclerInstalledGames)
        recycler.layoutManager = LinearLayoutManager(this, RecyclerView.VERTICAL, false)
        adapter = InstalledGameAdapter(emptyList()) { app ->
            selected = app
            findViewById<Button>(R.id.btnConfirmAddGame).isEnabled = true
            findViewById<TextView>(R.id.txtSelectedApp).text = "SELECTED  /  ${app.label}"
        }
        recycler.adapter = adapter
        allApps = loadLaunchableApps()
        adapter.submitList(allApps)
        findViewById<TextView>(R.id.txtInstalledCount).text = "${allApps.size} APPS DETECTED"
        findViewById<Button>(R.id.btnConfirmAddGame).isEnabled = false
        findViewById<Button>(R.id.btnCancelAddGame).setOnClickListener { finish() }
        findViewById<Button>(R.id.btnConfirmAddGame).setOnClickListener { addSelectedGame() }
        findViewById<Button>(R.id.btnAddByPackage).setOnClickListener { addManualPackage() }
        findViewById<EditText>(R.id.editSearchApps).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = filterApps(s?.toString().orEmpty())
            override fun afterTextChanged(s: Editable?) = Unit
        })
        findViewById<TextView>(R.id.txtSelectedApp).text = "SELECT AN APP TO ADD TO YOUR HANGAR"
        findViewById<TextView>(R.id.txtEmptyApps).visibility = if (allApps.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun loadLaunchableApps(): List<InstalledGameApp> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return runCatching {
            packageManager.queryIntentActivities(launcher, PackageManager.MATCH_DEFAULT_ONLY)
                .asSequence()
                .mapNotNull { info -> info.activityInfo?.let { activityInfo -> info to activityInfo } }
                .filter { (_, activityInfo) -> activityInfo.packageName != packageName }
                .distinctBy { (_, activityInfo) -> activityInfo.packageName }
                .mapNotNull { (info, activityInfo) ->
                    runCatching {
                        InstalledGameApp(
                            label = info.loadLabel(packageManager).toString(),
                            packageName = activityInfo.packageName,
                            icon = info.loadIcon(packageManager),
                        )
                    }.getOrNull()
                }
                .sortedBy { it.label.lowercase() }
                .toList()
        }.getOrElse {
            Toast.makeText(this, "Daftar aplikasi tidak dapat dibaca.", Toast.LENGTH_SHORT).show()
            emptyList()
        }
    }

    private fun filterApps(query: String) {
        val q = query.trim().lowercase()
        val filtered = if (q.isEmpty()) allApps else allApps.filter {
            it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
        adapter.submitList(filtered)
        findViewById<TextView>(R.id.txtEmptyApps).visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        if (selected != null && filtered.none { it.packageName == selected?.packageName }) {
            selected = null
            findViewById<Button>(R.id.btnConfirmAddGame).isEnabled = false
            findViewById<TextView>(R.id.txtSelectedApp).text = "SELECT AN APP TO ADD TO YOUR HANGAR"
        }
    }

    private fun addManualPackage() {
        val field = findViewById<EditText>(R.id.editManualPackage)
        val pkg = field.text.toString().trim()
        if (pkg.isEmpty() || !pkg.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))) {
            field.error = "Masukkan package name yang valid"
            return
        }
        try {
            val info = packageManager.getApplicationInfo(pkg, 0)
            val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
            if (launchIntent == null) {
                Toast.makeText(this, "Package terpasang, tetapi tidak memiliki activity peluncuran yang dapat diakses.", Toast.LENGTH_LONG).show()
                return
            }
            val app = InstalledGameApp(
                label = packageManager.getApplicationLabel(info).toString(),
                packageName = pkg,
                icon = packageManager.getApplicationIcon(info)
            )
            selected = app
            findViewById<TextView>(R.id.txtSelectedApp).text = "MANUAL PACKAGE  /  ${app.label}"
            addSelectedGame()
        } catch (_: PackageManager.NameNotFoundException) {
            field.error = "Package tidak ditemukan / belum terpasang"
            Toast.makeText(this, "Aplikasi dengan package $pkg tidak ditemukan di perangkat.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal membaca package: ${e.message ?: "unknown error"}", Toast.LENGTH_LONG).show()
        }
    }

    private fun addSelectedGame() {
        val app = selected ?: return
        val store = GameProfileStore(this)
        if (store.loadAll().any { it.packageName == app.packageName }) {
            Toast.makeText(this, "${app.label} sudah ada di Library.", Toast.LENGTH_SHORT).show()
            return
        }
        store.upsert(GameProfile(UUID.randomUUID().toString(), app.label, app.packageName))
        setResult(Activity.RESULT_OK)
        finish()
    }
}
