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
                intArrayOf(Color.rgb(5, 8, 15), Color.rgb(14, 10, 20), Color.rgb(5, 8, 15))
            )
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(TextView(this).apply {
            text = "GS  /  SOUND ARCHIVE"
            textSize = 17f
            letterSpacing = 0.13f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        brand.addView(TextView(this).apply {
            text = "OFFLINE MUSIC  ·  YOUR LOCAL COLLECTION"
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
            background = GameSuiteLineDrawable(accent, dp(18).toFloat(), 0xE80D111A.toInt(), 0.86f)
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
            setFrameInterval(150L)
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

        body.addView(hero, LinearLayout.LayoutParams(dp(258), ViewGroup.LayoutParams.MATCH_PARENT).apply {
            marginEnd = dp(12)
        })

        val library = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(10), dp(13), dp(9))
            background = GameSuiteLineDrawable(accent, dp(18).toFloat(), 0xD90D1119.toInt(), 0.48f)
        }
        val libraryHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        libraryHeader.addView(TextView(this).apply {
            text = "YOUR COLLECTION"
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
            text = "PLAYLISTS"
            textSize = 9f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(accent)
            letterSpacing = 0.12f
        }, LinearLayout.LayoutParams(0, dp(28), 1f))
        playlistHeader.addView(actionButton("＋ NEW", false) { createPlaylistDialog() },
            LinearLayout.LayoutParams(dp(83), dp(30)))
        playlistHeader.addView(actionButton("MANAGE", false) { managePlaylistsDialog() },
            LinearLayout.LayoutParams(dp(91), dp(30)).apply { marginStart = dp(5) })
        library.addView(playlistHeader, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)))
        val playlistScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        playlistContainer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        playlistScroll.addView(playlistContainer)
        library.addView(playlistScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)))

        body.addView(library, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(TextView(this).apply {
            text = "IMPORTED FILES ARE COPIED TO THIS DEVICE  ·  NO STREAMING  ·  NO NETWORK REQUIRED"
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
        val tracks = MusicLibraryStore.tracks(this)
        if (tracks.isEmpty()) {
            showToast("Tambahkan musik terlebih dahulu")
            return
        }
        val nameInput = EditText(this).apply {
            hint = "Playlist name"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF8D96A4.toInt())
        }
        AlertDialog.Builder(this)
            .setTitle("CREATE PLAYLIST")
            .setMessage("Beri nama playlist. Setelah itu pilih lagu yang ingin dimasukkan.")
            .setView(nameInput)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("NEXT") { _, _ ->
                val name = nameInput.text?.toString().orEmpty().trim()
                if (name.isBlank()) showToast("Nama playlist belum diisi")
                else choosePlaylistTracks(name, tracks)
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

    private fun managePlaylistsDialog() {
        val playlists = MusicLibraryStore.playlists(this)
        if (playlists.isEmpty()) {
            showToast("Belum ada playlist")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("MANAGE PLAYLISTS")
            .setItems(playlists.map { "${it.name}  ·  ${it.trackIds.size} tracks" }.toTypedArray()) { _, index ->
                val selected = playlists[index]
                AlertDialog.Builder(this)
                    .setTitle(selected.name)
                    .setItems(arrayOf("PLAY PLAYLIST", "DELETE PLAYLIST")) { _, action ->
                        if (action == 0) {
                            if (!GameSuiteMusicPlayer.playPlaylist(this, selected.id, GameSuiteMusicPlayer.OWNER_LIBRARY)) {
                                showToast("Playlist kosong atau file tidak tersedia")
                            }
                            updatePlaybackUi()
                        } else {
                            MusicLibraryStore.deletePlaylist(this, selected.id)
                            renderLibrary()
                        }
                    }
                    .setNegativeButton("CANCEL", null)
                    .show()
            }
            .setNegativeButton("CLOSE", null)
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
                text = "No playlists yet"
                textSize = 8f
                setTextColor(0xFF8993A1.toInt())
                gravity = Gravity.CENTER_VERTICAL
            })
        } else {
            playlists.forEach { playlist ->
                playlistContainer.addView(actionButton("▶  ${playlist.name}", false) {
                    if (!GameSuiteMusicPlayer.playPlaylist(this, playlist.id, GameSuiteMusicPlayer.OWNER_LIBRARY)) {
                        showToast("Playlist kosong atau file tidak tersedia")
                    }
                    updatePlaybackUi()
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)).apply {
                    marginEnd = dp(6)
                })
            }
        }
        updatePlaybackUi()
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
