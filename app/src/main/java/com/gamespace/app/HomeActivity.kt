package com.gamespace.app

import android.Manifest
import android.animation.ValueAnimator
import android.animation.AnimatorListenerAdapter
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.SoundPool
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlin.math.max

/** Portrait app shell. Existing plasma splash is reserved for the game-session handoff. */
class HomeActivity : GameSuiteActivity() {
    override val repeatAmbientBackground = false
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    private lateinit var backdrop: CubeReactorHomeBackdropView
    private lateinit var gameList: LinearLayout
    private val energyCapsules = mutableListOf<EnergyCapsuleView>()
    private var gameDetailDialog: Dialog? = null
    private var energyAdInProgress = false
    private lateinit var connection: TextView
    private lateinit var rxValue: TextView
    private lateinit var txValue: TextView
    private lateinit var ramValue: TextView
    private lateinit var ramDetail: TextView
    private lateinit var romValue: TextView
    private lateinit var romDetail: TextView
    private lateinit var shizukuStatus: TextView
    private lateinit var shizukuButton: Button
    private val permissionViews = linkedMapOf<String, TextView>()
    private var selected: GameProfile? = null
    private var previousRx = -1L
    private var previousTx = -1L
    private var previousSample = 0L
    private var intro: View? = null
    private var libraryLaunchAnimator: ValueAnimator? = null
    private var libraryLaunchOverlay: View? = null
    private var homeTouchSoundPool: SoundPool? = null
    private var homeTouchSoundId = 0
    private var homeTouchSoundReady = false

    private val shizukuListener: (ShizukuManager.ConnectionStatus) -> Unit = {
        if (!isFinishing && !isDestroyed) handler.post { refreshShizuku() }
    }
    private val pulse = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            refreshTelemetry()
            handler.postDelayed(this, 1500L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initHomeTouchSfx()
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.rgb(5, 7, 12)
        root = FrameLayout(this)
        backdrop = CubeReactorHomeBackdropView(this)
        root.addView(backdrop, FrameLayout.LayoutParams(-1, -1))
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(8), dp(15), dp(8))
        }
        root.addView(shell, FrameLayout.LayoutParams(-1, -1))
        shell.addView(header(), LinearLayout.LayoutParams(-1, dp(64)))
        val pages = FrameLayout(this)
        shell.addView(pages, LinearLayout.LayoutParams(-1, 0, 1f))
        pages.addView(networkPage(), FrameLayout.LayoutParams(-1, -1))
        pages.addView(libraryPage(), FrameLayout.LayoutParams(-1, -1))
        pages.addView(controlPage(), FrameLayout.LayoutParams(-1, -1))
        shell.addView(navigation(), LinearLayout.LayoutParams(-1, dp(68)))
        setContentView(root)
        ShizukuManager.addStatusListener(shizukuListener)
        ShizukuManager.refreshStatus(this, autoBind = true)
        renderGames()
        val initialTab = when {
            intent.getBooleanExtra(EXTRA_OPEN_CORE_SUPPORT, false) -> TAB_CONTROL
            intent.getBooleanExtra(EXTRA_OPEN_LIBRARY, false) -> TAB_LIBRARY
            else -> TAB_NETWORK
        }
        selectTab(initialTab)
        refreshPermissions()
        refreshShizuku()
        showStartup()
    }

    private fun header(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(ImageView(this@HomeActivity).apply {
            setImageResource(R.drawable.cube_reactor_profile)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "CubeReactor logo"
        }, LinearLayout.LayoutParams(dp(47), dp(47)))
        addView(LinearLayout(this@HomeActivity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), 0, 0, 0)
            addView(label("CUBEREACTOR", 15f, Color.WHITE, true, 0.13f))
            addView(label("PLASMA GAMING SYSTEM", 7f, MUTED, true, 0.12f))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(label("● ONLINE", 7f, ACCENT_LIGHT, true, 0.05f).apply {
            gravity = Gravity.CENTER
            setPadding(dp(9), dp(8), dp(9), dp(8))
            background = stroke(ACCENT, 18, 0.20f)
        })
    }

    private fun networkPage(): View = ScrollView(this).apply {
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(LinearLayout(this@HomeActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(10), dp(2), dp(14))
            addView(heading("HOME OVERVIEW", "CUBEREACTOR  /  LIVE DEVICE INTELLIGENCE"))
            addView(energyCard("REACTOR CORE  /  LIVE STATUS"), LinearLayout.LayoutParams(-1, dp(91)).apply { topMargin = dp(8); bottomMargin = dp(8) })
            val state = metric("CONNECTION STATE", "CHECKING", "ACTIVE NETWORK TRANSPORT")
            connection = state.second
            addView(state.first, fullMetric())
            val row = LinearLayout(this@HomeActivity).apply { orientation = LinearLayout.HORIZONTAL }
            val down = metric("DOWNLOAD", "—", "LIVE RX RATE")
            val up = metric("UPLOAD", "—", "LIVE TX RATE")
            rxValue = down.second
            txValue = up.second
            row.addView(down.first, LinearLayout.LayoutParams(0, dp(100), 1f))
            row.addView(space(dp(8)), LinearLayout.LayoutParams(dp(8), 1))
            row.addView(up.first, LinearLayout.LayoutParams(0, dp(100), 1f))
            addView(row, LinearLayout.LayoutParams(-1, dp(100)).apply { topMargin = dp(9) })
            val ram = metric("RAM USAGE", "—", "SYSTEM MEMORY")
            ramValue = ram.second
            ramDetail = label("USED / TOTAL", 7f, MUTED)
            (ram.first as LinearLayout).addView(ramDetail)
            addView(ram.first, fullMetric())
            val rom = metric("ROM / INTERNAL STORAGE", "—", "DEVICE DATA PARTITION")
            romValue = rom.second
            romDetail = label("USED / TOTAL", 7f, MUTED)
            (rom.first as LinearLayout).addView(romDetail)
            addView(rom.first, fullMetric())
            addView(label("Traffic uses Android network counters. Storage reports the internal data partition.", 7.5f, MUTED)
                .apply { setPadding(dp(4), dp(13), dp(4), 0) })
        })
    }

    private fun libraryPage(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(2), dp(10), dp(2), dp(7))
        addView(heading("GAME LIBRARY", "TAP A TITLE  /  OPEN ITS DETAIL PANEL"))
        addView(energyCard("LIBRARY ENERGY RESERVE"), LinearLayout.LayoutParams(-1, dp(91)).apply { topMargin = dp(8); bottomMargin = dp(8) })
        addView(action("＋  ADD GAME TO LIBRARY", false).apply {
            setOnClickListener { playHomeTouchSfx(); startActivity(Intent(this@HomeActivity, AddGameActivity::class.java)) }
        }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(10); bottomMargin = dp(9) })
        val scroll = ScrollView(this@HomeActivity).apply { overScrollMode = View.OVER_SCROLL_NEVER }
        gameList = LinearLayout(this@HomeActivity).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(gameList, ViewGroup.LayoutParams(-1, -2))
        addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun renderGames() {
        if (!::gameList.isInitialized) return
        gameList.removeAllViews()
        val profiles = GameProfileStore(this).loadAll()
        if (selected == null || profiles.none { it.id == selected?.id }) {
            selected = profiles.firstOrNull { p -> p.packageName?.let(packageManager::getLaunchIntentForPackage) != null }
                ?: profiles.firstOrNull()
        }
        if (profiles.isEmpty()) gameList.addView(emptyState("NO GAME IN YOUR HANGAR", "Add an installed game to begin."))
        profiles.forEach { profile ->
            gameList.addView(gameCard(profile), LinearLayout.LayoutParams(-1, dp(118)).apply { bottomMargin = dp(8) })
        }
        refreshEnergyIndicators(false)
    }

    private fun gameCard(profile: GameProfile): View {
        val active = selected?.id == profile.id
        val accent = GameSuiteTheme.color(this)
        val card = FrameLayout(this).apply {
            background = rounded(Color.argb(216, 9, 13, 20), if (active) accent else BORDER, if (active) 1.4f else 0.7f, 15)
            clipToOutline = true
            isClickable = true
            isFocusable = true
        }
        val info = profile.packageName?.let { runCatching { packageManager.getApplicationInfo(it, 0) }.getOrNull() }
        val art: Drawable? = info?.let {
            runCatching { it.loadBanner(packageManager) }.getOrNull()
                ?: runCatching { it.loadIcon(packageManager) }.getOrNull()
        }
        card.addView(ImageView(this).apply {
            if (art != null) setImageDrawable(art) else setImageResource(R.drawable.cube_reactor_profile)
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0.20f
        }, FrameLayout.LayoutParams(-1, -1))
        card.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.argb(232, 3, 6, 11), Color.argb(86, 5, 8, 13), Color.argb(220, 3, 6, 11)))
        }, FrameLayout.LayoutParams(-1, -1))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(9), dp(8))
        }
        row.addView(ImageView(this).apply {
            val icon = profile.packageName?.let { runCatching { packageManager.getApplicationIcon(it) }.getOrNull() }
            if (icon != null) setImageDrawable(icon) else setImageResource(R.drawable.cube_reactor_profile)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(5), dp(5), dp(5), dp(5))
            background = rounded(Color.argb(220, 7, 10, 16), accent, 0.8f, 12)
        }, LinearLayout.LayoutParams(dp(59), dp(59)))
        val detail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, 0, 0)
            addView(label(profile.displayName, 12f, Color.WHITE, true))
            addView(label(profile.packageName ?: "PACKAGE NOT SET", 7f, MUTED).apply { setPadding(0, dp(4), 0, dp(5)) })
            val installed = profile.packageName?.let { packageManager.getLaunchIntentForPackage(it) != null } == true
            addView(label(if (installed) "● INSTALLED / READY" else "○ NOT INSTALLED", 7f,
                if (installed) Color.rgb(102, 229, 173) else Color.rgb(246, 174, 104), true))
        }
        row.addView(detail, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(label(if (active) "✓" else "＋", 17f, if (active) accent else MUTED, true))
        card.addView(row, FrameLayout.LayoutParams(-1, -1))
        val removeFromLibrary = TextView(this).apply {
            text = "×"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            contentDescription = "Hapus dari Library"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(225, 154, 63, 61))
                setStroke(dp(1), Color.argb(220, 255, 215, 194))
            }
            elevation = dp(5).toFloat()
            isClickable = true
            isFocusable = true
            setOnClickListener {
                playHomeTouchSfx()
                confirmRemoveFromLibrary(profile)
            }
        }
        card.addView(removeFromLibrary, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.TOP or Gravity.END).apply {
            topMargin = dp(6)
            rightMargin = dp(6)
        })
        card.setOnClickListener {
            playHomeTouchSfx()
            selected = profile
            renderGames()
            if (EnergyCoreStore.hasActiveSession(this@HomeActivity, profile.id)) {
                openSessionControl(profile)
            } else {
                openGameDetail(profile)
            }
        }
        return card
    }

    private fun confirmRemoveFromLibrary(profile: GameProfile) {
        AlertDialog.Builder(this)
            .setTitle("Hapus dari Library?")
            .setMessage(
                "“" + profile.displayName + "” akan dihapus dari daftar Library CubeReactor. " +
                    "Aplikasi game tetap terpasang di perangkat dan tidak akan di-uninstall."
            )
            .setNegativeButton("BATAL", null)
            .setPositiveButton("HAPUS DARI LIBRARY") { _, _ ->
                GameProfileStore(this).delete(profile.id)
                if (selected?.id == profile.id) selected = null
                gameDetailDialog?.dismiss()
                renderGames()
            }
            .show()
    }

    private fun energyCard(subtitle: String): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(7), dp(12), dp(5))
            background = rounded(Color.rgb(16, 8, 13), Color.argb(145, 255, 42, 75), 1f, 15)
        }
        card.addView(label(subtitle, 7f, ACCENT_LIGHT, true, 0.13f))
        val capsule = EnergyCapsuleView(this).apply {
            setEnergy(EnergyCoreStore.state(this@HomeActivity).percent, false)
            energyCapsules.add(this)
        }
        card.addView(capsule, LinearLayout.LayoutParams(-1, dp(72)))
        return card
    }

    private fun refreshEnergyIndicators(animate: Boolean) {
        if (isFinishing || isDestroyed) return
        val state = EnergyCoreStore.state(this)
        energyCapsules.toList().forEach { view ->
            if (view.isAttachedToWindow) view.setEnergy(state.percent, animate)
        }
    }

    private fun openGameDetail(profile: GameProfile) {
        gameDetailDialog?.dismiss()
        val dialog = Dialog(this)
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(16))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(19, 7, 13), Color.rgb(7, 7, 10), Color.rgb(14, 6, 10))).apply {
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.argb(205, 255, 43, 77))
            }
            elevation = dp(18).toFloat()
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(label("GAME DETAIL  /  CUBEREACTOR", 8f, ACCENT_LIGHT, true, .13f),
                LinearLayout.LayoutParams(0, dp(28), 1f))
            addView(label("✕", 18f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(8), 0, dp(8), 0)
                setOnClickListener { dialog.dismiss() }
            })
        }
        shell.addView(top)

        val banner = FrameLayout(this).apply {
            background = rounded(Color.rgb(28, 9, 17), ACCENT, .8f, 17)
            clipToOutline = true
        }
        val bannerArt = ImageView(this).apply {
            val info = profile.packageName?.let { runCatching { packageManager.getApplicationInfo(it, 0) }.getOrNull() }
            val artwork: Drawable? = info?.let {
                runCatching { it.loadBanner(packageManager) }.getOrNull()
                    ?: runCatching { packageManager.getApplicationIcon(profile.packageName!!) }.getOrNull()
            }
            if (artwork != null) setImageDrawable(artwork) else setImageResource(R.drawable.cube_reactor_profile)
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = "${profile.displayName} game banner"
        }
        banner.addView(bannerArt, FrameLayout.LayoutParams(-1, -1))
        banner.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(8, 0, 0, 0), Color.argb(220, 4, 4, 8)))
        }, FrameLayout.LayoutParams(-1, -1))
        val bannerText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(dp(13), dp(13), dp(13), dp(12))
            addView(label("SIAP DIMAINKAN", 8f, ACCENT_LIGHT, true, .16f))
            addView(label(profile.displayName, 25f, Color.WHITE, true, .01f).apply { setPadding(0, dp(3), 0, 0) })
            addView(label(profile.packageName ?: "PACKAGE NOT SET", 8f, Color.rgb(190, 172, 180)))
        }
        banner.addView(bannerText, FrameLayout.LayoutParams(-1, -1))
        shell.addView(banner, LinearLayout.LayoutParams(-1, dp(158)).apply { topMargin = dp(8) })

        val coreCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(5), dp(10), dp(4))
            background = rounded(Color.rgb(20, 9, 14), Color.argb(125, 255, 50, 80), .8f, 14)
        }
        val detailEnergy = EnergyCapsuleView(this).apply {
            setEnergy(EnergyCoreStore.state(this@HomeActivity).percent, false)
            energyCapsules.add(this)
        }
        coreCard.addView(detailEnergy, LinearLayout.LayoutParams(-1, dp(72)))
        shell.addView(coreCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        val overlayActive = OverlayService.isRunning
        val sessionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rounded(Color.rgb(18, 12, 16), Color.argb(100, 180, 90, 110), .7f, 13)
            addView(label("▣", 21f, ACCENT_LIGHT, true), LinearLayout.LayoutParams(dp(34), -2))
            val copy = LinearLayout(this@HomeActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(label("OVERLAY", 11f, Color.WHITE, true))
                addView(label(if (overlayActive) "AKTIF" else "SIAGA", 9f, if (overlayActive) ACCENT_LIGHT else MUTED))
            }
            addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
            addView(label("SESSION CONTROL", 8f, ACCENT_LIGHT, true, .05f))
        }
        shell.addView(sessionRow, LinearLayout.LayoutParams(-1, dp(58)).apply { topMargin = dp(10) })
        val swipe = SwipeLaunchView(this)
        swipe.listener = object : SwipeLaunchView.Listener {
            override fun onSwipeStarted() = Unit
            override fun onSwipeProgress(progress: Float) = Unit
            override fun onSwipeCancelled() = Unit
            override fun onSwipeCompleted() {
                beginSession(profile, swipe, detailEnergy)
            }
        }
        shell.addView(swipe, LinearLayout.LayoutParams(-1, dp(62)).apply { topMargin = dp(10) })

        dialog.setContentView(shell)
        dialog.setCancelable(true)
        dialog.setOnDismissListener {
            energyCapsules.remove(detailEnergy)
            if (gameDetailDialog === dialog) gameDetailDialog = null
        }
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply {
                dimAmount = .72f
                width = ViewGroup.LayoutParams.MATCH_PARENT
                height = ViewGroup.LayoutParams.WRAP_CONTENT
            }
        }
        gameDetailDialog = dialog
    }

    /** The actual Session Control workspace contains Library, Ambient Space and device tools. */
    private fun openSessionControl(profile: GameProfile) {
        val intent = Intent(this, GameListActivity::class.java).apply {
            putExtra(GameListActivity.EXTRA_PRESELECTED_GAME_ID, profile.id)
        }
        startActivity(intent)
        overridePendingTransition(R.anim.futuristic_enter, R.anim.futuristic_exit)
    }

    /** The Home Library's completed swipe is the only fresh-session entry point. */
    private fun beginSession(
        profile: GameProfile,
        swipe: SwipeLaunchView,
        energyView: EnergyCapsuleView
    ) {
        if (libraryLaunchAnimator != null || energyAdInProgress) {
            swipe.reset()
            return
        }
        val canLaunch = profile.packageName?.let {
            packageManager.getLaunchIntentForPackage(it) != null
        } == true
        if (!canLaunch) {
            swipe.reset()
            Toast.makeText(this, "Game belum terpasang atau launcher tidak tersedia.", Toast.LENGTH_LONG).show()
            return
        }

        when (EnergyCoreStore.beginSession(this, profile.id)) {
            EnergyLaunchResult.NEEDS_REFILL -> {
                swipe.reset()
                showEnergyRefillDialog(swipe, energyView)
            }
            EnergyLaunchResult.SESSION_ACTIVE -> {
                gameDetailDialog?.dismiss()
                refreshEnergyIndicators(false)
                openSessionControl(profile)
            }
            EnergyLaunchResult.STARTED -> {
                refreshEnergyIndicators(true)
                gameDetailDialog?.dismiss()
                startSessionControlTransition(profile, sessionChargeApplied = true)
            }
        }
    }

    private fun showEnergyRefillDialog(swipe: SwipeLaunchView, energyView: EnergyCapsuleView) {
        if (energyAdInProgress || isFinishing || isDestroyed) return
        AlertDialog.Builder(this)
            .setTitle("ENERGY CORE TIDAK CUKUP")
            .setMessage("Recharge Energy Core untuk membuka Session Control.")
            .setNegativeButton("NANTI", null)
            .setPositiveButton("WATCH AD  ·  +40%") { _, _ ->
                if (energyAdInProgress || isFinishing || isDestroyed) return@setPositiveButton
                energyAdInProgress = true
                OverlayService.hidePanelForPremiumGate()
                RewardedUnlockManager.showEnergyRefill(this) { success, message ->
                    runOnUiThread {
                        energyAdInProgress = false
                        OverlayService.restorePanelAfterPremiumGate()
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (success) {
                            val updated = EnergyCoreStore.addRewardedEnergy(this)
                            energyView.setEnergy(updated.percent, animate = true)
                            refreshEnergyIndicators(animate = true)
                            // No success message; the plasma capsule shows the +40% refill.
                            swipe.reset()
                        } else {
                            swipe.reset()
                            Toast.makeText(
                                this,
                                message.ifBlank { "Rewarded Ad belum tersedia. Coba lagi nanti." },
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }
            .setOnCancelListener { swipe.reset() }
            .show()
    }

    private fun startSessionControlTransition(profile: GameProfile, sessionChargeApplied: Boolean) {
        if (libraryLaunchAnimator != null) return
        val overlay = CubeReactorLibraryLaunchView(this, profile.displayName)
        libraryLaunchOverlay = overlay
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        overlay.alpha = 0f
        overlay.animate().alpha(1f).setDuration(160L).setInterpolator(DecelerateInterpolator(1.2f)).start()

        var cancelled = false
        var sessionHandedOff = false
        var chargeRefunded = false
        fun refundIfNeeded() {
            if (sessionChargeApplied && !sessionHandedOff && !chargeRefunded) {
                chargeRefunded = true
                EnergyCoreStore.cancelSession(this@HomeActivity, profile.id)
                refreshEnergyIndicators(true)
            }
        }

        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = CubeReactorLibraryLaunchView.DURATION_MS
            interpolator = DecelerateInterpolator(1.08f)
            addUpdateListener { overlay.progress = it.animatedValue as Float }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    cancelled = true
                    refundIfNeeded()
                }
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    libraryLaunchAnimator = null
                    if (cancelled || isFinishing || isDestroyed) {
                        refundIfNeeded()
                        return
                    }
                    libraryLaunchOverlay = null
                    root.removeView(overlay)
                    try {
                        startActivity(Intent(this@HomeActivity, GameListActivity::class.java).apply {
                            putExtra(GameListActivity.EXTRA_PRESELECTED_GAME_ID, profile.id)
                        })
                        sessionHandedOff = true
                        overridePendingTransition(R.anim.futuristic_enter, R.anim.futuristic_exit)
                    } catch (error: Throwable) {
                        refundIfNeeded()
                        Toast.makeText(
                            this@HomeActivity,
                            "Session Control gagal dibuka: ${error.message ?: "unknown error"}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            })
        }
        libraryLaunchAnimator = animator
        animator.start()
    }

    /**
     * Premium identity panel shown only by the Developer product flavor.
     * The Public Edition keeps its own support card and layout.
     */
    private fun developerVerifiedCard(): View = FrameLayout(this).apply {
        val platinum = Color.rgb(220, 206, 174)
        val cyan = Color.rgb(133, 220, 224)
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.rgb(27, 31, 42), Color.rgb(12, 18, 28), Color.rgb(7, 12, 20))
        ).apply {
            cornerRadius = dp(21).toFloat()
            setStroke(dp(1), Color.argb(190, Color.red(platinum), Color.green(platinum), Color.blue(platinum)))
        }
        elevation = dp(6).toFloat()
        contentDescription = "CubeReactor Developer Edition. Developer Verified."
        val content = LinearLayout(this@HomeActivity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(13), dp(14), dp(13))
            addView(label("CUBEREACTOR  /  SIGNATURE BUILD", 6.4f, platinum, true, 0.17f).apply {
                gravity = Gravity.CENTER
            })
            val emblem = FrameLayout(this@HomeActivity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(42, Color.red(cyan), Color.green(cyan), Color.blue(cyan)))
                    setStroke(dp(1), Color.argb(190, Color.red(cyan), Color.green(cyan), Color.blue(cyan)))
                }
                elevation = dp(3).toFloat()
                addView(ImageView(this@HomeActivity).apply {
                    setImageResource(R.drawable.cube_reactor_profile)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    contentDescription = "CubeReactor emblem"
                }, FrameLayout.LayoutParams(dp(49), dp(49), Gravity.CENTER))
            }
            addView(emblem, LinearLayout.LayoutParams(dp(64), dp(64)).apply {
                topMargin = dp(9)
                bottomMargin = dp(7)
            })
            addView(label("CUBE REACTOR", 17f, Color.WHITE, true, 0.18f).apply {
                gravity = Gravity.CENTER
            })
            addView(label("DEVELOPER EDITION", 7f, platinum, true, 0.19f).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(3), 0, dp(8))
            })
            val verified = LinearLayout(this@HomeActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(dp(11), dp(7), dp(11), dp(7))
                background = rounded(
                    Color.argb(38, Color.red(cyan), Color.green(cyan), Color.blue(cyan)),
                    Color.argb(170, Color.red(cyan), Color.green(cyan), Color.blue(cyan)),
                    1f,
                    14
                )
                addView(label("✓", 10f, cyan, true).apply {
                    setPadding(0, 0, dp(5), 0)
                })
                addView(label("DEVELOPER VERIFIED", 6.8f, Color.rgb(196, 245, 239), true, 0.13f))
            }
            addView(verified, LinearLayout.LayoutParams(-2, -2).apply {
                bottomMargin = dp(8)
            })
            addView(label("NO ADS   •   FULL ACCESS   •   DIRECT BUILD", 6.1f, Color.rgb(153, 169, 186), true, 0.07f).apply {
                gravity = Gravity.CENTER
            })
        }
        addView(content, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
    }

    private fun controlPage(): View = ScrollView(this).apply {
        overScrollMode = View.OVER_SCROLL_NEVER
        isFillViewport = false
        addView(LinearLayout(this@HomeActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(8), dp(2), dp(16))
            val accent = GameSuiteTheme.color(this@HomeActivity)

            val hero = LinearLayout(this@HomeActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(13), dp(14), dp(12))
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(35, 15, 24), Color.rgb(12, 16, 25), Color.rgb(7, 10, 16))).apply {
                    cornerRadius = dp(17).toFloat()
                    setStroke(dp(1), Color.argb(150, Color.red(accent), Color.green(accent), Color.blue(accent)))
                }
                elevation = dp(5).toFloat()
            }
            val heroTop = LinearLayout(this@HomeActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val mark = FrameLayout(this@HomeActivity).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(35, Color.red(accent), Color.green(accent), Color.blue(accent))); setStroke(dp(1), Color.argb(180, Color.red(accent), Color.green(accent), Color.blue(accent))) }
                addView(HudLineIconView(this@HomeActivity, "layers", accent), FrameLayout.LayoutParams(dp(29), dp(29), Gravity.CENTER))
            }
            heroTop.addView(mark, LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = dp(11) })
            val heroTitle = LinearLayout(this@HomeActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(label("SYSTEM AUTHORITY", 7.2f, Color.rgb(255, 130, 151), true, 0.16f))
                addView(label("CORE & SUPPORT", 18f, Color.WHITE, true, 0.035f).apply { setPadding(0, dp(2), 0, 0) })
                addView(label("SHIZUKU  /  ACCESS CONTROL", 7f, Color.rgb(150, 166, 185), true, 0.10f).apply { setPadding(0, dp(3), 0, 0) })
            }
            heroTop.addView(heroTitle, LinearLayout.LayoutParams(0, -2, 1f))
            heroTop.addView(label("CORE 01", 7f, accent, true, 0.10f).apply { background = stroke(accent, 7, 0.18f); setPadding(dp(8), dp(6), dp(8), dp(6)) })
            hero.addView(heroTop)
            hero.addView(View(this@HomeActivity).apply {
                background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(accent, Color.argb(20, Color.red(accent), Color.green(accent), Color.blue(accent)), Color.TRANSPARENT))
            }, LinearLayout.LayoutParams(-1, dp(2)).apply { topMargin = dp(12); bottomMargin = dp(9) })
            hero.addView(label("Device privileges, runtime bridge, and system permissions.", 8f, Color.rgb(172, 184, 202)))
            addView(hero, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })

            if (BuildConfig.IS_DEVELOPER_EDITION) {
                addView(developerVerifiedCard(), LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(9)
                })
            } else {
                val support = LinearLayout(this@HomeActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(9), dp(10), dp(9))
                    background = rounded(Color.rgb(15, 20, 29), Color.argb(100, 122, 142, 164), 0.8f, 13)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { playHomeTouchSfx(); safeOpen(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://sociabuzz.com/cubereactor/tribe"))) }
                }
                val supportIcon = FrameLayout(this@HomeActivity).apply {
                    background = stroke(Color.rgb(235, 190, 114), 9, 0.16f)
                    addView(HudLineIconView(this@HomeActivity, "support", Color.rgb(240, 197, 119)), FrameLayout.LayoutParams(dp(23), dp(23), Gravity.CENTER))
                }
                support.addView(supportIcon, LinearLayout.LayoutParams(dp(39), dp(39)).apply { rightMargin = dp(10) })
                val supportCopy = LinearLayout(this@HomeActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label("SUPPORT THE DEVELOPER", 8.4f, Color.WHITE, true, 0.08f))
                    addView(label("Dukung pengembangan CubeReactor melalui Sociabuzz.", 6.8f, MUTED).apply { setPadding(0, dp(3), 0, 0) })
                }
                support.addView(supportCopy, LinearLayout.LayoutParams(0, -2, 1f))
                support.addView(HudLineIconView(this@HomeActivity, "chevron-right", Color.rgb(240, 197, 119)), LinearLayout.LayoutParams(dp(19), dp(19)))
                addView(support, LinearLayout.LayoutParams(-1, dp(58)).apply { bottomMargin = dp(9) })
            }

            val shizuku = LinearLayout(this@HomeActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(11), dp(12), dp(11))
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(19, 25, 36), Color.rgb(10, 14, 22))).apply {
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), Color.argb(105, Color.red(accent), Color.green(accent), Color.blue(accent)))
                }
                val top = LinearLayout(this@HomeActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                top.addView(label("SHIZUKU SERVICE", 10f, Color.WHITE, true, 0.09f), LinearLayout.LayoutParams(0, -2, 1f))
                top.addView(label("ADB SHELL BRIDGE", 6.5f, MUTED, true, 0.06f))
                addView(label("PRIVILEGED RUNTIME", 7f, accent, true, 0.15f))
                addView(top, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
                shizukuStatus = label("STATUS / CHECKING", 7.3f, MUTED, true, 0.08f).apply { setPadding(0, dp(7), 0, dp(9)) }
                addView(shizukuStatus)
                shizukuButton = action("INITIALIZE SHIZUKU", true).apply { setOnClickListener { playHomeTouchSfx(); handleShizuku() } }
                addView(shizukuButton, LinearLayout.LayoutParams(-1, dp(37)))
            }
            addView(shizuku, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

            val accessHeader = LinearLayout(this@HomeActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(label("ACCESS MATRIX", 9f, Color.WHITE, true, 0.13f), LinearLayout.LayoutParams(0, dp(25), 1f))
                addView(label("05 SYSTEM GATES", 6.7f, MUTED, true, 0.08f))
            }
            addView(accessHeader)
            val permissionGrid = GridLayout(this@HomeActivity).apply { columnCount = 2; useDefaultMargins = false; alignmentMode = GridLayout.ALIGN_BOUNDS }
            permissionRow(permissionGrid, "overlay", "DISPLAY OVERLAY", "Floating Panel and controls", "layers") {
                safeOpen(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName")))
            }
            permissionRow(permissionGrid, "usage", "USAGE ACCESS", "Detect active game sessions", "activity") { safeOpen(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            permissionRow(permissionGrid, "dnd", "DND ACCESS", "In-game focus control", "moon") { safeOpen(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
            permissionRow(permissionGrid, "write", "SYSTEM SETTINGS", "Brightness and display", "sliders") {
                safeOpen(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:$packageName")))
            }
            permissionRow(permissionGrid, "notifications", "NOTIFICATIONS", "Service status and alerts", "bell") {
                if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this@HomeActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    ActivityCompat.requestPermissions(this@HomeActivity, arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
                } else safeOpen(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            }
            addView(permissionGrid, LinearLayout.LayoutParams(-1, -2))
        })
    }

    private fun permissionRow(parent: GridLayout, key: String, title: String, hint: String, iconKind: String, open: () -> Unit) {
        val accent = GameSuiteTheme.color(this)
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(9), dp(8), dp(8))
            background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(Color.rgb(14, 19, 28)); setStroke(dp(1), Color.argb(74, 132, 148, 170)) }
            isClickable = true
            isFocusable = true
            setOnClickListener { playHomeTouchSfx(); open() }
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val iconFrame = FrameLayout(this).apply {
            background = stroke(accent, 7, 0.14f)
            addView(HudLineIconView(this@HomeActivity, iconKind, accent), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        }
        top.addView(iconFrame, LinearLayout.LayoutParams(dp(31), dp(31)).apply { rightMargin = dp(6) })
        top.addView(label(title, 7f, Color.rgb(232, 238, 247), true, 0.015f), LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(HudLineIconView(this, "chevron-right", MUTED), LinearLayout.LayoutParams(dp(14), dp(14)))
        tile.addView(top)
        tile.addView(label(hint, 6.3f, MUTED).apply { maxLines = 2; setPadding(0, dp(5), 0, dp(5)) })
        val status = label("CHECKING", 6.5f, Color.rgb(255, 175, 111), true, 0.045f)
        permissionViews[key] = status
        tile.addView(status)
        parent.addView(tile, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
            width = 0
            height = dp(83)
            setMargins(dp(3), dp(3), dp(3), dp(3))
        })
    }

    private fun navigation(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(4), dp(5), dp(4), dp(4))
        background = rounded(Color.argb(226, 7, 10, 16), BORDER, 0.7f, 18)
        addView(navItem("⌂", "HOME", TAB_NETWORK), LinearLayout.LayoutParams(0, -1, 1f))
        addView(navItem("◈", "LIBRARY", TAB_LIBRARY), LinearLayout.LayoutParams(0, -1, 1f))
        addView(navItem("⬡", "SYSTEM", TAB_CONTROL), LinearLayout.LayoutParams(0, -1, 1f))
    }

    private fun navItem(symbol: String, title: String, tab: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        tag = tab
        setOnClickListener { playHomeTouchSfx(); selectTab(tab) }
        addView(label(symbol, 17f, MUTED, true).apply { gravity = Gravity.CENTER })
        addView(label(title, 6.7f, MUTED, true, 0.05f).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(3), 0, 0)
        })
    }

    private fun initHomeTouchSfx() {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        homeTouchSoundPool = SoundPool.Builder()
            .setMaxStreams(2)
            .setAudioAttributes(attributes)
            .build().also { pool ->
                pool.setOnLoadCompleteListener { _, sampleId, status ->
                    if (homeTouchSoundId == 0 || sampleId == homeTouchSoundId) {
                        homeTouchSoundId = sampleId
                        homeTouchSoundReady = status == 0
                    }
                }
            }
        homeTouchSoundId = homeTouchSoundPool?.load(this, R.raw.codex_touch, 1) ?: 0
    }

    private fun playHomeTouchSfx() {
        if (homeTouchSoundReady && homeTouchSoundId != 0) {
            homeTouchSoundPool?.play(homeTouchSoundId, 0.24f, 0.24f, 1, 0, 1f)
        }
    }

    private fun selectTab(tab: Int) {
        val shell = root.getChildAt(1) as? LinearLayout ?: return
        val pages = shell.getChildAt(1) as? FrameLayout ?: return
        for (i in 0 until pages.childCount) pages.getChildAt(i).visibility = if (i == tab) View.VISIBLE else View.GONE
        val nav = shell.getChildAt(2) as? LinearLayout ?: return
        for (i in 0 until nav.childCount) {
            val item = nav.getChildAt(i) as? LinearLayout ?: continue
            val active = i == tab
            item.background = if (active) rounded(Color.argb(55, 255, 42, 86), GameSuiteTheme.color(this), 1f, 12) else null
            for (j in 0 until item.childCount) (item.getChildAt(j) as? TextView)?.setTextColor(if (active) Color.WHITE else MUTED)
        }
        if (tab == TAB_NETWORK) refreshTelemetry()
        if (tab == TAB_CONTROL) { refreshPermissions(); refreshShizuku() }
    }

    private fun showStartup() {
        val overlay = FrameLayout(this).apply { setBackgroundColor(Color.argb(224, 3, 5, 10)) }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        val ring = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(1), ACCENT)
            }
            alpha = 0.16f
        }
        val emblem = FrameLayout(this)
        emblem.addView(ring, FrameLayout.LayoutParams(dp(188), dp(188), Gravity.CENTER))
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.cube_reactor_profile)
            scaleType = ImageView.ScaleType.FIT_CENTER
            alpha = 0f
            scaleX = 0.76f
            scaleY = 0.76f
        }
        emblem.addView(logo, FrameLayout.LayoutParams(dp(142), dp(142), Gravity.CENTER))
        content.addView(emblem, LinearLayout.LayoutParams(dp(218), dp(218)))
        content.addView(label("CUBEREACTOR", 19f, Color.WHITE, true, 0.18f).apply { gravity = Gravity.CENTER })
        content.addView(label("PLASMA GAMING SYSTEM", 7.5f, ACCENT_LIGHT, true, 0.16f).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(17))
        })
        val bar = View(this).apply {
            background = rounded(ACCENT, Color.TRANSPARENT, 0f, 3)
            scaleX = 0f
            pivotX = 0f
        }
        content.addView(bar, LinearLayout.LayoutParams(dp(128), dp(2)))
        content.addView(label("REACTOR CORE  /  POWERING UP", 6.7f, MUTED, true, 0.1f).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        })
        overlay.addView(content, FrameLayout.LayoutParams(-1, -1))
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        intro = overlay
        overlay.alpha = 0f
        overlay.animate().alpha(1f).setDuration(220L).start()
        logo.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(850L)
            .setInterpolator(DecelerateInterpolator(1.4f)).start()
        bar.animate().scaleX(1f).setStartDelay(100L).setDuration(1450L)
            .setInterpolator(DecelerateInterpolator()).start()
        ring.animate().alpha(0.82f).scaleX(1.18f).scaleY(1.18f).setDuration(1200L).withEndAction {
            if (!isFinishing && !isDestroyed) ring.animate().alpha(0.28f).scaleX(1f).scaleY(1f).setDuration(650L).start()
        }.start()
        handler.postDelayed({
            if (!isFinishing && !isDestroyed) overlay.animate().alpha(0f).setDuration(300L).withEndAction {
                (overlay.parent as? ViewGroup)?.removeView(overlay)
                intro = null
            }.start()
        }, STARTUP_MS)
    }

    private fun refreshTelemetry() {
        if (!::connection.isInitialized) return
        val now = SystemClock.elapsedRealtime()
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        if (rx >= 0 && tx >= 0 && previousRx >= 0 && previousTx >= 0 && previousSample > 0) {
            val elapsed = max(1L, now - previousSample)
            rxValue.text = "${bytes(max(0L, rx - previousRx) * 1000L / elapsed)}/s"
            txValue.text = "${bytes(max(0L, tx - previousTx) * 1000L / elapsed)}/s"
        } else {
            rxValue.text = "SAMPLING"
            txValue.text = "SAMPLING"
        }
        previousRx = rx
        previousTx = tx
        previousSample = now

        val manager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(memory)
        val used = max(0L, memory.totalMem - memory.availMem)
        ramValue.text = if (memory.totalMem > 0) "${used * 100 / memory.totalMem}%" else "N/A"
        ramDetail.text = "${bytes(used)} USED  /  ${bytes(memory.totalMem)} TOTAL"
        runCatching {
            val stat = StatFs(Environment.getDataDirectory().absolutePath)
            val total = stat.totalBytes
            val occupied = max(0L, total - stat.availableBytes)
            romValue.text = if (total > 0) "${occupied * 100 / total}%" else "N/A"
            romDetail.text = "${bytes(occupied)} USED  /  ${bytes(total)} TOTAL"
        }.onFailure {
            romValue.text = "N/A"
            romDetail.text = "STORAGE DATA UNAVAILABLE"
        }
        val managerNetwork = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = managerNetwork.activeNetwork?.let(managerNetwork::getNetworkCapabilities)
        connection.text = when {
            caps == null -> "OFFLINE"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WI-FI CONNECTED"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "MOBILE DATA CONNECTED"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET CONNECTED"
            else -> "NETWORK CONNECTED"
        }
        connection.setTextColor(if (caps == null) Color.rgb(248, 173, 111) else Color.rgb(102, 230, 174))
    }

    private fun refreshPermissions() {
        setPermission("overlay", Settings.canDrawOverlays(this))
        setPermission("usage", ForegroundAppDetector.hasUsageAccess(this))
        setPermission("dnd", DndController.isGranted(this))
        setPermission("write", BrightnessController.isGranted(this))
        val allowed = android.os.Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(this,
            Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        setPermission("notifications", allowed)
    }

    private fun setPermission(key: String, allowed: Boolean) {
        permissionViews[key]?.apply {
            text = if (allowed) "● ACCESS GRANTED" else "○ ACCESS REQUIRED"
            setTextColor(if (allowed) Color.rgb(102, 230, 172) else Color.rgb(255, 171, 111))
        }
    }

    private fun refreshShizuku() {
        if (!::shizukuStatus.isInitialized) return
        val status = ShizukuManager.refreshStatus(this, autoBind = true)
        shizukuStatus.text = "STATUS  /  ${status.message.uppercase(Locale.getDefault())}"
        shizukuStatus.setTextColor(if (status.state == ShizukuManager.ConnectionState.READY)
            Color.rgb(100, 230, 172) else Color.rgb(255, 173, 111))
        shizukuButton.text = when (status.state) {
            ShizukuManager.ConnectionState.READY -> "SHIZUKU ACTIVE  ✓"
            ShizukuManager.ConnectionState.PERMISSION_REQUIRED -> "GRANT CUBEREACTOR ACCESS"
            ShizukuManager.ConnectionState.NOT_RUNNING -> "START SHIZUKU SERVICE"
            ShizukuManager.ConnectionState.NOT_INSTALLED -> "OPEN SHIZUKU SETUP"
            else -> "RETRY CONNECTION"
        }
    }

    private fun handleShizuku() {
        when (ShizukuManager.refreshStatus(this, autoBind = false).state) {
            ShizukuManager.ConnectionState.NOT_INSTALLED -> toast("Shizuku belum terpasang.")
            ShizukuManager.ConnectionState.NOT_RUNNING -> {
                val opened = ShizukuManager.openShizukuApp(this)
                toast(if (opened) "Mulai layanan Shizuku lalu kembali ke CubeReactor." else "Buka Shizuku melalui Wireless debugging atau root.")
            }
            ShizukuManager.ConnectionState.PERMISSION_REQUIRED -> {
                val sent = ShizukuManager.requestPermission()
                if (!sent && !ShizukuManager.hasPermission()) toast(ShizukuManager.permissionErrorDetail() ?: "Permintaan izin Shizuku gagal.")
            }
            ShizukuManager.ConnectionState.CONNECTING -> toast("Menunggu konfirmasi Shizuku…")
            ShizukuManager.ConnectionState.READY -> toast("Shizuku siap digunakan.")
            ShizukuManager.ConnectionState.ERROR -> {
                if (ShizukuManager.hasPermission() && !ShizukuManager.areRuntimeProcessesReady()) ShizukuManager.retryRuntimePrewarm(this)
                else toast(ShizukuManager.lastError() ?: "Koneksi Shizuku perlu diperiksa.")
            }
        }
        handler.postDelayed({ refreshShizuku() }, 550L)
    }

    private fun safeOpen(intent: Intent) {
        runCatching { startActivity(intent) }.onFailure { toast("Halaman pengaturan tidak tersedia.") }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private fun metric(title: String, value: String, hint: String): Pair<View, TextView> {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(11), dp(10), dp(11), dp(9))
            background = rounded(CARD, BORDER, 0.7f, 13)
        }
        box.addView(label(title, 7f, MUTED, true, 0.07f))
        val amount = label(value, 18f, Color.WHITE, true, 0.02f).apply { setPadding(0, dp(4), 0, 0) }
        box.addView(amount)
        box.addView(label(hint, 6.7f, MUTED, true, 0.03f).apply { setPadding(0, dp(3), 0, 0) })
        return box to amount
    }

    private fun heading(title: String, hint: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(label(title, 18f, Color.WHITE, true, 0.10f))
        addView(label(hint, 6.8f, MUTED, true, 0.07f).apply { setPadding(0, dp(5), 0, 0) })
        addView(View(this@HomeActivity).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(GameSuiteTheme.color(this@HomeActivity), Color.TRANSPARENT))
        }, LinearLayout.LayoutParams(dp(86), dp(2)).apply { topMargin = dp(10) })
    }

    private fun emptyState(title: String, hint: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(25), dp(16), dp(25))
        addView(label("◈", 25f, GameSuiteTheme.color(this@HomeActivity), true).apply { gravity = Gravity.CENTER })
        addView(label(title, 8.5f, Color.WHITE, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(9), 0, dp(5)) })
        addView(label(hint, 7f, MUTED).apply { gravity = Gravity.CENTER })
    }

    private fun action(title: String, primary: Boolean) = Button(this).apply {
        text = title
        isAllCaps = false
        textSize = 8f
        letterSpacing = 0.07f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.WHITE)
        stateListAnimator = null
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(9), dp(5), dp(9), dp(5))
        background = if (primary) rounded(GameSuiteTheme.color(this@HomeActivity), GameSuiteTheme.color(this@HomeActivity), 1f, 11)
            else stroke(GameSuiteTheme.color(this@HomeActivity), 11, 0.18f)
    }

    private fun label(textValue: String, size: Float, color: Int, bold: Boolean = false, spacing: Float = 0f) =
        TextView(this).apply {
            text = textValue
            textSize = size
            letterSpacing = spacing
            setTextColor(color)
            includeFontPadding = false
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun rounded(fill: Int, line: Int, lineDp: Float, radius: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radius).toFloat()
        setColor(fill)
        if (line != Color.TRANSPARENT && lineDp > 0) setStroke(dp(lineDp.toInt().coerceAtLeast(1)), line)
    }

    private fun stroke(color: Int, radius: Int, alpha: Float) = rounded(
        Color.argb((255 * alpha).toInt().coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color)),
        color, 1f, radius
    )

    private fun permissionRowSpacer() = View(this)
    private fun fullMetric() = LinearLayout.LayoutParams(-1, dp(80)).apply { topMargin = dp(9) }
    private fun space(width: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(width, 1) }
    private fun bytes(value: Long): String {
        if (value < 1024L) return "${value} B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var size = value.toDouble()
        var index = -1
        do { size /= 1024.0; index++ } while (size >= 1024.0 && index < units.lastIndex)
        return String.format(Locale.US, "%.1f %s", size, units[index])
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun dp(value: Float) = (value * resources.displayMetrics.density + 0.5f).toInt()

    override fun onResume() {
        super.onResume()
        backdrop.start()
        handler.removeCallbacks(pulse)
        handler.post(pulse)
        if (::gameList.isInitialized) renderGames()
        refreshEnergyIndicators(false)
        refreshPermissions()
        refreshShizuku()
    }

    override fun onPause() {
        handler.removeCallbacks(pulse)
        if (::backdrop.isInitialized) backdrop.stop()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { homeTouchSoundPool?.release() }
        homeTouchSoundPool = null
        homeTouchSoundId = 0
        homeTouchSoundReady = false
        ShizukuManager.removeStatusListener(shizukuListener)
        intro?.let { (it.parent as? ViewGroup)?.removeView(it) }
        libraryLaunchAnimator?.cancel()
        libraryLaunchAnimator = null
        libraryLaunchOverlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
        libraryLaunchOverlay = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_OPEN_CORE_SUPPORT = "com.gamespace.app.extra.OPEN_CORE_SUPPORT"
        const val EXTRA_OPEN_LIBRARY = "com.gamespace.app.extra.OPEN_LIBRARY"
        private const val TAB_NETWORK = 0
        private const val TAB_LIBRARY = 1
        private const val TAB_CONTROL = 2
        private const val STARTUP_MS = 2300L
        private const val REQUEST_NOTIFICATIONS = 631
        private val ACCENT = Color.rgb(255, 47, 86)
        private val ACCENT_LIGHT = Color.rgb(255, 112, 139)
        private val CARD = Color.argb(220, 12, 16, 23)
        private val BORDER = Color.argb(88, 132, 148, 170)
        private val MUTED = Color.rgb(137, 150, 168)
    }
}
