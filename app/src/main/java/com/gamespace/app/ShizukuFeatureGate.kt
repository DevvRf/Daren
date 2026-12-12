package com.gamespace.app

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** Shared premium lock screen for every feature that requires a READY Shizuku runtime. */
object ShizukuFeatureGate {
    @Volatile private var activeDialog: Dialog? = null
    private val dialogLock = Any()

    fun isReady(): Boolean =
        ShizukuManager.hasBinder() &&
            ShizukuManager.hasPermission() &&
            ShizukuManager.areRuntimeProcessesReady()

    fun requireReady(context: Context, feature: String): Boolean {
        if (isReady()) return true
        ShizukuManager.refreshStatus(context.applicationContext)
        showGate(context, feature)
        return false
    }

    private fun showGate(context: Context, feature: String) {
        synchronized(dialogLock) { if (activeDialog?.isShowing == true) return }
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density + 0.5f).toInt()
        val red = Color.rgb(255, 42, 78)
        val muted = Color.rgb(165, 146, 158)
        val white = Color.rgb(248, 244, 247)
        val surface = Color.rgb(15, 8, 14)
        fun rounded(fill: Int, stroke: Int, radius: Int) = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radius).toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }
        fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
            TextView(context).apply {
                text = value
                textSize = size
                setTextColor(color)
                gravity = Gravity.CENTER
                includeFontPadding = false
                if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
            }

        val dialog = Dialog(context)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(22), dp(20), dp(18))
            background = rounded(surface, red, 20)
            elevation = dp(24).toFloat()
        }
        root.addView(label("CUBEREACTOR  /  CORE ACCESS", 8f, red, true).apply {
            letterSpacing = 0.15f
        }, LinearLayout.LayoutParams(-1, dp(22)))
        root.addView(label("ACTIVATE SHIZUKU", 19f, white, true).apply {
            letterSpacing = 0.035f
            setPadding(0, dp(5), 0, dp(4))
        }, LinearLayout.LayoutParams(-1, dp(34)))
        root.addView(label("$feature is locked until the Shizuku core is fully READY.", 10f, muted).apply {
            setPadding(0, dp(5), 0, dp(10))
        }, LinearLayout.LayoutParams(-1, -2))
        val state = when {
            !ShizukuManager.isShizukuInstalled() -> "Shizuku is not installed."
            !ShizukuManager.hasBinder() -> "Start the Shizuku service from the Shizuku app."
            !ShizukuManager.hasPermission() -> "Grant CubeReactor permission in the Shizuku prompt."
            ShizukuManager.runtimePrewarmErrorDetail() != null ->
                "Core preparation failed: ${ShizukuManager.runtimePrewarmErrorDetail()}"
            else -> "Shizuku is preparing the Macro and Sensitivity runtime. Wait until READY."
        }
        root.addView(label(state, 9f, Color.rgb(255, 164, 179)).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(11), dp(10), dp(11))
            background = rounded(Color.rgb(35, 9, 20), Color.rgb(112, 28, 48), 11)
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

        val open = label("OPEN HOME  ·  CORE & SUPPORT", 10f, Color.WHITE, true).apply {
            background = rounded(Color.rgb(166, 12, 43), red, 11)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dialog.dismiss()
                if (ShizukuManager.hasBinder() && ShizukuManager.hasPermission() &&
                    !ShizukuManager.areRuntimeProcessesReady()) {
                    ShizukuManager.retryRuntimePrewarm(context.applicationContext)
                }
                val intent = Intent(context, HomeActivity::class.java)
                    .putExtra(HomeActivity.EXTRA_OPEN_CORE_SUPPORT, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }
                    .onFailure { Toast.makeText(context, "Tidak dapat membuka Home: ${it.message}", Toast.LENGTH_LONG).show() }
            }
        }
        root.addView(open, LinearLayout.LayoutParams(-1, dp(46)))
        root.addView(label("GAME SESSION REMAINS AVAILABLE WITHOUT SHIZUKU", 7f, muted, true).apply {
            letterSpacing = 0.045f
            setPadding(0, dp(13), 0, 0)
        }, LinearLayout.LayoutParams(-1, dp(25)))
        dialog.setContentView(root)
        dialog.setCancelable(true)
        dialog.setOnDismissListener { synchronized(dialogLock) { if (activeDialog === dialog) activeDialog = null } }
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply { dimAmount = 0.76f }
            if (context !is Activity) {
                val overlayType = if (Build.VERSION.SDK_INT >= 26)
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else WindowManager.LayoutParams.TYPE_PHONE
                setType(overlayType)
            }
        }
        try {
            synchronized(dialogLock) { activeDialog = dialog }
            dialog.show()
            dialog.window?.setLayout(
                minOf(dp(360), context.resources.displayMetrics.widthPixels - dp(28)),
                WindowManager.LayoutParams.WRAP_CONTENT
            )
        } catch (_: Throwable) {
            synchronized(dialogLock) { if (activeDialog === dialog) activeDialog = null }
            Toast.makeText(context, "$feature requires Shizuku READY. Activate it from Home > Core & Support.", Toast.LENGTH_LONG).show()
        }
    }
}
