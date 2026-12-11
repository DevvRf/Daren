package com.gamespace.app

import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import java.util.Locale
import kotlin.concurrent.thread

/** Per-game performance controls. Every privileged command in this screen is Shizuku-only. */
class GamePerformanceActivity : GameSuiteActivity() {
    companion object { const val EXTRA_GAME_ID = "game_id" }

    private lateinit var profile: GameProfile
    private lateinit var root: FrameLayout
    private lateinit var content: LinearLayout
    private lateinit var loadingLayer: FrameLayout
    private lateinit var gear: PerformanceGearView
    private lateinit var loadingTitle: TextView
    private lateinit var loadingDetail: TextView
    private lateinit var soundPool: SoundPool
    private var loopSoundId = 0
    private var loopStreamId = 0
    private var soundFadeAnimator: ValueAnimator? = null
    private var recoveryPrompted = false
    private var fpsCapStatusText: TextView? = null
    private var fpsCapOptionsContainer: LinearLayout? = null
    private var fpsCapCheckInProgress = false
    private val prefs by lazy { getSharedPreferences("performance_tuner_${profile.packageName ?: profile.id}", MODE_PRIVATE) }
    private val globalPrefs by lazy { getSharedPreferences("performance_tuner_global_owner", MODE_PRIVATE) }

    private val bg = 0xFF090D16.toInt()
    private val card = 0xFF121B2A.toInt()
    private val accent = 0xFF79AFFF.toInt()
    private val textMain = 0xFFF1F5FC.toInt()
    private val textMuted = 0xFF9EACC1.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(EXTRA_GAME_ID)
        profile = GameProfileStore(this).loadAll().firstOrNull { it.id == id } ?: run { finish(); return }
        soundPool = SoundPool.Builder().setMaxStreams(1).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        ).build()
        loopSoundId = soundPool.load(this, R.raw.perf_machine_loop, 1)
        soundPool.setOnLoadCompleteListener { pool, sampleId, status ->
            if (status == 0 && sampleId == loopSoundId && ::loadingLayer.isInitialized && loadingLayer.visibility == View.VISIBLE && loopStreamId == 0) {
                loopStreamId = pool.play(sampleId, .22f, .22f, 1, -1, 1f)
            }
        }
        buildScreen()
    }

    override fun onResume() {
        super.onResume()
        if (!recoveryPrompted) {
            recoveryPrompted = true
            window.decorView.postDelayed({ if (!isFinishing && !isDestroyed) checkRecovery() }, 350L)
        }
    }

    override fun onDestroy() {
        soundFadeAnimator?.cancel()
        if (::soundPool.isInitialized) {
            if (loopStreamId != 0) soundPool.stop(loopStreamId)
            soundPool.release()
        }
        loopStreamId = 0
        gearOrNullStop()
        super.onDestroy()
    }

    private fun gearOrNullStop() {
        if (::gear.isInitialized) gear.stopSmooth()
    }

    private fun buildScreen() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.TRANSPARENT) }
        val scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(16), dp(22), dp(28)) }
        scroll.addView(content)
        root.addView(scroll)
        buildLoadingOverlay()
        setContentView(root)

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val back = actionButton("‹  BACK", false) { finish() }
        top.addView(back, LinearLayout.LayoutParams(dp(94), dp(42)))
        val title = TextView(this).apply {
            text = "PERFORMANCE TUNER"; textSize = 19f; typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setTextColor(textMain); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, 0, 0)
        }
        top.addView(title, LinearLayout.LayoutParams(0, dp(48), 1f))
        content.addView(top)
        content.addView(label("${profile.displayName}  ·  ${profile.packageName ?: "PACKAGE TIDAK TERSEDIA"}", textMuted, 11f), margin(top = 5, bottom = 14))
        content.addView(statusCard())
        content.addView(activeSummaryCard(), margin(top = 8, bottom = 4))

        addSection("RESOLUTION", "Pengaturan resolusi rendering untuk game ini.")
        addFeatureHeader("Downscale Factor", "Mengurangi ukuran rendering game melalui Game Mode intervention Android. Faktor 0.5x berarti skala rendering 50%, bukan mengubah resolusi fisik layar. Perlu Android 12+ yang mendukung Game Mode dan game mungkin perlu dimulai ulang.")
        val downscaleGrid = optionGrid(
            listOf(
                "1.0x" to "1.0", "0.9x" to "0.9", "0.8x" to "0.8",
                "0.7x" to "0.7", "0.6x" to "0.6", "0.5x" to "0.5",
                "0.45x" to "0.45", "0.4x" to "0.4"
            ),
            prefs.getString("downscale", "1.0") ?: "1.0"
        ) { value ->
            if (value.toFloatOrNull()?.let { it < .7f } == true) {
                AlertDialog.Builder(this).setTitle("Kualitas tampilan")
                    .setMessage("Skala di bawah 0,7x dapat membuat popup atau elemen antarmuka sulit dibaca pada beberapa perangkat. Pengaturan ini memengaruhi skala rendering game, bukan resolusi fisik layar. Tetap terapkan?")
                    .setNegativeButton("KEMBALI", null).setPositiveButton("TERAPKAN") { _, _ -> applyDownscale(value) }.show()
            } else applyDownscale(value)
        }
        content.addView(downscaleGrid)
        content.addView(actionButton("RESET DOWNSCALE", false) { resetDownscale() }, margin(top = 8, bottom = 4))

        addGameFpsCapSection()

        addSection("COMPILER", "Kompilasi Android Runtime untuk package game yang dipilih.")
        addFeatureHeader("Runtime Compiler", "Menjalankan cmd package compile. Speed mengoptimalkan kompilasi AOT dengan penggunaan penyimpanan lebih besar; Speed Profile memakai profil penggunaan; Verify memverifikasi bytecode. Hasil bergantung versi Android dan ART.")
        content.addView(optionGrid(listOf("Verify" to "verify", "Speed Profile" to "speed-profile", "Speed" to "speed", "Everything" to "everything"), prefs.getString("compiler", "") ?: "") { mode -> applyCompiler(mode) })
        addFeatureHeader("Trim Caches", "Menjalankan cmd package trim-caches 999999999999 sesuai referensi. Android akan menghapus cache paket sesuai kebijakan sistem; ini bukan tombol peningkat FPS instan.")
        content.addView(actionButton("TRIM PACKAGE CACHES", false) {
            runWithLoading("Trimming Caches", "Android sedang membersihkan cache paket…") {
                val result = ShizukuOnlyExecutor.execute("cmd package trim-caches 999999999999")
                if (result.ok) ShizukuOnlyExecutor.Result(true, result.output.ifBlank { "Perintah trim-caches selesai tanpa output." }) else result
            }
        })

        addSection("RENDERING", "Pilihan berikut mengikuti properti dan setting Android yang lu berikan.")
        addFeatureHeader("HWUI Renderer", "Mengatur debug.hwui.renderer (skiagl, skiavk, vulkan, opengles). Ini memengaruhi jalur rendering HWUI sistem, bukan otomatis engine grafis internal game. Sifatnya global pada perangkat.")
        content.addView(optionGrid(listOf("Default" to "", "SkiaGL" to "skiagl", "SkiaVK" to "skiavk", "Vulkan" to "vulkan", "OpenGLES" to "opengles"), prefs.getString("hwui_renderer", "") ?: "") { value -> applyHwuiRenderer(value) })
        addFeatureHeader("ANGLE Driver", "Memilih ANGLE untuk package game melalui angle_gl_driver_selection_pkgs/values dan game_driver_opt_in_apps. Ini adalah konfigurasi driver per-package; dukungan dan efektivitas bergantung perangkat.")
        content.addView(optionGrid(listOf("Default" to "default", "ANGLE" to "angle"), prefs.getString("angle", "default") ?: "default") { value -> applyAngle(value) })
        addFeatureHeader("Composition Type", "Mengatur debug.composition.type. Pilihan yang tercantum dalam referensi: cpu, gpu, c2d, dyn. Properti ini global dan bisa diabaikan oleh vendor tertentu.")
        content.addView(optionGrid(listOf("CPU" to "cpu", "GPU" to "gpu", "C2D" to "c2d", "Dynamic" to "dyn"), prefs.getString("composition", "dyn") ?: "dyn") { value -> applyComposition(value) })

        addSection("DISPLAY", "Refresh rate layar bersifat global, bukan khusus satu game.")
        addFeatureHeader("Refresh Rate", "Mengatur min_refresh_rate, max_refresh_rate, peak_refresh_rate, dan user_refresh_rate. Ini mengubah preferensi refresh rate sistem; Android/OEM tetap dapat membatasi nilai aktual.")
        val rates = DisplayController.supportedRefreshRates(this).map { it.toInt() }.distinct().sorted()
        if (rates.isEmpty()) content.addView(info("Refresh rate perangkat tidak dapat dibaca."))
        else content.addView(optionGrid(listOf("Default" to "default") + rates.map { "${it} Hz" to it.toString() }, prefs.getString("refresh_rate", "default") ?: "default") { value -> if (value == "default") resetRefreshRate() else applyRefreshRate(value.toInt()) })

        addSection("ADVANCED", "Hanya key dan nilai yang disebut dalam referensi yang ditampilkan. Properti tanpa nilai eksplisit tidak akan ditebak.")
        addFeatureHeader("Advanced Tweaks", "Properti debug. Sebagian tidak tersedia pada semua perangkat dan mungkin ditolak SELinux. Tuner tidak mengarang nilai untuk debug.egl.force_msaa, debug.egl.swapinterval, debug.hwui.fps_divisor, debug.sf.latch_unsignaled, atau debug.performance.tuning.")
        content.addView(info("Key tanpa nilai yang ditentukan di referensi hanya dijelaskan, tidak dieksekusi. Tidak ada tweak tersembunyi yang dijalankan."))
        content.addView(actionButton("RESET KONFIGURASI GAME MODE", false) { resetDownscale() }, margin(top = 8))
        content.addView(label("Eksekusi selalu melalui Shizuku UID shell (2000). Tidak ada fallback root/libsu.", textMuted, 10f), margin(top = 16))
    }

    private fun statusCard(): View = cardView().apply {
        val line = LinearLayout(this@GamePerformanceActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        line.addView(LinearLayout(this@GamePerformanceActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("SHIZUKU CONNECTION", textMuted, 10f))
            addView(label(if (ShizukuManager.hasPermission()) "Ready · UID checked per command" else "Not ready · connect Shizuku", textMain, 14f, true), margin(top = 3))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        line.addView(actionButton(if (ShizukuManager.hasPermission()) "CHECK" else "SETUP", true) {
            if (!ShizukuManager.hasBinder()) {
                if (!ShizukuManager.openShizukuApp(this@GamePerformanceActivity)) Toast.makeText(this@GamePerformanceActivity, "Shizuku belum terpasang.", Toast.LENGTH_LONG).show()
            } else ShizukuManager.requestPermission()
        }, LinearLayout.LayoutParams(dp(100), dp(40)))
        addView(line)
    }

    private fun activeSummaryCard(): View = cardView().apply {
        addView(label("ACTIVE CONFIGURATION", accent, 10f, true))
        fun row(name: String, value: String) {
            val line = LinearLayout(this@GamePerformanceActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            line.addView(label(name, textMuted, 10f), LinearLayout.LayoutParams(0, dp(28), 1f))
            line.addView(label(value, textMain, 11f, true))
            addView(line)
        }
        row("Downscale", prefs.getString("downscale", null)?.let { "$it× · verified" } ?: "Default")
        row("Compiler", prefs.getString("compiler", null)?.let { "$it · last applied" } ?: "Not configured")
        val hwui = prefs.getString("hwui_renderer", null)?.let { if (globalPrefs.getString("owner_hwui_renderer", null) == safePackage()) it.ifBlank { "Default · global" } else "Overridden by another game" } ?: "Not configured"
        val composition = prefs.getString("composition", null)?.let { if (globalPrefs.getString("owner_composition", null) == safePackage()) "$it · global" else "Overridden by another game" } ?: "Not configured"
        val refresh = prefs.getString("refresh_rate", null)?.let { if (globalPrefs.getString("owner_refresh_rate", null) == safePackage()) "$it Hz · global" else "Overridden by another game" } ?: "Not configured"
        row("HWUI Renderer", hwui)
        row("ANGLE", prefs.getString("angle", null)?.let { if (it == "angle") "ANGLE · package" else "Default" } ?: "Not configured")
        row("Composition", composition)
        row("Refresh Rate", refresh)
    }

    private fun addSection(title: String, subtitle: String) {
        content.addView(label(title, accent, 11f, true), margin(top = 20, bottom = 3))
        content.addView(label(subtitle, textMuted, 10f), margin(bottom = 8))
    }

    private fun addFeatureHeader(title: String, help: String) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(2), dp(8), dp(2), dp(7)) }
        row.addView(label(title, textMain, 14f, true), LinearLayout.LayoutParams(0, -2, 1f))
        val question = TextView(this).apply {
            text = "?"; textSize = 14f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            setTextColor(accent); background = rounded(0x223F8CEB, 0x664F91E8); isClickable = true; isFocusable = true
            contentDescription = "Bantuan $title"; setOnClickListener { AlertDialog.Builder(this@GamePerformanceActivity).setTitle(title).setMessage(help).setPositiveButton("MENGERTI", null).show() }
        }
        row.addView(question, LinearLayout.LayoutParams(dp(30), dp(30)))
        content.addView(row)
    }

    private fun optionGrid(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit): View {
        val grid = GridLayout(this).apply { columnCount = 3; useDefaultMargins = false }
        options.forEachIndexed { index, pair ->
            val active = pair.second == selected
            val button = TextView(this).apply {
                text = pair.first; gravity = Gravity.CENTER; textSize = 12f; typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (active) Color.WHITE else textMuted)
                background = rounded(if (active) 0xFF24528B.toInt() else card, if (active) accent else 0xFF29364A.toInt())
                isClickable = true; isFocusable = true
                setOnClickListener {
                    // Tiny eased press feedback, without delaying the real operation.
                    animate().scaleX(.975f).scaleY(.975f).setDuration(65).withEndAction {
                        animate().scaleX(1f).scaleY(1f).setDuration(120).setInterpolator(DecelerateInterpolator()).start()
                        onSelect(pair.second)
                    }.start()
                }
            }
            val params = GridLayout.LayoutParams().apply {
                width = 0; height = dp(48); columnSpec = GridLayout.spec(index % 3, 1f)
                rowSpec = GridLayout.spec(index / 3); setMargins(dp(3), dp(3), dp(3), dp(3))
            }
            grid.addView(button, params)
        }
        return grid
    }

    /** Keep fractional downscale values exact (for example 0.45 and 0.4). */
    private fun normalizeDownscaleFactor(factor: String): String =
        factor.toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString() ?: factor


    /**
     * Game Mode FPS intervention only; deliberately does not pass a downscale argument.
     * Android reads interventions on game launch, so a restart is required after changing it.
     */
    private fun addGameFpsCapSection() {
        addSection("GAME MODE · FPS CAP", "FPS cap per game through cmd game set. Separate from Downscale Factor above.")
        addFeatureHeader(
            "FPS Throttling",
            "Sets only the FPS intervention for this package. It does not alter downscale. Android applies Game Mode interventions when the game starts; restart this game after changing the cap."
        )
        fpsCapStatusText = label("Checking cmd game --fps support…", textMuted, 11f)
        content.addView(fpsCapStatusText, margin(top = 4, bottom = 6))
        fpsCapOptionsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(fpsCapOptionsContainer)
        content.addView(actionButton("RECHECK DEVICE SUPPORT", false) {
            checkGameFpsCapSupport()
        }, margin(top = 7, bottom = 4))
        checkGameFpsCapSupport()
    }

    private fun checkGameFpsCapSupport() {
        if (fpsCapCheckInProgress || isFinishing || isDestroyed) return
        fpsCapCheckInProgress = true
        fpsCapStatusText?.text = "Checking Android Game Manager…"
        thread(name = "game-fps-cap-probe") {
            val help = ShizukuOnlyExecutor.execute("cmd game help")
            val supported = help.ok && help.output.contains("--fps", ignoreCase = true)
            val legacySyntax = help.output.contains("set --mode", ignoreCase = true)
            val listConfigSupported = help.output.contains("list-configs", ignoreCase = true)
            val rates = DisplayController.supportedRefreshRates(this)
                .filter { it > 0f }
                .maxOrNull()
                ?.toInt()
            runOnUiThread {
                fpsCapCheckInProgress = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                val options = fpsCapOptionsContainer ?: return@runOnUiThread
                options.removeAllViews()
                if (!help.ok) {
                    fpsCapStatusText?.text = help.reason ?: "Shizuku belum siap untuk memeriksa cmd game."
                    options.addView(info("Berikan izin Shizuku UID 2000 lalu tekan RECHECK DEVICE SUPPORT."))
                    return@runOnUiThread
                }
                if (!supported) {
                    fpsCapStatusText?.text = "UNSUPPORTED · Perintah --fps tidak ditemukan pada build Android ini."
                    options.addView(info("Tidak ada perintah yang dijalankan. Game dan downscale yang sudah ada tetap tidak diubah."))
                    return@runOnUiThread
                }
                if (rates == null) {
                    fpsCapStatusText?.text = "FPS CAP AVAILABLE · refresh rate perangkat tidak terbaca."
                    options.addView(info("Tidak bisa menyusun opsi FPS yang aman tanpa informasi refresh rate aktual."))
                    return@runOnUiThread
                }
                // AOSP GameManager FPS interventions document these caps only.
                val allowed = when {
                    rates >= 120 -> listOf(120, 60, 40, 30)
                    rates >= 90 -> listOf(90, 45, 30)
                    else -> listOf(60, 30)
                }
                val disableValue = if (help.output.contains("0 to disable", ignoreCase = true)) "0" else "disable"
                val saved = prefs.getString("game_fps_cap", "default") ?: "default"
                val optionsList = listOf("Device Default" to "default") +
                    allowed.map { "${it} FPS" to it.toString() } +
                    listOf("Disable FPS Cap" to disableValue)
                fpsCapStatusText?.text =
                    "SUPPORTED · ${rates} Hz display · ${if (legacySyntax) "legacy mode syntax" else "custom intervention syntax"}" +
                        if (listConfigSupported) " · read-back available" else " · shell acceptance only"
                options.addView(optionGrid(optionsList, saved) { value ->
                    applyGameFpsCap(value)
                })
                options.addView(info("FPS cap membatasi frame rate; tidak bisa menaikkan FPS game melebihi kemampuan engine. Restart game diperlukan setelah perubahan."))
            }
        }
    }

    private fun applyGameFpsCap(value: String) {
        runWithLoading("Applying Game FPS Cap", "Mengirim cmd game set --fps ke package ini…") {
            val pkg = safePackage()
                ?: return@runWithLoading ShizukuOnlyExecutor.Result(false, "", "Package game tidak valid.")
            val help = ShizukuOnlyExecutor.execute("cmd game help")
            if (!help.ok || !help.output.contains("--fps", ignoreCase = true)) {
                return@runWithLoading ShizukuOnlyExecutor.Result(false, help.output, help.reason ?: "Build Android tidak mendukung cmd game set --fps.")
            }
            val configuredDownscale = prefs.getString("downscale", null)?.toFloatOrNull()
                ?.takeIf { it < 0.999f }
            val overlayConfig = ShizukuOnlyExecutor.execute("device_config get game_overlay ${pkg}")
            if (!overlayConfig.ok) {
                return@runWithLoading ShizukuOnlyExecutor.Result(
                    false,
                    overlayConfig.output,
                    "Konfigurasi overlay tidak bisa dibaca. FPS-only cmd game set dibatalkan supaya downscale yang ada tidak berubah."
                )
            }
            val overlayDownscale = Regex("(?i)downscaleFactor\\s*=\\s*([0-9.]+)")
                .find(overlayConfig.output)?.groupValues?.getOrNull(1)?.toFloatOrNull()
                ?.takeIf { it < 0.999f }
            if (configuredDownscale != null || overlayDownscale != null) {
                return@runWithLoading ShizukuOnlyExecutor.Result(
                    false,
                    "Saved downscale: ${configuredDownscale ?: "not recorded"}\nDevice overlay downscale: ${overlayDownscale ?: "not detected"}",
                    "FPS-only cmd game set would reset this Game Mode's existing scaling factor on this Android implementation. Downscale dibiarkan utuh; FPS cap tidak dijalankan."
                )
            }

            val fpsArg = when (value) {
                "default" -> if (help.output.contains("0 to disable", true)) "0" else "disable"
                else -> value.toIntOrNull()?.takeIf { it in listOf(30, 45, 60, 90, 120) }?.toString()
                    ?: return@runWithLoading ShizukuOnlyExecutor.Result(false, "", "FPS cap tidak valid.")
            }
            val command = if (help.output.contains("set --mode", ignoreCase = true)) {
                "cmd game set --mode performance --fps ${fpsArg} ${pkg}"
            } else {
                "cmd game set --fps ${fpsArg} ${pkg}"
            }
            val set = ShizukuOnlyExecutor.execute(command)
            if (!set.ok || set.output.contains("not supported", ignoreCase = true) ||
                set.output.contains("invalid", ignoreCase = true) ||
                set.output.startsWith("Error:", ignoreCase = true)
            ) {
                return@runWithLoading ShizukuOnlyExecutor.Result(
                    false,
                    set.output,
                    set.reason ?: "Game Manager menolak intervensi FPS untuk package ini."
                )
            }

            // Android 14+ exposes list-configs. Earlier builds expose merged
            // device and user configuration via cmd game list <package>.
            val listConfigsSupported = help.output.contains("list-configs", ignoreCase = true)
            val verify = if (listConfigsSupported) {
                ShizukuOnlyExecutor.execute("cmd game list-configs ${pkg}")
            } else {
                ShizukuOnlyExecutor.execute("cmd game list ${pkg}")
            }
            val fpsConfigText = Regex("(?i)fps(?:-override)?\\s*[=:]\\s*(disable|-?\\d+)")
                .find(verify.output)?.groupValues?.getOrNull(1)
            val numericConfig = when {
                fpsConfigText.equals("disable", ignoreCase = true) -> 0
                else -> fpsConfigText?.toIntOrNull()
            }
            if (!verify.ok || numericConfig == null) {
                return@runWithLoading ShizukuOnlyExecutor.Result(
                    false,
                    "Command: ${command}\nRead-back: ${verify.output}",
                    "FPS cap belum bisa diverifikasi dari Game Manager. Status tidak disimpan sebagai aktif."
                )
            }
            val expected = fpsArg.toIntOrNull() ?: 0
            if (numericConfig != expected) {
                return@runWithLoading ShizukuOnlyExecutor.Result(
                    false,
                    "Command: ${command}\nRead-back: ${verify.output}",
                    "Nilai FPS aktual (${numericConfig}) tidak cocok dengan target (${expected}). Status tidak disimpan sebagai aktif."
                )
            }

            prefs.edit().putString("game_fps_cap", value).apply()
            ShizukuOnlyExecutor.Result(
                true,
                "FPS override ${numericConfig} berhasil dibaca kembali dari Game Manager.\n" +
                    (if (value == "default") "FPS cap dikembalikan ke default." else "FPS cap disetel ke ${value} FPS.") +
                    "\nRestart game diperlukan agar intervensi dibaca."
            )
        }
    }

    private fun applyDownscale(factor: String) {
        if (factor == "1.0") { resetDownscale(); return }
        runWithLoading("Applying Downscale", "Menulis Game Mode intervention dan memverifikasi hasil…") {
        val pkg = safePackage() ?: return@runWithLoading ShizukuOnlyExecutor.Result(false, "", "Package game tidak valid atau tidak tersedia.")
        if (Build.VERSION.SDK_INT < 31) return@runWithLoading ShizukuOnlyExecutor.Result(false, "", "Downscale Game Mode memerlukan Android 12 atau lebih baru.")
        val set = ShizukuOnlyExecutor.execute("cmd game set --downscale $factor $pkg")
        val normalized = normalizeDownscaleFactor(factor)
        // The source reference also uses the game_overlay DeviceConfig key. Use it
        // when the cmd game setter is unavailable or its read-back is not updated.
        var read = ShizukuOnlyExecutor.execute("device_config get game_overlay $pkg")
        var overlayWriteOk = false
        if (!set.ok || !read.output.contains("downscaleFactor=$normalized")) {
            val overlayWrite = ShizukuOnlyExecutor.execute("device_config put game_overlay $pkg 'mode=2,downscaleFactor=$normalized'")
            overlayWriteOk = overlayWrite.ok
            if (!overlayWrite.ok) return@runWithLoading ShizukuOnlyExecutor.Result(false, "${set.output}\n${overlayWrite.output}", "cmd game set dan device_config put sama-sama tidak berhasil.")
            read = ShizukuOnlyExecutor.execute("device_config get game_overlay $pkg")
        }
        val mode = ShizukuOnlyExecutor.execute("cmd game mode performance $pkg")
        val verified = read.ok && read.output.contains("downscaleFactor=$normalized")
        if (!mode.ok) return@runWithLoading mode
        if (verified && (set.ok || overlayWriteOk)) {
            prefs.edit().putString("downscale", factor).apply()
            ShizukuOnlyExecutor.Result(true, "Downscale $factor berhasil dibaca kembali. Game Mode performance telah dipilih.")
        } else ShizukuOnlyExecutor.Result(false, "${set.output}\nRead-back: ${read.output}", "Perintah diterima, tetapi faktor $factor tidak dapat diverifikasi dari device_config. Status tidak disimpan sebagai aktif.")
        }
    }

    private fun resetDownscale() = runWithLoading("Resetting Downscale", "Mengembalikan intervensi Game Mode ke default…") {
        val pkg = safePackage() ?: return@runWithLoading ShizukuOnlyExecutor.Result(false, "", "Package game tidak valid.")
        val reset = ShizukuOnlyExecutor.execute("cmd game reset $pkg")
        if (!reset.ok) return@runWithLoading reset
        val delete = ShizukuOnlyExecutor.execute("device_config delete game_overlay $pkg")
        if (!delete.ok) return@runWithLoading delete
        val standard = ShizukuOnlyExecutor.execute("cmd game mode standard $pkg")
        if (!standard.ok) return@runWithLoading standard
        val read = ShizukuOnlyExecutor.execute("device_config get game_overlay $pkg")
        if (read.ok && (read.output.isBlank() || read.output.equals("null", true))) {
            prefs.edit().remove("downscale").apply()
            ShizukuOnlyExecutor.Result(true, "Game Mode intervention dikembalikan ke default.")
        } else ShizukuOnlyExecutor.Result(false, read.output, "Reset diminta, tetapi nilai overlay belum dapat dipastikan bersih.")
    }

    private fun applyCompiler(mode: String) = runWithLoading("Compiling Game", "ART sedang menjalankan mode $mode…") {
        val pkg = safePackage() ?: return@runWithLoading ShizukuOnlyExecutor.Result(false, "", "Package game tidak valid.")
        val result = ShizukuOnlyExecutor.execute("cmd package compile -m $mode -f $pkg")
        if (!result.ok || !result.output.trim().equals("Success", true)) return@runWithLoading ShizukuOnlyExecutor.Result(false, result.output, result.reason ?: "Android tidak mengembalikan Success.")
        val status = ShizukuOnlyExecutor.execute("dumpsys package $pkg")
        val statusLine = status.output.lineSequence().firstOrNull { it.contains("status=") }?.trim()
        if (status.ok && !statusLine.isNullOrBlank()) {
            prefs.edit().putString("compiler", mode).putString("compiler_status", statusLine).apply()
            ShizukuOnlyExecutor.Result(true, "Android melaporkan Success dan status package berhasil dibaca: $statusLine. Android tidak menyediakan pembacaan mode compile terpilih yang seragam di semua versi.")
        } else ShizukuOnlyExecutor.Result(false, result.output, "Compile selesai menurut command, tetapi status package tidak dapat dibaca kembali. Tidak ditandai aktif.")
    }

    private fun applyHwuiRenderer(renderer: String) = runWithLoading("Changing Renderer", "Mengatur properti HWUI sistem…") {
        val command = if (renderer.isBlank()) "setprop debug.hwui.renderer ''" else "setprop debug.hwui.renderer $renderer"
        val set = ShizukuOnlyExecutor.execute(command)
        if (!set.ok) return@runWithLoading set
        val read = ShizukuOnlyExecutor.execute("getprop debug.hwui.renderer")
        val expected = renderer
        if (read.ok && read.output.trim() == expected) {
            prefs.edit().putString("hwui_renderer", renderer).apply()
            globalPrefs.edit().putString("owner_hwui_renderer", safePackage()).apply()
            ShizukuOnlyExecutor.Result(true, "HWUI renderer terbaca: ${if (renderer.isBlank()) "default" else renderer}. Pengaturan ini global.")
        } else ShizukuOnlyExecutor.Result(false, read.output, "Nilai HWUI renderer tidak cocok saat diverifikasi.")
    }

    private fun applyAngle(value: String) = runWithLoading("Applying ANGLE", "Mengatur driver pilihan untuk package…") {
        val pkg = safePackage() ?: return@runWithLoading ShizukuOnlyExecutor.Result(false, "", "Package game tidak valid.")
        val currentPkgs = ShizukuOnlyExecutor.execute("settings get global angle_gl_driver_selection_pkgs")
        val currentValues = ShizukuOnlyExecutor.execute("settings get global angle_gl_driver_selection_values")
        val currentOptIn = ShizukuOnlyExecutor.execute("settings get global game_driver_opt_in_apps")
        if (!currentPkgs.ok || !currentValues.ok || !currentOptIn.ok) return@runWithLoading ShizukuOnlyExecutor.Result(false, "", "Tidak dapat membaca daftar driver ANGLE yang sudah ada.")
        val lists = updateAngleLists(currentPkgs.output, currentValues.output, pkg, value == "angle")
        val optIns = csvSet(currentOptIn.output, pkg, value == "angle")
        val write1 = writeGlobalList("angle_gl_driver_selection_pkgs", lists.first)
        val write2 = writeGlobalList("angle_gl_driver_selection_values", lists.second)
        val write3 = writeGlobalList("game_driver_opt_in_apps", optIns.first)
        if (!write1.ok || !write2.ok || !write3.ok) return@runWithLoading ShizukuOnlyExecutor.Result(false, listOf(write1, write2, write3).joinToString("\n") { it.output }, "Android menolak salah satu pengaturan ANGLE.")
        val verifyPkgs = ShizukuOnlyExecutor.execute("settings get global angle_gl_driver_selection_pkgs")
        val verifyValues = ShizukuOnlyExecutor.execute("settings get global angle_gl_driver_selection_values")
        val verifyOpt = ShizukuOnlyExecutor.execute("settings get global game_driver_opt_in_apps")
        val idx = verifyPkgs.output.trim().split(',').map { it.trim() }.indexOf(pkg)
        val optSet = verifyOpt.output.trim().split(',').map { it.trim() }.toSet()
        val verified = if (value == "angle") idx >= 0 && verifyValues.output.trim().split(',').getOrNull(idx)?.trim() == "angle" && pkg in optSet
            else idx < 0 && pkg !in optSet
        if (verifyPkgs.ok && verifyValues.ok && verifyOpt.ok && verified) {
            prefs.edit().putString("angle", value).apply()
            ShizukuOnlyExecutor.Result(true, if (value == "angle") "ANGLE dipilih untuk package ini. Efek aktual bergantung dukungan driver perangkat." else "Konfigurasi ANGLE untuk package ini dihapus kembali ke default.")
        } else ShizukuOnlyExecutor.Result(false, "${verifyPkgs.output}\n${verifyValues.output}\n${verifyOpt.output}", "Konfigurasi ANGLE tidak cocok saat dibaca kembali.")
    }

    private fun applyComposition(value: String) = runWithLoading("Applying Composition", "Mengatur debug.composition.type…") {
        val set = ShizukuOnlyExecutor.execute("setprop debug.composition.type $value")
        if (!set.ok) return@runWithLoading set
        val read = ShizukuOnlyExecutor.execute("getprop debug.composition.type")
        if (read.ok && read.output.trim() == value) {
            prefs.edit().putString("composition", value).apply()
            globalPrefs.edit().putString("owner_composition", safePackage()).apply()
            ShizukuOnlyExecutor.Result(true, "debug.composition.type terbaca sebagai $value. Properti ini global.")
        } else ShizukuOnlyExecutor.Result(false, read.output, "Nilai composition tidak cocok saat diverifikasi.")
    }

    private fun applyRefreshRate(hz: Int) = runWithLoading("Applying Refresh Rate", "Mengatur preferensi refresh rate sistem…") {
        if (hz !in DisplayController.supportedRefreshRates(this).map { it.toInt() }) return@runWithLoading ShizukuOnlyExecutor.Result(false, "", "Refresh rate tidak terdaftar sebagai mode yang didukung layar.")
        val commands = listOf("min_refresh_rate", "max_refresh_rate", "peak_refresh_rate", "user_refresh_rate").map { "settings put system $it $hz" }
        for (command in commands) {
            val result = ShizukuOnlyExecutor.execute(command)
            if (!result.ok) return@runWithLoading result
        }
        val values = listOf("min_refresh_rate", "max_refresh_rate", "peak_refresh_rate", "user_refresh_rate").map { key ->
            key to ShizukuOnlyExecutor.execute("settings get system $key")
        }
        val verified = values.all { it.second.ok && it.second.output.trim().toFloatOrNull()?.let { v -> kotlin.math.abs(v - hz) < 1.1f } == true }
        if (verified) {
            prefs.edit().putString("refresh_rate", hz.toString()).apply()
            globalPrefs.edit().putString("owner_refresh_rate", safePackage()).apply()
            ShizukuOnlyExecutor.Result(true, "$hz Hz terbaca pada seluruh key refresh rate. Setting ini global.")
        } else ShizukuOnlyExecutor.Result(false, values.joinToString { "${it.first}=${it.second.output}" }, "Tidak semua key refresh rate cocok saat diverifikasi.")
    }

    private fun resetRefreshRate() = runWithLoading("Resetting Refresh Rate", "Menghapus preferensi refresh rate sistem…") {
        val keys = listOf("min_refresh_rate", "max_refresh_rate", "peak_refresh_rate", "user_refresh_rate")
        for (key in keys) {
            val result = ShizukuOnlyExecutor.execute("settings delete system $key")
            if (!result.ok) return@runWithLoading result
        }
        val reads = keys.map { ShizukuOnlyExecutor.execute("settings get system $it") }
        val reset = reads.all { it.ok && (it.output.trim().isBlank() || it.output.trim().equals("null", true)) }
        if (reset) {
            prefs.edit().remove("refresh_rate").apply()
            globalPrefs.edit().remove("owner_refresh_rate").apply()
            ShizukuOnlyExecutor.Result(true, "Preferensi refresh rate dihapus; Android kembali mengatur mode layar secara otomatis.")
        } else ShizukuOnlyExecutor.Result(false, reads.joinToString { it.output }, "Sebagian key refresh rate masih memiliki nilai.")
    }

    private fun checkRecovery() {
        val pkg = safePackage() ?: return
        val keys = listOf("downscale", "compiler", "hwui_renderer", "composition", "angle", "refresh_rate")
        if (keys.none { prefs.contains(it) }) return
        thread(name = "performance-recovery-check") {
            val lost = mutableListOf<String>()
            prefs.getString("downscale", null)?.let { desired ->
                val current = ShizukuOnlyExecutor.execute("device_config get game_overlay $pkg")
                val factor = normalizeDownscaleFactor(desired)
                if (current.ok && !current.output.contains("downscaleFactor=$factor")) lost.add("Downscale $desired x")
            }
            prefs.getString("compiler", null)?.let {
                val current = ShizukuOnlyExecutor.execute("dumpsys package $pkg")
                val line = current.output.lineSequence().firstOrNull { row -> row.contains("status=") }?.trim()
                val old = prefs.getString("compiler_status", null)
                if (current.ok && !line.isNullOrBlank() && old != null && line != old) lost.add("Compiler $it")
            }
            prefs.getString("hwui_renderer", null)?.takeIf { globalPrefs.getString("owner_hwui_renderer", null) == pkg }?.let { desired ->
                val current = ShizukuOnlyExecutor.execute("getprop debug.hwui.renderer")
                if (current.ok && current.output.trim() != desired) lost.add("HWUI Renderer")
            }
            prefs.getString("composition", null)?.takeIf { globalPrefs.getString("owner_composition", null) == pkg }?.let { desired ->
                val current = ShizukuOnlyExecutor.execute("getprop debug.composition.type")
                if (current.ok && current.output.trim() != desired) lost.add("Composition Type")
            }
            prefs.getString("angle", null)?.let { desired ->
                val pkgs = ShizukuOnlyExecutor.execute("settings get global angle_gl_driver_selection_pkgs")
                val values = ShizukuOnlyExecutor.execute("settings get global angle_gl_driver_selection_values")
                if (pkgs.ok && values.ok) {
                    val packageList = pkgs.output.trim().split(',').map { it.trim() }
                    val valueList = values.output.trim().split(',').map { it.trim() }
                    val index = packageList.indexOf(pkg)
                    val isOptedIn = ShizukuOnlyExecutor.execute("settings get global game_driver_opt_in_apps").output.trim().split(',').map { it.trim() }.contains(pkg)
                    val mismatch = if (desired == "angle") index < 0 || valueList.getOrNull(index) != "angle" || !isOptedIn else index >= 0 || isOptedIn
                    if (mismatch) lost.add("ANGLE Driver")
                }
            }
            prefs.getString("refresh_rate", null)?.takeIf { globalPrefs.getString("owner_refresh_rate", null) == pkg }?.let { desired ->
                val keysToCheck = listOf("min_refresh_rate", "max_refresh_rate", "peak_refresh_rate", "user_refresh_rate")
                val reads = keysToCheck.map { key -> ShizukuOnlyExecutor.execute("settings get system $key") }
                if (reads.all { it.ok } && reads.any { it.output.trim().toFloatOrNull()?.let { value -> kotlin.math.abs(value - desired.toFloat()) >= 1.1f } != false }) lost.add("Refresh Rate $desired Hz")
            }
            if (lost.isNotEmpty()) runOnUiThread {
                if (!isFinishing && !isDestroyed) showRecoveryDialog(pkg, lost)
            }
        }
    }

    private fun showRecoveryDialog(pkg: String, lost: List<String>) {
        AlertDialog.Builder(this)
            .setTitle("Pengaturan perlu dipulihkan")
            .setMessage("Beberapa pengaturan tidak lagi cocok dengan nilai yang tersimpan:\n\n${lost.joinToString("\n")}\n\nLu bisa mencoba menerapkan ulang pengaturan tersebut. Hasil pemulihan tetap bergantung pada dukungan Android dan perangkat.")
            .setPositiveButton("PULIHKAN") { _, _ ->
                runWithLoading("Memulihkan pengaturan", "Menerapkan ulang nilai yang tersimpan…") {
                    val outcomes = mutableListOf<ShizukuOnlyExecutor.Result>()
                    if (lost.any { it.startsWith("Downscale") }) {
                        val factor = prefs.getString("downscale", null)
                        if (factor != null) {
                            val normalized = normalizeDownscaleFactor(factor)
                            val cmdSet = ShizukuOnlyExecutor.execute("cmd game set --downscale $factor $pkg")
                            var read = ShizukuOnlyExecutor.execute("device_config get game_overlay $pkg")
                            var overlayWriteOk = false
                            if (!cmdSet.ok || !read.output.contains("downscaleFactor=$normalized")) {
                                val put = ShizukuOnlyExecutor.execute("device_config put game_overlay $pkg 'mode=2,downscaleFactor=$normalized'")
                                overlayWriteOk = put.ok
                                if (!put.ok) outcomes.add(put)
                                read = ShizukuOnlyExecutor.execute("device_config get game_overlay $pkg")
                            }
                            val mode = ShizukuOnlyExecutor.execute("cmd game mode performance $pkg")
                            outcomes.add(if ((cmdSet.ok || overlayWriteOk) && mode.ok && read.ok && read.output.contains("downscaleFactor=$normalized")) ShizukuOnlyExecutor.Result(true, "Downscale restored") else ShizukuOnlyExecutor.Result(false, read.output, "Downscale gagal diverifikasi setelah pemulihan."))
                        }
                    }
                    if (lost.any { it.startsWith("Compiler") }) {
                        val mode = prefs.getString("compiler", null)
                        if (mode != null) {
                            val compile = ShizukuOnlyExecutor.execute("cmd package compile -m $mode -f $pkg")
                            val status = ShizukuOnlyExecutor.execute("dumpsys package $pkg")
                            val line = status.output.lineSequence().firstOrNull { it.contains("status=") }?.trim()
                            if (compile.ok && compile.output.trim().equals("Success", true) && status.ok && !line.isNullOrBlank()) {
                                prefs.edit().putString("compiler_status", line).apply()
                                outcomes.add(ShizukuOnlyExecutor.Result(true, "Compiler restored: $mode"))
                            } else outcomes.add(ShizukuOnlyExecutor.Result(false, compile.output, "Compiler gagal diverifikasi setelah pemulihan."))
                        }
                    }
                    if (lost.contains("HWUI Renderer")) {
                        val renderer = prefs.getString("hwui_renderer", "") ?: ""
                        val cmd = if (renderer.isBlank()) "setprop debug.hwui.renderer ''" else "setprop debug.hwui.renderer $renderer"
                        val set = ShizukuOnlyExecutor.execute(cmd)
                        val read = ShizukuOnlyExecutor.execute("getprop debug.hwui.renderer")
                        outcomes.add(if (set.ok && read.ok && read.output.trim() == renderer) ShizukuOnlyExecutor.Result(true, "HWUI renderer restored") else ShizukuOnlyExecutor.Result(false, read.output, "HWUI renderer gagal dipulihkan."))
                    }
                    if (lost.contains("Composition Type")) {
                        val value = prefs.getString("composition", "dyn") ?: "dyn"
                        val set = ShizukuOnlyExecutor.execute("setprop debug.composition.type $value")
                        val read = ShizukuOnlyExecutor.execute("getprop debug.composition.type")
                        outcomes.add(if (set.ok && read.ok && read.output.trim() == value) ShizukuOnlyExecutor.Result(true, "Composition restored") else ShizukuOnlyExecutor.Result(false, read.output, "Composition gagal dipulihkan."))
                    }
                    if (lost.contains("ANGLE Driver")) {
                        val desired = prefs.getString("angle", "default") ?: "default"
                        val pkgs = ShizukuOnlyExecutor.execute("settings get global angle_gl_driver_selection_pkgs")
                        val values = ShizukuOnlyExecutor.execute("settings get global angle_gl_driver_selection_values")
                        val opt = ShizukuOnlyExecutor.execute("settings get global game_driver_opt_in_apps")
                        if (pkgs.ok && values.ok && opt.ok) {
                            val merged = updateAngleLists(pkgs.output, values.output, pkg, desired == "angle")
                            val optIns = csvSet(opt.output, pkg, desired == "angle")
                            val a = writeGlobalList("angle_gl_driver_selection_pkgs", merged.first)
                            val b = writeGlobalList("angle_gl_driver_selection_values", merged.second)
                            val c = writeGlobalList("game_driver_opt_in_apps", optIns.first)
                            val verifyPkgs = ShizukuOnlyExecutor.execute("settings get global angle_gl_driver_selection_pkgs")
                            val verifyValues = ShizukuOnlyExecutor.execute("settings get global angle_gl_driver_selection_values")
                            val verifyOpt = ShizukuOnlyExecutor.execute("settings get global game_driver_opt_in_apps")
                            val index = verifyPkgs.output.trim().split(',').map { it.trim() }.indexOf(pkg)
                            val optSet = verifyOpt.output.trim().split(',').map { it.trim() }.toSet()
                            val verified = if (desired == "angle") index >= 0 && verifyValues.output.trim().split(',').getOrNull(index)?.trim() == "angle" && pkg in optSet else index < 0 && pkg !in optSet
                            outcomes.add(if (a.ok && b.ok && c.ok && verifyPkgs.ok && verifyValues.ok && verifyOpt.ok && verified) ShizukuOnlyExecutor.Result(true, "ANGLE restored") else ShizukuOnlyExecutor.Result(false, "${verifyPkgs.output}\n${verifyValues.output}\n${verifyOpt.output}", "ANGLE gagal dipulihkan."))
                        } else outcomes.add(ShizukuOnlyExecutor.Result(false, "", "Tidak dapat membaca konfigurasi ANGLE untuk recovery."))
                    }
                    if (lost.any { it.startsWith("Refresh Rate") }) {
                        val hz = prefs.getString("refresh_rate", null)
                        if (hz != null) {
                            val keys = listOf("min_refresh_rate", "max_refresh_rate", "peak_refresh_rate", "user_refresh_rate")
                            val writes = keys.map { ShizukuOnlyExecutor.execute("settings put system $it $hz") }
                            val reads = keys.map { ShizukuOnlyExecutor.execute("settings get system $it") }
                            outcomes.add(if (writes.all { it.ok } && reads.all { it.ok && it.output.trim().toFloatOrNull()?.let { v -> kotlin.math.abs(v - hz.toFloat()) < 1.1f } == true }) ShizukuOnlyExecutor.Result(true, "Refresh rate restored") else ShizukuOnlyExecutor.Result(false, reads.joinToString { it.output }, "Refresh rate gagal diverifikasi."))
                        }
                    }
                    val failures = outcomes.filterNot { it.ok }
                    if (outcomes.isNotEmpty() && failures.isEmpty()) ShizukuOnlyExecutor.Result(true, "Semua konfigurasi yang diminta berhasil dipulihkan.")
                    else ShizukuOnlyExecutor.Result(false, failures.joinToString("\n") { it.reason ?: it.output }.ifBlank { "Tidak ada konfigurasi yang dapat dipulihkan." }, "Sebagian konfigurasi gagal dipulihkan. Periksa alasan di bawah.")
                }
            }
            .setNegativeButton("JANGAN PULIHKAN") { _, _ ->
                val edit = prefs.edit()
                if (lost.any { it.startsWith("Downscale") }) edit.remove("downscale")
                if (lost.any { it.startsWith("Compiler") }) edit.remove("compiler").remove("compiler_status")
                if (lost.contains("HWUI Renderer")) edit.remove("hwui_renderer")
                if (lost.contains("Composition Type")) edit.remove("composition")
                if (lost.contains("ANGLE Driver")) edit.remove("angle")
                if (lost.any { it.startsWith("Refresh Rate") }) edit.remove("refresh_rate")
                edit.apply()
                if (lost.contains("HWUI Renderer") && globalPrefs.getString("owner_hwui_renderer", null) == pkg) globalPrefs.edit().remove("owner_hwui_renderer").apply()
                if (lost.contains("Composition Type") && globalPrefs.getString("owner_composition", null) == pkg) globalPrefs.edit().remove("owner_composition").apply()
                if (lost.any { it.startsWith("Refresh Rate") } && globalPrefs.getString("owner_refresh_rate", null) == pkg) globalPrefs.edit().remove("owner_refresh_rate").apply()
                recreate()
            }
            .setCancelable(false)
            .show()
    }

    private fun runWithLoading(title: String, detail: String, task: () -> ShizukuOnlyExecutor.Result) {
        if (loadingLayer.visibility == View.VISIBLE) return
        showLoading(title, detail)
        thread(name = "performance-command") {
            val result = try { task() } catch (e: Exception) { ShizukuOnlyExecutor.Result(false, "", e.message ?: e.javaClass.simpleName) }
            runOnUiThread {
                hideLoading {
                    if (isFinishing || isDestroyed) return@hideLoading
                    AlertDialog.Builder(this)
                        .setTitle(if (result.ok) "Perubahan diterapkan" else "Perubahan belum terkonfirmasi")
                        .setMessage(buildString {
                            append(if (result.ok) "Android mengonfirmasi perintah dan nilai yang dapat dibaca. Ini belum menjamin setiap game akan memperoleh FPS lebih tinggi.\n\n" else "Android belum mengonfirmasi bahwa pengaturan ini aktif. Nilai tidak akan ditampilkan sebagai berhasil.\n\n")
                            if (!result.reason.isNullOrBlank()) append("Keterangan: ${result.reason}\n\n")
                            if (result.output.isNotBlank()) append("Respons sistem:\n${result.output.take(1000)}")
                        })
                        .setPositiveButton("OK") { _, _ -> if (result.ok) recreate() }.show()
                }
            }
        }
    }

    private fun showLoading(title: String, detail: String) {
        loadingTitle.text = "Loading..."
        loadingDetail.text = "$title · $detail"
        loadingLayer.visibility = View.VISIBLE
        loadingLayer.alpha = 0f
        loadingLayer.animate().alpha(1f).setDuration(240L).setInterpolator(DecelerateInterpolator()).start()
        gear.startSmooth()
        soundFadeAnimator?.cancel()
        if (loopStreamId != 0) soundPool.stop(loopStreamId)
        loopStreamId = 0
        if (loopSoundId != 0) loopStreamId = soundPool.play(loopSoundId, .22f, .22f, 1, -1, 1f)
    }

    private fun hideLoading(onHidden: () -> Unit) {
        stopLoadingSound()
        loadingLayer.animate().alpha(0f).setDuration(260L).setInterpolator(DecelerateInterpolator()).withEndAction {
            loadingLayer.visibility = View.GONE
            gear.stopSmooth()
            onHidden()
        }.start()
    }

    private fun stopLoadingSound() {
        if (loopStreamId == 0) return
        val stream = loopStreamId
        soundFadeAnimator?.cancel()
        soundFadeAnimator = ValueAnimator.ofFloat(.22f, 0f).apply {
            duration = 180L
            interpolator = DecelerateInterpolator()
            addUpdateListener { value ->
                val volume = value.animatedValue as Float
                soundPool.setVolume(stream, volume, volume)
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    soundPool.stop(stream)
                    if (loopStreamId == stream) loopStreamId = 0
                }
            })
            start()
        }
    }

    private fun buildLoadingOverlay() {
        loadingLayer = FrameLayout(this).apply {
            setBackgroundColor(0xE90A101C.toInt()); visibility = View.GONE; isClickable = true; isFocusable = true
            setOnTouchListener { _, _ -> true }
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(28), dp(24), dp(28), dp(24))
            background = rounded(0xFF111D30.toInt(), 0xFF34537D.toInt())
        }
        gear = PerformanceGearView(this)
        panel.addView(gear, LinearLayout.LayoutParams(dp(112), dp(112)).apply { bottomMargin = dp(18) })
        loadingTitle = label("Loading...", textMain, 19f, true).apply { gravity = Gravity.CENTER }
        panel.addView(loadingTitle)
        loadingDetail = label("Processing configuration", textMuted, 11f).apply { gravity = Gravity.CENTER }
        panel.addView(loadingDetail, margin(top = 7))
        val center = FrameLayout(this).apply { addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { leftMargin = dp(32); rightMargin = dp(32) }) }
        loadingLayer.addView(center, FrameLayout.LayoutParams(-1, -1))
        root.addView(loadingLayer, FrameLayout.LayoutParams(-1, -1))
    }


    private fun safePackage(): String? {
        val pkg = profile.packageName ?: return null
        return ShellSafety.sanitizedPackageNameOrNull(pkg)
    }

    private fun updateAngleLists(pkgsRaw: String, valuesRaw: String, pkg: String, add: Boolean): Pair<String, String> {
        val rawPkgs = pkgsRaw.trim().takeUnless { it == "null" }.orEmpty().split(',').map { it.trim() }
        val rawValues = valuesRaw.trim().takeUnless { it == "null" }.orEmpty().split(',').map { it.trim() }
        val pairs = rawPkgs.mapIndexedNotNull { index, name ->
            if (ShellSafety.isValidPackageName(name)) name to (rawValues.getOrNull(index)?.takeIf { it == "angle" || it == "native" || it == "default" } ?: "native") else null
        }.toMutableList()
        val pkgs = pairs.map { it.first }.toMutableList()
        val values = pairs.map { it.second }.toMutableList()
        val index = pkgs.indexOf(pkg)
        if (add) {
            if (index >= 0) values[index] = "angle" else { pkgs.add(pkg); values.add("angle") }
        } else if (index >= 0) {
            pkgs.removeAt(index)
            values.removeAt(index)
        }
        return pkgs.joinToString(",") to values.joinToString(",")
    }

    private fun writeGlobalList(key: String, value: String): ShizukuOnlyExecutor.Result =
        if (value.isBlank()) ShizukuOnlyExecutor.execute("settings delete global $key")
        else ShizukuOnlyExecutor.execute("settings put global $key '$value'")

    private fun csvSet(raw: String, pkg: String, add: Boolean): Pair<String, Boolean> {
        val values = raw.trim().takeUnless { it == "null" }.orEmpty().split(',').map { it.trim() }.filter { ShellSafety.isValidPackageName(it) }.toMutableSet()
        if (add) values.add(pkg) else values.remove(pkg)
        return values.joinToString(",") to add
    }

    private fun cardView(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12)); background = rounded(card, 0xFF25334A.toInt())
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
    }

    private fun info(message: String): View = cardView().apply { addView(label(message, textMuted, 10f)) }
    private fun label(value: String, color: Int, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = value; setTextColor(color); textSize = size; if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    private fun actionButton(text: String, primary: Boolean, action: () -> Unit) = TextView(this).apply {
        this.text = text; gravity = Gravity.CENTER; textSize = 11f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(if (primary) Color.WHITE else textMuted)
        val shape = rounded(if (primary) 0xFF24528B.toInt() else card, if (primary) accent else 0xFF34445C.toInt())
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x553F8CEB), shape, null)
        isClickable = true; isFocusable = true; setOnClickListener {
            animate().scaleX(.985f).scaleY(.985f).setDuration(70L).withEndAction {
                animate().scaleX(1f).scaleY(1f).setDuration(140L).setInterpolator(DecelerateInterpolator()).start()
                action()
            }.start()
        }
    }
    private fun rounded(color: Int, stroke: Int) = android.graphics.drawable.GradientDrawable().apply {
        setColor(color); setStroke(dp(1), stroke); cornerRadius = dp(12).toFloat()
    }
    private fun margin(top: Int = 0, bottom: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top); bottomMargin = dp(bottom) }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
