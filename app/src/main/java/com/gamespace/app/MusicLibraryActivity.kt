package com.gamespace.app

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/** Local-only music library. Imported files are copied into private app storage for offline playback. */
class MusicLibraryActivity : GameSuiteActivity() {
    companion object { private const val REQUEST_AUDIO = 7401 }

    private val handler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private var screenActive = false
    private var accent = 0xFFFF526F.toInt()

    private lateinit var nowTitle: TextView
    private lateinit var nowArtist: TextView
    private lateinit var playbackStatus: TextView
    private lateinit var vinyl: VinylRecordView
    private lateinit var tone: MusicToneView
    private lateinit var playPause: TextView
    private lateinit var trackContainer: LinearLayout
    private lateinit var playlistContainer: LinearLayout
    private lateinit var libraryCount: TextView

    private val uiPulse = object : Runnable {
        override fun run() {
            if (!screenActive || isFinishing || isDestroyed) return
            updatePlaybackUi()
            handler.postDelayed(this, 650L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        accent = GameSuiteTheme.color(this)
        setContentView(buildScreen())
        renderLibrary()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun buildScreen(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(13), dp(18), dp(13))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.argb(185, 5, 7, 11), Color.argb(174, 10, 13, 19), Color.argb(185, 5, 7, 11))
            )
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(TextView(this).apply {
            text = "CUBEREACTOR MUSIC  /  LIBRARY"
            textSize = 19f
            letterSpacing = 0.16f
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        brand.addView(TextView(this).apply {
            text = "OFFLINE AUDIO  ·  COLLECTION & PLAYLISTS"
            textSize = 8f
            letterSpacing = 0.16f
            setTextColor(0xFF9BA5B4.toInt())
            setPadding(0, dp(3), 0, 0)
        })
        header.addView(brand, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(actionButton("‹  LIBRARY", false) { finish() },
            LinearLayout.LayoutParams(dp(86), dp(40)).apply { marginEnd = dp(6) })
        header.addView(actionButton("＋  IMPORT MUSIC", true) { launchAudioPicker() },
            LinearLayout.LayoutParams(dp(160), dp(40)))
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))

        root.addView(View(this).apply { setBackgroundColor(0x443E4A59) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                topMargin = dp(7)
                bottomMargin = dp(11)
            })

        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xE623151E.toInt(), 0xE8171E2A.toInt(), 0xE90C121B.toInt())).apply { cornerRadius = dp(18).toFloat(); setStroke(dp(1), 0x775A647F) }
        }
        hero.addView(TextView(this).apply {
            text = "NOW PLAYING"
            textSize = 8f
            letterSpacing = 0.18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(accent)
        })
        vinyl = VinylRecordView(this).apply { setAccentColor(accent) }
        hero.addView(vinyl, LinearLayout.LayoutParams(dp(142), dp(142)).apply {
            topMargin = dp(7)
            bottomMargin = dp(8)
        })
        nowTitle = TextView(this).apply {
            text = "No track selected"
            textSize = 14f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        hero.addView(nowTitle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        nowArtist = TextView(this).apply {
            text = "Select a song from your Library"
            textSize = 9f
            gravity = Gravity.CENTER
            maxLines = 1
            setTextColor(0xFF9AA4B2.toInt())
            setPadding(0, dp(3), 0, dp(4))
        }
        hero.addView(nowArtist, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        tone = MusicToneView(this).apply {
            setAccentColor(accent)
            setFrameInterval(16L)
        }
        hero.addView(tone, LinearLayout.LayoutParams(dp(132), dp(22)))
        playbackStatus = TextView(this).apply {
            text = "READY  ·  LOCAL AUDIO"
            textSize = 8f
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setTextColor(accent)
            setPadding(0, dp(6), 0, dp(5))
        }
        hero.addView(playbackStatus)

        val transport = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        transport.addView(actionButton("PREV", false) {
            GameSuiteMusicPlayer.previous(this@MusicLibraryActivity)
            updatePlaybackUi()
        }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(4) })
        playPause = actionButton("PLAY", true) {
            if (!GameSuiteMusicPlayer.toggle(this@MusicLibraryActivity, GameSuiteMusicPlayer.OWNER_LIBRARY)) {
                showToast("Pilih lagu terlebih dahulu")
            }
            updatePlaybackUi()
        }
        transport.addView(playPause, LinearLayout.LayoutParams(0, dp(38), 1.25f).apply {
            marginStart = dp(3)
            marginEnd = dp(3)
        })
        transport.addView(actionButton("NEXT", false) {
            GameSuiteMusicPlayer.next(this@MusicLibraryActivity)
            updatePlaybackUi()
        }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginStart = dp(4) })
        hero.addView(transport, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)).apply {
            topMargin = dp(5)
        })

        val heroScroll = ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
        }
        heroScroll.addView(hero, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        body.addView(heroScroll, LinearLayout.LayoutParams(dp(258), ViewGroup.LayoutParams.MATCH_PARENT).apply {
            marginEnd = dp(12)
        })

        val library = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(10), dp(13), dp(9))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xEF171D2C.toInt(), 0xEE20182B.toInt(), 0xED101824.toInt())).apply { cornerRadius = dp(18).toFloat(); setStroke(dp(1), 0x554B5367) }
        }
        val libraryHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        libraryHeader.addView(TextView(this).apply {
            text = "COLLECTION  /  ALL TRACKS"
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.13f
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        libraryCount = TextView(this).apply {
            text = "0 TRACKS"
            textSize = 8f
            setTextColor(accent)
        }
        libraryHeader.addView(libraryCount)
        library.addView(libraryHeader)

        val tracksScroll = ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        trackContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(7), dp(3), dp(6))
        }
        tracksScroll.addView(trackContainer)
        library.addView(tracksScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val playlistHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        playlistHeader.addView(TextView(this).apply {
            text = "PLAYLISTS  /  YOUR MIXES"
            textSize = 9f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(accent)
            letterSpacing = 0.12f
        }, LinearLayout.LayoutParams(0, dp(28), 1f))
        playlistHeader.addView(actionButton("＋ NEW", false) { createPlaylistDialog() },
            LinearLayout.LayoutParams(dp(83), dp(30)))
        playlistHeader.addView(actionButton("STUDIO", false) { managePlaylistsDialog() },
            LinearLayout.LayoutParams(dp(91), dp(30)).apply { marginStart = dp(5) })
        library.addView(playlistHeader, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)))
        val playlistScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        playlistContainer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        playlistScroll.addView(playlistContainer)
        library.addView(playlistScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(78)))

        body.addView(library, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(TextView(this).apply {
            text = "LOCAL AUDIO  ·  PRIVATE STORAGE  ·  NO STREAMING OR NETWORK REQUIRED"
            textSize = 7f
            letterSpacing = 0.08f
            setTextColor(0xFF6F7A89.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(7), 0, 0)
        })
        return root
    }

    private fun actionButton(label: String, primary: Boolean, action: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 8.5f
            letterSpacing = 0.06f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (primary) Color.WHITE else 0xFFE2E7EE.toInt())
            background = GameSuiteLineDrawable(
                accent, dp(10).toFloat(),
                if (primary) 0xEE24121C.toInt() else 0xC9171A23.toInt(),
                if (primary) 0.92f else 0.35f
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
    }

    private fun launchAudioPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        runCatching { startActivityForResult(intent, REQUEST_AUDIO) }
            .onFailure { showToast("Pemilih file tidak tersedia") }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_AUDIO || resultCode != RESULT_OK || data == null) return
        val selected = linkedSetOf<Uri>()
        data.clipData?.let { clip ->
            for (index in 0 until clip.itemCount) selected.add(clip.getItemAt(index).uri)
        }
        data.data?.let(selected::add)
        if (selected.isEmpty()) return

        showToast("Mengimpor ${selected.size} file audio…")
        ioExecutor.execute {
            var added = 0
            var failures = 0
            selected.forEach { uri ->
                try {
                    MusicLibraryStore.importAudio(this@MusicLibraryActivity, uri)
                    added++
                } catch (_: Throwable) {
                    failures++
                }
            }
            runOnUiThread {
                renderLibrary()
                showToast(if (failures == 0) "$added lagu berhasil ditambahkan" else "$added berhasil · $failures gagal")
            }
        }
    }

    private fun createPlaylistDialog() {
        val nameInput = EditText(this).apply {
            hint = "Playlist title"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF8D96A4.toInt())
        }
        nameInput.hint = "Nama playlist, mis. NIGHT DRIVE"
        AlertDialog.Builder(this)
            .setTitle("CREATE PLAYLIST")
            .setMessage("Buat judul playlist sendiri. Lagu bisa ditambahkan sekarang atau kapan saja nanti.")
            .setView(nameInput)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("CREATE") { _, _ ->
                val name = nameInput.text?.toString().orEmpty().trim()
                if (name.isBlank()) {
                    showToast("Masukkan judul playlist")
                } else {
                    val playlist = MusicLibraryStore.createPlaylist(this, name, emptyList())
                    if (playlist == null) showToast("Playlist tidak dapat dibuat")
                    else {
                        renderLibrary()
                        showToast("Playlist ${playlist.name} dibuat")
                        addTracksToPlaylistDialog(playlist)
                    }
                }
            }
            .show()
    }

    private fun choosePlaylistTracks(name: String, tracks: List<LocalMusicTrack>) {
        val checked = BooleanArray(tracks.size) { false }
        val names = tracks.map { "${it.title}  ·  ${it.artist}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("TRACKS  /  $name")
            .setMultiChoiceItems(names, checked) { _, index, selected -> checked[index] = selected }
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("CREATE") { _, _ ->
                val ids = tracks.filterIndexed { index, _ -> checked[index] }.map { it.id }
                val playlist = MusicLibraryStore.createPlaylist(this, name, ids)
                if (playlist == null) showToast("Pilih minimal satu lagu")
                else {
                    renderLibrary()
                    showToast("Playlist ${playlist.name} dibuat")
                }
            }
            .show()
    }

    private fun addTracksToPlaylistDialog(playlist: LocalMusicPlaylist) {
        val tracks = MusicLibraryStore.tracks(this)
        if (tracks.isEmpty()) {
            showToast("Import musik terlebih dahulu")
            return
        }
        val already = playlist.trackIds.toSet()
        val candidates = tracks.filterNot { it.id in already }
        if (candidates.isEmpty()) {
            showToast("Semua lagu sudah ada di playlist ini")
            return
        }
        val checked = BooleanArray(candidates.size)
        val labels = candidates.map { "${it.title}  ·  ${it.artist}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("ADD TRACKS  /  ${playlist.name}")
            .setMultiChoiceItems(labels, checked) { _, index, selected -> checked[index] = selected }
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("ADD") { _, _ ->
                val ids = candidates.filterIndexed { index, _ -> checked[index] }.map { it.id }
                val added = MusicLibraryStore.addTracksToPlaylist(this, playlist.id, ids)
                if (added > 0) {
                    renderLibrary()
                    showToast("$added lagu ditambahkan")
                } else {
                    showToast("Pilih lagu yang ingin ditambahkan")
                }
            }
            .show()
    }

    private fun managePlaylistsDialog() {
        val playlists = MusicLibraryStore.playlists(this)
        if (playlists.isEmpty()) {
            showToast("Belum ada mix. Buat satu dari tombol NEW.")
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(13))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF171B28.toInt(), 0xFF21182B.toInt(), 0xFF101722.toInt())
            ).apply {
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), 0x664D596D)
            }
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val heading = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        heading.addView(TextView(this).apply {
            text = "MIX CONTROL  /  LIBRARY STUDIO"
            textSize = 8f
            letterSpacing = 0.16f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(accent)
        })
        heading.addView(TextView(this).apply {
            text = "Your Playlists"
            textSize = 19f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, dp(3), 0, 0)
        })
        header.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(this).apply {
            text = "${playlists.size.toString().padStart(2, '0')} MIXES"
            textSize = 8f
            letterSpacing = 0.12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFBAC5D4.toInt())
            background = GameSuiteLineDrawable(accent, dp(9).toFloat(), 0xFF242536.toInt(), 0.42f)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        })
        root.addView(header, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        root.addView(View(this).apply { setBackgroundColor(0x334E5A6D) },
            LinearLayout.LayoutParams(-1, dp(1)).apply { bottomMargin = dp(10) })

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: AlertDialog
        playlists.forEachIndexed { index, playlist ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GameSuiteLineDrawable(
                    playlist.accentColor, dp(13).toFloat(),
                    if (index % 2 == 0) 0xE8212636.toInt() else 0xE51B2230.toInt(), 0.48f
                )
            }
            val headingRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val artwork = FrameLayout(this).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(playlist.accentColor, 0xFF171B29.toInt())
                ).apply {
                    cornerRadius = dp(9).toFloat()
                    setStroke(dp(1), 0x668D9AAD)
                }
            }
            artwork.addView(TextView(this).apply {
                text = "♪"
                textSize = 22f
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
            }, FrameLayout.LayoutParams(-1, -1))
            headingRow.addView(artwork, LinearLayout.LayoutParams(dp(43), dp(43)).apply {
                marginEnd = dp(10)
            })
            val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            details.addView(TextView(this).apply {
                text = playlist.name
                textSize = 12f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                setTextColor(Color.WHITE)
            })
            details.addView(TextView(this).apply {
                text = "${playlist.profile}  ·  ${playlist.trackIds.size} TRACKS"
                textSize = 7.5f
                letterSpacing = 0.08f
                setTextColor(playlist.accentColor)
                setPadding(0, dp(4), 0, 0)
            })
            headingRow.addView(details, LinearLayout.LayoutParams(0, -2, 1f))
            headingRow.addView(TextView(this).apply {
                text = "#${(index + 1).toString().padStart(2, '0')}"
                textSize = 8f
                letterSpacing = 0.10f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFF9CA8B9.toInt())
            })
            row.addView(headingRow)
            val actions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            actions.addView(actionButton("PLAY MIX", true) {
                if (!GameSuiteMusicPlayer.playPlaylist(this@MusicLibraryActivity, playlist.id, GameSuiteMusicPlayer.OWNER_LIBRARY)) {
                    showToast("Playlist kosong atau file tidak tersedia")
                }
                updatePlaybackUi()
            }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(6); topMargin = dp(9) })
            actions.addView(actionButton("EDIT PROFILE", false) {
                editPlaylistProfileDialog(playlist)
            }, LinearLayout.LayoutParams(0, dp(36), 1.18f).apply { marginEnd = dp(6); topMargin = dp(9) })
            actions.addView(actionButton("REMOVE", false) {
                AlertDialog.Builder(this@MusicLibraryActivity)
                    .setTitle("REMOVE MIX?")
                    .setMessage("'${playlist.name}' akan dihapus dari daftar playlist. File audio tetap tersimpan di Library.")
                    .setNegativeButton("KEEP", null)
                    .setPositiveButton("REMOVE") { _, _ ->
                        MusicLibraryStore.deletePlaylist(this@MusicLibraryActivity, playlist.id)
                        GameSuiteMusicPlayer.onPlaylistChanged(this@MusicLibraryActivity, playlist.id)
                        dialog.dismiss()
                        renderLibrary()
                        if (MusicLibraryStore.playlists(this@MusicLibraryActivity).isNotEmpty()) managePlaylistsDialog()
                    }.show()
            }, LinearLayout.LayoutParams(0, dp(36), 0.82f).apply { topMargin = dp(9) })
            row.addView(actions)
            row.addView(actionButton("＋  ADD TRACKS TO PLAYLIST", false) {
                dialog.dismiss()
                addTracksToPlaylistDialog(playlist)
            }, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(6) })
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(-1, dp(292)))
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        footer.addView(TextView(this).apply {
            text = "LOCAL PLAYLISTS  ·  STORED ON THIS DEVICE"
            textSize = 7f
            letterSpacing = 0.08f
            setTextColor(0xFF8491A3.toInt())
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        footer.addView(actionButton("DONE", true) { dialog.dismiss() },
            LinearLayout.LayoutParams(dp(88), dp(38)))
        root.addView(footer, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })

        dialog = AlertDialog.Builder(this).create()
        dialog.setView(root)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setDimAmount(0.72f)
            setLayout((resources.displayMetrics.widthPixels * 0.86f).toInt().coerceAtMost(dp(620)),
                ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    private fun editPlaylistProfileDialog(playlist: LocalMusicPlaylist) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(7), dp(12), dp(4))
        }
        val name = EditText(this).apply {
            setSingleLine(true)
            setText(playlist.name)
            hint = "Mix name"
            textSize = 12f
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF8995A8.toInt())
            background = GameSuiteLineDrawable(playlist.accentColor, dp(10).toFloat(), 0xFF171D29.toInt(), 0.4f)
            setPadding(dp(11), dp(7), dp(11), dp(7))
        }
        wrap.addView(TextView(this).apply {
            text = "MIX TITLE"
            textSize = 8f
            letterSpacing = 0.12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF9CA8B9.toInt())
        })
        wrap.addView(name, LinearLayout.LayoutParams(-1, dp(43)).apply { topMargin = dp(5) })
        wrap.addView(TextView(this).apply {
            text = "VISUAL PROFILE"
            textSize = 8f
            letterSpacing = 0.12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF9CA8B9.toInt())
            setPadding(0, dp(13), 0, dp(7))
        })
        val profiles = listOf(
            Triple("NIGHT DRIVE", "After dark", 0xFFFF5677.toInt()),
            Triple("FOCUS MODE", "Low distraction", 0xFF8B78FF.toInt()),
            Triple("WAVE ROOM", "Cool and calm", 0xFF37D6C4.toInt()),
            Triple("BOSS RUN", "High energy", 0xFFFFB454.toInt())
        )
        var selectedProfile = profiles.firstOrNull { it.first == playlist.profile } ?: profiles.first()
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        profiles.forEach { profile ->
            val chip = TextView(this).apply {
                text = profile.first
                textSize = 7f
                gravity = Gravity.CENTER
                maxLines = 1
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                background = GameSuiteLineDrawable(profile.third, dp(9).toFloat(), 0xFF151A26.toInt(),
                    if (selectedProfile == profile) 0.9f else 0.22f)
                setPadding(dp(5), dp(10), dp(5), dp(10))
                isClickable = true
                setOnClickListener {
                    selectedProfile = profile
                    for (i in 0 until row.childCount) {
                        val child = row.getChildAt(i) as TextView
                        val active = profiles[i] == selectedProfile
                        child.background = GameSuiteLineDrawable(profiles[i].third, dp(9).toFloat(),
                            0xFF151A26.toInt(), if (active) 0.95f else 0.20f)
                        child.alpha = if (active) 1f else 0.62f
                    }
                }
                alpha = if (selectedProfile == profile) 1f else 0.62f
            }
            row.addView(chip, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                if (profile != profiles.last()) marginEnd = dp(5)
            })
        }
        wrap.addView(row)
        AlertDialog.Builder(this)
            .setTitle("EDIT PLAYLIST PROFILE")
            .setMessage("Ubah nama dan warna identitas mix ini.")
            .setView(wrap)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("SAVE PROFILE") { _, _ ->
                val ok = MusicLibraryStore.updatePlaylistProfile(
                    this, playlist.id, name.text?.toString().orEmpty(),
                    selectedProfile.first, selectedProfile.third
                )
                if (ok) {
                    renderLibrary()
                    showToast("Profil playlist diperbarui")
                } else showToast("Nama mix tidak boleh kosong")
            }
            .show()
    }

    private fun renderLibrary() {
        if (!::trackContainer.isInitialized) return
        val tracks = MusicLibraryStore.tracks(this)
        trackContainer.removeAllViews()
        libraryCount.text = "${tracks.size} TRACKS"
        if (tracks.isEmpty()) {
            trackContainer.addView(TextView(this).apply {
                text = "Your local sound collection is empty.\nImport music files stored on this device."
                textSize = 11f
                setTextColor(0xFF9BA5B4.toInt())
                setPadding(dp(7), dp(17), dp(7), dp(17))
            })
        } else {
            tracks.forEachIndexed { index, track ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(9), dp(7), dp(7), dp(7))
                    background = GameSuiteLineDrawable(
                        accent, dp(11).toFloat(),
                        if (index % 2 == 0) 0xD9161A24.toInt() else 0xC910141D.toInt(),
                        0.23f
                    )
                    isClickable = true
                    setOnClickListener { playTrack(track) }
                }
                val textBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                textBox.addView(TextView(this).apply {
                    text = track.title
                    textSize = 10.5f
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                })
                textBox.addView(TextView(this).apply {
                    text = "${track.artist}  ·  ${MusicLibraryStore.durationLabel(track.durationMs)}"
                    textSize = 8f
                    maxLines = 1
                    setTextColor(0xFF929CAA.toInt())
                    setPadding(0, dp(2), 0, 0)
                })
                row.addView(textBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(actionButton("▶", true) { playTrack(track) },
                    LinearLayout.LayoutParams(dp(43), dp(32)).apply { marginStart = dp(6) })
                row.addView(actionButton("×", false) {
                    GameSuiteMusicPlayer.stopIfOwner(this@MusicLibraryActivity, GameSuiteMusicPlayer.OWNER_LIBRARY)
                    MusicLibraryStore.removeTrack(this@MusicLibraryActivity, track.id)
                    renderLibrary()
                }, LinearLayout.LayoutParams(dp(34), dp(32)).apply { marginStart = dp(5) })
                trackContainer.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(5)
                })
            }
        }

        playlistContainer.removeAllViews()
        val playlists = MusicLibraryStore.playlists(this)
        if (playlists.isEmpty()) {
            playlistContainer.addView(TextView(this).apply {
                text = "No mixes yet  ·  create your first playlist"
                textSize = 8.5f
                setTextColor(0xFF8993A1.toInt())
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), 0, 0, 0)
            })
        } else {
            playlists.forEachIndexed { index, playlist ->
                val mix = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(9), dp(6), dp(9), dp(5))
                    background = GameSuiteLineDrawable(
                        playlist.accentColor, dp(11).toFloat(),
                        if (index % 2 == 0) 0xE51A2030.toInt() else 0xE4181D2B.toInt(), 0.58f
                    )
                }
                mix.addView(TextView(this).apply {
                    text = playlist.profile
                    textSize = 6.5f
                    letterSpacing = 0.10f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(playlist.accentColor)
                })
                mix.addView(TextView(this).apply {
                    text = playlist.name
                    textSize = 9f
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                    setPadding(0, dp(3), 0, 0)
                })
                mix.addView(TextView(this).apply {
                    text = playlist.trackIds.size.toString() + " TRACKS  ·  OPEN PLAYLIST STUDIO  →"
                    textSize = 6.5f
                    setTextColor(0xFFB7C0CE.toInt())
                    setPadding(0, dp(4), 0, 0)
                })
                mix.isClickable = true
                mix.setOnClickListener { openPlaylistEditor(playlist.id) }
                playlistContainer.addView(mix, LinearLayout.LayoutParams(dp(168), dp(70)).apply {
                    marginEnd = dp(7)
                })
            }
        }
        updatePlaybackUi()
    }

    private fun openPlaylistEditor(playlistId: String) {
        lateinit var dialog: AlertDialog
        val editor = PlaylistEditorView(
            context = this,
            playlistId = playlistId,
            playbackOwner = GameSuiteMusicPlayer.OWNER_LIBRARY,
            compact = false,
            onBack = { dialog.dismiss() },
            onMessage = ::showToast
        )
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            setPadding(dp(8), dp(8), dp(8), dp(8))
            addView(editor, ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        dialog = AlertDialog.Builder(this).create()
        dialog.setView(scroll)
        dialog.setOnDismissListener {
            renderLibrary()
            updatePlaybackUi()
        }
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setDimAmount(0.72f)
            setLayout(
                (resources.displayMetrics.widthPixels * 0.92f).toInt(),
                (resources.displayMetrics.heightPixels * 0.84f).toInt()
            )
        }
    }

    private fun playTrack(track: LocalMusicTrack) {
        if (!GameSuiteMusicPlayer.playTrack(this, track.id, GameSuiteMusicPlayer.OWNER_LIBRARY)) {
            showToast("File audio tidak ditemukan")
        }
        updatePlaybackUi()
    }

    private fun updatePlaybackUi() {
        if (!::nowTitle.isInitialized) return
        val state = GameSuiteMusicPlayer.snapshot(this)
        nowTitle.text = state.track?.title ?: "No track selected"
        nowArtist.text = state.track?.artist ?: "Select a song from your Library"
        playbackStatus.text = when {
            state.preparing -> "LOADING  ·  LOCAL AUDIO"
            state.playing -> "PLAYING  ·  ${state.position}/${state.queueSize}  ·  ${state.queueTitle}"
            state.track != null -> "PAUSED  ·  ${state.queueTitle}"
            else -> "READY  ·  LOCAL AUDIO"
        }
        playPause.text = if (state.playing) "PAUSE" else "PLAY"
        vinyl.active = state.playing
        tone.active = state.playing
    }

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    override fun onResume() {
        super.onResume()
        val selectedAccent = GameSuiteTheme.color(this)
        if (selectedAccent != accent) {
            accent = selectedAccent
            if (::vinyl.isInitialized) vinyl.setAccentColor(accent)
            if (::tone.isInitialized) tone.setAccentColor(accent)
            if (::trackContainer.isInitialized) renderLibrary()
        }
        screenActive = true
        handler.removeCallbacks(uiPulse)
        handler.post(uiPulse)
    }

    override fun onPause() {
        screenActive = false
        handler.removeCallbacks(uiPulse)
        super.onPause()
    }

    override fun onStop() {
        GameSuiteMusicPlayer.stopIfOwner(this, GameSuiteMusicPlayer.OWNER_LIBRARY)
        super.onStop()
    }

    override fun onDestroy() {
        screenActive = false
        handler.removeCallbacksAndMessages(null)
        GameSuiteMusicPlayer.stopIfOwner(this, GameSuiteMusicPlayer.OWNER_LIBRARY)
        ioExecutor.shutdownNow()
        super.onDestroy()
    }
}
