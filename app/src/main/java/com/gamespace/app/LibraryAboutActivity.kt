package com.gamespace.app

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

/** Read-only feature guide for Game Suite. */
class LibraryAboutActivity : GameSuiteActivity() {
    private data class InfoItem(val title: String, val description: String)
    private data class GuideSection(val number: String, val title: String, val subtitle: String, val items: List<InfoItem>)
    private val density get() = resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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
            text = "‹  LIBRARY"
            isAllCaps = false
            textSize = 9f
            setOnClickListener { finish() }
        }
        top.addView(back, LinearLayout.LayoutParams(dp(104), dp(38)))
        top.addView(ImageView(this).apply {
            setImageResource(R.drawable.gs_icon)
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = "Game Suite GS logo"
        }, LinearLayout.LayoutParams(dp(37), dp(37)).apply { leftMargin = dp(12) })
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), 0, 0, 0)
        }
        brand.addView(TextView(this).apply {
            text = "GAME SUITE"
            textSize = 15f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            letterSpacing = 0.08f
        })
        brand.addView(TextView(this).apply {
            text = "SYSTEM FIELD GUIDE  ·  READ ONLY"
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
            text = "TENTANG GAME SUITE"
            textSize = 18f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            letterSpacing = 0.045f
        })
        heading.addView(TextView(this).apply {
            text = "PANDUAN FITUR  /  CARA KERJA  /  BATASAN PERANGKAT"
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
            GuideSection("01", "OVERVIEW", "Apa itu Game Suite?", listOf(
                InfoItem("Gaming Control Center", "Game Suite adalah pusat pengelolaan sesi game Android. Library menyimpan profil tiap game, membuka halaman deploy, lalu menerapkan pengaturan yang dipilih ketika sesi dimulai."),
                InfoItem("Per-game profile", "Setiap game dapat memiliki nama, package, downscale, preset warna, renderer, crosshair, dan aturan auto-apply sendiri. Pengaturan tersimpan di perangkat."),
                InfoItem("Cara membaca informasi", "CPU, RAM, temperatur, jaringan, dan FPS hanya ditampilkan saat sumber Android atau perangkat menyediakan datanya. Nilai yang tidak dapat dibaca ditandai N/A, bukan diisi angka perkiraan."),
                InfoItem("Batas klaim performa", "Game Suite bukan pengganti kemampuan chipset atau pendinginan. Hasil tuning bergantung versi Android, vendor, game, izin, dan dukungan perangkat. Tidak ada jaminan kenaikan FPS untuk semua game.")
            )),
            GuideSection("02", "GAME TUNER", "Pengaturan game dan rendering", listOf(
                InfoItem("Game Profile & Auto-apply", "Memilih profil per game dan menerapkannya saat sesi game yang sesuai terdeteksi. Auto-apply membutuhkan package name yang benar; pengaturan yang memerlukan akses khusus tetap bergantung izin dan dukungan sistem."),
                InfoItem("Downscale Factor", "Mengubah skala rendering melalui Android Game Mode intervention pada perangkat yang mendukung. Faktor 0.8x berarti skala render 80%, bukan resolusi fisik layar. Faktor lebih rendah dapat membuat gambar kurang tajam atau UI game kurang nyaman."),
                InfoItem("Runtime Compiler", "Pilihan Verify, Speed Profile, Speed, dan Everything menjalankan mode kompilasi Android Runtime untuk package game. Speed dapat memakai penyimpanan lebih besar; Speed Profile memakai profil penggunaan. Dampaknya berkaitan dengan kompilasi aplikasi dan waktu persiapan, bukan peningkat FPS instan."),
                InfoItem("Trim Caches", "Meminta Android menjalankan trim-caches untuk paket. Sistem menentukan cache yang aman dihapus; fitur ini bukan pembersih RAM dan tidak menjamin FPS meningkat."),
                InfoItem("HWUI Renderer", "Pilihan SkiaGL, SkiaVK, Vulkan, atau OpenGLES mengatur jalur renderer HWUI sistem. Ini bukan tombol untuk mengganti engine grafis internal game dan dapat diabaikan oleh versi Android atau vendor tertentu."),
                InfoItem("ANGLE Driver", "Memilih konfigurasi ANGLE untuk package game jika Android dan driver perangkat mendukungnya. Hasil kompatibilitas serta performanya berbeda antar perangkat."),
                InfoItem("Composition Type", "Pilihan CPU, GPU, C2D, dan Dynamic mengatur properti komposisi sistem yang tersedia pada tuner. Vendor dapat mengabaikan properti tersebut atau membatasi perubahan."),
                InfoItem("Refresh Rate", "Memilih mode refresh rate yang dilaporkan layar. Refresh rate adalah jumlah pembaruan layar per detik dan tidak sama dengan FPS yang benar-benar dirender game. Batas aktual tetap dikendalikan Android/OEM."),
                InfoItem("Advanced Tweaks & Recovery", "Bagian lanjutan hanya menampilkan key Android yang terdokumentasi. Key tanpa nilai valid tidak dieksekusi. Pemeriksaan recovery membantu mendeteksi konfigurasi yang berubah atau ditimpa aplikasi lain dan mencoba memulihkan nilai yang tersimpan."),
                InfoItem("Crosshair & Display Profile", "Pengaturan profil juga mencakup crosshair overlay, posisi/bentuk/warna crosshair, preset warna layar, serta downscale manual yang tersedia di halaman pengaturan game."),
                InfoItem("Reset & Device Limits", "Tuner menyediakan reset downscale dan refresh rate. Downscale Game Mode memerlukan Android 12 atau lebih baru serta dukungan perangkat. Renderer HWUI, composition, dan refresh rate dapat berlaku global; ANGLE dipilih per package. Perubahan bisa ditolak sistem atau OEM.")
            )),
            GuideSection("03", "FLOATING PANEL", "Kontrol saat game berjalan", listOf(
                InfoItem("Live Session Header", "Header menampilkan identitas GS / Game Suite, CPU, temperatur, FPS, dan waktu lokal. Metrik yang tidak tersedia ditampilkan sebagai N/A. Panel dapat diciutkan atau ditutup dari tombol header."),
                InfoItem("Control Deck", "Pusat akses ke Quick System, Monitor Settings, Refresh Rate, Crosshair Live Editor, Macro Trigger, Sensitivity, Device Info, Voice Preview, dan Theme Studio."),
                InfoItem("Quick Switches", "Panel cepat berisi toggle Sensitivity dan Macro. Indikator ON/OFF menunjukkan status fitur yang dibaca dari engine atau penyimpanan konfigurasi."),
                InfoItem("Brightness & Volume", "Kontrol vertikal di sisi panel mengatur kecerahan layar Android dan volume media. Kecerahan membutuhkan izin WRITE_SETTINGS; volume mengikuti kontrol stream media perangkat."),
                InfoItem("System Toggles", "Quick System menyediakan Crosshair dan Monitor HUD, Do Not Disturb, Auto Brightness, Keep Screen On, serta Auto Rotate. Setiap toggle menampilkan ON/OFF; perubahan bergantung izin Android dan kemampuan perangkat."),
                InfoItem("Header Actions & Edge Handle", "Header berisi kontrol untuk membuka/menutup panel dan mengelola sesi. Handle kecil di tepi layar membuka kembali panel ketika panel utama diciutkan. Susunannya menyesuaikan orientasi layar.")
            )),
            GuideSection("04", "PANEL FEATURES", "Kegunaan setiap alat di dalam Floating Panel", listOf(
                InfoItem("Quick System", "Mengelola akses Wi-Fi dan Bluetooth yang diizinkan sistem serta mengambil screenshot. Status dibaca ulang setelah permintaan dikirim; Android dapat membatasi perubahan langsung pada versi tertentu."),
                InfoItem("Monitor Settings", "Menentukan indikator yang ditampilkan pada Monitor HUD, seperti CPU, GPU, RAM, temperatur, FPS, dan metrik lain yang tersedia. Setiap indikator dapat ditampilkan atau disembunyikan."),
                InfoItem("Refresh Rate", "Menampilkan refresh rate saat ini dan pilihan mode yang dilaporkan layar. Penerapan bergantung akses sistem dan nilai yang didukung perangkat."),
                InfoItem("Crosshair Live Editor", "Mengubah bentuk, ukuran, warna, dan posisi crosshair overlay. Editor menampilkan indikator posisi dan kontrol warna; tidak membaca atau mengubah isi layar game."),
                InfoItem("Macro Trigger", "Membuat maksimal dua trigger untuk pemetaan sentuhan ke target yang ditentukan pengguna. Engine membutuhkan Shizuku shell dan dukungan input perangkat. Fitur ini tidak merekam gerakan jari secara otomatis."),
                InfoItem("Sensitivity", "Mengatur skala sentuhan horizontal/vertikal, akselerasi berbasis kecepatan, serta area Left, All, atau Focus. Ketersediaan bergantung izin Shizuku, dukungan touchscreen, dan uinput pada kernel."),
                InfoItem("Device Info", "Menampilkan informasi aktual perangkat, versi Android, jumlah core CPU, total RAM, resolusi dan density layar, refresh rate, versi OpenGL ES, serta ABI."),
                InfoItem("Voice Preview", "Merekam sampel mikrofon singkat dan memutar pratinjau dengan efek seperti pitch up/down, robot, dan deep. Efek preview tidak mengganti input mikrofon game lain secara universal."),
                InfoItem("Offline Music", "Mengimpor file audio lokal melalui Library → Music Library. File disalin ke penyimpanan internal Game Suite sehingga dapat diputar tanpa streaming atau koneksi internet. Floating Panel hanya memilih lagu dan playlist yang sudah diimpor; tidak menyediakan import file dan tidak menambahkan tombol musik ke Quick Switches."),
                InfoItem("Music Playback & Vinyl Visual", "Library dapat memutar lagu langsung dengan animasi piringan hitam dan tone visual. Saat sesi game aktif, Advanced Tools menyediakan pemilihan track/playlist, play/pause, next/previous, repeat satu lagu, serta repeat playlist. Audio sesi dihentikan ketika Floating Panel/Overlay Service berakhir; animasi kecil panel hanya berjalan saat pemutaran aktif."),
                InfoItem("Theme Studio", "Mengubah warna aksen visual Game Suite, termasuk garis neon, ikon, slider, dan indikator yang memakai tema bersama.")
            )),
            GuideSection("05", "SESSION & PERFORMANCE", "Tools sesi dan optimasi aplikasi", listOf(
                InfoItem("Stopwatch, Play Time & Game Notes", "Stopwatch untuk pencatatan waktu, Play Time untuk durasi sesi, dan Game Notes untuk menyimpan catatan singkat selama bermain."),
                InfoItem("App Shortcuts", "Menambahkan shortcut aplikasi yang terpasang ke Floating Panel. Shortcut membuka aplikasi yang dipilih; daftar dapat dikelola dari panel shortcut."),
                InfoItem("Sumber metrik", "CPU dan RAM berasal dari pembacaan sistem. Temperatur bergantung sensor yang bisa diakses. FPS game pihak ketiga tidak selalu tersedia melalui API publik; ketika estimasi privileged tidak didukung, panel menampilkan N/A."),
                InfoItem("Optimasi UI & Background Work", "Animasi galaksi Library berjalan satu kali ketika game dipilih, memakai Canvas tanpa video latar atau blur berat, lalu berhenti setelah perpindahan halaman. Animasi dekoratif, pembacaan ping, dan refresh statistik halaman deploy dihentikan saat Activity tidak aktif, termasuk ketika game dibuka."),
                InfoItem("Penggunaan resource", "Floating Panel mengutamakan pembaruan metrik seperlunya, tampilan gelap, dan garis neon selektif. Efek visual tidak dapat menambah FPS game; tujuannya menjaga overhead Game Suite tetap rendah.")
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
                setOnClickListener { scroll.post { scroll.smoothScrollTo(0, anchors.getOrNull(index)?.top ?: 0) } }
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
        setContentView(root)
    }

    private fun buildSection(number: String, title: String, subtitle: String, items: List<InfoItem>): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GameSuiteLineDrawable(GameSuiteTheme.color(this@LibraryAboutActivity), dp(11).toFloat(), Color.argb(222, 12, 14, 19), 0.8f)
        }
        card.addView(TextView(this).apply {
            text = "$number  /  $title"
            textSize = 9f
            setTextColor(GameSuiteTheme.color(this@LibraryAboutActivity))
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.1f
        })
        card.addView(TextView(this).apply {
            text = subtitle
            textSize = 15f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(0, dp(4), 0, dp(7))
        })
        items.forEachIndexed { index, item ->
            val block = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(7), dp(8), dp(7))
                if (index > 0) setBackgroundColor(0x221C222C)
            }
            block.addView(TextView(this).apply {
                text = item.title
                textSize = 10f
                setTextColor(0xFFE8EBF1.toInt())
                typeface = Typeface.DEFAULT_BOLD
            })
            block.addView(TextView(this).apply {
                text = item.description
                textSize = 9f
                setTextColor(0xFFB6BFCA.toInt())
                setLineSpacing(dp(2).toFloat(), 1f)
                setPadding(0, dp(3), 0, 0)
            })
            card.addView(block, LinearLayout.LayoutParams(-1, -2).apply { topMargin = if (index == 0) 0 else dp(3) })
        }
        return card
    }

    private fun line(): View = View(this).apply {
        setBackgroundColor(0xFF36404B.toInt())
    }
}
