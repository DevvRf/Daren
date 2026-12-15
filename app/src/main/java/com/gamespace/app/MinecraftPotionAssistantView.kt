package com.gamespace.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Beginner-focused, Indonesian-only brewing guide for Minecraft Bedrock.
 * Item artwork is rendered as compact pixel icons, so no network or external image
 * request is needed while the player is using the module.
 */
class MinecraftPotionAssistantView(
    context: Context,
    private val onBack: () -> Unit
) : LinearLayout(context) {

    private data class Recipe(
        val id: String,
        val name: String,
        val english: String,
        val effect: String,
        val ingredient: String,
        val source: String,
        val category: String,
        val route: String = "NORMAL",
        val duration: String = "Bervariasi",
        val redstone: Boolean = true,
        val glowstone: Boolean = false,
        val note: String = ""
    )

    private val ink = Color.rgb(37, 62, 43)
    private val green = Color.rgb(55, 135, 69)
    private val muted = Color.rgb(91, 119, 96)
    private val recipes = listOf(
        Recipe("swiftness", "Ramuan Kecepatan", "Potion of Swiftness", "Meningkatkan kecepatan berjalan dan berlari.", "Gula", "Buat dari tebu. Tebu tumbuh di tepi air.", "Positif", duration = "3 menit", redstone = true, glowstone = true),
        Recipe("leaping", "Ramuan Lompatan", "Potion of Leaping", "Meningkatkan tinggi lompatan dan mengurangi sebagian kerusakan jatuh.", "Kaki Kelinci", "Dijatuhkan kelinci.", "Positif", duration = "3 menit", redstone = true, glowstone = true),
        Recipe("strength", "Ramuan Kekuatan", "Potion of Strength", "Meningkatkan kerusakan serangan jarak dekat.", "Bubuk Blaze", "Dibuat dari Batang Blaze yang dijatuhkan Blaze di Benteng Nether.", "Positif", duration = "3 menit", redstone = true, glowstone = true),
        Recipe("healing", "Ramuan Pemulihan", "Potion of Healing", "Memulihkan kesehatan secara langsung.", "Irisan Semangka Berkilau", "Buat dari satu irisan semangka dan 8 bongkahan emas.", "Positif", duration = "Seketika", redstone = false, glowstone = true),
        Recipe("harming", "Ramuan Kerusakan", "Potion of Harming", "Memberikan kerusakan secara langsung.", "Mata Laba-laba Fermentasi", "Buat dari mata laba-laba, gula, dan jamur cokelat.", "Negatif", route = "HARMING", duration = "Seketika", redstone = false, glowstone = true, note = "Ramuan Kerusakan dibuat dengan mengubah Ramuan Pemulihan atau Ramuan Racun memakai Mata Laba-laba Fermentasi."),
        Recipe("poison", "Ramuan Racun", "Potion of Poison", "Memberikan racun secara bertahap.", "Mata Laba-laba", "Dijatuhkan laba-laba dan laba-laba gua.", "Negatif", duration = "45 detik", redstone = true, glowstone = true),
        Recipe("regeneration", "Ramuan Regenerasi", "Potion of Regeneration", "Memulihkan kesehatan secara bertahap.", "Air Mata Ghast", "Dijatuhkan Ghast di Nether.", "Positif", duration = "45 detik", redstone = true, glowstone = true),
        Recipe("fire_resistance", "Ramuan Tahan Api", "Potion of Fire Resistance", "Memberi ketahanan terhadap api dan lava.", "Krim Magma", "Dijatuhkan Kubus Magma atau dibuat dari bola slime dan Bubuk Blaze.", "Positif", duration = "3 menit", redstone = true),
        Recipe("water_breathing", "Ramuan Pernapasan Air", "Potion of Water Breathing", "Memungkinkan pemain bernapas di bawah air.", "Ikan Buntal", "Diperoleh dengan memancing atau menangkap ikan buntal di air.", "Positif", duration = "3 menit", redstone = true),
        Recipe("night_vision", "Ramuan Penglihatan Malam", "Potion of Night Vision", "Membuat area gelap terlihat terang.", "Wortel Emas", "Buat dari satu wortel dan 8 bongkahan emas.", "Positif", duration = "3 menit", redstone = true),
        Recipe("invisibility", "Ramuan Tak Terlihat", "Potion of Invisibility", "Membuat tubuh pemain tidak terlihat oleh sebagian besar mob.", "Mata Laba-laba Fermentasi", "Buat dari mata laba-laba, gula, dan jamur cokelat.", "Positif", route = "INVISIBILITY", duration = "3 menit", redstone = true, note = "Ubah Ramuan Penglihatan Malam dengan Mata Laba-laba Fermentasi. Armor dan benda yang dipegang masih dapat terlihat."),
        Recipe("slow_falling", "Ramuan Jatuh Lambat", "Potion of Slow Falling", "Memperlambat jatuh dan mencegah kerusakan jatuh.", "Selaput Phantom", "Dijatuhkan Phantom.", "Positif", duration = "1 menit 30 detik", redstone = true),
        Recipe("turtle_master", "Ramuan Master Penyu", "Potion of the Turtle Master", "Mengurangi kecepatan gerak, tetapi meningkatkan ketahanan terhadap kerusakan.", "Cangkang Penyu", "Buat dari 5 sisik penyu yang didapat saat bayi penyu tumbuh dewasa.", "Campuran", duration = "20 detik", redstone = true, glowstone = true),
        Recipe("weakness", "Ramuan Kelemahan", "Potion of Weakness", "Mengurangi kerusakan serangan jarak dekat.", "Mata Laba-laba Fermentasi", "Buat dari mata laba-laba, gula, dan jamur cokelat.", "Negatif", route = "WEAKNESS", duration = "1 menit 30 detik", redstone = true, note = "Resep khusus Bedrock: masukkan Mata Laba-laba Fermentasi langsung ke Botol Air. Tidak perlu Kutil Nether."),
        Recipe("slowness", "Ramuan Kelambatan", "Potion of Slowness", "Mengurangi kecepatan gerak.", "Mata Laba-laba Fermentasi", "Buat dari mata laba-laba, gula, dan jamur cokelat.", "Negatif", route = "SLOWNESS", duration = "1 menit 30 detik", redstone = true, glowstone = true, note = "Ubah Ramuan Kecepatan atau Ramuan Lompatan dengan Mata Laba-laba Fermentasi."),
        Recipe("infestation", "Ramuan Infestasi", "Potion of Infestation", "Target dapat memunculkan ikan perak saat menerima kerusakan.", "Batu", "Gunakan Batu biasa. Dapat diperoleh dengan Silk Touch atau dengan melebur Cobblestone.", "Khusus", duration = "3 menit", redstone = true, note = "Ramuan tambahan dari pembaruan 1.21. Pastikan versi Bedrock mendukungnya."),
        Recipe("oozing", "Ramuan Berlendir", "Potion of Oozing", "Memunculkan slime saat target yang terkena efek mati.", "Blok Slime", "Buat dari 9 bola slime. Bola slime dijatuhkan slime.", "Khusus", duration = "3 menit", redstone = true, note = "Ramuan tambahan dari pembaruan 1.21. Pastikan versi Bedrock mendukungnya."),
        Recipe("weaving", "Ramuan Jaring", "Potion of Weaving", "Memunculkan jaring laba-laba saat target yang terkena efek mati.", "Jaring Laba-laba", "Dapat ditemukan di lorong tambang terbengkalai dan beberapa struktur.", "Khusus", duration = "3 menit", redstone = true, note = "Ramuan tambahan dari pembaruan 1.21. Pastikan versi Bedrock mendukungnya."),
        Recipe("wind_charged", "Ramuan Muatan Angin", "Potion of Wind Charging", "Memunculkan ledakan angin saat target yang terkena efek mati.", "Batang Breeze", "Dijatuhkan Breeze di Ruang Percobaan.", "Khusus", duration = "3 menit", redstone = true, note = "Ramuan tambahan dari pembaruan 1.21. Pastikan versi Bedrock mendukungnya."),
        Recipe("freezing", "Ramuan Pembekuan", "Potion of Freezing", "Memberikan efek membeku seperti saat berada di Salju Bubuk.", "Bola Es", "Dijatuhkan Frostbite, varian zombie yang ditemukan di area bersalju.", "Khusus", duration = "45 detik", redstone = true, note = "Khusus Minecraft Bedrock 26.70 atau lebih baru.")
    )

    private var category = "Semua"
    private var activePreset = "Bebas"
    private val favoriteIds = linkedSetOf<String>()
    private val presetRecipes = mapOf(
        "Nether" to setOf("fire_resistance", "strength", "healing", "slow_falling"),
        "Eksplorasi" to setOf("night_vision", "swiftness", "healing", "slow_falling"),
        "Bawah Air" to setOf("water_breathing", "night_vision", "swiftness"),
        "Tempur" to setOf("strength", "swiftness", "healing", "regeneration", "turtle_master")
    )
    private val favoritePrefs by lazy {
        context.getSharedPreferences("cubereactor_potion_assistant", Context.MODE_PRIVATE)
    }
    private lateinit var resultList: LinearLayout
    private lateinit var searchInput: EditText

    init {
        orientation = VERTICAL
        setPadding(dp(3), dp(4), dp(3), dp(12))
        background = blockSurface()
        favoritePrefs.getStringSet("favorite_recipe_ids", emptySet())?.let { favoriteIds.addAll(it) }
        renderLibrary()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + .5f).toInt()

    private fun text(value: String, size: Float = 9f, color: Int = muted, bold: Boolean = false): TextView =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.create("monospace", Typeface.BOLD)
            includeFontPadding = false
        }

    private fun panel(fill: Int = Color.rgb(247, 252, 241), stroke: Int = Color.rgb(150, 184, 135)): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }

    private fun buttonSurface(): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.rgb(82, 166, 78), Color.rgb(43, 125, 65))).apply {
            cornerRadius = dp(8).toFloat()
            setStroke(dp(1), Color.rgb(35, 101, 50))
        }

    private fun sectionName(value: String) {
        addView(text(value.uppercase(), 8f, Color.rgb(53, 124, 69), true).apply {
            letterSpacing = .08f
            setPadding(dp(3), dp(9), dp(3), dp(5))
        })
    }

    private fun button(value: String, action: () -> Unit): TextView =
        text(value, 9f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(11), dp(10), dp(11), dp(10))
            background = buttonSurface()
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    private fun renderLibrary() {
        removeAllViews()
        category = "Semua"
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(8), dp(8), dp(8))
            background = panel(Color.rgb(239, 249, 229), Color.rgb(119, 173, 108))
        }
        header.addView(button("‹") { onBack() }, LayoutParams(dp(38), dp(36)))
        header.addView(MinecraftPixelIconView(context, "potion"), LayoutParams(dp(43), dp(43)).apply {
            marginStart = dp(8); marginEnd = dp(8)
        })
        header.addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(text("ASISTEN RAMUAN", 11f, ink, true))
            addView(text("PANDUAN KHUSUS BEDROCK", 7f).apply { setPadding(0, dp(4), 0, 0) })
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(header, LayoutParams(-1, -2).apply { bottomMargin = dp(7) })

        val intro = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(10), dp(9), dp(10), dp(9))
            background = panel(Color.rgb(227, 244, 225), Color.rgb(126, 180, 120))
            addView(text("Belum tahu cara membuat ramuan?", 9f, ink, true))
            addView(text("Pilih satu ramuan. Panduan akan menunjukkan bahan, tempat mencarinya, slot yang harus diisi, dan urutan peracikan.", 8f, muted)
                .apply { setPadding(0, dp(4), 0, 0) })
        }
        addView(intro, LayoutParams(-1, -2).apply { bottomMargin = dp(7) })

        searchInput = EditText(context).apply {
            hint = "Cari nama ramuan atau bahan..."
            textSize = 12f
            setTextColor(ink)
            setHintTextColor(Color.rgb(124, 146, 126))
            isSingleLine = true
            setPadding(dp(11), dp(4), dp(11), dp(4))
            background = panel(Color.rgb(253, 255, 249), Color.rgb(142, 180, 127))
        }
        addView(searchInput, LayoutParams(-1, dp(43)).apply { bottomMargin = dp(7) })

        val presetScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val presetRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        presetScroll.addView(presetRow)
        addView(presetScroll, LayoutParams(-1, dp(37)).apply { bottomMargin = dp(5) })

        val categoryScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val categoryRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        categoryScroll.addView(categoryRow)
        addView(categoryScroll, LayoutParams(-1, dp(37)).apply { bottomMargin = dp(6) })
        val landscapeLibrary = resources.configuration.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE
        resultList = LinearLayout(context).apply {
            orientation = if (landscapeLibrary) HORIZONTAL else VERTICAL
        }
        addView(resultList, LayoutParams(-1, -2))

        var redrawResults: (() -> Unit)? = null
        fun renderPresets() {
            presetRow.removeAllViews()
            (listOf("Bebas") + presetRecipes.keys.toList()).forEach { value ->
                val selected = value == activePreset
                val chip = text(value, 7.8f, if (selected) Color.WHITE else ink, true).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(7), dp(10), dp(7))
                    background = panel(
                        if (selected) Color.rgb(59, 117, 75) else Color.rgb(239, 247, 232),
                        if (selected) Color.rgb(39, 93, 54) else Color.rgb(158, 186, 143)
                    )
                    setOnClickListener {
                        activePreset = value
                        renderPresets()
                        redrawResults?.invoke()
                    }
                }
                presetRow.addView(chip, LayoutParams(-2, dp(32)).apply { marginEnd = dp(5) })
            }
        }

        fun renderCategories() {
            categoryRow.removeAllViews()
            listOf("Semua", "Favorit", "Positif", "Negatif", "Campuran", "Khusus").forEach { value ->
                val selected = value == category
                val chip = text(value, 8f, if (selected) Color.WHITE else ink, true).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(11), dp(7), dp(11), dp(7))
                    background = panel(
                        if (selected) Color.rgb(69, 148, 76) else Color.rgb(244, 250, 237),
                        if (selected) Color.rgb(42, 111, 56) else Color.rgb(160, 188, 143)
                    )
                    setOnClickListener {
                        category = value
                        renderCategories()
                        redrawResults?.invoke()
                    }
                }
                categoryRow.addView(chip, LayoutParams(-2, dp(33)).apply { marginEnd = dp(5) })
            }
        }

        fun renderResults() {
            resultList.removeAllViews()
            val landscape = resources.configuration.orientation ==
                android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val columns = if (landscape) {
                listOf(
                    LinearLayout(context).apply { orientation = VERTICAL },
                    LinearLayout(context).apply { orientation = VERTICAL }
                )
            } else listOf(resultList)
            if (landscape) {
                columns.forEach { column ->
                    resultList.addView(column, LayoutParams(0, -2, 1f).apply {
                        marginEnd = dp(5)
                    })
                }
            }
            val query = searchInput.text.toString().trim()
            val visible = recipes.filter { recipe ->
                val categoryMatch = when (category) {
                    "Semua" -> true
                    "Favorit" -> favoriteIds.contains(recipe.id)
                    else -> recipe.category == category
                }
                val presetMatch = activePreset == "Bebas" ||
                    recipe.id in presetRecipes[activePreset].orEmpty()
                categoryMatch && presetMatch &&
                    (query.isBlank() || recipe.name.contains(query, true) ||
                        recipe.english.contains(query, true) || recipe.ingredient.contains(query, true))
            }
            visible.forEachIndexed { index, recipe ->
                val targetColumn = columns[index % columns.size]
                val row = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(8), dp(7), dp(8), dp(7))
                    background = panel()
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { renderDetail(recipe) }
                }
                row.addView(MinecraftPixelIconView(context, "potion", potionColor(recipe.id)),
                    LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(8) })
                row.addView(LinearLayout(context).apply {
                    orientation = VERTICAL
                    addView(text(recipe.name, 9f, ink, true))
                    addView(text(recipe.english + " · " + recipe.category, 7f, muted).apply { setPadding(0, dp(3), 0, 0) })
                    addView(text(recipe.effect, 7.5f, muted).apply { setPadding(0, dp(3), 0, 0); maxLines = 2 })
                }, LayoutParams(0, -2, 1f))
                row.addView(text(
                    if (favoriteIds.contains(recipe.id)) "★" else "☆",
                    17f, if (favoriteIds.contains(recipe.id)) Color.rgb(194, 142, 49) else muted, true
                ).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(5), 0, dp(5), 0)
                    contentDescription = if (favoriteIds.contains(recipe.id)) "Hapus dari favorit" else "Simpan ke favorit"
                    isClickable = true
                    setOnClickListener {
                        toggleFavorite(recipe.id)
                        renderResults()
                    }
                })
                row.addView(text("›", 19f, green, true))
                targetColumn.addView(row, LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
            }
            if (visible.isEmpty()) columns.first().addView(text("Ramuan tidak ditemukan. Coba nama atau bahan lain.", 8f).apply {
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(18), dp(10), dp(18))
                background = panel()
            })
            if (category == "Semua" || category == "Khusus") {
                val decay = text("RAMUAN PEMBUSUKAN · TIDAK DAPAT DIRACIK", 7.5f, Color.rgb(125, 83, 34), true).apply {
                    setPadding(dp(9), dp(9), dp(9), dp(9))
                    background = panel(Color.rgb(255, 247, 220), Color.rgb(213, 176, 103))
                    setOnClickListener {
                        android.app.AlertDialog.Builder(context)
                            .setTitle("Ramuan Pembusukan")
                            .setMessage("Ramuan Pembusukan (Potion of Decay) tidak dibuat melalui Tempat Peracikan. Ini adalah ramuan khusus Bedrock yang hanya tersedia melalui cara khusus atau mode Kreatif.")
                            .setPositiveButton("MENGERTI", null)
                            .show()
                    }
                }
                columns.first().addView(decay, LayoutParams(-1, -2).apply { topMargin = dp(5) })
            }
            columns.first().addView(text("Ramuan khusus memerlukan versi Bedrock yang mendukung resepnya.", 7f, muted)
                .apply { setPadding(dp(4), dp(7), dp(4), dp(2)) })
        }

        redrawResults = { renderResults() }
        renderPresets()
        renderCategories()
        renderResults()
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { renderResults() }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun toggleFavorite(id: String) {
        if (!favoriteIds.add(id)) favoriteIds.remove(id)
        favoritePrefs.edit().putStringSet("favorite_recipe_ids", favoriteIds.toSet()).apply()
    }

    private fun potionColor(id: String): Int = when (id) {
        "healing" -> Color.rgb(231, 77, 95)
        "poison", "harming" -> Color.rgb(113, 177, 69)
        "swiftness", "leaping" -> Color.rgb(235, 181, 50)
        "fire_resistance" -> Color.rgb(239, 108, 37)
        "water_breathing", "freezing" -> Color.rgb(54, 154, 214)
        "night_vision", "invisibility" -> Color.rgb(119, 101, 189)
        "regeneration" -> Color.rgb(222, 89, 144)
        "strength", "turtle_master" -> Color.rgb(160, 88, 62)
        else -> Color.rgb(83, 151, 183)
    }

    private fun section(value: String) {
        addView(text(value.uppercase(), 8f, Color.rgb(53, 124, 69), true).apply {
            letterSpacing = .08f
            setPadding(dp(3), dp(9), dp(3), dp(5))
        })
    }

    private fun renderDetail(recipe: Recipe) {
        removeAllViews()
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = panel(Color.rgb(239, 249, 229), Color.rgb(119, 173, 108))
        }
        header.addView(button("‹ KEMBALI") { renderLibrary() }, LayoutParams(dp(94), dp(36)))
        header.addView(text(recipe.name, 10f, ink, true).apply {
            maxLines = 2
            setPadding(dp(8), 0, 0, 0)
        }, LayoutParams(0, -2, 1f))
        header.addView(button(if (favoriteIds.contains(recipe.id)) "★" else "☆") {
            toggleFavorite(recipe.id)
            renderDetail(recipe)
        }, LayoutParams(dp(38), dp(36)))
        addView(header, LayoutParams(-1, -2).apply { bottomMargin = dp(7) })

        val hero = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(9), dp(10), dp(9))
            background = panel(Color.rgb(232, 246, 228), Color.rgb(129, 178, 115))
        }
        hero.addView(MinecraftPixelIconView(context, "potion", potionColor(recipe.id)),
            LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(9) })
        hero.addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(text(recipe.english, 7f, muted))
            addView(text(recipe.effect, 8.5f, ink, true).apply { setPadding(0, dp(4), 0, 0) })
            addView(text("Durasi dasar: " + recipe.duration, 7.5f, green).apply { setPadding(0, dp(5), 0, 0) })
        }, LayoutParams(0, -2, 1f))
        addView(hero, LayoutParams(-1, -2).apply { bottomMargin = dp(6) })

        if (recipe.note.isNotBlank()) {
            addView(text(recipe.note, 8f, Color.rgb(112, 78, 30)).apply {
                setPadding(dp(9), dp(8), dp(9), dp(8))
                background = panel(Color.rgb(255, 247, 220), Color.rgb(213, 176, 103))
            }, LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        }

        section("Bahan dan tempat mendapatkannya")
        val ingredients = ingredientList(recipe)
        ingredients.forEach { (name, where) ->
            val (slotName, slotIcon) = ingredientSlot(name)
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(7), dp(8), dp(7))
                background = panel()
                addView(MinecraftPixelIconView(context, iconFor(name)),
                    LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(9) })
                addView(LinearLayout(context).apply {
                    orientation = VERTICAL
                    addView(text(name, 8.7f, ink, true))
                    addView(text(where, 7.4f, muted).apply { setPadding(0, dp(3), 0, 0) })
                }, LayoutParams(0, -2, 1f))
                addView(LinearLayout(context).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(5), dp(3), dp(5), dp(3))
                    background = panel(Color.rgb(239, 248, 231), Color.rgb(164, 197, 145))
                    addView(MinecraftPixelIconView(context, slotIcon), LayoutParams(dp(23), dp(23)))
                    addView(text(slotName, 5.7f, green, true).apply {
                        gravity = Gravity.CENTER
                        maxLines = 2
                    })
                }, LayoutParams(dp(62), dp(54)))
            }
            addView(row, LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        }

        section("Tempat Peracikan: kenali slotnya")
        addView(brewingDiagram(recipe), LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        addView(batchPlanner(), LayoutParams(-1, -2).apply { bottomMargin = dp(5) })

        section("Langkah demi langkah")
        steps(recipe).forEachIndexed { index, description ->
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(7), dp(8), dp(7))
                background = panel()
                addView(text((index + 1).toString(), 10f, Color.WHITE, true).apply {
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.rgb(62, 143, 75))
                    }
                }, LayoutParams(dp(27), dp(27)).apply { marginEnd = dp(8) })
                addView(text(description, 8f, ink), LayoutParams(0, -2, 1f))
                val slotKind = when {
                    description.contains("Botol Air", true) -> "brewing_slot_bottle"
                    description.contains("Bubuk Blaze", true) ||
                        description.contains("bahan bakar", true) -> "brewing_slot_fuel"
                    else -> "brewing_slot_top"
                }
                addView(MinecraftPixelIconView(context, slotKind),
                    LayoutParams(dp(24), dp(24)).apply { marginStart = dp(6) })
            }
            addView(row, LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        }

        section("Variasi ramuan")
        if (recipe.redstone) variant("Durasi lebih lama", "redstone", "Tambahkan Debu Redstone pada ramuan untuk memperpanjang durasi.")
        if (recipe.glowstone) variant("Efek lebih kuat", "glowstone", "Tambahkan Debu Glowstone untuk meningkatkan kekuatan efek jika ramuan mendukungnya.")
        variant("Ramuan percik", "gunpowder", "Tambahkan Bubuk Mesiu pada ramuan untuk mengubahnya menjadi ramuan yang bisa dilempar.")
        variant("Ramuan menetap", "dragon_breath", "Ubah menjadi Ramuan Percik terlebih dahulu, lalu tambahkan Napas Naga.")
        addView(button("KEMBALI KE DAFTAR RAMUAN") { renderLibrary() }, LayoutParams(-1, dp(42)).apply { topMargin = dp(6) })
    }

    private fun batchPlanner(): View {
        var bottleCount = 3
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(10), dp(9), dp(10), dp(9))
            background = panel(Color.rgb(233, 245, 229), Color.rgb(128, 174, 117))
        }
        card.addView(text("PERENCANA BATCH BREWING", 8f, ink, true))
        card.addView(text("Satu siklus Brewing Stand dapat memproses hingga tiga botol sekaligus.", 7.5f, muted)
            .apply { setPadding(0, dp(3), 0, dp(6)) })
        val controls = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val count = text("3 BOTOL", 10f, green, true).apply { gravity = Gravity.CENTER }
        val minus = button("−") { bottleCount = (bottleCount - 1).coerceAtLeast(1); count.text = "$bottleCount BOTOL" }
        val plus = button("+") { bottleCount = (bottleCount + 1).coerceAtMost(3); count.text = "$bottleCount BOTOL" }
        controls.addView(minus, LayoutParams(dp(44), dp(34)))
        controls.addView(count, LayoutParams(0, dp(34), 1f))
        controls.addView(plus, LayoutParams(dp(44), dp(34)))
        card.addView(controls)
        card.addView(text("Bubuk Blaze mengisi bahan bakar Brewing Stand; satu unit mendukung hingga 20 operasi brewing. Jumlah botol mengatur slot bawah, bukan menggandakan efek.", 7.2f, muted)
            .apply { setPadding(0, dp(6), 0, 0) })
        return card
    }

    private fun ingredientList(recipe: Recipe): List<Pair<String, String>> {
        val items = mutableListOf<Pair<String, String>>()
        items.add("Botol Air" to "Buat botol dari 3 kaca, lalu isi dari sumber air atau kuali.")
        if (recipe.route != "WEAKNESS") {
            items.add("Kutil Nether" to "Tumbuh di atas Pasir Jiwa. Cari di Benteng Nether atau Bastion.")
        }
        items.add("Bubuk Blaze" to "Dibuat dari Batang Blaze. Dipakai sebagai bahan bakar Tempat Peracikan.")
        when (recipe.route) {
            "INVISIBILITY" -> {
                items.add("Wortel Emas" to "Buat dari satu wortel dan 8 bongkahan emas.")
                items.add("Mata Laba-laba Fermentasi" to "Campurkan mata laba-laba, gula, dan jamur cokelat.")
            }
            "SLOWNESS" -> {
                items.add("Gula atau Kaki Kelinci" to "Gula dibuat dari tebu; Kaki Kelinci dijatuhkan kelinci.")
                items.add("Mata Laba-laba Fermentasi" to "Campurkan mata laba-laba, gula, dan jamur cokelat.")
            }
            "HARMING" -> {
                items.add("Irisan Semangka Berkilau atau Mata Laba-laba" to "Pilih jalur Ramuan Pemulihan atau Ramuan Racun.")
                items.add("Mata Laba-laba Fermentasi" to "Campurkan mata laba-laba, gula, dan jamur cokelat.")
            }
            "WEAKNESS" -> items.add("Mata Laba-laba Fermentasi" to "Masukkan langsung ke Botol Air untuk resep khas Bedrock.")
            else -> items.add(recipe.ingredient to recipe.source)
        }
        return items.distinctBy { it.first }
    }

    /** Brewing Stand slot placement for each ingredient in the selected recipe. */
    private fun ingredientSlot(name: String): Pair<String, String> = when {
        name.contains("Botol", true) -> "SLOT BOTOL" to "brewing_slot_bottle"
        name.contains("Bubuk Blaze", true) -> "SLOT BAHAN BAKAR" to "brewing_slot_fuel"
        else -> "SLOT BAHAN ATAS" to "brewing_slot_top"
    }

    private fun steps(recipe: Recipe): List<String> = when (recipe.route) {
        "WEAKNESS" -> listOf(
            "Masukkan Botol Air ke salah satu dari tiga slot botol di bagian bawah.",
            "Masukkan Mata Laba-laba Fermentasi ke slot bahan bagian atas.",
            "Pastikan Bubuk Blaze tersedia di slot bahan bakar. Hasilnya Ramuan Kelemahan."
        )
        "INVISIBILITY" -> listOf(
            "Masukkan Botol Air ke slot bawah dan Kutil Nether ke slot bahan atas.",
            "Setelah menjadi Ramuan Aneh, masukkan Wortel Emas untuk membuat Ramuan Penglihatan Malam.",
            "Ganti bahan atas dengan Mata Laba-laba Fermentasi untuk membuat Ramuan Tak Terlihat."
        )
        "SLOWNESS" -> listOf(
            "Buat Ramuan Aneh dari Botol Air dan Kutil Nether.",
            "Tambahkan Gula atau Kaki Kelinci untuk membuat Ramuan Kecepatan atau Ramuan Lompatan.",
            "Ganti bahan atas dengan Mata Laba-laba Fermentasi untuk membuat Ramuan Kelambatan."
        )
        "HARMING" -> listOf(
            "Buat Ramuan Aneh dengan Botol Air dan Kutil Nether.",
            "Tambahkan Irisan Semangka Berkilau atau Mata Laba-laba untuk membuat Ramuan Pemulihan atau Racun.",
            "Tambahkan Mata Laba-laba Fermentasi untuk mengubahnya menjadi Ramuan Kerusakan."
        )
        else -> listOf(
            "Letakkan Botol Air pada satu atau lebih slot botol di bagian bawah.",
            "Letakkan Kutil Nether pada slot bahan bagian atas. Tunggu sampai menjadi Ramuan Aneh.",
            "Ganti Kutil Nether dengan " + recipe.ingredient + " pada slot bahan bagian atas.",
            "Tunggu proses selesai. Ramuan siap digunakan."
        )
    }

    private fun brewingDiagram(recipe: Recipe): View {
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(9), dp(9), dp(9), dp(9))
            background = panel(Color.rgb(232, 246, 228), Color.rgb(126, 176, 117))
        }
        card.addView(text("SLOT BAHAN · BAGIAN ATAS", 7.5f, green, true).apply { gravity = Gravity.CENTER })
        val topIngredient = when (recipe.route) {
            "WEAKNESS" -> "Mata Laba-laba Fermentasi"
            "INVISIBILITY" -> "Kutil Nether → Wortel Emas → Mata Fermentasi"
            "SLOWNESS" -> "Kutil Nether → Gula/Kaki Kelinci → Mata Fermentasi"
            "HARMING" -> "Kutil Nether → Pemulihan/Racun → Mata Fermentasi"
            else -> recipe.ingredient
        }
        card.addView(slotBadge(topIngredient, iconFor(topIngredient)),
            LayoutParams(dp(210), dp(59)).apply { gravity = Gravity.CENTER; topMargin = dp(5); bottomMargin = dp(7) })
        val bottom = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        bottom.addView(slotBadge("BAHAN BAKAR", "blaze_powder"), LayoutParams(0, dp(67), 1f).apply { marginEnd = dp(4) })
        repeat(3) { index ->
            bottom.addView(slotBadge("BOTOL " + (index + 1), "potion"),
                LayoutParams(0, dp(67), 1f).apply { marginEnd = if (index < 2) dp(4) else 0 })
        }
        card.addView(bottom)
        card.addView(text("Bubuk Blaze digunakan sebagai bahan bakar. Botol berada di tiga slot bawah. Bahan ramuan masuk ke slot atas.", 7.5f, muted)
            .apply { setPadding(dp(2), dp(7), dp(2), 0) })
        return card
    }

    private fun slotBadge(name: String, icon: String): View = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(3), dp(3), dp(3), dp(3))
        background = panel(Color.rgb(252, 255, 248), Color.rgb(157, 187, 143))
        addView(MinecraftPixelIconView(context, icon), LayoutParams(dp(29), dp(29)))
        val slotKind = when {
            name.contains("BOTOL", true) -> "brewing_slot_bottle"
            name.contains("BAHAN BAKAR", true) -> "brewing_slot_fuel"
            else -> "brewing_slot_top"
        }
        addView(MinecraftPixelIconView(context, slotKind), LayoutParams(dp(16), dp(16)))
        addView(text(name, 6.2f, ink, true).apply { gravity = Gravity.CENTER; maxLines = 2 })
    }

    private fun variant(name: String, icon: String, description: String) {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = panel()
            addView(MinecraftPixelIconView(context, icon), LayoutParams(dp(31), dp(31)).apply { marginEnd = dp(7) })
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                addView(text(name, 8.5f, ink, true))
                addView(text(description, 7.3f, muted).apply { setPadding(0, dp(3), 0, 0) })
            }, LayoutParams(0, -2, 1f))
        }
        addView(row, LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
    }

    private fun iconFor(name: String): String = when {
        name.contains("Botol", true) || name.contains("Ramuan", true) -> "potion"
        name.contains("Kutil Nether", true) -> "nether_wart"
        name.contains("Gula", true) -> "sugar"
        name.contains("Kaki Kelinci", true) -> "rabbit_foot"
        name.contains("Bubuk Blaze", true) || name.contains("bahan bakar", true) -> "blaze_powder"
        name.contains("Semangka", true) -> "melon"
        name.contains("Mata Laba-laba", true) -> "spider_eye"
        name.contains("Ghast", true) -> "ghast_tear"
        name.contains("Krim Magma", true) -> "magma_cream"
        name.contains("Ikan Buntal", true) -> "pufferfish"
        name.contains("Wortel Emas", true) -> "golden_carrot"
        name.contains("Phantom", true) -> "phantom_membrane"
        name.contains("Penyu", true) -> "turtle_shell"
        name.contains("Batu", true) -> "stone"
        name.contains("Slime", true) -> "slime"
        name.contains("Jaring", true) -> "cobweb"
        name.contains("Breeze", true) -> "breeze_rod"
        name.contains("Bola Es", true) -> "ice_ball"
        name.contains("Redstone", true) -> "redstone"
        name.contains("Glowstone", true) -> "glowstone"
        name.contains("Mesiu", true) -> "gunpowder"
        name.contains("Napas Naga", true) -> "dragon_breath"
        else -> "ingredient"
    }

    private fun blockSurface(): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.rgb(225, 243, 220), Color.rgb(225, 244, 246), Color.rgb(251, 240, 210))).apply {
            cornerRadius = dp(10).toFloat()
        }
}
