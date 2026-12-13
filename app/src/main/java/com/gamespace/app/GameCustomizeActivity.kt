package com.gamespace.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat

class GameCustomizeActivity : GameSuiteActivity() {

    companion object {
        const val EXTRA_GAME_ID = "game_id"
        const val EXTRA_REVEAL_FROM_LIBRARY = "reveal_from_library"
        private const val REQ_EDIT_CROSSHAIR = 501
    }

    private lateinit var store: GameProfileStore
    private lateinit var profile: GameProfile
    private var overlayRunning = false

    private lateinit var switchCrosshair: SwitchCompat
    private lateinit var colorGroup: RadioGroup
    private lateinit var rendererGroup: RadioGroup
    private lateinit var switchAutoApply: SwitchCompat
    private lateinit var seekDownscale: SeekBar
    private lateinit var txtDownscaleValue: TextView
    private lateinit var btnStartStop: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_game_customize)
        if (intent.getBooleanExtra(EXTRA_REVEAL_FROM_LIBRARY, false) && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            val destination = findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            destination?.apply {
                alpha = 0f
                post {
                    animate().cancel()
                    animate().alpha(1f)
                        .setDuration(520L)
                        .setInterpolator(android.view.animation.DecelerateInterpolator(1.35f))
                        .start()
                }
            }
        }
        val themeButton = findViewById<Button>(R.id.btnGameThemeStudio)
        findViewById<TextView>(R.id.txtGameTitle).tag = "gs-accent"
        fun applyGameAccent() = GameSuiteTheme.applyTree(findViewById(android.R.id.content), GameSuiteTheme.color(this))
        applyGameAccent()
        themeButton.setOnClickListener {
            if (PremiumFeatureAccess.requireUnlocked(this, PremiumFeature.THEME_STUDIO)) {
                GameSuiteTheme.showPicker(this) { applyGameAccent() }
            }
        }

        store = GameProfileStore(this)
        val gameId = intent.getStringExtra(EXTRA_GAME_ID)
        profile = store.loadAll().firstOrNull { it.id == gameId } ?: run {
            finish(); return
        }

        findViewById<TextView>(R.id.txtGameTitle).text = profile.displayName

        switchCrosshair = findViewById(R.id.switchCrosshair)
        colorGroup = findViewById(R.id.colorGroup)
        rendererGroup = findViewById(R.id.rendererGroup)
        switchAutoApply = findViewById(R.id.switchAutoApply)
        seekDownscale = findViewById(R.id.seekDownscale)
        txtDownscaleValue = findViewById(R.id.txtDownscaleValue)
        btnStartStop = findViewById(R.id.btnStartStop)
        btnStartStop.text = "Preview (manual, di luar game)"

        findViewById<Button>(R.id.btnPerformanceTuner).setOnClickListener {
            startActivity(Intent(this, GamePerformanceActivity::class.java).putExtra(GamePerformanceActivity.EXTRA_GAME_ID, profile.id))
        }
        listOf(R.id.btnPerformanceTuner, R.id.btnEditCrosshair, R.id.btnEditPosition, R.id.btnStartStop, R.id.btnLaunchGame, R.id.btnDeleteGame).forEach { id ->
            styleAdditionalSettingsButton(findViewById(id))
        }
        setHelp(R.id.txtHelpCrosshair, "Crosshair", "Menampilkan crosshair overlay saat bermain. Membutuhkan izin tampil di atas aplikasi lain.")
        setHelp(R.id.txtHelpCrosshairStyle, "Edit Crosshair", "Mengubah bentuk, warna, dan ukuran crosshair yang ditampilkan sebagai overlay.")
        setHelp(R.id.txtHelpCrosshairPosition, "Posisi Crosshair", "Mengatur lokasi crosshair dengan menggesernya di layar. Pastikan izin overlay sudah aktif.")
        setHelp(R.id.txtHelpColor, "Preset warna", "Preset warna mengubah tampilan warna layar secara sistem-wide jika izin dan dukungan perangkat tersedia.")
        setHelp(R.id.txtHelpAutoApply, "Auto-apply", "Jika aktif, profil game diterapkan otomatis ketika sesi game terdeteksi. Beberapa pengaturan sistem tetap membutuhkan izin dan dukungan perangkat.")

        restoreSelections()

        switchCrosshair.setOnCheckedChangeListener { _, _ -> persistAndMaybeApply() }
        colorGroup.setOnCheckedChangeListener { _, _ -> persistAndMaybeApply() }
        rendererGroup.setOnCheckedChangeListener { _, _ -> persistAndMaybeApply() }
        switchAutoApply.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked && profile.packageName == null) {
                Toast.makeText(this, "Auto-apply butuh package name.", Toast.LENGTH_LONG).show()
                switchAutoApply.isChecked = false
                return@setOnCheckedChangeListener
            }
            persistAndMaybeApply()
        }
        seekDownscale.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val percent = 50 + progress
                txtDownscaleValue.text = if (percent >= 100) "100%" else "$percent%"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) { persistAndMaybeApply() }
        })

        findViewById<Button>(R.id.btnEditCrosshair).setOnClickListener {
            val i = Intent(this, CrosshairEditorActivity::class.java)
            i.putExtra(CrosshairEditorActivity.EXTRA_STYLE_JSON_IN, profile.crosshairStyle.toJson().toString())
            startActivityForResult(i, REQ_EDIT_CROSSHAIR)
        }

        findViewById<Button>(R.id.btnEditPosition).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Izinkan overlay dulu", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val i = Intent(this, CrosshairPositionActivity::class.java)
            i.putExtra(CrosshairPositionActivity.EXTRA_GAME_ID, profile.id)
            startActivity(i)
        }

        findViewById<Button>(R.id.btnLaunchGame).setOnClickListener { launchGame() }
        findViewById<Button>(R.id.btnDeleteGame).setOnClickListener {
            store.delete(profile.id)
            finish()
        }

        btnStartStop.setOnClickListener { toggleOverlay() }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_EDIT_CROSSHAIR && resultCode == RESULT_OK) {
            val json = data?.getStringExtra(CrosshairEditorActivity.EXTRA_STYLE_JSON_OUT)
            if (json != null) {
                val style = try { CrosshairStyle.fromJson(org.json.JSONObject(json)) } catch (e: Exception) { CrosshairStyle() }
                val merged = style.copy(offsetXDp = profile.crosshairStyle.offsetXDp, offsetYDp = profile.crosshairStyle.offsetYDp)
                profile = profile.copy(crosshairStyle = merged)
                store.upsert(profile)
                if (overlayRunning && profile.crosshairEnabled) applyToRunningOverlay()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        profile = store.loadAll().firstOrNull { it.id == profile.id } ?: profile
    }

    private fun currentDownscalePercent(): Int = 50 + seekDownscale.progress

    private fun restoreSelections() {
        switchCrosshair.isChecked = profile.crosshairEnabled

        val colorRadioId = when (profile.colorPreset) {
            "vivid" -> R.id.radioColorVivid
            "ocean" -> R.id.radioColorOcean
            "warm" -> R.id.radioColorWarm
            "grayscale" -> R.id.radioColorGrayscale
            else -> R.id.radioColorOff
        }
        colorGroup.check(colorRadioId)

        val rendererRadioId = when (profile.rendererKey) {
            "skiagl" -> R.id.radioRendererSkiaGl
            "skiavk" -> R.id.radioRendererSkiaVk
            "vulkan" -> R.id.radioRendererVulkan
            "opengles" -> R.id.radioRendererGles
            else -> R.id.radioRendererDefault
        }
        rendererGroup.check(rendererRadioId)

        seekDownscale.progress = (profile.downscalePercent - 50).coerceIn(0, 50)
        txtDownscaleValue.text = if (profile.downscalePercent >= 100) "100%" else "${profile.downscalePercent}%"

        switchAutoApply.isChecked = profile.autoApply
    }

    private fun selectedColorPreset(): String = when (colorGroup.checkedRadioButtonId) {
        R.id.radioColorVivid -> "vivid"
        R.id.radioColorOcean -> "ocean"
        R.id.radioColorWarm -> "warm"
        R.id.radioColorGrayscale -> "grayscale"
        else -> "off"
    }

    private fun selectedRendererKey(): String = when (rendererGroup.checkedRadioButtonId) {
        R.id.radioRendererSkiaGl -> "skiagl"
        R.id.radioRendererSkiaVk -> "skiavk"
        R.id.radioRendererVulkan -> "vulkan"
        R.id.radioRendererGles -> "opengles"
        else -> ""
    }

    private fun persistAndMaybeApply() {
        profile = profile.copy(
            crosshairEnabled = switchCrosshair.isChecked,
            colorPreset = selectedColorPreset(),
            autoApply = switchAutoApply.isChecked
        )
        store.upsert(profile)
        if (overlayRunning) applyToRunningOverlay()
    }

    private fun applyToRunningOverlay() {
        GameSessionManager.applyProfile(this, profile)
    }

    private fun toggleOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Izinkan overlay dulu", Toast.LENGTH_SHORT).show()
            return
        }

        if (!overlayRunning) {
            val intent = Intent(this, OverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
            overlayRunning = true
            btnStartStop.text = "Stop preview"
            applyToRunningOverlay()
        } else {
            OverlayRecoveryStore.dismissForCurrentGame(this)
            GameSessionManager.revertAll(this)
            stopService(Intent(this, OverlayService::class.java))
            overlayRunning = false
            btnStartStop.text = "Preview (manual, di luar game)"
        }
    }

    private fun setHelp(id: Int, title: String, message: String) {
        findViewById<android.widget.TextView>(id).setOnClickListener {
            androidx.appcompat.app.AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("MENGERTI", null).show()
        }
    }

    private fun styleAdditionalSettingsButton(button: Button) {
        button.isAllCaps = false
        button.textSize = 12f
        button.setTextColor(android.graphics.Color.WHITE)
        val shape = android.graphics.drawable.GradientDrawable().apply {
            setColor(0xFF18263A.toInt())
            setStroke(dp(1), 0xFF36547B.toInt())
            cornerRadius = dp(12).toFloat()
        }
        button.background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x553F8CEB), shape, null
        )
        button.elevation = dp(2).toFloat()
        button.minimumHeight = dp(46)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun launchGame() {
        val pkg = profile.packageName
        if (pkg == null) {
            Toast.makeText(this, "Game ini belum punya package name", Toast.LENGTH_SHORT).show()
            return
        }
        val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
        if (launchIntent == null) {
            Toast.makeText(this, "$pkg belum terinstall", Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(launchIntent)
    }
}
