
package com.gamespace.app

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Minecraft utilities for Quick Toggle. Coordinate cards use an independent overlay window. */
class MinecraftQuickModule(
    private val context: Context,
    private val onMessage: (String) -> Unit,
    private val onOpenImmersiveFeature: (String) -> Unit = {}
) {
    private val prefs = context.getSharedPreferences("cubereactor_minecraft_tools", Context.MODE_PRIVATE)
    private val coordinateOverlay = MinecraftCoordinateOverlay(context, prefs)
    private val textColor = Color.rgb(38, 61, 44)
    private val muted = Color.rgb(87, 112, 90)
    private val blue = Color.rgb(70, 159, 82)
    private val red = Color.rgb(139, 153, 137)
    private val typeface by lazy { android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD) }
    private var host: LinearLayout? = null

    private data class Waypoint(
        val id: String, val name: String, val x: Int, val y: Int, val z: Int,
        val dimension: String, val icon: String, val enabled: Boolean
    )
    private data class ChecklistItem(val id: String, val label: String, val checked: Boolean)

    private val dimensions = listOf("Overworld", "Nether")
    private val landmarkTypes = listOf("Compass", "Village", "Stronghold", "Portal", "Other")
    private val defaultTasks = listOf(
        "Siapkan peralatan dan makanan",
        "Bawa obor atau sumber cahaya",
        "Pastikan baju zirah dan perlengkapan siap",
        "Atur titik kemunculan",
        "Catat koordinat markas",
        "Periksa inventaris sebelum berangkat"
    )

    fun mountInto(container: LinearLayout, exit: () -> Unit) {
        host = container
        showHome()
        coordinateOverlay.refresh()
    }
    fun refresh() = coordinateOverlay.refresh()
    fun detachHost() {
        host?.removeAllViews()
        host = null
    }
    fun dispose() { coordinateOverlay.dispose(); detachHost() }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()

    private fun label(value: String, size: Float = 10f, color: Int = muted): TextView =
        TextView(context).apply {
            text = value; textSize = size
            setTextColor(color); typeface = this@MinecraftQuickModule.typeface
            includeFontPadding = false
        }

    private fun title(value: String, size: Float = 14f): TextView =
        TextView(context).apply {
            text = value; textSize = size
            setTextColor(textColor); typeface = this@MinecraftQuickModule.typeface
            includeFontPadding = false
        }

    private fun section(value: String): TextView =
        label(value.uppercase(Locale.ROOT), 9f, Color.rgb(53, 124, 69)).apply {
            letterSpacing = 0.12f; setPadding(dp(2), dp(10), dp(2), dp(6))
        }

    private fun card(): Drawable = MinecraftObsidianDrawable(context)

    private fun actionButton(value: String, action: () -> Unit): TextView =
        TextView(context).apply {
            text = value; textSize = 9f; gravity = Gravity.CENTER
            typeface = this@MinecraftQuickModule.typeface
            setTextColor(Color.WHITE)
            setPadding(dp(10), dp(9), dp(10), dp(9))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(79, 164, 78), Color.rgb(43, 122, 64))
            ).apply { cornerRadius = dp(8).toFloat(); setStroke(dp(1), Color.rgb(33, 98, 49)) }
            isClickable = true; isFocusable = true
            setOnClickListener { action() }
        }

    private fun makeSwitch(checked: Boolean, listener: (Boolean) -> Unit): Switch =
        Switch(context).apply {
            isChecked = checked
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(blue, red)
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Color.argb(150, 54, 135, 204), Color.argb(180, 166, 47, 60))
            )
            setOnCheckedChangeListener { _, value -> listener(value) }
        }

    private fun showHome() {
        val target = host ?: return
        target.removeAllViews()
        target.background = MinecraftObsidianDrawable(context)
        val hero = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), dp(12), dp(13), dp(12)); background = card()
        }
        hero.addView(MinecraftPixelIconView(context, "minecraft"),
            LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(11) })
        val heading = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        heading.addView(title("MINECRAFT", 16f))
        heading.addView(label("ALAT DUNIA  ·  KOORDINAT  ·  PERSIAPAN", 7.2f))
        hero.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        target.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        target.addView(section("Alat Minecraft"))
        target.addView(featureRow("compass", "Koordinat Mengambang", "Simpan lokasi dan tampilkan koordinat.",
            prefs.getBoolean("coordinate_master_on", false), { enabled ->
                prefs.edit().putBoolean("coordinate_master_on", enabled).apply()
                coordinateOverlay.refresh()
                onMessage(if (enabled) "Koordinat mengambang aktif" else "Koordinat mengambang nonaktif")
            }, ::renderCoordinateSettings))
        target.addView(launchFeatureRow("obsidian", "Pengubah Dimensi",
            "Hitung koordinat portal Overworld dan Nether.", { onOpenImmersiveFeature("dimension") }))
        target.addView(featureRow("checklist", "Daftar Persiapan", "Tandai perlengkapan sebelum petualangan.",
            prefs.getBoolean("checklist_enabled", false), { enabled ->
                prefs.edit().putBoolean("checklist_enabled", enabled).apply()
                onMessage(if (enabled) "Daftar Persiapan aktif" else "Daftar Persiapan nonaktif")
            }, ::renderChecklistSettings))
        target.addView(featureRow("potion", "Asisten Ramuan", "Panduan brewing lengkap, bahan, slot, dan enhancement.", prefs.getBoolean("potion_assistant_enabled", false), { enabled ->
            prefs.edit().putBoolean("potion_assistant_enabled", enabled).apply()
            onMessage(if (enabled) "Asisten Ramuan aktif" else "Asisten Ramuan nonaktif")
        }, { onOpenImmersiveFeature("potion") }))
        target.addView(launchFeatureRow("slime", "Slime Chunk Finder",
            "Peta Slime Chunk khusus Minecraft Bedrock / MCPE.", { onOpenImmersiveFeature("slime") }))
        target.addView(label("Pengaturan tersimpan di perangkat.", 8f).apply {
            setPadding(dp(3), dp(10), dp(3), dp(5))
        })
    }

    private fun launchFeatureRow(icon: String, name: String, helper: String, onOpen: () -> Unit): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(68)
            setPadding(dp(10), dp(8), dp(12), dp(8))
            background = card()
            isClickable = true
            isFocusable = true
            setOnClickListener { onOpen() }
            contentDescription = name + ". " + helper
        }
        row.addView(MinecraftPixelIconView(context, icon), LinearLayout.LayoutParams(dp(40), dp(40)).apply {
            marginEnd = dp(10)
        })
        row.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(title(name, 11f))
            addView(label(helper, 8f).apply { setPadding(0, dp(4), 0, 0) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(label("›", 22f, Color.rgb(75, 142, 82)).apply {
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(dp(18), -2))
        row.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) }
        return row
    }

    private fun featureRow(
        icon: String, name: String, helper: String, enabled: Boolean,
        onToggle: (Boolean) -> Unit, onOpen: () -> Unit
    ): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(70); setPadding(dp(10), dp(8), dp(8), dp(8))
            background = card(); isClickable = true; isFocusable = true
        }
        row.addView(MinecraftPixelIconView(context, icon),
            LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(9) })
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(title(name, 11f))
        texts.addView(label(helper, 8f).apply { setPadding(0, dp(4), 0, 0) })
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        val switchFrame = FrameLayout(context).apply {
            background = card(); setPadding(dp(3), dp(1), dp(1), dp(1))
        }
        switchFrame.addView(makeSwitch(enabled, onToggle))
        row.addView(switchFrame, LinearLayout.LayoutParams(-2, dp(42)))
        row.setOnClickListener { onOpen() }
        row.contentDescription = name + ". " + helper
        row.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) }
        return row
    }

    private fun subHeader(name: String, back: () -> Unit) {
        val target = host ?: return
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(1), 0, dp(7))
        }
        row.addView(actionButton("‹  KEMBALI", back), LinearLayout.LayoutParams(dp(75), dp(36)))
        row.addView(title(name, 12f), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(9) })
        target.addView(row)
    }
    private fun returnHome() = showHome()

    private fun renderCoordinateSettings() {
        val target = host ?: return
        target.removeAllViews()
        target.background = MinecraftObsidianDrawable(context)
        subHeader("KOORDINAT MENGAMBANG", ::returnHome)
        target.addView(section("Pengaturan panel"))
        val masterRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(8), dp(8)); background = card()
        }
        val masterText = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        masterText.addView(title("Panel koordinat", 11f))
        masterText.addView(label("Tampilkan lokasi yang sudah diaktifkan", 8f).apply { setPadding(0, dp(3), 0, 0) })
        masterRow.addView(masterText, LinearLayout.LayoutParams(0, -2, 1f))
        masterRow.addView(makeSwitch(prefs.getBoolean("coordinate_master_on", false)) {
            prefs.edit().putBoolean("coordinate_master_on", it).apply()
            coordinateOverlay.refresh()
            onMessage(if (it) "Overlay koordinat aktif" else "Overlay koordinat disembunyikan")
        })
        target.addView(masterRow, LinearLayout.LayoutParams(-1, -2))
        target.addView(actionButton("+  TAMBAH LOKASI") { showWaypointDialog(null) },
            LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(9) })
        target.addView(label("Setiap lokasi memiliki sakelar sendiri. Hanya lokasi aktif yang muncul di panel mengambang.", 8f)
            .apply { setPadding(dp(3), dp(6), dp(3), dp(5)) })
        target.addView(section("Lokasi tersimpan"))
        renderWaypointList(target)
    }

    private fun renderWaypointList(target: LinearLayout) {
        val items = loadWaypoints()
        if (items.isEmpty()) {
            target.addView(label("Belum ada lokasi. Tambahkan koordinat pertama.", 9f).apply {
                gravity = Gravity.CENTER; setPadding(dp(8), dp(18), dp(8), dp(18)); background = card()
            }, LinearLayout.LayoutParams(-1, dp(66)))
            return
        }
        items.forEach { waypoint ->
            val cardRow = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(9), dp(9), dp(8)); background = card()
            }
            val top = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            }
            val savedIconKind = when (waypoint.icon) {
                "Village" -> "village"; "Stronghold" -> "stronghold"; "Portal" -> "portal"; "Other" -> "chest"; else -> "compass"
            }
            top.addView(MinecraftPixelIconView(context, savedIconKind),
                LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(9) })
            val identity = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            identity.addView(title(waypoint.name, 10.5f))
            identity.addView(label(waypoint.dimension + "  ·  X " + waypoint.x + "  Y " + waypoint.y + "  Z " + waypoint.z, 7.4f)
                .apply { setPadding(0, dp(3), 0, 0) })
            top.addView(identity, LinearLayout.LayoutParams(0, -2, 1f))
            top.addView(makeSwitch(waypoint.enabled) { enabled -> updateWaypoint(waypoint.copy(enabled = enabled)) })
            cardRow.addView(top)
            val actions = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }
            actions.addView(actionButton("UBAH") { showWaypointDialog(waypoint) },
                LinearLayout.LayoutParams(dp(66), dp(31)).apply { marginEnd = dp(6) })
            actions.addView(actionButton("HAPUS") { confirmDeleteWaypoint(waypoint) },
                LinearLayout.LayoutParams(dp(72), dp(31)))
            cardRow.addView(actions, LinearLayout.LayoutParams(-1, dp(33)).apply { topMargin = dp(6) })
            target.addView(cardRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        }
    }



    private fun dimensionChoiceRow(initial: String, changed: (String) -> Unit): View {
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val options = listOf("Overworld" to "overworld", "Nether" to "nether")
        val tiles = linkedMapOf<String, LinearLayout>()
        var selected = initial
        fun update() {
            tiles.forEach { (key, item) ->
                val active = key == selected
                item.background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(9).toFloat()
                    setColor(if (active) Color.rgb(222, 243, 220) else Color.rgb(247, 251, 242))
                    setStroke(dp(if (active) 2 else 1), if (active) Color.rgb(52, 143, 71) else Color.rgb(157, 188, 139))
                }
            }
        }
        options.forEach { (name, icon) ->
            val item = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(5), dp(10), dp(5))
                isClickable = true; isFocusable = true
                contentDescription = "Pilih dimensi " + name
                setOnClickListener { selected = name; update(); changed(name) }
                addView(MinecraftPixelIconView(context, icon), LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(5) })
                addView(TextView(context).apply {
                    text = name; textSize = 8f; typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
                    setTextColor(Color.rgb(46, 78, 51))
                })
            }
            tiles[name] = item
            row.addView(item, LinearLayout.LayoutParams(-2, dp(41)).apply { marginEnd = dp(5) })
        }
        update(); scroll.addView(row); return scroll
    }

    private fun iconChoiceRow(initial: String, changed: (String) -> Unit): View {
        val scroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val options = listOf("Compass" to "compass", "Village" to "village", "Stronghold" to "stronghold",
            "Portal" to "portal", "Other" to "chest")
        val tiles = linkedMapOf<String, LinearLayout>()
        var selected = initial
        fun updateSelection() {
            tiles.forEach { (key, item) ->
                val active = key == selected
                item.background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(9).toFloat()
                    setColor(if (active) Color.rgb(220, 245, 220) else Color.rgb(247, 251, 241))
                    setStroke(dp(if (active) 2 else 1), if (active) Color.rgb(53, 145, 75) else Color.rgb(166, 190, 151))
                }
            }
        }
        options.forEach { (key, kind) ->
            val item = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                setPadding(dp(7), dp(6), dp(7), dp(6)); isClickable = true; isFocusable = true
                setOnClickListener { selected = key; updateSelection(); changed(key) }
                addView(MinecraftPixelIconView(context, kind), LinearLayout.LayoutParams(dp(32), dp(32)))
                addView(TextView(context).apply {
                    text = if (key == "Other") "CHEST" else key.uppercase(Locale.ROOT)
                    contentDescription = key
                    textSize = 7.5f
                    typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
                    setTextColor(Color.rgb(53, 83, 58))
                    gravity = Gravity.CENTER
                    maxLines = 1
                })
            }
            tiles[key] = item
            row.addView(item, LinearLayout.LayoutParams(dp(72), dp(72)).apply { marginEnd = dp(6) })
        }
        updateSelection(); scroll.addView(row); return scroll
    }

    private fun renderPotionLibrary() {
        onOpenImmersiveFeature("potion")
    }

    private fun showWaypointDialog(existing: Waypoint?) {
        val form = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = MinecraftObsidianDrawable(context)
        }
        fun input(hintText: String, value: String, numeric: Boolean = false): EditText =
            EditText(context).apply {
                hint = hintText; setText(value); textSize = 14f
                setTextColor(Color.rgb(35, 58, 43)); setHintTextColor(Color.rgb(122, 145, 125))
                isSingleLine = true
                setPadding(dp(11), dp(5), dp(11), dp(5))
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(9).toFloat()
                    setColor(Color.rgb(250, 255, 246))
                    setStroke(dp(1), Color.rgb(139, 183, 128))
                }
                if (numeric) inputType = InputType.TYPE_CLASS_NUMBER or
                    InputType.TYPE_NUMBER_FLAG_SIGNED or InputType.TYPE_NUMBER_FLAG_DECIMAL
            }
        val nameInput = input("Nama lokasi (Markas, Desa A...)", existing?.name ?: "")
        val xInput = input("X", existing?.x?.toString() ?: "", true)
        val yInput = input("Y", existing?.y?.toString() ?: "", true)
        val zInput = input("Z", existing?.z?.toString() ?: "", true)
        form.addView(label("NAMA LOKASI"))
        form.addView(nameInput)
        form.addView(label("KOORDINAT  ·  X / Y / Z").apply { setPadding(0, dp(8), 0, 0) })
        val coords = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(xInput, yInput, zInput).forEach { field ->
            coords.addView(field, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(4) })
        }
        form.addView(coords)
        form.addView(label("PILIH DIMENSI").apply { setPadding(0, dp(7), 0, dp(5)) })
        var selectedDimension = existing?.dimension ?: "Overworld"
        form.addView(dimensionChoiceRow(selectedDimension) { selectedDimension = it })
        form.addView(label("PILIH IKON LOKASI").apply { setPadding(0, dp(9), 0, dp(5)) })
        var selectedIcon = existing?.icon ?: "Compass"
        form.addView(iconChoiceRow(selectedIcon) { selectedIcon = it })
        val scroll = ScrollView(context).apply { addView(form) }
        val formTitle = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(5), dp(8), dp(9))
        }
        formTitle.addView(MinecraftPixelIconView(context, "compass"), LinearLayout.LayoutParams(dp(32), dp(32))
            .apply { marginEnd = dp(8) })
        formTitle.addView(title(if (existing == null) "TAMBAH LOKASI" else "UBAH LOKASI", 12f))
        form.addView(formTitle, 0)
        val dialog = AlertDialog.Builder(context)
            .setView(scroll).setNegativeButton("BATAL", null).setPositiveButton("SIMPAN", null).create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            dialog.window?.setLayout(minOf(dp(520), context.resources.displayMetrics.widthPixels - dp(24)),
                WindowManager.LayoutParams.WRAP_CONTENT)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(Color.rgb(48, 126, 61))
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(Color.rgb(108, 126, 111))
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = nameInput.text.toString().trim()
                val xValue = xInput.text.toString().toIntOrNull()
                val yValue = yInput.text.toString().toIntOrNull()
                val zValue = zInput.text.toString().toIntOrNull()
                when {
                    name.isBlank() -> nameInput.error = "Nama lokasi wajib diisi"
                    xValue == null || yValue == null || zValue == null ->
                        onMessage("X, Y, dan Z harus berupa angka bulat")
                    else -> {
                        val value = Waypoint(
                            existing?.id ?: UUID.randomUUID().toString(), name, xValue, yValue, zValue,
                            selectedDimension,
                            selectedIcon, existing?.enabled ?: false
                        )
                        saveWaypoints(loadWaypoints().filterNot { it.id == value.id } + value)
                        coordinateOverlay.refresh()
                        dialog.dismiss()
                        renderCoordinateSettings()
                    }
                }
            }
        }
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
    }

    private fun spinner(values: List<String>, selected: Int): Spinner =
        Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, values)
            setSelection(selected.coerceIn(values.indices))
        }

    private fun confirmDeleteWaypoint(waypoint: Waypoint) {
        val dialog = AlertDialog.Builder(context).setTitle("Hapus lokasi?")
            .setMessage("Hapus " + waypoint.name + " dari daftar koordinat?")
            .setNegativeButton("BATAL", null)
            .setPositiveButton("HAPUS") { _, _ ->
                saveWaypoints(loadWaypoints().filterNot { it.id == waypoint.id })
                coordinateOverlay.refresh()
                renderCoordinateSettings()
            }.create()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
    }

    private fun updateWaypoint(updated: Waypoint) {
        saveWaypoints(loadWaypoints().map { if (it.id == updated.id) updated else it })
        coordinateOverlay.refresh()
        renderCoordinateSettings()
    }

    private fun loadWaypoints(): List<Waypoint> {
        val raw = prefs.getString("coordinate_entries", "[]") ?: "[]"
        return runCatching {
            val array = org.json.JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val storedDimension = item.optString("dimension", "Overworld")
                    val safeDimension = if (storedDimension == "Nether") "Nether" else "Overworld"
                    add(Waypoint(
                        item.optString("id", UUID.randomUUID().toString()),
                        item.optString("name", "Lokasi"), item.optInt("x"), item.optInt("y"), item.optInt("z"),
                        safeDimension, item.optString("icon", "Compass"),
                        item.optBoolean("enabled", false)
                    ))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveWaypoints(items: List<Waypoint>) {
        val array = org.json.JSONArray()
        items.forEach { item ->
            array.put(org.json.JSONObject().apply {
                put("id", item.id); put("name", item.name)
                put("x", item.x); put("y", item.y); put("z", item.z)
                put("dimension", item.dimension); put("icon", item.icon); put("enabled", item.enabled)
            })
        }
        prefs.edit().putString("coordinate_entries", array.toString()).apply()
    }

    private fun landmarkGlyph(type: String): String = when (type) {
        "Village" -> "⌂"; "Stronghold" -> "◆"; "Portal" -> "◈"; "Other" -> "●"; else -> "⌖"
    }

    private fun renderDimensionSettings() {
        onOpenImmersiveFeature("dimension")
    }

    private fun coordinateInput(hintText: String): EditText = EditText(context).apply {
        hint = hintText; textSize = 13f
        setTextColor(Color.rgb(35, 58, 43)); setHintTextColor(Color.rgb(122, 145, 125))
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or InputType.TYPE_NUMBER_FLAG_DECIMAL
        setPadding(dp(10), 0, dp(10), 0)
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(9).toFloat()
            setColor(Color.rgb(250, 255, 246))
            setStroke(dp(1), Color.rgb(139, 183, 128))
        }
    }

    private fun formatNumber(value: Double): String {
        val rounded = kotlin.math.round(value * 100.0) / 100.0
        return if (rounded == rounded.toLong().toDouble()) rounded.toLong().toString()
        else String.format(Locale.US, "%.2f", rounded).trimEnd('0').trimEnd('.')
    }

    private fun featureEnableRow(name: String, enabled: Boolean, changed: (Boolean) -> Unit): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(7), dp(8), dp(7)); background = card()
            addView(title(name, 10f), LinearLayout.LayoutParams(0, -2, 1f))
            addView(makeSwitch(enabled, changed))
        }

    private fun renderChecklistSettings() {
        val target = host ?: return
        target.removeAllViews()
        target.background = MinecraftObsidianDrawable(context)
        subHeader("DAFTAR PERSIAPAN", ::returnHome)
        val enabled = prefs.getBoolean("checklist_enabled", false)
        target.addView(featureEnableRow("Status daftar persiapan", enabled) {
            prefs.edit().putBoolean("checklist_enabled", it).apply(); renderChecklistSettings()
        })
        val tasks = loadTasks()
        val complete = tasks.count { it.checked }
        target.addView(section("Kemajuan  ·  " + complete + " / " + tasks.size))
        val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = tasks.size.coerceAtLeast(1); this.progress = complete
            progressTintList = ColorStateList.valueOf(blue)
            progressBackgroundTintList = ColorStateList.valueOf(Color.rgb(205, 224, 194))
        }
        target.addView(progress, LinearLayout.LayoutParams(-1, dp(8)).apply { bottomMargin = dp(10) })
        target.addView(actionButton("+  TAMBAH LANGKAH") { showTaskDialog() },
            LinearLayout.LayoutParams(-1, dp(40)).apply { bottomMargin = dp(8) })
        tasks.forEach { task ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(4), dp(8), dp(4)); background = card()
            }
            val check = CheckBox(context).apply {
                text = task.label; textSize = 9f; setTextColor(textColor)
                buttonTintList = ColorStateList.valueOf(if (task.checked) blue else muted)
                isChecked = task.checked; isEnabled = enabled
                setOnCheckedChangeListener { _, value ->
                    saveTasks(loadTasks().map { if (it.id == task.id) it.copy(checked = value) else it })
                    renderChecklistSettings()
                }
            }
            row.addView(check, LinearLayout.LayoutParams(0, dp(42), 1f))
            row.addView(actionButton("×") {
                saveTasks(loadTasks().filterNot { it.id == task.id }); renderChecklistSettings()
            }, LinearLayout.LayoutParams(dp(37), dp(34)))
            target.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        }
        if (!enabled) target.addView(label("Aktifkan Daftar Persiapan untuk mengubah status item.", 8f, red)
            .apply { setPadding(dp(4), dp(6), dp(4), dp(2)) })
    }

    private fun showTaskDialog() {
        if (!prefs.getBoolean("checklist_enabled", false)) {
            onMessage("Aktifkan Daftar Persiapan terlebih dahulu")
            return
        }
        val form = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = MinecraftObsidianDrawable(context)
        }
        val heading = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
            addView(MinecraftPixelIconView(context, "checklist"), LinearLayout.LayoutParams(dp(35), dp(35))
                .apply { marginEnd = dp(8) })
            addView(title("TAMBAH LANGKAH PERSIAPAN", 11f))
        }
        form.addView(heading)
        val input = EditText(context).apply {
            hint = "Tulis langkah persiapan..."
            setTextColor(textColor)
            setHintTextColor(Color.rgb(122, 145, 125))
            textSize = 14f
            isSingleLine = true
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.rgb(250, 255, 246))
                setStroke(dp(1), Color.rgb(139, 183, 128))
            }
        }
        form.addView(input, LinearLayout.LayoutParams(-1, dp(48)))
        val dialog = AlertDialog.Builder(context).setView(form)
            .setNegativeButton("BATAL", null)
            .setPositiveButton("TAMBAH", null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            dialog.window?.setLayout(minOf(dp(520), context.resources.displayMetrics.widthPixels - dp(24)),
                WindowManager.LayoutParams.WRAP_CONTENT)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(Color.rgb(48, 126, 61))
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(Color.rgb(108, 126, 111))
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = input.text.toString().trim()
                if (value.isBlank()) input.error = "Isi langkah persiapan terlebih dahulu"
                else {
                    saveTasks(loadTasks() + ChecklistItem(UUID.randomUUID().toString(), value, false))
                    dialog.dismiss()
                    renderChecklistSettings()
                }
            }
        }
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
    }

    private fun loadTasks(): List<ChecklistItem> {
        val raw = prefs.getString("checklist_items", null)
        if (raw.isNullOrBlank()) {
            val defaults = defaultTasks.map { ChecklistItem(UUID.randomUUID().toString(), it, false) }
            saveTasks(defaults); return defaults
        }
        return runCatching {
            val array = org.json.JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    add(ChecklistItem(item.optString("id", UUID.randomUUID().toString()),
                        item.optString("label", ""), item.optBoolean("checked", false)))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveTasks(items: List<ChecklistItem>) {
        val array = org.json.JSONArray()
        items.forEach { item ->
            array.put(org.json.JSONObject().apply {
                put("id", item.id); put("label", item.label); put("checked", item.checked)
            })
        }
        prefs.edit().putString("checklist_items", array.toString()).apply()
    }

    private class MinecraftCoordinateOverlay(
        private val context: Context,
        private val prefs: android.content.SharedPreferences
    ) {
        private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        private val density = context.resources.displayMetrics.density
        private var overlay: LinearLayout? = null
        private fun dp(value: Int): Int = (value * density + 0.5f).toInt()

        fun refresh() {
            val visibleEntries = readEnabledEntries()
            if (!prefs.getBoolean("coordinate_master_on", false) || visibleEntries.isEmpty()) {
                remove(); return
            }
            if (overlay != null) remove()
            val root = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(9), dp(7), dp(9), dp(8))
                background = MinecraftWhiteGlassDrawable(context); elevation = dp(8).toFloat()
            }
            val header = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            }
            header.addView(MinecraftPixelIconView(context, "compass"),
                LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(5) })
            header.addView(TextView(context).apply {
                text = "MINECRAFT  ·  KOORDINAT"; textSize = 8f; letterSpacing = 0.04f
                typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
                setTextColor(Color.rgb(42, 91, 59))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            root.addView(header, LinearLayout.LayoutParams(-1, dp(24)))
            visibleEntries.forEachIndexed { index, item ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(5), dp(5), dp(5), dp(5))
                    background = MinecraftObsidianDrawable(context, true)
                }
                val nameRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                val iconKind = when (item.icon) {
                    "Village" -> "village"; "Stronghold" -> "stronghold"; "Portal" -> "portal"; "Other" -> "chest"; else -> "compass"
                }
                nameRow.addView(MinecraftPixelIconView(context, iconKind), LinearLayout.LayoutParams(dp(17), dp(17)).apply { marginEnd = dp(5) })
                nameRow.addView(TextView(context).apply {
                    text = item.name + "  ·  " + item.dimension
                    textSize = 8f; typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.BOLD)
                    setTextColor(Color.rgb(40, 69, 49)); maxLines = 1
                })
                row.addView(nameRow)
                row.addView(TextView(context).apply {
                    text = "X " + item.x + "     Y " + item.y + "     Z " + item.z
                    textSize = 8f; typeface = android.graphics.Typeface.MONOSPACE
                    setTextColor(Color.rgb(105, 200, 255)); setPadding(0, dp(3), 0, 0)
                })
                root.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                    if (index > 0) topMargin = dp(4)
                })
            }
            val lp = WindowManager.LayoutParams(
                dp(206), WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = prefs.getInt("coordinate_overlay_x", dp(14)).coerceAtLeast(0)
                y = prefs.getInt("coordinate_overlay_y", dp(100)).coerceAtLeast(0)
            }
            root.setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.tag = floatArrayOf(event.rawX, event.rawY, lp.x.toFloat(), lp.y.toFloat()); true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val state = view.tag as? FloatArray ?: return@setOnTouchListener true
                        lp.x = (state[2] + event.rawX - state[0]).roundToInt().coerceAtLeast(0)
                        lp.y = (state[3] + event.rawY - state[1]).roundToInt().coerceAtLeast(0)
                        try { wm.updateViewLayout(view, lp) } catch (_: Exception) { }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        prefs.edit().putInt("coordinate_overlay_x", lp.x)
                            .putInt("coordinate_overlay_y", lp.y).apply(); true
                    }
                    else -> true
                }
            }
            try { wm.addView(root, lp); overlay = root } catch (_: Exception) { overlay = null }
        }

        private data class OverlayEntry(
            val name: String, val x: Int, val y: Int, val z: Int,
            val dimension: String, val icon: String
        )
        private fun readEnabledEntries(): List<OverlayEntry> = runCatching {
            val array = org.json.JSONArray(prefs.getString("coordinate_entries", "[]") ?: "[]")
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    if (!item.optBoolean("enabled", false)) continue
                    add(OverlayEntry(item.optString("name", "Lokasi"), item.optInt("x"),
                        item.optInt("y"), item.optInt("z"), item.optString("dimension", "Overworld"),
                        item.optString("icon", "Compass")))
                }
            }
        }.getOrDefault(emptyList())

        private fun landmarkGlyph(type: String): String = when (type) {
            "Village" -> "⌂"; "Stronghold" -> "◆"; "Portal" -> "◈"; "Other" -> "●"; else -> "⌖"
        }
        fun dispose() = remove()
        private fun remove() {
            val current = overlay ?: return
            try { wm.removeView(current) } catch (_: Exception) { }
            overlay = null
        }
    }
}

/** Dark block-textured surface inspired by obsidian. */
private class MinecraftObsidianDrawable(
    context: Context,
    private val inset: Boolean = false
) : Drawable() {
    private val density = context.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (inset) Color.rgb(238, 248, 232) else Color.rgb(226, 242, 225) }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(112, 163, 111); style = Paint.Style.STROKE; strokeWidth = max(1f, density)
    }
    private val pixels = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        canvas.drawRect(b, fill)
        val step = max(5, (7 * density).roundToInt())
        canvas.save(); canvas.clipRect(b)
        val palette = intArrayOf(Color.argb(58, 83, 145, 83),
            Color.argb(48, 56, 137, 174), Color.argb(42, 180, 132, 62))
        var row = 0
        var y = b.top + if (inset) step / 2 else 0
        while (y < b.bottom) {
            var col = 0
            var x = b.left + if (row % 2 == 0) 0 else step / 2
            while (x < b.right) {
                if ((row * 3 + col) % 4 == 0) {
                    pixels.color = palette[(row + col) % palette.size]
                    canvas.drawRect(x.toFloat(), y.toFloat(),
                        (x + step * 0.72f).coerceAtMost(b.right.toFloat()),
                        (y + step * 0.58f).coerceAtMost(b.bottom.toFloat()), pixels)
                }
                x += step; col++
            }
            y += step; row++
        }
        canvas.restore()
        canvas.drawRect(b.left + 0.5f, b.top + 0.5f, b.right - 0.5f, b.bottom - 0.5f, border)
    }
    override fun setAlpha(alpha: Int) {
        fill.alpha = alpha; border.alpha = alpha; invalidateSelf()
    }
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
        fill.colorFilter = colorFilter; border.colorFilter = colorFilter
        pixels.colorFilter = colorFilter; invalidateSelf()
    }
    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Pixel-art Minecraft item logos, drawn independently of Theme Studio. */
class MinecraftPixelIconView(context: Context, private val kind: String, private val accent: Int = Color.TRANSPARENT) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun block(c: Canvas, x: Int, y: Int, w: Int, h: Int, color: Int) {
        paint.color = color; c.drawRect(x.toFloat(), y.toFloat(), (x+w).toFloat(), (y+h).toFloat(), paint)
    }

    /** Coordinate Recorder artwork uses a 32x32 pixel grid for crisp, recognizable symbols. */
    private fun drawWaypointIcon32(c: Canvas, kind: String) {
        when (kind) {
            "compass" -> {
                block(c, 5, 3, 22, 26, Color.rgb(53, 60, 63))
                block(c, 7, 1, 18, 2, Color.rgb(190, 198, 194))
                block(c, 7, 29, 18, 2, Color.rgb(190, 198, 194))
                block(c, 3, 6, 2, 20, Color.rgb(190, 198, 194))
                block(c, 27, 6, 2, 20, Color.rgb(190, 198, 194))
                block(c, 8, 6, 16, 20, Color.rgb(87, 103, 105))
                block(c, 15, 7, 2, 18, Color.rgb(221, 224, 207))
                block(c, 9, 15, 14, 2, Color.rgb(221, 224, 207))
                block(c, 15, 7, 3, 11, Color.rgb(220, 54, 49))
                block(c, 13, 17, 4, 8, Color.rgb(74, 184, 202))
                block(c, 14, 14, 4, 4, Color.rgb(243, 217, 125))
            }
            "village" -> {
                block(c, 2, 25, 28, 5, Color.rgb(73, 139, 54))
                block(c, 4, 27, 7, 2, Color.rgb(106, 172, 61))
                block(c, 18, 26, 9, 2, Color.rgb(54, 112, 45))
                block(c, 8, 13, 17, 13, Color.rgb(179, 126, 73))
                block(c, 6, 11, 21, 4, Color.rgb(135, 62, 47))
                block(c, 9, 7, 15, 5, Color.rgb(159, 73, 48))
                block(c, 12, 3, 9, 5, Color.rgb(177, 84, 49))
                block(c, 14, 18, 5, 8, Color.rgb(83, 52, 39))
                block(c, 10, 15, 4, 4, Color.rgb(113, 179, 196))
                block(c, 21, 15, 3, 4, Color.rgb(113, 179, 196))
                block(c, 8, 26, 18, 2, Color.rgb(89, 65, 43))
            }
            "stronghold" -> {
                block(c, 3, 4, 26, 25, Color.rgb(103, 111, 104))
                block(c, 5, 6, 5, 21, Color.rgb(147, 153, 140))
                block(c, 22, 6, 5, 21, Color.rgb(147, 153, 140))
                block(c, 10, 8, 12, 4, Color.rgb(128, 137, 124))
                block(c, 11, 12, 10, 3, Color.rgb(65, 74, 68))
                block(c, 12, 15, 8, 12, Color.rgb(40, 49, 48))
                block(c, 14, 17, 4, 7, Color.rgb(80, 105, 85))
                block(c, 2, 3, 28, 3, Color.rgb(164, 169, 152))
                block(c, 7, 10, 3, 3, Color.rgb(191, 194, 174))
                block(c, 22, 17, 4, 3, Color.rgb(187, 190, 172))
            }
            "portal" -> {
                block(c, 3, 2, 7, 28, Color.rgb(35, 27, 54))
                block(c, 22, 2, 7, 28, Color.rgb(35, 27, 54))
                block(c, 8, 2, 16, 5, Color.rgb(46, 34, 69))
                block(c, 8, 25, 16, 5, Color.rgb(46, 34, 69))
                block(c, 10, 7, 12, 18, Color.rgb(111, 47, 153))
                block(c, 12, 8, 8, 16, Color.rgb(148, 70, 190))
                block(c, 14, 10, 4, 12, Color.rgb(191, 120, 210))
                block(c, 4, 4, 4, 4, Color.rgb(102, 80, 143))
                block(c, 24, 23, 3, 4, Color.rgb(102, 80, 143))
            }
            else -> {
                block(c, 3, 9, 26, 18, Color.rgb(119, 73, 36))
                block(c, 4, 11, 24, 13, Color.rgb(168, 105, 49))
                block(c, 3, 7, 26, 5, Color.rgb(197, 137, 64))
                block(c, 5, 5, 22, 3, Color.rgb(222, 165, 82))
                block(c, 3, 23, 26, 4, Color.rgb(99, 57, 31))
                block(c, 14, 9, 4, 18, Color.rgb(117, 72, 36))
                block(c, 13, 13, 6, 6, Color.rgb(243, 204, 89))
                block(c, 14, 14, 4, 4, Color.rgb(255, 225, 124))
                block(c, 5, 12, 2, 10, Color.rgb(205, 143, 68))
                block(c, 25, 12, 2, 10, Color.rgb(205, 143, 68))
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val normalizedKind = kind.lowercase(Locale.ROOT)
        val side=min(width,height)*.9f
        if (normalizedKind in setOf("compass", "village", "stronghold", "portal", "chest")) {
            canvas.save()
            canvas.translate((width-side)/2f,(height-side)/2f)
            canvas.scale(side/32f,side/32f)
            drawWaypointIcon32(canvas, normalizedKind)
            canvas.restore()
            return
        }
        canvas.save(); canvas.translate((width-side)/2f,(height-side)/2f); canvas.scale(side/16f,side/16f)
        when(normalizedKind) {
            "minecraft" -> {
                // Isometric grass block modeled after Minecraft's in-game block texture.
                val topFace = Path().apply {
                    moveTo(8f, 1f); lineTo(15f, 5f); lineTo(8f, 9f); lineTo(1f, 5f); close()
                }
                val leftFace = Path().apply {
                    moveTo(1f, 5f); lineTo(8f, 9f); lineTo(8f, 16f); lineTo(1f, 12f); close()
                }
                val rightFace = Path().apply {
                    moveTo(8f, 9f); lineTo(15f, 5f); lineTo(15f, 12f); lineTo(8f, 16f); close()
                }
                paint.color = Color.rgb(91, 59, 43); canvas.drawPath(leftFace, paint)
                paint.color = Color.rgb(127, 82, 52); canvas.drawPath(rightFace, paint)
                paint.color = Color.rgb(63, 143, 53); canvas.drawPath(topFace, paint)
                paint.color = Color.rgb(106, 184, 66)
                block(canvas, 4, 3, 3, 1, paint.color); block(canvas, 9, 5, 2, 1, paint.color)
                paint.color = Color.rgb(122, 194, 73)
                block(canvas, 3, 4, 2, 1, paint.color); block(canvas, 8, 2, 2, 1, paint.color)
                paint.color = Color.rgb(48, 111, 43)
                block(canvas, 2, 5, 2, 1, paint.color); block(canvas, 11, 5, 2, 1, paint.color)
                paint.color = Color.rgb(75, 48, 36)
                block(canvas, 3, 8, 2, 1, paint.color); block(canvas, 5, 10, 2, 2, paint.color)
                paint.color = Color.rgb(156, 104, 63)
                block(canvas, 10, 10, 2, 1, paint.color); block(canvas, 9, 12, 2, 1, paint.color)
                paint.color = Color.rgb(78, 50, 37)
                block(canvas, 11, 7, 1, 2, paint.color); block(canvas, 3, 11, 2, 1, paint.color)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = .55f
                paint.color = Color.rgb(37, 54, 39)
                canvas.drawPath(topFace, paint); canvas.drawPath(leftFace, paint); canvas.drawPath(rightFace, paint)
                paint.style = Paint.Style.FILL
            }
            "compass" -> {
                block(canvas,2,2,12,12,Color.rgb(61,65,67)); block(canvas,3,1,10,1,Color.LTGRAY)
                block(canvas,3,14,10,1,Color.LTGRAY); block(canvas,1,3,1,10,Color.LTGRAY); block(canvas,14,3,1,10,Color.LTGRAY)
                block(canvas,7,3,2,10,Color.rgb(154,154,155)); block(canvas,7,3,2,5,Color.rgb(231,49,52))
            }
            "obsidian","stronghold" -> {
                block(canvas,1,2,14,12,if(kind=="obsidian") Color.rgb(27,20,48) else Color.rgb(115,116,106))
                val a=if(kind=="obsidian") Color.rgb(91,62,134) else Color.rgb(153,153,141)
                block(canvas,3,3,3,2,a); block(canvas,9,4,4,2,a); block(canvas,7,7,2,3,a)
            }
            "potion" -> {
                block(canvas,6,1,4,2,Color.rgb(130,82,45)); block(canvas,6,3,4,2,Color.rgb(195,226,235))
                block(canvas,4,5,8,2,Color.rgb(180,222,235)); block(canvas,3,7,10,6,if(accent==Color.TRANSPARENT) Color.rgb(92,163,206) else accent)
                block(canvas,5,8,2,2,Color.WHITE); block(canvas,4,13,8,1,Color.rgb(120,170,184))
            }
            "checklist" -> {
                block(canvas,3,1,10,14,Color.rgb(221,191,117)); block(canvas,5,3,6,1,Color.rgb(128,89,45))
                block(canvas,4,6,2,2,Color.rgb(67,151,76)); block(canvas,6,7,2,2,Color.rgb(67,151,76))
            }
            "village" -> { block(canvas,2,7,12,7,Color.rgb(174,122,73)); block(canvas,1,5,14,3,Color.rgb(145,72,48)); block(canvas,4,2,8,4,Color.rgb(177,91,49)) }
            "portal" -> { block(canvas,2,1,3,14,Color.rgb(40,28,56)); block(canvas,11,1,3,14,Color.rgb(40,28,56)); block(canvas,5,4,6,8,Color.rgb(129,58,177)) }
            "overworld" -> { block(canvas,1,2,14,12,Color.rgb(119,90,58)); block(canvas,1,2,14,5,Color.rgb(75,159,58)); block(canvas,2,4,5,2,Color.rgb(119,191,66)) }
            "nether" -> { block(canvas,1,2,14,12,Color.rgb(94,36,35)); block(canvas,2,4,5,3,Color.rgb(143,57,46)); block(canvas,9,8,5,3,Color.rgb(65,48,45)); block(canvas,6,5,3,3,Color.rgb(199,82,43)) }
            "the_end" -> { block(canvas,1,2,14,12,Color.rgb(204,204,143)); block(canvas,2,4,5,3,Color.rgb(225,220,162)); block(canvas,9,8,5,3,Color.rgb(168,160,116)); block(canvas,6,5,4,3,Color.rgb(145,86,168)) }
            "chest" -> { block(canvas,2,4,12,9,Color.rgb(159,103,48)); block(canvas,2,4,12,3,Color.rgb(191,132,62)); block(canvas,7,5,2,8,Color.rgb(239,206,87)) }

            "nether_wart" -> { block(canvas,3,8,10,6,Color.rgb(147,49,43)); block(canvas,5,4,2,5,Color.rgb(170,58,53)); block(canvas,9,3,2,6,Color.rgb(194,75,59)) }
            "sugar" -> { block(canvas,4,3,8,10,Color.rgb(245,244,224)); block(canvas,5,4,6,8,Color.WHITE) }
            "rabbit_foot" -> { block(canvas,5,3,6,9,Color.rgb(191,133,95)); block(canvas,4,5,3,5,Color.rgb(219,176,135)); block(canvas,9,5,3,5,Color.rgb(219,176,135)) }
            "blaze_powder" -> { block(canvas,5,4,6,8,Color.rgb(239,166,45)); block(canvas,7,2,2,3,Color.rgb(255,215,68)); block(canvas,3,8,3,3,Color.rgb(206,86,34)) }
            "melon" -> { block(canvas,3,4,10,9,Color.rgb(229,185,70)); block(canvas,5,6,2,2,Color.rgb(255,238,147)); block(canvas,9,9,2,2,Color.rgb(255,238,147)) }
            "spider_eye" -> { block(canvas,3,5,10,7,Color.rgb(171,48,45)); block(canvas,5,6,5,5,Color.rgb(239,77,68)); block(canvas,7,7,2,2,Color.WHITE) }
            "ghast_tear" -> { block(canvas,5,2,6,10,Color.rgb(220,232,228)); block(canvas,6,12,4,2,Color.rgb(171,197,202)); block(canvas,7,5,2,3,Color.WHITE) }
            "magma_cream" -> { block(canvas,3,5,10,7,Color.rgb(227,111,37)); block(canvas,5,3,6,10,Color.rgb(247,180,54)); block(canvas,6,7,4,3,Color.rgb(249,223,123)) }
            "pufferfish" -> { block(canvas,3,5,10,7,Color.rgb(230,184,61)); block(canvas,6,4,4,2,Color.rgb(247,214,107)); block(canvas,7,7,2,2,Color.BLACK) }
            "golden_carrot" -> { block(canvas,4,4,8,9,Color.rgb(237,158,36)); block(canvas,5,2,2,3,Color.rgb(74,147,60)); block(canvas,9,3,2,3,Color.rgb(85,163,69)) }
            "phantom_membrane" -> { block(canvas,3,4,10,8,Color.rgb(119,161,174)); block(canvas,5,2,6,3,Color.rgb(163,197,207)); block(canvas,5,11,6,2,Color.rgb(90,132,149)) }
            "turtle_shell" -> { block(canvas,3,4,10,8,Color.rgb(61,133,72)); block(canvas,5,2,6,3,Color.rgb(100,173,83)); block(canvas,6,7,4,3,Color.rgb(37,99,57)) }
            "stone" -> { block(canvas,2,3,12,10,Color.rgb(135,139,135)); block(canvas,4,4,4,3,Color.rgb(171,174,169)); block(canvas,8,9,4,2,Color.rgb(101,105,102)) }
            "slime" -> {
                // Classic Minecraft slime face: translucent-looking lime body and dark face pixels.
                block(canvas,3,3,10,10,Color.rgb(91,174,63))
                block(canvas,4,2,8,1,Color.rgb(147,220,91))
                block(canvas,2,5,1,6,Color.rgb(124,204,75))
                block(canvas,13,5,1,6,Color.rgb(124,204,75))
                block(canvas,5,5,2,2,Color.rgb(33,76,42))
                block(canvas,9,5,2,2,Color.rgb(33,76,42))
                block(canvas,6,9,4,1,Color.rgb(38,91,46))
                block(canvas,5,11,6,1,Color.rgb(45,112,50))
                block(canvas,4,4,2,1,Color.rgb(191,241,130))
                block(canvas,10,10,2,2,Color.rgb(74,153,55))
            }
            "brewing_slot_top" -> {
                block(canvas,3,2,10,2,Color.rgb(130,147,130))
                block(canvas,2,4,12,7,Color.rgb(61,91,68))
                block(canvas,4,5,8,5,Color.rgb(25,46,33))
                block(canvas,7,6,2,3,Color.rgb(165,221,116))
                block(canvas,6,12,4,2,Color.rgb(107,187,75))
                block(canvas,7,14,2,1,Color.rgb(107,187,75))
            }
            "brewing_slot_bottle" -> {
                block(canvas,3,2,10,3,Color.rgb(130,147,130))
                block(canvas,4,5,8,2,Color.rgb(72,112,82))
                block(canvas,4,7,3,6,Color.rgb(105,191,210))
                block(canvas,9,7,3,6,Color.rgb(105,191,210))
                block(canvas,5,6,1,2,Color.WHITE)
                block(canvas,10,6,1,2,Color.WHITE)
                block(canvas,5,13,2,1,Color.rgb(66,144,168))
                block(canvas,10,13,2,1,Color.rgb(66,144,168))
            }
            "brewing_slot_fuel" -> {
                block(canvas,3,3,10,9,Color.rgb(82,103,83))
                block(canvas,5,5,6,5,Color.rgb(36,54,40))
                block(canvas,7,4,2,3,Color.rgb(255,191,57))
                block(canvas,6,7,4,5,Color.rgb(236,118,40))
                block(canvas,4,11,8,2,Color.rgb(122,71,45))
            }
            "cobweb" -> { for (i in 3..13 step 3) { block(canvas,i,2,1,12,Color.rgb(221,229,222)); block(canvas,2,i,12,1,Color.rgb(221,229,222)) } }
            "breeze_rod" -> { block(canvas,7,2,3,12,Color.rgb(104,205,214)); block(canvas,5,5,2,2,Color.rgb(202,245,235)); block(canvas,10,9,2,2,Color.rgb(202,245,235)) }
            "ice_ball" -> { block(canvas,4,3,8,10,Color.rgb(132,204,235)); block(canvas,6,4,4,3,Color.rgb(221,248,255)); block(canvas,6,10,4,2,Color.rgb(79,162,205)) }
            "redstone" -> { block(canvas,4,4,8,8,Color.rgb(189,48,43)); block(canvas,6,2,4,3,Color.rgb(230,74,57)) }
            "glowstone" -> { block(canvas,3,3,10,10,Color.rgb(232,191,73)); block(canvas,5,5,6,6,Color.rgb(255,230,134)) }
            "gunpowder" -> { block(canvas,4,4,8,8,Color.rgb(112,113,106)); block(canvas,6,6,4,4,Color.rgb(176,178,166)) }
            "dragon_breath" -> { block(canvas,4,3,8,10,Color.rgb(184,95,201)); block(canvas,6,5,4,6,Color.rgb(225,156,233)) }
            else -> { block(canvas,4,2,8,12,if(accent==Color.TRANSPARENT) Color.rgb(94,151,97) else accent); block(canvas,5,3,6,2,Color.rgb(226,242,222)) }
        }
        canvas.restore()
    }
}
private class MinecraftWhiteGlassDrawable(context: Context) : Drawable() {
    private val density=context.resources.displayMetrics.density
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(canvas: Canvas) {
        val r=bounds
        paint.color=Color.argb(214,250,255,252)
        canvas.drawRoundRect(r.left.toFloat(),r.top.toFloat(),r.right.toFloat(),r.bottom.toFloat(),10*density,10*density,paint)
        paint.color=Color.argb(190,255,255,255); paint.style=Paint.Style.STROKE; paint.strokeWidth=max(1f,density)
        canvas.drawRoundRect(r.left+.5f,r.top+.5f,r.right-.5f,r.bottom-.5f,10*density,10*density,paint); paint.style=Paint.Style.FILL
    }
    override fun setAlpha(alpha: Int) { paint.alpha=alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter=colorFilter; invalidateSelf() }
    @Suppress("DEPRECATION") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
