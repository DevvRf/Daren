package com.gamespace.app

import android.content.ClipData
import android.content.ClipDescription
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Shared local playlist editor for the Music Library and the in-game Floating Panel.
 * It never launches an Activity; all edits use the existing store and playback engine.
 */
class PlaylistEditorView(
    context: android.content.Context,
    private val playlistId: String,
    private val playbackOwner: String,
    private val compact: Boolean = false,
    private val onBack: () -> Unit,
    private val onMessage: (String) -> Unit
) : LinearLayout(context) {

    private val uiHandler = Handler(Looper.getMainLooper())
    private var addTracksExpanded = false
    private var statusText: TextView? = null
    private var playButton: TextView? = null
    private var repeatButton: TextView? = null

    private val playbackPulse = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            refreshPlaybackState()
            uiHandler.postDelayed(this, 750L)
        }
    }

    init {
        orientation = VERTICAL
        setPadding(dp(10), dp(8), dp(10), dp(12))
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF111827.toInt(), 0xFF171D2C.toInt(), 0xFF101521.toInt())
        ).apply {
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), 0x554C5D76)
        }
        render()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        uiHandler.removeCallbacks(playbackPulse)
        uiHandler.post(playbackPulse)
    }

    override fun onDetachedFromWindow() {
        uiHandler.removeCallbacks(playbackPulse)
        super.onDetachedFromWindow()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun playlist(): LocalMusicPlaylist? =
        MusicLibraryStore.playlists(context).firstOrNull { it.id == playlistId }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }

    private fun actionButton(value: String, primary: Boolean = false, action: () -> Unit): TextView =
        TextView(context).apply {
            text = value
            textSize = if (compact) 8f else 9f
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(if (primary) Color.WHITE else 0xFFD8E0EB.toInt())
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                if (primary) intArrayOf(0xFF34334A.toInt(), 0xFF242A3D.toInt())
                else intArrayOf(0xFF202A3A.toInt(), 0xFF171F2D.toInt())
            ).apply {
                cornerRadius = dp(9).toFloat()
                setStroke(dp(1), if (primary) 0xAA8791C9.toInt() else 0x554F6078)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    private fun sectionTitle(value: String, accent: Int): TextView =
        label(value, 8f, accent, true).apply {
            letterSpacing = 0.12f
            setPadding(dp(2), dp(12), 0, dp(6))
        }

    private fun rowBackground(accent: Int, alternate: Boolean): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (alternate) intArrayOf(0xE6222D40.toInt(), 0xE4182233.toInt())
            else intArrayOf(0xE51A2435.toInt(), 0xE4151D2C.toInt())
        ).apply {
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), (accent and 0x33FFFFFF) or 0x22000000)
        }

    private fun render() {
        removeAllViews()
        statusText = null
        playButton = null
        repeatButton = null

        val playlist = playlist()
        if (playlist == null) {
            addView(label("PLAYLIST NOT FOUND", 12f, Color.WHITE, true))
            addView(actionButton("← BACK", false, onBack), LayoutParams(-1, dp(38)).apply {
                topMargin = dp(10)
            })
            return
        }

        val accent = playlist.accentColor
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(actionButton("← BACK", false, onBack), LayoutParams(dp(72), dp(34)))
        val heading = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(9), 0, 0, 0)
        }
        heading.addView(label("PLAYLIST STUDIO", 7f, accent, true).apply {
            letterSpacing = 0.14f
        })
        heading.addView(label(playlist.name, if (compact) 14f else 17f, Color.WHITE, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        })
        header.addView(heading, LayoutParams(0, -2, 1f))
        addView(header, LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val hero = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(11), dp(10), dp(10), dp(10))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(accent and 0x55FFFFFF, 0xFF20283A.toInt(), 0xFF171E2C.toInt())
            ).apply {
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), 0x664C607B)
            }
        }
        val artwork = TextView(context).apply {
            text = "♫"
            textSize = 25f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(accent, 0xFF20283A.toInt())
            ).apply { cornerRadius = dp(10).toFloat() }
        }
        hero.addView(artwork, LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(10) })
        val heroInfo = LinearLayout(context).apply { orientation = VERTICAL }
        heroInfo.addView(label(playlist.profile + "  ·  " + playlist.trackIds.size + " TRACKS", 7f, accent, true))
        statusText = label("LOCAL MIX  ·  READY", 8f, 0xFFB7C2D1.toInt(), true).apply {
            setPadding(0, dp(4), 0, 0)
        }
        heroInfo.addView(statusText)
        hero.addView(heroInfo, LayoutParams(0, -2, 1f))
        addView(hero, LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val controls = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }
        playButton = actionButton("PLAY ALL", true) {
            val state = GameSuiteMusicPlayer.snapshot(context)
            val ok = if (state.playlistId == playlistId) {
                GameSuiteMusicPlayer.toggle(context, playbackOwner)
            } else {
                GameSuiteMusicPlayer.playPlaylist(context, playlistId, playbackOwner)
            }
            if (!ok) onMessage("Playlist kosong atau file audio tidak tersedia")
            refreshPlaybackState()
        }
        controls.addView(playButton, LayoutParams(0, dp(38), 1.2f).apply { marginEnd = dp(5) })
        controls.addView(actionButton("STOP", false) {
            if (GameSuiteMusicPlayer.snapshot(context).playlistId == playlistId) {
                GameSuiteMusicPlayer.stop()
            }
            refreshPlaybackState()
        }, LayoutParams(0, dp(38), 0.72f).apply { marginEnd = dp(5) })
        repeatButton = actionButton("REPEAT MIX · OFF", false) {
            val state = GameSuiteMusicPlayer.snapshot(context)
            GameSuiteMusicPlayer.setRepeatPlaylist(context, !state.repeatPlaylist)
            refreshPlaybackState()
        }
        controls.addView(repeatButton, LayoutParams(0, dp(38), 1.08f))
        addView(controls, LayoutParams(-1, dp(40)).apply { bottomMargin = dp(7) })

        addView(sectionTitle("TRACK ORDER  /  HOLD THE GRIP AND DRAG", accent))
        val tracks = playlist.trackIds.mapNotNull { id -> MusicLibraryStore.track(context, id) }
        if (tracks.isEmpty()) {
            addView(label("Playlist ini belum memiliki lagu. Tambahkan audio dari koleksi lokal.", 9f, 0xFF9AA8BA.toInt()).apply {
                setPadding(dp(8), dp(10), dp(8), dp(12))
            })
        } else {
            tracks.forEachIndexed { index, track ->
                addView(buildTrackRow(track, index, accent), LayoutParams(-1, -2).apply {
                    bottomMargin = dp(5)
                })
            }
        }

        val addLabel = if (addTracksExpanded) "−  HIDE TRACK PICKER" else "+  ADD TRACKS FROM LIBRARY"
        addView(actionButton(addLabel, false) {
            addTracksExpanded = !addTracksExpanded
            render()
        }, LayoutParams(-1, dp(36)).apply { topMargin = dp(3) })

        if (addTracksExpanded) {
            addView(sectionTitle("AVAILABLE LOCAL TRACKS", accent))
            val existing = playlist.trackIds.toSet()
            val candidates = MusicLibraryStore.tracks(context).filterNot { it.id in existing }
            if (candidates.isEmpty()) {
                addView(label("Semua lagu di Library sudah masuk ke playlist ini.", 8f, 0xFF9AA8BA.toInt()).apply {
                    setPadding(dp(7), dp(6), dp(7), dp(8))
                })
            } else {
                candidates.forEach { track ->
                    val row = LinearLayout(context).apply {
                        orientation = HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(8), dp(7), dp(7), dp(7))
                        background = rowBackground(accent, false)
                    }
                    val details = LinearLayout(context).apply { orientation = VERTICAL }
                    details.addView(label(track.title, 9f, Color.WHITE, true).apply {
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    })
                    details.addView(label(track.artist, 7f, 0xFF98A5B6.toInt()).apply {
                        setPadding(0, dp(2), 0, 0)
                    })
                    row.addView(details, LayoutParams(0, -2, 1f))
                    row.addView(actionButton("ADD  ＋", true) {
                        val count = MusicLibraryStore.addTracksToPlaylist(context, playlistId, listOf(track.id))
                        if (count > 0) {
                            GameSuiteMusicPlayer.onPlaylistChanged(context, playlistId)
                            onMessage("Lagu ditambahkan ke " + playlist.name)
                            render()
                        }
                    }, LayoutParams(dp(70), dp(31)))
                    addView(row, LayoutParams(-1, -2).apply { topMargin = dp(4) })
                }
            }
        }

        addView(label("Perubahan urutan tersimpan otomatis di perangkat ini.", 7f, 0xFF758397.toInt()).apply {
            setPadding(dp(2), dp(10), dp(2), 0)
        })
        refreshPlaybackState()
    }

    private fun buildTrackRow(track: LocalMusicTrack, index: Int, accent: Int): View {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(7), dp(7), dp(7), dp(7))
            background = rowBackground(accent, index % 2 == 0)
        }
        row.addView(label((index + 1).toString().padStart(2, '0'), 8f, accent, true).apply {
            gravity = Gravity.CENTER
        }, LayoutParams(dp(27), dp(34)))

        val details = LinearLayout(context).apply { orientation = VERTICAL }
        details.addView(label(track.title, 9f, Color.WHITE, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        details.addView(label(track.artist + "  ·  " + MusicLibraryStore.durationLabel(track.durationMs), 7f, 0xFF98A5B6.toInt()).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        })
        row.addView(details, LayoutParams(0, -2, 1f).apply { marginStart = dp(5) })

        val grip = label("⠿", 18f, accent, true).apply {
            gravity = Gravity.CENTER
            contentDescription = "Tahan lalu seret untuk mengubah urutan"
            isClickable = true
            isFocusable = true
            setOnLongClickListener {
                runCatching {
                    row.startDragAndDrop(
                        ClipData.newPlainText("playlist-track", track.id),
                        View.DragShadowBuilder(row),
                        track.id,
                        0
                    )
                }.getOrDefault(false)
            }
        }
        row.addView(grip, LayoutParams(dp(30), dp(36)))
        row.addView(actionButton("▶", true) {
            val ok = GameSuiteMusicPlayer.playPlaylistTrack(context, playlistId, track.id, playbackOwner)
            if (!ok) onMessage("File audio tidak ditemukan")
            refreshPlaybackState()
        }, LayoutParams(dp(34), dp(32)).apply { marginStart = dp(3) })
        row.addView(actionButton("×", false) {
            val removed = MusicLibraryStore.removeTrackFromPlaylist(context, playlistId, track.id)
            if (removed) {
                GameSuiteMusicPlayer.onPlaylistChanged(context, playlistId)
                onMessage("Lagu dihapus dari playlist")
                render()
            }
        }, LayoutParams(dp(31), dp(32)).apply { marginStart = dp(4) })

        row.setOnDragListener { target, event ->
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED ->
                    event.clipDescription?.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) == true
                DragEvent.ACTION_DRAG_ENTERED -> {
                    target.alpha = 0.66f
                    true
                }
                DragEvent.ACTION_DRAG_EXITED -> {
                    target.alpha = 1f
                    true
                }
                DragEvent.ACTION_DROP -> {
                    target.alpha = 1f
                    val draggedId = event.localState as? String
                    if (!draggedId.isNullOrBlank() && draggedId != track.id) {
                        val moved = MusicLibraryStore.moveTrackInPlaylist(context, playlistId, draggedId, track.id)
                        if (moved) {
                            GameSuiteMusicPlayer.onPlaylistChanged(context, playlistId)
                            onMessage("Urutan playlist diperbarui")
                            render()
                        }
                    }
                    true
                }
                DragEvent.ACTION_DRAG_ENDED -> {
                    target.alpha = 1f
                    true
                }
                else -> true
            }
        }
        return row
    }

    private fun refreshPlaybackState() {
        val state = GameSuiteMusicPlayer.snapshot(context)
        val belongs = state.playlistId == playlistId
        statusText?.text = when {
            state.preparing && belongs -> "PREPARING LOCAL AUDIO…"
            state.playing && belongs -> "NOW PLAYING  ·  " + state.position + "/" + state.queueSize
            state.track != null && belongs -> "PAUSED  ·  " + state.position + "/" + state.queueSize
            else -> "LOCAL MIX  ·  READY"
        }
        playButton?.text = when {
            !belongs -> "PLAY ALL"
            state.preparing -> "LOADING…"
            state.playing -> "PAUSE"
            state.track != null -> "RESUME"
            else -> "PLAY ALL"
        }
        repeatButton?.text = "REPEAT MIX  ·  " + if (state.repeatPlaylist) "ON" else "OFF"
    }
}