package com.gamespace.app

import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.Executors

/** Offline-first 5v5 draft workspace. All team calculations run locally on the device. */
class DraftHelperActivity : GameSuiteActivity() {
    private val allyInputs = linkedMapOf<String, AutoCompleteTextView>()
    private val enemyInputs = linkedMapOf<String, AutoCompleteTextView>()
    private lateinit var resultContainer: LinearLayout
    private lateinit var radar: DraftRadarView
    private lateinit var statusText: TextView
    private lateinit var captureStatus: TextView
    private lateinit var capturePreview: ImageView
    private lateinit var detectedProfiles: LinearLayout
    private lateinit var selectedProfilePreview: LinearLayout
    private val visionExecutor = Executors.newSingleThreadExecutor { task -> Thread(task, "GameSuite-Draft-HeroVision").apply { isDaemon = true } }
    private val captureDelayButtons = linkedMapOf<Int, Button>()
    private var selectedCaptureDelay = 3
    private var captureReceiverRegistered = false
    private var lastPreviewPath: String? = null
    private val laneOrder = listOf("EXP", "JUNGLE", "MID", "GOLD", "ROAM")
    private val captureReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                DraftCaptureService.ACTION_PROGRESS -> {
                    val seconds = intent.getIntExtra(DraftCaptureService.EXTRA_REMAINING, -1)
                    captureStatus.text = if (seconds > 0) {
                        "SHIZUKU CAPTURE DALAM $seconds DETIK · PINDAH KE LAYAR DRAFT"
                    } else {
                        "SHIZUKU SEDANG MEMBACA FRAME LAYAR…"
                    }
                }
                DraftCaptureService.ACTION_SAVED -> {
                    val path = intent.getStringExtra(DraftCaptureService.EXTRA_PATH)
                    showCapturePreview(path)
                }
                DraftCaptureService.ACTION_ERROR -> {
                    captureStatus.text = "CAPTURE GAGAL · ${intent.getStringExtra(DraftCaptureService.EXTRA_ERROR) ?: "Coba lagi"}"
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
    }

    private fun buildScreen() {
        val accent = GameSuiteTheme.color(this)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.rgb(6, 8, 13))
            isVerticalScrollBarEnabled = false
        }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(18))
        }
        scroll.addView(page, ViewGroup.LayoutParams(-1, -2))
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val back = button("‹", accent, 42, 38).apply { setOnClickListener { finish() } }
        header.addView(back, lp(42,38))
        val titleBlock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(11),0,0,0) }
        titleBlock.addView(label("DRAFT INTELLIGENCE", 18, Color.WHITE, true))
        titleBlock.addView(label("MPL ID × MPL PH  /  5V5 TEAMFIGHT ENGINE", 9, 0xFF9AA7B7.toInt(), false))
        header.addView(titleBlock, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(label("LIVE PATCH 2.2.23 · 2 DEC 2026", 9, accent, true).apply { gravity = Gravity.CENTER; setPadding(dp(9),dp(8),dp(9),dp(8)); background = surface(accent, 9f, 0.55f) })
        page.addView(header, lp(-1,50))
        page.addView(label("ISI DRAFT KEDUA TIM · 133 HERO · SLOT KOSONG MENJADI PRIORITAS PICK · TAP HERO UNTUK MELIHAT RADAR 6 STAT", 9, 0xFF8793A4.toInt(), false).apply { setPadding(dp(5),dp(5),dp(5),dp(9)) })
        page.addView(label("${DraftHeroDatabase.profileCoverage()}/133 HERO RADAR · MPL ID S18 ${DraftHeroDatabase.ID_GAMES} GAME + MPL PH S18 ${DraftHeroDatabase.PH_GAMES} GAME · RANKED ${DraftHeroDatabase.RANKED_SNAPSHOT}", 8, 0xFF7E91A8.toInt(), false).apply { setPadding(dp(5),0,dp(5),dp(7)) })

        page.addView(captureCard(accent), lp(-1,-2))

        val teams = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        teams.addView(teamCard("YOUR TEAM  /  BLUE SIDE", accent, allyInputs), LinearLayout.LayoutParams(0, -2, 1f))
        val spacer = View(this)
        teams.addView(spacer, lp(10,1))
        teams.addView(teamCard("ENEMY TEAM  /  RED SIDE", 0xFFFF647C.toInt(), enemyInputs), LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(teams, lp(-1,-2))

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0,dp(10),0,dp(8)) }
        val analyse = button("ANALYZE 5V5 DRAFT  ↗", accent, 0, 43).apply {
            tag = "gs-primary-button"
            setOnClickListener { runAnalysis() }
        }
        actions.addView(analyse, LinearLayout.LayoutParams(0, dp(43), 1f))
        val clear = button("RESET", accent, 82, 43).apply { setOnClickListener { resetDraft() } }
        actions.addView(clear, lp(82,43))
        page.addView(actions, lp(-1,51))

        val resultCard = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = surface(accent, 16f, 0.34f); setPadding(dp(12),dp(11),dp(12),dp(12)) }
        resultCard.addView(label("LIVE DRAFT READOUT", 11, Color.WHITE, true))
        statusText = label("Masukkan beberapa hero lalu tekan ANALYZE untuk membaca kekuatan 5v5.", 10, 0xFF9AA7B7.toInt(), false).apply { setPadding(0,dp(5),0,dp(7)) }
        resultCard.addView(statusText)
        val metrics = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        radar = DraftRadarView(this).apply { setHero(null) }
        metrics.addView(radar, LinearLayout.LayoutParams(dp(210),dp(224)))
        val resultCopy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(9),dp(8),0,0) }
        resultContainer = resultCopy
        metrics.addView(resultCopy, LinearLayout.LayoutParams(0,-2,1f))
        resultCard.addView(metrics, lp(-1,-2))
        selectedProfilePreview = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(7), 0, dp(3))
        }
        resultCard.addView(selectedProfilePreview, lp(-1, -2))
        resultCard.addView(label("TOP PICK RECOMMENDATIONS", 10, accent, true).apply { setPadding(0,dp(9),0,dp(5)) })
        val recList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        resultCard.addView(recList, lp(-1,-2))
        resultCard.tag = recList
        page.addView(resultCard, lp(-1,-2))
        page.addView(label("SCORING: 32.5% MPL ID + 32.5% MPL PH + 10% RANKED MOONTON + 10% LIVE PATCH + 10% TEAM FIT + 5% COUNTER. RADAR DAN TEAMFIGHT PROFILE ADALAH PENILAIAN TAKTIS, BUKAN DAMAGE TRACKING PER HERO.", 8, 0xFF687789.toInt(), false).apply { setPadding(dp(4),dp(9),dp(4),0) })
        page.addView(label("MPL S18 DIPAKAI SEBAGAI BUKTI PRO; META PATCH LIVE DIBACA TERPISAH. WIN RATE SAMPEL KECIL DI-SHRINK KE 50% AGAR TIDAK MENYESATKAN. DIFFICULTY LEBIH TINGGI = LEBIH SULIT DIEKSEKUSI.", 8, 0xFF687789.toInt(), false).apply { setPadding(dp(4),dp(5),dp(4),0) })
        setContentView(scroll)
        GameSuiteTheme.install(this)
        restoreDraftInputSurfaces()
    }

    private fun captureCard(accent: Int): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11), dp(9), dp(11), dp(9))
            background = surface(accent, 13f, 0.28f)
        }
        card.addView(label("SCREEN CAPTURE · DRAFT INPUT", 10, Color.WHITE, true))
        card.addView(label("Capture read-only memakai Shizuku screencap. Pilih jeda 1 / 3 / 5 detik, tekan capture, lalu pindah ke draft MLBB. AI Vision mengenali 5 slot tiap tim dari portrait; unduhan model pertama sekitar 47 MB. Konfirmasi hasil sebelum analisis. Tanpa MediaProjection atau Accessibility.", 8, 0xFF91A0B2.toInt(), false).apply {
            setPadding(0, dp(4), 0, dp(7))
        })

        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        listOf(1, 3, 5).forEach { seconds ->
            val choice = button("${seconds}s", accent, 52, 36).apply {
                setOnClickListener {
                    selectedCaptureDelay = seconds
                    updateCaptureDelayButtons()
                }
            }
            captureDelayButtons[seconds] = choice
            controls.addView(choice, lp(52, 36))
            controls.addView(View(this), lp(5, 1))
        }
        val start = button("CAPTURE SCREEN  ◉", accent, 0, 36).apply {
            tag = "gs-primary-button"
            setOnClickListener { requestScreenCapture() }
        }
        controls.addView(start, LinearLayout.LayoutParams(0, dp(36), 1f))
        card.addView(controls, lp(-1, 39))

        val previewRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        capturePreview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = inputBackground(accent)
            contentDescription = "Captured MLBB draft screenshot"
        }
        previewRow.addView(capturePreview, lp(142, 78))
        captureStatus = label("SHIZUKU CAPTURE IDLE · DEFAULT DELAY 3 SECONDS", 8, 0xFF9AA7B7.toInt(), false).apply {
            setPadding(dp(9), 0, 0, 0)
        }
        previewRow.addView(captureStatus, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(previewRow, lp(-1, 82))
        detectedProfiles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }
        detectedProfiles.addView(label("HERO VISION · MENUNGGU SCREENSHOT DRAFT", 8, 0xFF7F91A8.toInt(), true))
        card.addView(detectedProfiles, lp(-1, -2))
        updateCaptureDelayButtons()
        return card
    }

    private fun updateCaptureDelayButtons() {
        val accent = GameSuiteTheme.color(this)
        captureDelayButtons.forEach { (seconds, choice) ->
            val selected = seconds == selectedCaptureDelay
            choice.background = GameSuiteLineDrawable(
                accent, dp(8).toFloat(),
                if (selected) Color.argb(230, Color.red(accent), Color.green(accent), Color.blue(accent)) else Color.argb(215, 12, 15, 22),
                if (selected) 1.12f else 0.38f
            )
            choice.setTextColor(if (selected) Color.BLACK else Color.WHITE)
        }
    }

    private fun requestScreenCapture() {
        if (!ShizukuManager.hasBinder()) {
            captureStatus.text = "SHIZUKU BELUM BERJALAN · AKTIFKAN SHIZUKU TERLEBIH DAHULU"
            return
        }
        if (!ShizukuManager.hasPermission()) {
            captureStatus.text = "IZIN SHIZUKU GAME SUITE BELUM DIBERIKAN · BUKA LAYAR IZIN"
            return
        }
        val serviceIntent = Intent(this, DraftCaptureService::class.java).apply {
            action = DraftCaptureService.ACTION_START
            putExtra(DraftCaptureService.EXTRA_DELAY_SECONDS, selectedCaptureDelay)
        }
        try {
            ContextCompat.startForegroundService(this, serviceIntent)
            captureStatus.text = "SHIZUKU SIAP · HITUNG MUNDUR ${selectedCaptureDelay} DETIK · PINDAH KE MLBB"
        } catch (error: Exception) {
            captureStatus.text = "SHIZUKU CAPTURE GAGAL DIMULAI · ${error.message ?: "Periksa izin Shizuku"}"
        }
    }

    private fun showCapturePreview(path: String?) {
        if (path.isNullOrBlank()) {
            captureStatus.text = "SCREENSHOT TERSIMPAN, TAPI PATH TIDAK TERSEDIA"
            return
        }
        val file = File(path)
        if (!file.exists()) {
            getSharedPreferences("draft_helper", Context.MODE_PRIVATE).edit().remove("last_capture_path").apply()
            captureStatus.text = "SCREENSHOT TIDAK DITEMUKAN · CAPTURE ULANG"
            return
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val sample = maxOf(bounds.outWidth / 1600, bounds.outHeight / 900, 1)
        val bitmap = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        file.delete()
        getSharedPreferences("draft_helper", Context.MODE_PRIVATE).edit()
            .remove("last_capture_path").apply()
        if (bitmap == null) {
            captureStatus.text = "SCREENSHOT DIBACA · PREVIEW GAGAL DIBUKA"
            return
        }
        capturePreview.setImageBitmap(bitmap)
        lastPreviewPath = file.absolutePath
        captureStatus.text = "SCREENSHOT DITERIMA · MENYIAPKAN AI HERO VISION OFFLINE…"
        detectedProfiles.removeAllViews()
        detectedProfiles.addView(label("MODEL UINT8 MLBB HERO VISION · DOWNLOAD PERTAMA KALI ±50 MB + INDEX VISUAL", 8, GameSuiteTheme.color(this), true))
        visionExecutor.execute {
            try {
                val result = DraftVisionEngine.analyze(this@DraftHelperActivity, bitmap) { progress ->
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) captureStatus.text = progress
                    }
                }
                val profilesReady = runCatching { DraftHeroProfiles.all(this@DraftHelperActivity) }.isSuccess
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (!profilesReady) {
                        captureStatus.text = "VISION BERHASIL, TAPI KATALOG PROFIL HERO GAGAL DIMUAT"
                        return@runOnUiThread
                    }
                    renderDetectedProfiles(result.detections)
                    val found = result.detections.count { it.accepted }
                    captureStatus.text = "AI HERO VISION · $found/10 HERO TERDETEKSI · ${result.elapsedMs}ms · OOD + CONFIDENCE GATES AKTIF"
                    if (found > 0) {
                        statusText.text = "AI mengenali $found slot hero. Periksa profil dan tekan ADD BLUE/RED untuk mengonfirmasi sebelum analisis 5v5."
                    }
                }
            } catch (error: Throwable) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    val message = (error.message ?: "Model vision belum siap").take(180)
                    captureStatus.text = "AI VISION GAGAL · $message"
                    detectedProfiles.removeAllViews()
                    detectedProfiles.addView(label("MODEL TIDAK DAPAT DIMUAT. Periksa koneksi internet untuk unduhan awal model, lalu capture ulang. Input manual tetap tersedia.", 8, 0xFFFFB76D.toInt(), false))
                }
            }
        }
    }

    private fun renderDetectedProfiles(detections: List<DraftVisionEngine.Detection>) {
        detectedProfiles.removeAllViews()
        val accepted = detections.filter { it.accepted && !it.heroName.isNullOrBlank() }
        if (accepted.isEmpty()) {
            val reasons = detections.map { it.reason }.filter { it != "accepted" }.distinct().take(4)
            detectedProfiles.addView(label("BELUM ADA HERO YANG LOLOS VERIFIKASI · ${reasons.joinToString(" · ")}", 8, 0xFFFFB76D.toInt(), true))
            detectedProfiles.addView(label("Pastikan layar sedang berada di fase draft pick/ban dan panel hero tim terlihat. Sistem menolak tebakan dengan confidence rendah.", 8, 0xFF9AA7B7.toInt(), false))
            return
        }
        detectedProfiles.addView(label("AI HERO MATCHES · PROFIL + PORTRAIT · KONFIRMASI BLUE / RED", 8, GameSuiteTheme.color(this), true).apply { setPadding(0, 0, 0, dp(6)) })
        accepted.take(10).forEach { detection ->
            val heroName = detection.heroName ?: return@forEach
            val profile = DraftHeroProfiles.find(this, heroName) ?: return@forEach
            val hero = DraftHeroDatabase.find(heroName) ?: return@forEach
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(6), dp(6), dp(6), dp(6))
                background = surface(GameSuiteTheme.color(this@DraftHelperActivity), 10f, 0.20f)
            }
            val portrait = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = inputBackground(GameSuiteTheme.color(this@DraftHelperActivity))
                contentDescription = "$heroName hero portrait"
            }
            row.addView(portrait, lp(54, 62))
            DraftHeroPortraitRepository.load(this, heroName, portrait)
            val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, dp(5), 0) }
            details.addView(label(heroName.uppercase(), 10, Color.WHITE, true))
            details.addView(label("${profile.title} · ${profile.roles.joinToString("/")} · ${profile.lanes.joinToString("/")}", 8, 0xFFB7C3D2.toInt(), false).apply { setPadding(0, dp(2), 0, 0) })
            details.addView(label("${profile.specialties.joinToString(" / ")} · ${profile.damageType} · ${profile.attackType} · ${profile.region}", 7, 0xFF8494A8.toInt(), false).apply { setPadding(0, dp(2), 0, 0) })
            details.addView(label("DUR ${hero.durability} · DMG ${hero.damage} · CC ${hero.crowdControl} · MOB ${hero.mobility} · UTIL ${hero.utility} · DIFF ${hero.difficulty}", 7, 0xFF8494A8.toInt(), false).apply { setPadding(0, dp(3), 0, 0) })
            details.addView(label("${detection.side} SLOT ${detection.slot} · MATCH ${(detection.confidence * 100).toInt()}%", 7, GameSuiteTheme.color(this@DraftHelperActivity), true))
            details.setOnClickListener { showHeroProfile(profile) }
            row.addView(details, LinearLayout.LayoutParams(0, -2, 1f))
            val actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            actions.addView(button("+ BLUE", GameSuiteTheme.color(this), 70, 29).apply {
                textSize = 8f
                setOnClickListener { applyDetectedHero(hero, allyInputs, "YOUR TEAM") }
            }, lp(70, 29))
            actions.addView(button("+ RED", 0xFFFF647C.toInt(), 70, 29).apply {
                textSize = 8f
                setOnClickListener { applyDetectedHero(hero, enemyInputs, "ENEMY TEAM") }
            }, lp(70, 29))
            row.addView(actions, lp(70, 62))
            detectedProfiles.addView(row, lp(-1, -2))
            detectedProfiles.addView(View(this), lp(1, dp(4)))
        }
    }

    private fun applyDetectedHero(hero: DraftHero, target: Map<String, AutoCompleteTextView>, teamName: String) {
        val alreadyUsed = (allyInputs.values + enemyInputs.values).any { it.text.toString().equals(hero.name, true) }
        if (alreadyUsed) {
            captureStatus.text = "${hero.name} SUDAH ADA DI DRAFT"
            return
        }
        val lane = hero.lanes.firstOrNull { target[it]?.text.isNullOrBlank() || target[it]?.text.toString() == "— empty —" }
        if (lane == null) {
            captureStatus.text = "TIDAK ADA SLOT KOSONG YANG COCOK UNTUK ${hero.name} DI $teamName"
            return
        }
        target[lane]?.setText(hero.name, false)
        updateRadarFromSelection(hero.name)
        captureStatus.text = "${hero.name} DITAMBAHKAN KE $teamName · $lane · KONFIRMASI ROLE SEBELUM ANALISIS"
    }

    override fun onResume() {
        super.onResume()
        if (!captureReceiverRegistered) {
            val filter = android.content.IntentFilter().apply {
                addAction(DraftCaptureService.ACTION_PROGRESS)
                addAction(DraftCaptureService.ACTION_SAVED)
                addAction(DraftCaptureService.ACTION_ERROR)
            }
            ContextCompat.registerReceiver(this, captureReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            captureReceiverRegistered = true
        }
        val previous = getSharedPreferences("draft_helper", MODE_PRIVATE)
            .getString("last_capture_path", null)
        if (!previous.isNullOrBlank() && previous != lastPreviewPath) showCapturePreview(previous)
        updateCaptureDelayButtons()
    }

    override fun onPause() {
        if (captureReceiverRegistered) {
            try { unregisterReceiver(captureReceiver) } catch (_: Exception) { }
            captureReceiverRegistered = false
        }
        super.onPause()
    }

    override fun onPostResume() {
        super.onPostResume()
        restoreDraftInputSurfaces()
    }

    /** Keep the custom neon input backgrounds after the app-wide dynamic theme pass. */
    private fun restoreDraftInputSurfaces() {
        if (!::radar.isInitialized) return
        val accent = GameSuiteTheme.color(this)
        (allyInputs.values + enemyInputs.values).forEach { input ->
            input.background = inputBackground(accent)
            input.setTextColor(Color.WHITE)
            input.setHintTextColor(0xFF748196.toInt())
        }
        updateCaptureDelayButtons()
    }

    private fun teamCard(title: String, accent: Int, target: MutableMap<String, AutoCompleteTextView>): LinearLayout {
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10),dp(10),dp(10),dp(9)); background = surface(accent, 14f, 0.30f) }
        card.addView(label(title, 10, accent, true).apply { setPadding(dp(2),0,0,dp(7)) })
        for (lane in laneOrder) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(label(lane, 9, 0xFFB7C1CF.toInt(), true).apply { gravity = Gravity.CENTER_VERTICAL }, lp(60,38))
            val names = DraftHeroDatabase.namesForLane(lane).toMutableList().apply { add(0, "— empty —") }
            val input = AutoCompleteTextView(this).apply {
                setSingleLine(true)
                threshold = 1
                setTextColor(Color.WHITE)
                setHintTextColor(0xFF748196.toInt())
                textSize = 11f
                hint = "Pilih hero $lane"
                setPadding(dp(9),0,dp(8),0)
                background = inputBackground(accent)
                tag = "gs-draft-input"
                setAdapter(DraftHeroSuggestionAdapter(this@DraftHelperActivity, names))
                setOnItemClickListener { _, _, position, _ ->
                    val selectedName = adapter?.getItem(position)?.toString() ?: text.toString()
                    updateRadarFromSelection(selectedName)
                }
                setOnLongClickListener {
                    DraftHeroProfiles.find(this@DraftHelperActivity, text.toString())?.let(::showHeroProfile)
                    true
                }
                setOnFocusChangeListener { _, focused -> if (focused) updateRadarFromSelection(text.toString()) }
            }
            target[lane] = input
            row.addView(input, LinearLayout.LayoutParams(0,dp(38),1f))
            card.addView(row, lp(-1,40))
        }
        return card
    }

    private fun runAnalysis() {
        fun selected(inputs: Map<String, AutoCompleteTextView>): Map<String, String> = inputs.mapNotNull { (lane, view) ->
            view.text.toString().trim().takeIf { it.isNotEmpty() && it != "— empty —" && DraftHeroDatabase.find(it) != null }
                ?.let { lane to it }
        }.toMap()
        val ally = selected(allyInputs)
        val enemy = selected(enemyInputs)
        val duplicatePicks = (ally.values + enemy.values).groupBy { it.lowercase() }.filterValues { it.size > 1 }.keys
        if (duplicatePicks.isNotEmpty()) {
            statusText.text = "Hero tidak bisa dipilih oleh kedua tim sekaligus: ${duplicatePicks.joinToString()}"
            return
        }
        val invalidSlots = (allyInputs + enemyInputs).filter { (lane, view) ->
            val name = view.text.toString().trim()
            name.isNotEmpty() && name != "— empty —" && DraftHeroDatabase.find(name)?.lanes?.contains(lane) != true
        }.keys
        if (invalidSlots.isNotEmpty()) {
            statusText.text = "Periksa role yang belum sesuai: ${invalidSlots.joinToString()}"
            return
        }
        if (ally.isEmpty() && enemy.isEmpty()) {
            statusText.text = "Pilih setidaknya satu hero di draft tim kamu atau lawan terlebih dahulu."
            return
        }
        val result = DraftAnalyzer.analyze(ally, enemy)
        statusText.text = "YOUR TEAM  ${result.ally.score}/100   ·   ENEMY  ${result.enemy.score}/100   ·   ${ally.size + enemy.size}/10 HERO TERISI\n${result.tacticalNote}"
        resultContainer.removeAllViews()
        resultContainer.addView(label("YOUR TEAM · ${result.ally.score}", 14, Color.WHITE, true))
        resultContainer.addView(label("5V5 POWER ${result.ally.teamfight}  /  FRONTLINE ${result.ally.frontline}  /  ENGAGE ${result.ally.engage}", 9, 0xFFB6C2D1.toInt(), true).apply { setPadding(0,dp(4),0,dp(2)) })
        resultContainer.addView(label("CONTROL ${result.ally.control}  /  PEEL ${result.ally.peel}  /  SUSTAIN ${result.ally.sustain}", 9, 0xFFB6C2D1.toInt(), false))
        resultContainer.addView(label("EST. DAMAGE PROFILE  MAGIC ${result.ally.magicShare}% · PHYSICAL ${result.ally.physicalShare}%", 9, 0xFFB6C2D1.toInt(), false).apply { setPadding(0,dp(3),0,dp(6)) })
        resultContainer.addView(label("STRENGTHS", 9, 0xFF5FE0A0.toInt(), true))
        resultContainer.addView(label(result.ally.strengths.joinToString("  ·  "), 9, 0xFFD4DCE6.toInt(), false))
        resultContainer.addView(label("GAPS TO COVER", 9, 0xFFFFB76D.toInt(), true).apply { setPadding(0,dp(6),0,0) })
        resultContainer.addView(label(result.ally.gaps.joinToString("  ·  "), 9, 0xFFD4DCE6.toInt(), false))
        resultContainer.addView(label("ENEMY READ  ${result.enemy.score}/100", 10, 0xFFFF758A.toInt(), true).apply { setPadding(0,dp(8),0,dp(2)) })
        resultContainer.addView(label("FRONTLINE ${result.enemy.frontline} · ENGAGE ${result.enemy.engage} · CONTROL ${result.enemy.control} · SUSTAIN ${result.enemy.sustain}", 8, 0xFFB6C2D1.toInt(), false))
        updateRadarFromSelection()
        val recList = (findViewById<View>(android.R.id.content) as? ViewGroup)?.let { root -> findRecList(root) }
        recList?.removeAllViews()
        result.allySuggestions.take(6).forEachIndexed { index, advice ->
            val entry = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(9),dp(7),dp(9),dp(7))
                background = surface(GameSuiteTheme.color(this@DraftHelperActivity), 10f, 0.22f)
                isClickable = true
                setOnClickListener { fillRecommendation(advice); runAnalysis() }
            }
            entry.addView(label("${index + 1}. ${advice.hero.name.uppercase()}  ·  ${advice.lane}  ·  ${advice.score}/100", 10, Color.WHITE, true))
            entry.addView(label("ID ${advice.idProScore} · PH ${advice.phProScore} · RANK ${advice.rankedScore} · PATCH ${advice.patchScore}", 8, 0xFF9FB0C2.toInt(), true).apply { setPadding(0,dp(3),0,dp(1)) })
            entry.addView(label("FIT ${advice.fitScore} (10%)  /  COUNTER ${advice.counterScore} (5%)  /  MPL DATA ${advice.confidence}%", 8, 0xFF9FB0C2.toInt(), true).apply { setPadding(0,0,0,dp(2)) })
            entry.addView(label(advice.reasons.joinToString("  ·  "), 8, 0xFFD1D9E4.toInt(), false))
            recList?.addView(entry, lp(-1,-2))
            recList?.addView(View(this), lp(1,5))
        }
        if (result.allySuggestions.isEmpty()) recList?.addView(label("Belum ada rekomendasi yang cocok. Ubah draft atau kosongkan satu slot role.", 9, 0xFFB6C2D1.toInt(), false))
    }

    private fun fillRecommendation(advice: DraftPickAdvice) {
        val target = allyInputs[advice.lane] ?: return
        target.setText(advice.hero.name, false)
    }

    private fun resetDraft() {
        allyInputs.values.forEach { it.setText("") }
        enemyInputs.values.forEach { it.setText("") }
        statusText.text = "Draft direset. Pilih hero untuk memulai analisis baru."
        resultContainer.removeAllViews()
        findRecList(findViewById(android.R.id.content))?.removeAllViews()
        radar.setHero(null)
        renderSelectedProfile(null)
    }

    private fun updateRadarFromSelection(preferredName: String? = null) {
        val selected = DraftHeroDatabase.find(preferredName)
            ?: allyInputs.values.firstNotNullOfOrNull { DraftHeroDatabase.find(it.text.toString()) }
            ?: enemyInputs.values.firstNotNullOfOrNull { DraftHeroDatabase.find(it.text.toString()) }
        radar.setHero(selected)
        renderSelectedProfile(DraftHeroProfiles.find(this, selected?.name))
    }

    /** Compact profile remains visible under the radar; tap it for the complete draft profile. */
    private fun renderSelectedProfile(profile: DraftHeroProfile?) {
        selectedProfilePreview.removeAllViews()
        if (profile == null) {
            selectedProfilePreview.visibility = View.GONE
            return
        }
        selectedProfilePreview.visibility = View.VISIBLE
        val hero = DraftHeroDatabase.find(profile.name) ?: return
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(7), dp(8), dp(7))
            background = surface(GameSuiteTheme.color(this@DraftHelperActivity), 11f, 0.28f)
            isClickable = true
            setOnClickListener { showHeroProfile(profile) }
            contentDescription = "Buka profil ${profile.name}"
        }
        val portrait = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = inputBackground(GameSuiteTheme.color(this@DraftHelperActivity))
            contentDescription = "${profile.name} portrait"
        }
        card.addView(portrait, lp(48, 58))
        DraftHeroPortraitRepository.load(this, profile.name, portrait)
        val copy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(9), 0, 0, 0) }
        copy.addView(label("${profile.name.uppercase()} · ${profile.title}", 10, Color.WHITE, true))
        copy.addView(label("${profile.roles.joinToString(" / ")} · ${profile.lanes.joinToString(" / ")}", 8, 0xFFB8C6D8.toInt(), true).apply { setPadding(0, dp(3), 0, 0) })
        copy.addView(label("${profile.specialties.joinToString(" · ")} · ${profile.damageType} DAMAGE · ${profile.attackType}", 8, 0xFF8FA1B6.toInt(), false).apply { setPadding(0, dp(2), 0, 0) })
        copy.addView(label("DUR ${hero.durability} · DMG ${hero.damage} · CC ${hero.crowdControl} · MOB ${hero.mobility} · UTIL ${hero.utility} · DIFF ${hero.difficulty}", 7, 0xFF8FA1B6.toInt(), false).apply { setPadding(0, dp(3), 0, 0) })
        copy.addView(label("TAP UNTUK PROFIL LENGKAP + MPL ID/PH S18", 7, GameSuiteTheme.color(this@DraftHelperActivity), true).apply { setPadding(0, dp(4), 0, 0) })
        card.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        selectedProfilePreview.addView(card, lp(-1, -2))
    }

    private fun showHeroProfile(profile: DraftHeroProfile) {
        val hero = DraftHeroDatabase.find(profile.name) ?: return
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(13), dp(16), dp(14))
            setBackgroundColor(0xFF090D15.toInt())
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val portrait = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = inputBackground(GameSuiteTheme.color(this@DraftHelperActivity))
            contentDescription = "${profile.name} official hero portrait"
        }
        header.addView(portrait, lp(78, 94))
        DraftHeroPortraitRepository.load(this, profile.name, portrait)
        val headCopy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        headCopy.addView(label(profile.name.uppercase(), 17, Color.WHITE, true))
        headCopy.addView(label(profile.title, 10, GameSuiteTheme.color(this), true).apply { setPadding(0, dp(3), 0, 0) })
        headCopy.addView(label(profile.roles.joinToString(" / "), 9, 0xFFCAD4E2.toInt(), true).apply { setPadding(0, dp(7), 0, 0) })
        headCopy.addView(label("LANE · ${profile.lanes.joinToString(" / ")}", 8, 0xFF9EADBF.toInt(), false).apply { setPadding(0, dp(3), 0, 0) })
        header.addView(headCopy, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(header, lp(-1, 100))
        root.addView(label("HERO PROFILE", 10, GameSuiteTheme.color(this), true).apply { setPadding(0, dp(12), 0, dp(5)) })
        root.addView(label("${profile.specialties.joinToString(" · ")}\n${profile.damageType} damage · ${profile.attackType} basic attacks\nRegion / lore: ${profile.region}", 9, 0xFFD1D9E5.toInt(), false))
        root.addView(label("SIX-AXIS HERO RADAR", 10, GameSuiteTheme.color(this), true).apply { setPadding(0, dp(13), 0, 0) })
        root.addView(DraftRadarView(this).apply { setHero(hero) }, lp(-1, 230))
        root.addView(label("TEAMFIGHT ROLE PROFILE", 10, GameSuiteTheme.color(this), true).apply { setPadding(0, dp(7), 0, dp(4)) })
        root.addView(label("Teamfight ${hero.teamfight} · Frontline ${hero.frontline} · Engage ${hero.engage}\nControl ${hero.crowdControl} · Peel ${hero.peel} · Sustain ${hero.sustain}\nAOE ${hero.aoe} · Burst ${hero.burst} · Poke ${hero.poke} · Dive ${hero.dive} · Objective ${hero.objective}", 8, 0xFFC3CFDE.toInt(), false))

        fun proLine(league: String, stats: DraftProStats?): String {
            if (stats == null || stats.picks + stats.bans == 0) return "$league S18 · no pick/ban sample in recorded dataset"
            val wr = stats.winRate?.let { "${"%.1f".format(java.util.Locale.US, it)}% WR" } ?: "WR n/a"
            val wins = stats.wins?.let { "$it wins" } ?: "wins n/a"
            return "$league S18 · ${stats.picks} picks · ${stats.bans} bans · $wins · $wr"
        }
        root.addView(label("PRO DATA · MPL ID / PH S18", 10, GameSuiteTheme.color(this), true).apply { setPadding(0, dp(13), 0, dp(4)) })
        root.addView(label(proLine("MPL ID", DraftHeroDatabase.proStats(profile.name, "ID")) + "\n" + proLine("MPL PH", DraftHeroDatabase.proStats(profile.name, "PH")), 8, 0xFFC3CFDE.toInt(), false))
        root.addView(label("Data draft dan radar adalah estimasi analitis Game Suite; sampel MPL ditampilkan apa adanya dan tidak dianggap sebagai statistik mekanik resmi hero.", 7, 0xFF74849A.toInt(), false).apply { setPadding(0, dp(9), 0, 0) })
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(root) }
        AlertDialog.Builder(this)
            .setView(scroll)
            .setPositiveButton("CLOSE", null)
            .show()
    }

    private fun findRecList(view: View): LinearLayout? {
        if (view is LinearLayout && view.tag is LinearLayout) return view.tag as LinearLayout
        if (view is ViewGroup) for (i in 0 until view.childCount) findRecList(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun label(text: String, size: Int, color: Int, bold: Boolean): TextView = TextView(this).apply {
        this.text = text
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
        includeFontPadding = false
    }

    private fun button(text: String, accent: Int, width: Int, height: Int): Button = Button(this).apply {
        this.text = text
        textSize = if (width == 0) 10f else 9f
        setTextColor(Color.WHITE)
        isAllCaps = false
        stateListAnimator = null
        background = GameSuiteLineDrawable(accent, dp(9).toFloat(), Color.argb(220,12,15,22), if (width == 0) 1.1f else 0.55f)
        if (width == 0) tag = "gs-primary-button"
    }

    private fun surface(accent: Int, radius: Float, emphasis: Float): GameSuiteLineDrawable =
        GameSuiteLineDrawable(accent, dp(radius.toInt()).toFloat(), Color.argb(226,13,16,23), emphasis)

    private fun inputBackground(accent: Int): GradientDrawable = GradientDrawable().apply {
        setColor(0xFF0A0E16.toInt())
        cornerRadius = dp(8).toFloat()
        setStroke(dp(1), Color.argb(105,Color.red(accent),Color.green(accent),Color.blue(accent)))
    }

    private fun lp(width: Int, height: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(if (width < 0) width else dp(width), if (height < 0) height else dp(height))

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()
    override fun onDestroy() {
        visionExecutor.shutdownNow()
        Thread({
            try {
                if (visionExecutor.awaitTermination(200, java.util.concurrent.TimeUnit.SECONDS)) {
                    DraftVisionEngine.release()
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }, "GameSuite-DraftVision-Release").apply { isDaemon = true }.start()
        super.onDestroy()
    }

}
