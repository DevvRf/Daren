package com.gamespace.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import java.io.File

/** Offline-first 5v5 draft workspace. All team calculations run locally on the device. */
class DraftHelperActivity : GameSuiteActivity() {
    companion object { private const val REQUEST_SCREEN_CAPTURE = 7603 }
    private val allyInputs = linkedMapOf<String, AutoCompleteTextView>()
    private val enemyInputs = linkedMapOf<String, AutoCompleteTextView>()
    private lateinit var resultContainer: LinearLayout
    private lateinit var radar: DraftRadarView
    private lateinit var statusText: TextView
    private lateinit var captureStatus: TextView
    private lateinit var capturePreview: ImageView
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
                        "SCREENSHOT DALAM $seconds DETIK · PINDAH KE LAYAR DRAFT SEKARANG"
                    } else {
                        "MENGAMBIL SCREENSHOT…"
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
            fillViewport = true
            setBackgroundColor(Color.rgb(6, 8, 13))
            isVerticalScrollBarEnabled = false
        }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(18))
        }
        scroll.addView(page, ScrollView.LayoutParams(-1, -2))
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
        card.addView(label("Pilih jeda 1 / 3 / 5 detik. Setelah izin diberikan, pindah ke layar draft MLBB; screenshot disimpan dan ditampilkan di sini.", 8, 0xFF91A0B2.toInt(), false).apply {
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
        captureStatus = label("CAPTURE IDLE · DEFAULT DELAY 3 SECONDS", 8, 0xFF9AA7B7.toInt(), false).apply {
            setPadding(dp(9), 0, 0, 0)
        }
        previewRow.addView(captureStatus, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(previewRow, lp(-1, 82))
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
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            captureStatus.text = "MENUNGGU IZIN SCREEN CAPTURE…"
            @Suppress("DEPRECATION")
            startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_SCREEN_CAPTURE)
        } catch (error: Exception) {
            captureStatus.text = "SCREEN CAPTURE TIDAK TERSEDIA · ${error.message ?: "Unknown error"}"
        }
    }

    @Deprecated("Uses the platform MediaProjection consent result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_SCREEN_CAPTURE) return
        if (resultCode != RESULT_OK || data == null) {
            captureStatus.text = "IZIN SCREEN CAPTURE DIBATALKAN"
            return
        }
        val serviceIntent = Intent(this, DraftCaptureService::class.java).apply {
            action = DraftCaptureService.ACTION_START
            putExtra(DraftCaptureService.EXTRA_RESULT_CODE, resultCode)
            putExtra(DraftCaptureService.EXTRA_RESULT_DATA, data)
            putExtra(DraftCaptureService.EXTRA_DELAY_SECONDS, selectedCaptureDelay)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ContextCompat.startForegroundService(this, serviceIntent)
            else startService(serviceIntent)
            captureStatus.text = "PERMISSION OK · HITUNG MUNDUR ${selectedCaptureDelay} DETIK"
        } catch (error: Exception) {
            captureStatus.text = "CAPTURE SERVICE GAGAL · ${error.message ?: "Tidak dapat dimulai"}"
        }
    }

    private fun showCapturePreview(path: String?) {
        if (path.isNullOrBlank()) {
            captureStatus.text = "SCREENSHOT TERSIMPAN, TAPI PATH TIDAK TERSEDIA"
            return
        }
        val file = File(path)
        if (!file.exists()) {
            captureStatus.text = "SCREENSHOT TIDAK DITEMUKAN · $path"
            return
        }
        val bitmap = BitmapFactory.decodeFile(path)
        if (bitmap == null) {
            captureStatus.text = "SCREENSHOT TERSIMPAN · PREVIEW GAGAL DIBUKA"
            return
        }
        capturePreview.setImageBitmap(bitmap)
        lastPreviewPath = file.absolutePath
        captureStatus.text = "SCREENSHOT BERHASIL · ${file.name}\nPilih hero secara manual untuk analisis; pengenalan hero otomatis belum diaktifkan."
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
                setAdapter(ArrayAdapter(this@DraftHelperActivity, android.R.layout.simple_dropdown_item_1line, names))
                setOnItemClickListener { _, _, _, _ -> updateRadarFromSelection(text.toString()) }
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
    }

    private fun updateRadarFromSelection(preferredName: String? = null) {
        val selected = DraftHeroDatabase.find(preferredName)
            ?: allyInputs.values.firstNotNullOfOrNull { DraftHeroDatabase.find(it.text.toString()) }
            ?: enemyInputs.values.firstNotNullOfOrNull { DraftHeroDatabase.find(it.text.toString()) }
        radar.setHero(selected)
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
}
