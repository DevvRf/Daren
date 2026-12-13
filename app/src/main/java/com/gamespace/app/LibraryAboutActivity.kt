package com.gamespace.app

import android.content.Intent
import android.media.AudioAttributes
import android.media.SoundPool
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Read-only feature guide for CubeReactor. */
class LibraryAboutActivity : GameSuiteActivity() {
    companion object { const val EXTRA_ONBOARDING = "library_onboarding" }
    private data class InfoItem(val title: String, val description: String)
    private data class GuideSection(val number: String, val title: String, val subtitle: String, val items: List<InfoItem>)
    private val density get() = resources.displayMetrics.density
    private var touchSoundPool: SoundPool? = null
    private var touchSoundId = 0
    private var touchSoundReady = false
    private var codexIntroSoundPlayed = false
    private fun dp(value: Int) = (value * density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initCodexTouchAudio()

        val onboarding = intent.getBooleanExtra(EXTRA_ONBOARDING, false)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setBackgroundColor(Color.argb(224, 7, 8, 12))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val back = Button(this).apply {
            text = if (onboarding) "SKIP GUIDE" else "‹  LIBRARY"
            isAllCaps = false
            textSize = 9f
            setOnClickListener {
                playCodexTouch()
                if (onboarding) completeOnboarding() else finish()
            }
        }
        top.addView(back, LinearLayout.LayoutParams(dp(104), dp(38)))
        top.addView(ImageView(this).apply {
            setImageResource(R.drawable.cube_reactor_profile)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Logo CubeReactor"
        }, LinearLayout.LayoutParams(dp(42), dp(42)).apply { leftMargin = dp(12) })
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), 0, 0, 0)
        }
        brand.addView(TextView(this).apply {
            text = "CubeReactor"
            textSize = 15f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            letterSpacing = 0.08f
        })
        brand.addView(TextView(this).apply {
            text = if (onboarding) "PLAYER CODEX  ·  CHOOSE YOUR CHAPTER" else "SYSTEM FIELD GUIDE  ·  READ ONLY"
            textSize = 7f
            setTextColor(0xFF8A929F.toInt())
            letterSpacing = 0.1f
        })
        top.addView(brand, LinearLayout.LayoutParams(0, dp(38), 1f))
        root.addView(top, LinearLayout.LayoutParams(-1, dp(42)))
        root.addView(line(), LinearLayout.LayoutParams(-1, dp(1)))

        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(9), dp(4), dp(8))
        }
        heading.addView(TextView(this).apply {
            text = if (onboarding) "WELCOME, PLAYER" else "TENTANG CubeReactor"
            textSize = 18f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            letterSpacing = 0.045f
        })
        heading.addView(TextView(this).apply {
            text = if (onboarding) "PILIH BAB ATAU TOPIK YANG INGIN KAMU BACA" else "PANDUAN FITUR  /  CARA KERJA  /  BATASAN PERANGKAT"
            textSize = 8f
            setTextColor(0xFF919AA7.toInt())
            letterSpacing = 0.1f
            setPadding(0, dp(3), 0, 0)
        })
        root.addView(heading)

        val scroll = ScrollView(this).apply {
            isFillViewport = false
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(20))
        }
        scroll.addView(content)

        val sectionData = listOf(
            GuideSection("01", "OVERVIEW", "Apa itu CubeReactor?", listOf(
                InfoItem("Gaming Control Center", "CubeReactor adalah pusat pengelolaan sesi game Android. Library menyimpan profil tiap game, membuka halaman deploy, lalu menerapkan pengaturan yang dipilih ketika sesi dimulai."),
                InfoItem("Per-game profile", "Setiap game dapat memiliki nama, package, downscale, preset warna, renderer, crosshair, dan aturan auto-apply sendiri. Pengaturan tersimpan di perangkat."),
                InfoItem("App Protection", "CubeReactor menyediakan Battery Optimization Exemption melalui konfirmasi Android, Auto-Start on Boot, Restart on Task Removed, dan Self Protection via Shizuku. Self Protection mengelola Doze Whitelist, Standby ACTIVE, serta Background Execution untuk package CubeReactor sendiri; ROM Whitelist Guide menjelaskan Lock Recent Apps dan Autostart secara manual."),
                InfoItem("Cara membaca informasi", "CPU, RAM, temperatur, jaringan, dan FPS hanya ditampilkan saat sumber Android atau perangkat menyediakan datanya. Nilai yang tidak dapat dibaca ditandai N/A, bukan diisi angka perkiraan."),
                InfoItem("Batas klaim performa", "CubeReactor bukan pengganti kemampuan chipset atau pendinginan. Hasil tuning bergantung versi Android, vendor, game, izin, dan dukungan perangkat. Tidak ada jaminan kenaikan FPS untuk semua game.")
            )),
            GuideSection("02", "GAME TUNER", "Pengaturan game dan rendering", listOf(
                InfoItem("Game Profile & Auto-apply", "Memilih profil per game dan menerapkannya saat sesi game yang sesuai terdeteksi. Auto-apply membutuhkan package name yang benar; pengaturan yang memerlukan akses khusus tetap bergantung izin dan dukungan sistem."),
                InfoItem("Singularity / Balanced / Saver", "Singularity adalah mode gaming dengan target performa paling tinggi dan respons paling agresif di CubeReactor. Balanced mempertahankan pendekatan seimbang, sedangkan Saver mengutamakan efisiensi daya. Core Engine Active Tweak Protection memantau tweak pada Singularity dan Saver; ketika status penting berubah nonaktif, engine mencoba menerapkannya kembali dan memverifikasi hasil. Pemulihan bergantung akses Shizuku, Android, dan dukungan ROM; proteksi thermal Android tidak dimatikan."),
                InfoItem("Downscale Factor", "Mengubah skala rendering melalui Android Game Mode intervention pada perangkat yang mendukung. Faktor 0.8x berarti skala render 80%, bukan resolusi fisik layar. Faktor lebih rendah dapat membuat gambar kurang tajam atau UI game kurang nyaman."),
                InfoItem("Runtime Compiler", "Pilihan Verify, Speed Profile, Speed, dan Everything menjalankan mode kompilasi Android Runtime untuk package game. Speed dapat memakai penyimpanan lebih besar; Speed Profile memakai profil penggunaan. Dampaknya berkaitan dengan kompilasi aplikasi dan waktu persiapan, bukan peningkat FPS instan."),
                InfoItem("Trim Caches", "Meminta Android menjalankan trim-caches untuk paket. Sistem menentukan cache yang aman dihapus; fitur ini bukan pembersih RAM dan tidak menjamin FPS meningkat."),
                InfoItem("HWUI Renderer", "Pilihan SkiaGL, SkiaVK, Vulkan, atau OpenGLES mengatur jalur renderer HWUI sistem. Ini bukan tombol untuk mengganti engine grafis internal game dan dapat diabaikan oleh versi Android atau vendor tertentu."),
                InfoItem("ANGLE Driver", "Memilih konfigurasi ANGLE untuk package game jika Android dan driver perangkat mendukungnya. Hasil kompatibilitas serta performanya berbeda antar perangkat."),
                InfoItem("Composition Type", "Pilihan CPU, GPU, C2D, dan Dynamic mengatur properti komposisi sistem yang tersedia pada tuner. Vendor dapat mengabaikan properti tersebut atau membatasi perubahan."),
                InfoItem("Refresh Rate", "Memilih mode refresh rate yang dilaporkan layar. Refresh rate adalah jumlah pembaruan layar per detik dan tidak sama dengan FPS yang benar-benar dirender game. Batas aktual tetap dikendalikan Android/OEM."),
                InfoItem("Advanced Tweaks & Recovery", "Bagian lanjutan hanya menampilkan key Android yang terdokumentasi. Key tanpa nilai valid tidak dieksekusi. Pemeriksaan recovery membantu mendeteksi konfigurasi yang berubah atau ditimpa aplikasi lain dan mencoba memulihkan nilai yang tersimpan."),
                InfoItem("Crosshair & Display Profile", "Pengaturan profil juga mencakup crosshair overlay, posisi/bentuk/warna crosshair, preset warna layar, serta downscale manual yang tersedia di halaman pengaturan game."),
                InfoItem("Display Color Presets", "Vivid, Ocean, Warm, dan Grayscale mengubah matriks warna layar Android secara global, bukan hanya game yang dipilih. Berguna untuk preferensi visual atau aksesibilitas tertentu, tetapi tidak menambah FPS atau performa. Penerapan membutuhkan WRITE_SECURE_SETTINGS atau jalur Shizuku/root yang tersedia; dukungan tiap ROM berbeda. Gunakan OFF untuk mengembalikan matriks netral."),
                InfoItem("Reset & Device Limits", "Tuner menyediakan reset downscale dan refresh rate. Downscale Game Mode memerlukan Android 12 atau lebih baru serta dukungan perangkat. Renderer HWUI, composition, dan refresh rate dapat berlaku global; ANGLE dipilih per package. Perubahan bisa ditolak sistem atau OEM.")
            )),
            GuideSection("03", "FLOATING PANEL", "Kontrol saat game berjalan", listOf(
                InfoItem("Live Session Header", "Header menampilkan ikon inti CubeReactor, CPU, temperatur, FPS, dan waktu lokal. Metrik yang tidak tersedia ditampilkan sebagai N/A. Panel dapat diciutkan atau ditutup dari tombol header."),
                InfoItem("Control Deck", "Pusat akses ke Quick System, Monitor Settings, Refresh Rate, Crosshair Live Editor, Macro Trigger, Sensitivity, Device Info, Theme Studio."),
                InfoItem("Quick Switches", "Panel cepat menyediakan toggle Sensitivity, Nexus, Macro, Crosshair, Monitor HUD, Stopwatch HUD, dan Reactor Core. ON/OFF mencerminkan status overlay atau engine yang sedang aktif; beberapa modul privileged tetap membutuhkan Shizuku."),
                InfoItem("Brightness & Volume", "Kontrol vertikal di sisi panel mengatur kecerahan layar Android dan volume media. Kecerahan membutuhkan izin WRITE_SETTINGS; volume mengikuti kontrol stream media perangkat."),
                InfoItem("System Toggles", "Quick System menyediakan Crosshair dan Monitor HUD, Do Not Disturb, Auto Brightness, Keep Screen On, serta Auto Rotate. Setiap toggle menampilkan ON/OFF; perubahan bergantung izin Android dan kemampuan perangkat."),
                InfoItem("Header Actions & Edge Handle", "Header berisi kontrol untuk membuka/menutup panel dan mengelola sesi. Handle kecil di tepi layar membuka kembali panel ketika panel utama diciutkan. Susunannya menyesuaikan orientasi layar."),
                InfoItem("Reactor Core", "Bubble reaktor mini yang menunjukkan suhu baterai di inti, kualitas ping pada cincin luar, dan sisa baterai pada busur tipis. Cyan menandakan suhu aman, kuning mulai hangat, merah panas, dan cincin ungu putus-putus menandakan ping buruk. Tap membuka Floating Panel, tahan menampilkan telemetry serta pengaturan ambang suhu, dan geser ke tepi untuk docking setengah lingkaran. Membutuhkan izin Display over other apps, bukan Shizuku; ping ditampilkan sebagai estimasi TCP, bukan ICMP.")
            )),
            GuideSection("04", "PANEL FEATURES", "Kegunaan setiap alat di dalam Floating Panel", listOf(
                InfoItem("Quick System", "Mengelola akses Wi-Fi dan Bluetooth yang diizinkan sistem serta mengambil screenshot. Status dibaca ulang setelah permintaan dikirim; Android dapat membatasi perubahan langsung pada versi tertentu."),
                InfoItem("Monitor Settings", "Menentukan indikator yang ditampilkan pada Monitor HUD, seperti CPU, GPU, RAM, temperatur, FPS, dan metrik lain yang tersedia. Setiap indikator dapat ditampilkan atau disembunyikan."),
                InfoItem("Refresh Rate", "Menampilkan refresh rate saat ini dan pilihan mode yang dilaporkan layar. Penerapan bergantung akses sistem dan nilai yang didukung perangkat."),
                InfoItem("Crosshair Live Editor", "Mengubah bentuk, ukuran, warna, dan posisi crosshair overlay. Editor menampilkan indikator posisi dan kontrol warna; tidak membaca atau mengubah isi layar game."),
                InfoItem("Macro Trigger", "Membuat maksimal dua trigger untuk pemetaan sentuhan ke target yang ditentukan pengguna. Engine membutuhkan Shizuku shell dan dukungan input perangkat. Fitur ini tidak merekam gerakan jari secara otomatis."),
                InfoItem("Sensitivity", "Mengatur skala sentuhan horizontal/vertikal, akselerasi berbasis kecepatan, smoothing, dan area fokus. Public Edition memerlukan rewarded unlock aktif selama 30 menit dan Shizuku READY; Developer Edition melewati rewarded gate tetapi tetap memerlukan Shizuku, dukungan touchscreen, dan uinput pada kernel."),
                InfoItem("Device Info", "Menampilkan informasi aktual perangkat, versi Android, jumlah core CPU, total RAM, resolusi dan density layar, refresh rate, versi OpenGL ES, serta ABI."),
                InfoItem("Offline Music", "Mengimpor file audio lokal melalui Library → Music Library. File disalin ke penyimpanan internal CubeReactor sehingga dapat diputar tanpa streaming atau koneksi internet. Floating Panel hanya memilih lagu dan playlist yang sudah diimpor; tidak menyediakan import file dan tidak menambahkan tombol musik ke Quick Switches."),
                InfoItem("Music Playback & Vinyl Visual", "Library dapat memutar lagu langsung dengan animasi piringan hitam dan tone visual. Saat sesi game aktif, Advanced Tools menyediakan pemilihan track/playlist, play/pause, next/previous, repeat satu lagu, serta repeat playlist. Audio sesi dihentikan ketika Floating Panel/Overlay Service berakhir; animasi kecil panel hanya berjalan saat pemutaran aktif."),
                InfoItem("Theme Studio", "Mengubah warna aksen visual CubeReactor, termasuk garis neon, ikon, slider, dan indikator yang memakai tema bersama.")
            )),
            GuideSection("05", "SESSION & PERFORMANCE", "Tools sesi dan optimasi aplikasi", listOf(
                InfoItem("Stopwatch HUD, Play Time & Game Notes", "Stopwatch HUD dapat ditampilkan/disembunyikan melalui Quick Toggle. Overlay kecil menampilkan logo game aktif dan tiga kontrol: Play/Pause, Reset, dan Close. Play Time tetap menghitung durasi sesi otomatis; Game Notes menyimpan catatan singkat selama bermain. Stopwatch HUD tidak membutuhkan Shizuku, hanya izin Display over other apps."),
                InfoItem("App Shortcuts", "Menambahkan shortcut aplikasi yang terpasang ke Floating Panel. Shortcut membuka aplikasi yang dipilih; daftar dapat dikelola dari panel shortcut."),
                InfoItem("Sumber metrik", "CPU dan RAM berasal dari pembacaan sistem. Temperatur bergantung sensor yang bisa diakses. FPS game pihak ketiga tidak selalu tersedia melalui API publik; ketika estimasi privileged tidak didukung, panel menampilkan N/A."),
                InfoItem("Core Engine Active Tweak Protection", "Ketika Singularity atau Saver sedang aktif dalam sesi game, Game Monitor memeriksa status inti secara berkala. Jika satu atau beberapa tweak yang diwajibkan mode tersebut terdeteksi mati, Core Engine menjalankan pemulihan profil dan membaca ulang hasilnya. Jika Android atau ROM menolak perintah, status kegagalan dicatat; tidak ada klaim bahwa tweak berhasil aktif tanpa verifikasi."),
                InfoItem("Optimasi UI & Background Work", "Animasi galaksi Library berjalan satu kali ketika game dipilih, memakai Canvas tanpa video latar atau blur berat, lalu berhenti setelah perpindahan halaman. Animasi dekoratif, pembacaan ping, dan refresh statistik halaman deploy dihentikan saat Activity tidak aktif, termasuk ketika game dibuka."),
                InfoItem("Penggunaan resource", "Floating Panel mengutamakan pembaruan metrik seperlunya, tampilan gelap, dan garis neon selektif. Efek visual tidak dapat menambah FPS game; tujuannya menjaga overhead CubeReactor tetap rendah.")
            )),
            GuideSection("06", "SHIZUKU ACCESS", "Pemisahan akses aplikasi dan akses sistem", listOf(
                InfoItem("Tidak membutuhkan Shizuku", "Home, Game Library, UI Floating Panel, Stopwatch HUD, Reactor Core, Theme Studio untuk warna aksen antarmuka, Device Info dasar, Offline Music, Crosshair, dan Monitor HUD dasar dapat berjalan tanpa Shizuku. Overlay memerlukan izin Display over other apps; pendeteksian game otomatis memerlukan Usage Access. Izin Android tersebut terpisah dari Shizuku."),
                InfoItem("Membutuhkan Shizuku READY", "Sensitivity Engine, Macro Trigger, Nexus, dan Performance Tuner menggunakan jalur privileged/Shizuku pada implementasi saat ini. Fungsi sentuh juga bergantung dukungan perangkat dan kernel (termasuk uinput). Ketika Shizuku tidak siap, fungsi privileged harus dinonaktifkan dan UI tetap boleh dibuka untuk membaca status atau pengaturan."),
                InfoItem("Akses sistem bersyarat", "Display Color Presets, perubahan ukuran layar, dan beberapa system tweak memerlukan WRITE_SECURE_SETTINGS atau perintah privileged yang tersedia melalui Shizuku/root. Jika jalur tersebut tidak tersedia, fitur harus melaporkan gagal/tidak didukung, bukan mengklaim berhasil."),
                InfoItem("Public Edition · Rewarded Unlock", "Public Edition memakai rewarded ad secara sukarela untuk membuka satu modul yang dipilih: Sensitivity, Nexus, atau Theme Studio. Satu reward yang dikonfirmasi provider memberi akses modul tersebut selama 30 menit. Menutup iklan, klik, tayangan, iklan gagal, atau iklan yang belum tersedia tidak memberi akses. Build development memakai Google test ad IDs; iklan produksi belum dikonfigurasi."),
                InfoItem("Developer Edition · Full Access", "Developer Edition dapat dipasang berdampingan dengan Public Edition melalui application ID terpisah. Semua gate premium aplikasi terbuka tanpa iklan dan SDK iklan tidak diinisialisasi. Ini hanya melewati paywall aplikasi; Sensitivity, Nexus, Macro, Performance Tuner, dan perubahan sistem tetap bergantung pada Shizuku, izin Android, serta dukungan perangkat.")
            ))
        )

        val anchors = mutableListOf<View>()
        val tabs = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        sectionData.forEachIndexed { index, section ->
            val tab = Button(this).apply {
                text = section.title
                isAllCaps = false
                textSize = 8f
                minHeight = dp(34)
                setPadding(dp(10), 0, dp(10), 0)
                setOnClickListener { playCodexTouch(); scroll.post { scroll.smoothScrollTo(0, anchors.getOrNull(index)?.top ?: 0) } }
            }
            tabRow.addView(tab, LinearLayout.LayoutParams(-2, dp(34)).apply { rightMargin = dp(6) })
        }
        tabs.addView(tabRow)
        content.addView(tabs, LinearLayout.LayoutParams(-1, dp(40)))

        sectionData.forEachIndexed { index, data ->
            val card = buildSection(data.number, data.title, data.subtitle, data.items)
            anchors.add(card)
            content.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = if (index == 0) dp(2) else dp(9)
            })
        }

        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(Button(this).apply {
            text = if (onboarding) "ENTER CubeReactor  ›" else "BACK TO LIBRARY"
            isAllCaps = false
            textSize = 10f
            setTextColor(Color.WHITE)
            background = GameSuiteLineDrawable(GameSuiteTheme.color(this@LibraryAboutActivity), dp(12).toFloat(), Color.argb(238, 20, 25, 36), 0.95f)
            setOnClickListener {
                playCodexTouch()
                if (onboarding) completeOnboarding() else openHomeLibrary()
            }
        }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(8) })
        setContentView(root)
    }

    private fun buildSection(number: String, title: String, subtitle: String, items: List<InfoItem>): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(11), dp(13), dp(11))
            background = GameSuiteLineDrawable(GameSuiteTheme.color(this@LibraryAboutActivity), dp(13).toFloat(), Color.argb(224, 11, 15, 23), 0.78f)
        }
        val chapterHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
        }
        val chapterText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        chapterText.addView(TextView(this).apply {
            text = "$number  /  $title"
            textSize = 8.5f
            setTextColor(GameSuiteTheme.color(this@LibraryAboutActivity))
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.11f
        })
        chapterText.addView(TextView(this).apply {
            text = subtitle
            textSize = 14f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(0, dp(3), 0, 0)
        })
        chapterHeader.addView(chapterText)
        val chapterArrow = TextView(this).apply {
            text = "＋"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(GameSuiteTheme.color(this@LibraryAboutActivity))
        }
        chapterHeader.addView(chapterArrow, LinearLayout.LayoutParams(dp(30), dp(38)))
        card.addView(chapterHeader)

        val itemsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        itemsContainer.visibility = View.GONE
        items.forEachIndexed { index, item ->
            val block = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(9), dp(8), dp(9), dp(8))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (index % 2 == 0) 0x221A2635 else 0x141A2635)
                    cornerRadius = dp(8).toFloat()
                }
            }
            val itemHeader = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
            }
            val itemTitle = TextView(this).apply {
                text = item.title
                textSize = 10f
                setTextColor(0xFFF0F3F8.toInt())
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            val itemArrow = TextView(this).apply {
                text = "＋"
                textSize = 14f
                setTextColor(0xFF9AA9BC.toInt())
            }
            itemHeader.addView(itemTitle)
            itemHeader.addView(itemArrow)
            val description = TextView(this).apply {
                text = item.description
                textSize = 9.2f
                setTextColor(0xFFB6C1D0.toInt())
                setLineSpacing(dp(3).toFloat(), 1.04f)
                setPadding(0, dp(6), 0, 0)
                visibility = View.GONE
            }
            itemHeader.setOnClickListener {
                playCodexTouch()
                val open = description.visibility != View.VISIBLE
                description.visibility = if (open) View.VISIBLE else View.GONE
                itemArrow.text = if (open) "−" else "＋"
            }
            block.addView(itemHeader)
            block.addView(description)
            itemsContainer.addView(block, LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = if (index == 0) dp(5) else dp(4)
            })
        }
        card.addView(itemsContainer)
        chapterHeader.setOnClickListener {
            playCodexTouch()
            val open = itemsContainer.visibility != View.VISIBLE
            itemsContainer.visibility = if (open) View.VISIBLE else View.GONE
            chapterArrow.text = if (open) "−" else "＋"
        }
        return card
    }

    private fun initCodexTouchAudio() {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        touchSoundPool = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(attributes).build().also { pool ->
            pool.setOnLoadCompleteListener { _, sampleId, status ->
                if (touchSoundId == 0 || sampleId == touchSoundId) {
                    touchSoundId = sampleId
                    touchSoundReady = status == 0
                    if (touchSoundReady && !codexIntroSoundPlayed) {
                        codexIntroSoundPlayed = true
                        pool.play(sampleId, 0.30f, 0.30f, 1, 0, 1f)
                    }
                }
            }
        }
        touchSoundId = touchSoundPool?.load(this, R.raw.codex_touch, 1) ?: 0
    }

    private fun playCodexTouch() {
        if (touchSoundReady && touchSoundId != 0) {
            touchSoundPool?.play(touchSoundId, 0.24f, 0.24f, 1, 0, 1f)
        }
    }

    override fun onDestroy() {
        try { touchSoundPool?.release() } catch (_: Exception) { }
        touchSoundPool = null
        touchSoundReady = false
        super.onDestroy()
    }

    private fun completeOnboarding() {
        getSharedPreferences("gamesuite_first_run", MODE_PRIVATE)
            .edit().putBoolean("library_codex_complete", true).apply()
        openHomeLibrary()
    }

    private fun openHomeLibrary() {
        startActivity(Intent(this, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_OPEN_LIBRARY, true))
        overridePendingTransition(R.anim.gs_smooth_enter, R.anim.gs_smooth_exit)
        finish()
    }

    private fun line(): View = View(this).apply {
        setBackgroundColor(0xFF36404B.toInt())
    }
}
