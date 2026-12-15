package com.gamespace.app

import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min
import kotlin.math.sqrt

/** Bedrock-only algorithm. Never substitute Java world-seed slime-chunk logic. */
internal object BedrockSlimeChunkAlgorithm {
    fun isSlimeChunk(chunkX: Int, chunkZ: Int): Boolean {
        val randomSeed = (chunkX * 0x1f1f1f1f) xor chunkZ
        val firstOutput = Mt19937(randomSeed).nextInt().toLong() and 0xffffffffL
        return firstOutput % 10L == 0L
    }

    /** Standard MT19937 with a single 32-bit seed, matching Bedrock's coordinate-only input. */
    private class Mt19937(seed: Int) {
        private val state = IntArray(624)
        private var index = 624

        init {
            state[0] = seed
            for (i in 1 until state.size) {
                val mixed = state[i - 1] xor (state[i - 1] ushr 30)
                state[i] = (1812433253L * mixed.toLong() + i.toLong()).toInt()
            }
        }

        fun nextInt(): Int {
            if (index >= state.size) twist()
            var value = state[index++]
            value = value xor (value ushr 11)
            value = value xor ((value shl 7) and 0x9D2C5680.toInt())
            value = value xor ((value shl 15) and 0xEFC60000.toInt())
            value = value xor (value ushr 18)
            return value
        }

        private fun twist() {
            for (i in state.indices) {
                val combined = (state[i] and 0x80000000.toInt()) or
                    (state[(i + 1) % state.size] and 0x7fffffff)
                var next = state[(i + 397) % state.size] xor (combined ushr 1)
                if ((combined and 1) != 0) next = next xor 0x9908B0DF.toInt()
                state[i] = next
            }
            index = 0
        }
    }
}

class MinecraftSlimeChunkFinderView(
    context: Context,
    private val onBack: () -> Unit
) : LinearLayout(context) {
    private val ink = Color.rgb(226, 240, 223)
    private val muted = Color.rgb(156, 178, 157)
    private val inputFill = Color.rgb(19, 31, 25)
    private lateinit var xInput: EditText
    private lateinit var zInput: EditText
    private lateinit var seedInput: EditText
    private lateinit var mapView: SlimeChunkMapView
    private lateinit var selectedInfo: TextView
    private lateinit var nearestInfo: TextView
    private var selectedChunkX = 0
    private var selectedChunkZ = 0
    private var nearestCopyText = ""

    init {
        orientation = VERTICAL
        setPadding(dp(10), dp(8), dp(10), dp(18))
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.rgb(13, 24, 21), Color.rgb(22, 39, 29), Color.rgb(13, 20, 25))
        )
        render()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun text(value: String, size: Float = 10f, color: Int = ink, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            includeFontPadding = false
            if (bold) typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }

    private fun card(fill: Int = Color.rgb(23, 37, 31), stroke: Int = Color.rgb(62, 100, 67)) =
        GradientDrawable().apply {
            cornerRadius = dp(11).toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }

    private fun button(value: String, action: () -> Unit) = text(value, 9f, Color.WHITE, true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(12), dp(12), dp(12))
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.rgb(93, 174, 66), Color.rgb(43, 111, 54))
        ).apply {
            cornerRadius = dp(9).toFloat()
            setStroke(dp(1), Color.rgb(130, 213, 88))
        }
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
    }

    private fun field(hint: String, numeric: Boolean = true) = EditText(context).apply {
        this.hint = hint
        textSize = 13f
        setTextColor(Color.WHITE)
        setHintTextColor(Color.rgb(128, 151, 132))
        setSingleLine(true)
        inputType = if (numeric) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            else InputType.TYPE_CLASS_TEXT
        imeOptions = EditorInfo.IME_ACTION_DONE
        setPadding(dp(10), dp(6), dp(10), dp(6))
        background = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setColor(inputFill)
            setStroke(dp(1), Color.rgb(76, 116, 79))
        }
    }

    private fun section(name: String) {
        addView(text(name.uppercase(), 8f, Color.rgb(151, 208, 124), true).apply {
            letterSpacing = .10f
            setPadding(dp(2), dp(12), dp(2), dp(6))
        })
    }

    private fun render() {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        orientation = if (landscape) HORIZONTAL else VERTICAL
        setPadding(dp(8), dp(6), dp(8), dp(10))
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.rgb(13, 24, 21), Color.rgb(22, 39, 29), Color.rgb(13, 20, 25))
        )
        val controls = LinearLayout(context).apply { orientation = VERTICAL }
        val mapColumn = LinearLayout(context).apply { orientation = VERTICAL }

        fun sectionView(name: String) = text(name.uppercase(), 8f, Color.rgb(151, 208, 124), true).apply {
            letterSpacing = .10f
            setPadding(dp(2), dp(9), dp(2), dp(5))
        }

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = card(Color.rgb(24, 43, 31), Color.rgb(89, 145, 78))
        }
        header.addView(TextView(context).apply {
            text = "‹"
            textSize = 28f
            gravity = Gravity.CENTER
            setTextColor(ink)
            isClickable = true
            isFocusable = true
            setOnClickListener { onBack() }
        }, LayoutParams(dp(34), dp(38)))
        header.addView(MinecraftPixelIconView(context, "slime"), LayoutParams(dp(40), dp(40)).apply {
            marginStart = dp(7)
            marginEnd = dp(9)
        })
        header.addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(text("SLIME CHUNK FINDER", 12f, Color.WHITE, true))
            addView(text("BEDROCK / MCPE  ·  CHUNK INTELLIGENCE", 7f, Color.rgb(164, 211, 137)).apply {
                setPadding(0, dp(4), 0, 0)
            })
        }, LayoutParams(0, -2, 1f))
        controls.addView(header, LayoutParams(-1, -2))
        controls.addView(text(
            "Temukan chunk slime dari koordinat blok. Ketuk peta untuk melihat batas 16×16 blok dan menyalin lokasi farm.",
            8.2f, muted
        ).apply { setPadding(dp(3), dp(8), dp(3), dp(2)) })
        controls.addView(sectionView("Koordinat dunia"))

        val coords = LinearLayout(context).apply { orientation = HORIZONTAL }
        xInput = field("X blok")
        zInput = field("Z blok")
        coords.addView(inputColumn("X", xInput), LayoutParams(0, -2, 1f).apply { marginEnd = dp(7) })
        coords.addView(inputColumn("Z", zInput), LayoutParams(0, -2, 1f))
        controls.addView(coords, LayoutParams(-1, -2))

        seedInput = field("Seed / nama dunia (catatan)", numeric = false)
        controls.addView(text("CATATAN DUNIA · OPSIONAL", 7f, muted, true).apply {
            setPadding(dp(2), dp(8), dp(2), dp(4))
        })
        controls.addView(seedInput, LayoutParams(-1, dp(42)))
        controls.addView(text(
            "Perhitungan Bedrock di alat ini memakai koordinat chunk; catatan ini tidak mengubah hasil. Java Edition memakai metode berbeda.",
            7.1f, Color.rgb(185, 190, 154)
        ).apply { setPadding(dp(3), dp(5), dp(3), 0) })
        controls.addView(button("PERBARUI PETA") { updateMapFromInputs() },
            LayoutParams(-1, dp(40)).apply { topMargin = dp(8) })

        controls.addView(sectionView("Slime Chunk terdekat"))
        nearestInfo = text("Masukkan X dan Z untuk mencari chunk terdekat.", 8.1f, muted).apply {
            setPadding(dp(9), dp(8), dp(9), dp(8))
            background = card()
        }
        controls.addView(nearestInfo, LayoutParams(-1, -2))
        val nearestActions = LinearLayout(context).apply { orientation = HORIZONTAL }
        nearestActions.addView(button("CARI TERDEKAT") { findNearest() },
            LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(5) })
        nearestActions.addView(button("SALIN") { copyText("Nearest slime chunk", nearestCopyText) },
            LayoutParams(dp(75), dp(38)))
        controls.addView(nearestActions, LayoutParams(-1, -2).apply { topMargin = dp(6) })

        mapColumn.addView(sectionView("Peta chunk · area 11 × 11"))
        val mapFrame = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(7), dp(7), dp(7), dp(7))
            background = card(Color.rgb(10, 19, 17), Color.rgb(54, 91, 58))
        }
        mapView = SlimeChunkMapView(context, 0, 0) { chunkX, chunkZ, isSlime ->
            showSelectedChunk(chunkX, chunkZ, isSlime)
        }
        mapFrame.addView(mapView, LayoutParams(-1, dp(if (landscape) 205 else 270)))
        val legend = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(7), 0, 0)
        }
        legend.addView(legendItem(Color.rgb(117, 202, 79), "Slime"))
        legend.addView(legendItem(Color.rgb(49, 63, 57), "Biasa"))
        legend.addView(legendItem(Color.rgb(255, 213, 91), "Awal"))
        mapFrame.addView(legend)
        mapColumn.addView(mapFrame, LayoutParams(-1, -2))
        mapColumn.addView(sectionView("Chunk terpilih"))

        selectedInfo = text("Pilih satu kotak pada peta.", 8.2f, ink, true).apply {
            setPadding(dp(9), dp(9), dp(9), dp(9))
            background = card(Color.rgb(25, 40, 31), Color.rgb(73, 112, 69))
        }
        mapColumn.addView(selectedInfo, LayoutParams(-1, -2))
        val selectedActions = LinearLayout(context).apply { orientation = HORIZONTAL }
        selectedActions.addView(button("SALIN KOORDINAT CHUNK") {
            copyText("Slime chunk coordinates", "Chunk X $selectedChunkX, Z $selectedChunkZ")
        }, LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(5) })
        selectedActions.addView(button("SALIN BATAS BLOK") {
            val minX = selectedChunkX.toLong() * 16L
            val minZ = selectedChunkZ.toLong() * 16L
            val maxX = minX + 15L
            val maxZ = minZ + 15L
            copyText("Slime chunk block range", "X $minX..$maxX, Z $minZ..$maxZ")
        }, LayoutParams(0, dp(38), 1f))
        mapColumn.addView(selectedActions, LayoutParams(-1, -2).apply { topMargin = dp(6) })
        mapColumn.addView(text(
            "Panduan farm: slime dapat muncul di Slime Chunk pada Y di bawah 40. Pastikan area spawn cukup luas dan tingkat kesulitan bukan Peaceful.",
            7.3f, muted
        ).apply { setPadding(dp(4), dp(9), dp(4), 0) })

        if (landscape) {
            addView(controls, LayoutParams(0, -2, 0.43f).apply { marginEnd = dp(11) })
            addView(mapColumn, LayoutParams(0, -2, 0.57f))
        } else {
            addView(controls, LayoutParams(-1, -2))
            addView(mapColumn, LayoutParams(-1, -2))
        }
        updateMap(0, 0)
    }

    private fun copyText(label: String, value: String) {
        if (value.isBlank()) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
    }

    private fun inputColumn(caption: String, input: EditText) = LinearLayout(context).apply {
        orientation = VERTICAL
        addView(text(caption, 7.5f, muted, true).apply { setPadding(0, 0, 0, dp(4)) })
        addView(input, LayoutParams(-1, dp(43)))
    }

    private fun legendItem(color: Int, label: String) = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(3), 0, dp(7), 0)
        val swatch = View(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(3).toFloat()
                setColor(color)
                setStroke(dp(1), Color.argb(120, 230, 245, 226))
            }
        }
        addView(swatch, LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(4) })
        addView(text(label, 6.8f, muted))
    }

    private fun updateMapFromInputs() {
        val blockX = xInput.text.toString().trim().toIntOrNull()
        val blockZ = zInput.text.toString().trim().toIntOrNull()
        if (blockX == null || blockZ == null) {
            if (blockX == null) xInput.error = "Masukkan koordinat X"
            if (blockZ == null) zInput.error = "Masukkan koordinat Z"
            selectedInfo.text = "X dan Z harus berupa angka bulat."
            return
        }
        updateMap(blockX, blockZ)
    }

    private fun updateMap(blockX: Int, blockZ: Int) {
        val chunkX = Math.floorDiv(blockX, 16)
        val chunkZ = Math.floorDiv(blockZ, 16)
        mapView.setCenter(chunkX, chunkZ)
        showSelectedChunk(chunkX, chunkZ, BedrockSlimeChunkAlgorithm.isSlimeChunk(chunkX, chunkZ))
        findNearest()
    }

    private fun showSelectedChunk(chunkX: Int, chunkZ: Int, isSlime: Boolean) {
        selectedChunkX = chunkX
        selectedChunkZ = chunkZ
        val minX = chunkX.toLong() * 16L
        val minZ = chunkZ.toLong() * 16L
        val status = if (isSlime) "SLIME CHUNK" else "CHUNK BIASA"
        selectedInfo.text = status + "  ·  Chunk X " + chunkX + ", Z " + chunkZ + "\n" +
            "Batas blok: X " + minX + "–" + (minX + 15L) +
            "  ·  Z " + minZ + "–" + (minZ + 15L)
        selectedInfo.setTextColor(if (isSlime) Color.rgb(181, 241, 139) else ink)
    }

    private fun findNearest() {
        val blockX = xInput.text.toString().trim().toIntOrNull() ?: 0
        val blockZ = zInput.text.toString().trim().toIntOrNull() ?: 0
        val startX = Math.floorDiv(blockX, 16)
        val startZ = Math.floorDiv(blockZ, 16)
        var bestX = startX
        var bestZ = startZ
        var bestDistance = Double.MAX_VALUE
        for (radius in 0..64) {
            fun consider(chunkX: Int, chunkZ: Int) {
                if (!BedrockSlimeChunkAlgorithm.isSlimeChunk(chunkX, chunkZ)) return
                val dx = (chunkX - startX).toDouble()
                val dz = (chunkZ - startZ).toDouble()
                val distance = dx * dx + dz * dz
                if (distance < bestDistance) {
                    bestDistance = distance
                    bestX = chunkX
                    bestZ = chunkZ
                }
            }
            for (dx in -radius..radius) {
                consider(startX + dx, startZ - radius)
                if (radius > 0) consider(startX + dx, startZ + radius)
            }
            if (radius > 0) {
                for (dz in -radius + 1 until radius) {
                    consider(startX - radius, startZ + dz)
                    consider(startX + radius, startZ + dz)
                }
            }
            // Every point outside this ring is at least radius + 1 chunks away.
            // Stop only once no later ring can beat the best Euclidean distance.
            if (bestDistance < Double.MAX_VALUE && radius + 1 > sqrt(bestDistance)) break
        }
        if (bestDistance == Double.MAX_VALUE) {
            nearestInfo.text = "Tidak ditemukan pada radius pencarian 64 chunk."
            return
        }
        val originX = bestX.toLong() * 16L
        val originZ = bestZ.toLong() * 16L
        val distanceLabel = String.format(java.util.Locale.US, "%.1f", sqrt(bestDistance))
        nearestCopyText = "Chunk X $bestX, Z $bestZ · block origin X $originX, Z $originZ"
        nearestInfo.text = "Chunk X " + bestX + ", Z " + bestZ + "  ·  " +
            distanceLabel + " chunk dari posisi awal\nMulai blok: X " + originX + ", Z " + originZ
        nearestInfo.setTextColor(Color.rgb(182, 236, 151))
    }

    private class SlimeChunkMapView(
        context: Context,
        initialX: Int,
        initialZ: Int,
        private val onChunkSelected: (Int, Int, Boolean) -> Unit
    ) : View(context) {
        private val density = resources.displayMetrics.density
        private val radius = 5
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = maxOf(1f, density)
        }
        private var centerX = initialX
        private var centerZ = initialZ
        private var selectedX = initialX
        private var selectedZ = initialZ
        private val cellRects = ArrayList<RectF>(121)
        private val cellData = ArrayList<Triple<Int, Int, Boolean>>(121)

        fun setCenter(x: Int, z: Int) {
            centerX = x
            centerZ = z
            selectedX = x
            selectedZ = z
            invalidate()
        }

        private fun dp(value: Float): Float = value * density

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val side = min(width.toFloat(), height.toFloat())
            val gap = dp(2f)
            val cell = ((side - dp(14f) - gap * 10f) / 11f).coerceAtLeast(dp(12f))
            val mapWidth = cell * 11f + gap * 10f
            val left = (width - mapWidth) / 2f
            val top = (height - mapWidth) / 2f
            cellRects.clear()
            cellData.clear()
            canvas.drawColor(Color.rgb(10, 18, 16))
            for (row in 0..10) {
                for (col in 0..10) {
                    val chunkX = centerX + col - radius
                    val chunkZ = centerZ + row - radius
                    val isSlime = BedrockSlimeChunkAlgorithm.isSlimeChunk(chunkX, chunkZ)
                    val rect = RectF(
                        left + col * (cell + gap), top + row * (cell + gap),
                        left + col * (cell + gap) + cell, top + row * (cell + gap) + cell
                    )
                    cellRects.add(rect)
                    cellData.add(Triple(chunkX, chunkZ, isSlime))
                    paint.color = if (isSlime) {
                        if ((row + col) % 2 == 0) Color.rgb(92, 172, 64) else Color.rgb(119, 203, 76)
                    } else {
                        if ((row + col) % 2 == 0) Color.rgb(36, 54, 48) else Color.rgb(49, 67, 59)
                    }
                    canvas.drawRoundRect(rect, dp(2f), dp(2f), paint)
                    border.color = if (isSlime) Color.argb(125, 189, 245, 145) else Color.argb(85, 142, 172, 148)
                    canvas.drawRoundRect(rect, dp(2f), dp(2f), border)
                    if (chunkX == selectedX && chunkZ == selectedZ) {
                        border.color = Color.rgb(255, 213, 91)
                        border.strokeWidth = dp(2.2f)
                        canvas.drawRoundRect(rect, dp(2f), dp(2f), border)
                        border.strokeWidth = maxOf(1f, density)
                    }
                }
            }
            val centerIndex = radius * 11 + radius
            if (centerIndex in cellRects.indices) {
                val centerRect = cellRects[centerIndex]
                paint.color = Color.rgb(255, 213, 91)
                canvas.drawCircle(centerRect.centerX(), centerRect.centerY(), dp(3.6f), paint)
                paint.color = Color.rgb(25, 34, 26)
                canvas.drawCircle(centerRect.centerX(), centerRect.centerY(), dp(1.45f), paint)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked != MotionEvent.ACTION_UP) return true
            val index = cellRects.indexOfFirst { it.contains(event.x, event.y) }
            if (index !in cellData.indices) return true
            val (chunkX, chunkZ, isSlime) = cellData[index]
            selectedX = chunkX
            selectedZ = chunkZ
            invalidate()
            onChunkSelected(chunkX, chunkZ, isSlime)
            performClick()
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }
}
