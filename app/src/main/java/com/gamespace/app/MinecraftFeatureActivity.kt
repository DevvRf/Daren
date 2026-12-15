package com.gamespace.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.view.View
import android.content.Context
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.text.InputType
import java.util.Locale

/** Hosts Minecraft helpers in a focusable Activity so coordinate fields can open the IME. */
class MinecraftFeatureActivity : Activity() {
    companion object {
        const val EXTRA_FEATURE = "minecraft_feature"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(10, 19, 16)
        window.navigationBarColor = Color.rgb(8, 14, 12)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setContentView(createMinecraftFeatureContent(
            this,
            intent.getStringExtra(EXTRA_FEATURE) ?: "potion"
        ) { finish() })
    }

    override fun onDestroy() {
        if (isFinishing && !isChangingConfigurations && OverlayService.isRunning) {
            runCatching {
                startService(Intent(this, OverlayService::class.java)
                    .setAction(OverlayService.ACTION_RESTORE_MINECRAFT_PANEL))
            }
        }
        super.onDestroy()
    }
}

/** Shared view factory for the in-game overlay and the legacy Activity fallback. */
internal fun createMinecraftFeatureContent(context: Context, feature: String, onBack: () -> Unit): View {
    val content = when (feature) {
        "slime" -> MinecraftSlimeChunkFinderView(context, onBack)
        "dimension" -> MinecraftDimensionChangerView(context, onBack)
        else -> MinecraftPotionAssistantView(context, onBack)
    }
    return ScrollView(context).apply {
        isFillViewport = true
        clipToPadding = false
        setBackgroundColor(Color.rgb(13, 22, 18))
        addView(content, android.widget.FrameLayout.LayoutParams(-1, -2))
    }
}

private class MinecraftDimensionChangerView(
    context: android.content.Context,
    private val onBack: () -> Unit
) : LinearLayout(context) {
    private val ink = Color.rgb(229, 241, 226)
    private val muted = Color.rgb(148, 171, 151)
    private var source = "Overworld"
    private var destination = "Nether"
    private lateinit var xInput: EditText
    private lateinit var zInput: EditText
    private lateinit var result: TextView
    private lateinit var sourceRow: LinearLayout
    private lateinit var destinationRow: LinearLayout

    init {
        orientation = VERTICAL
        setPadding(dp(15), dp(12), dp(15), dp(22))
        setBackgroundColor(Color.rgb(13, 22, 18))
        render()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + .5f).toInt()

    private fun label(value: String, size: Float = 9f, color: Int = muted, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            includeFontPadding = false
            if (bold) typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }

    private fun card(fill: Int = Color.rgb(23, 37, 31), stroke: Int = Color.rgb(62, 100, 67)) =
        GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }

    private fun input(axis: String) = EditText(context).apply {
        hint = "Koordinat $axis"
        textSize = 16f
        setTextColor(Color.WHITE)
        setHintTextColor(Color.rgb(118, 141, 122))
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or
            InputType.TYPE_NUMBER_FLAG_DECIMAL
        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        setPadding(dp(13), dp(8), dp(13), dp(8))
        background = card(Color.rgb(17, 29, 23), Color.rgb(75, 117, 77))
        setOnFocusChangeListener { _, focused ->
            if (focused) post {
                val imm = context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                    as? android.view.inputmethod.InputMethodManager
                imm?.showSoftInput(this, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    private fun render() {
        val landscape = context.resources.configuration.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE
        orientation = if (landscape) HORIZONTAL else VERTICAL
        val leftColumn = LinearLayout(context).apply { orientation = VERTICAL }
        val rightColumn = LinearLayout(context).apply { orientation = VERTICAL }

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = card(Color.rgb(22, 41, 29), Color.rgb(80, 131, 71))
        }
        header.addView(label("‹", 27f, ink, true).apply {
            gravity = Gravity.CENTER
            isClickable = true
            setOnClickListener { onBack() }
        }, LayoutParams(dp(36), dp(40)))
        header.addView(MinecraftPixelIconView(context, "obsidian"), LayoutParams(dp(38), dp(38)).apply {
            marginEnd = dp(9)
        })
        header.addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(label("PENGUBAH DIMENSI", 12f, Color.WHITE, true))
            addView(label("OVERWORLD ↔ NETHER", 7f, Color.rgb(156, 211, 133)).apply {
                setPadding(0, dp(4), 0, 0)
            })
        })
        leftColumn.addView(header, LayoutParams(-1, -2))
        leftColumn.addView(label(
            "Konversi koordinat portal dengan rasio X/Z 8:1. Masukkan koordinat blok, bukan koordinat chunk.",
            9f, muted
        ).apply { setPadding(dp(3), dp(11), dp(3), dp(6)) })

        val coordinateCard = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = card()
        }
        coordinateCard.addView(label("KOORDINAT DUNIA", 8f, Color.rgb(151, 208, 124), true))
        xInput = input("X")
        zInput = input("Z")
        val fields = LinearLayout(context).apply { orientation = HORIZONTAL }
        val xCol = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(label("X", 8f, muted, true).apply { setPadding(0, dp(8), 0, dp(4)) })
            addView(xInput, LayoutParams(-1, dp(52)))
        }
        val zCol = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(label("Z", 8f, muted, true).apply { setPadding(0, dp(8), 0, dp(4)) })
            addView(zInput, LayoutParams(-1, dp(52)))
        }
        fields.addView(xCol, LayoutParams(0, -2, 1f).apply { marginEnd = dp(7) })
        fields.addView(zCol, LayoutParams(0, -2, 1f))
        coordinateCard.addView(fields)
        leftColumn.addView(coordinateCard, LayoutParams(-1, -2))

        rightColumn.addView(label("DARI DIMENSI", 8f, Color.rgb(151, 208, 124), true).apply {
            setPadding(dp(3), dp(2), dp(3), dp(6))
        })
        sourceRow = dimensionRow(true)
        rightColumn.addView(sourceRow, LayoutParams(-1, -2))
        rightColumn.addView(label("KE DIMENSI", 8f, Color.rgb(151, 208, 124), true).apply {
            setPadding(dp(3), dp(12), dp(3), dp(6))
        })
        destinationRow = dimensionRow(false)
        rightColumn.addView(destinationRow, LayoutParams(-1, -2))

        rightColumn.addView(label("HITUNG KOORDINAT", 10f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(90, 170, 70), Color.rgb(42, 111, 53))
            ).apply {
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.rgb(128, 211, 89))
            }
            setPadding(dp(12), dp(14), dp(12), dp(14))
            isClickable = true
            isFocusable = true
            setOnClickListener { calculate() }
        }, LayoutParams(-1, dp(48)).apply { topMargin = dp(13) })

        result = label("Masukkan X dan Z, lalu tekan HITUNG KOORDINAT.", 10f, ink, true).apply {
            setPadding(dp(12), dp(13), dp(12), dp(13))
            background = card(Color.rgb(22, 37, 28), Color.rgb(76, 120, 73))
        }
        rightColumn.addView(result, LayoutParams(-1, -2).apply { topMargin = dp(8) })
        rightColumn.addView(label(
            "Rasio portal: 1 blok Nether = 8 blok Overworld. Hasil adalah titik awal; koneksi portal tetap perlu diperiksa di dunia.",
            8f, muted
        ).apply { setPadding(dp(3), dp(10), dp(3), 0) })

        if (landscape) {
            addView(leftColumn, LayoutParams(0, -2, 0.48f).apply { marginEnd = dp(12) })
            addView(rightColumn, LayoutParams(0, -2, 0.52f))
        } else {
            addView(leftColumn, LayoutParams(-1, -2))
            addView(rightColumn, LayoutParams(-1, -2))
        }
    }

    private fun dimensionRow(isSource: Boolean): LinearLayout {
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        listOf("Overworld", "Nether").forEach { dimension ->
            row.addView(label(dimension, 9f, ink, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(12), dp(10), dp(12))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (isSource) source = dimension else destination = dimension
                    updateDimensionRows()
                    result.text = "Pilih koordinat X dan Z, lalu hitung kembali."
                }
            }, LayoutParams(0, dp(44), 1f).apply {
                if (dimension == "Overworld") marginEnd = dp(7)
            })
        }
        updateRow(row, if (isSource) source else destination)
        return row
    }

    private fun updateDimensionRows() {
        updateRow(sourceRow, source)
        updateRow(destinationRow, destination)
    }

    private fun updateRow(row: LinearLayout, selected: String) {
        for (index in 0 until row.childCount) {
            val child = row.getChildAt(index) as? TextView ?: continue
            val active = child.text.toString() == selected
            child.background = card(
                if (active) Color.rgb(42, 87, 46) else Color.rgb(23, 37, 31),
                if (active) Color.rgb(143, 217, 111) else Color.rgb(62, 100, 67)
            )
            child.setTextColor(if (active) Color.WHITE else muted)
        }
    }

    private fun calculate() {
        val x = xInput.text.toString().trim().toDoubleOrNull()
        val z = zInput.text.toString().trim().toDoubleOrNull()
        if (x == null || z == null) {
            if (x == null) xInput.error = "Isi koordinat X"
            if (z == null) zInput.error = "Isi koordinat Z"
            result.text = "X dan Z harus berupa angka."
            return
        }
        val convertedX: Double
        val convertedZ: Double
        when {
            source == destination -> {
                convertedX = x
                convertedZ = z
            }
            source == "Overworld" -> {
                convertedX = x / 8.0
                convertedZ = z / 8.0
            }
            else -> {
                convertedX = x * 8.0
                convertedZ = z * 8.0
            }
        }
        fun format(value: Double): String {
            val rounded = kotlin.math.round(value * 100.0) / 100.0
            return if (rounded == rounded.toLong().toDouble()) rounded.toLong().toString()
            else String.format(Locale.US, "%.2f", rounded).trimEnd('0').trimEnd('.')
        }
        result.text = "HASIL · $destination\nX  " + format(convertedX) + "\nZ  " + format(convertedZ)
        result.setTextColor(Color.rgb(185, 241, 144))
    }
}
