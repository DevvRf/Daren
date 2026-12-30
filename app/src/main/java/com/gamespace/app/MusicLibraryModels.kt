package com.gamespace.app

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class LocalMusicTrack(
    val id: String,
    val title: String,
    val artist: String,
    val fileName: String,
    val durationMs: Long,
    val sizeBytes: Long
)

data class LocalMusicPlaylist(
    val id: String,
    val name: String,
    val trackIds: List<String>,
    val profile: String = "CURATED MIX",
    val accentColor: Int = 0xFFFF526F.toInt()
)

object MusicLibraryStore {
    private const val PREFS = "gamesuite_offline_music"
    private const val TRACKS_KEY = "tracks_json"
    private const val PLAYLISTS_KEY = "playlists_json"

    @Synchronized
    fun tracks(context: Context): List<LocalMusicTrack> {
        val json = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(TRACKS_KEY, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(json)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    add(
                        LocalMusicTrack(
                            id = item.optString("id"),
                            title = item.optString("title"),
                            artist = item.optString("artist"),
                            fileName = item.optString("fileName"),
                            durationMs = item.optLong("durationMs"),
                            sizeBytes = item.optLong("sizeBytes")
                        )
                    )
                }
            }.filter { it.id.isNotBlank() && it.fileName.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun playlists(context: Context): List<LocalMusicPlaylist> {
        val json = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(PLAYLISTS_KEY, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(json)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val ids = item.optJSONArray("trackIds") ?: JSONArray()
                    val trackIds = buildList {
                        for (trackIndex in 0 until ids.length()) {
                            ids.optString(trackIndex).let { id -> if (id.isNotBlank()) add(id) }
                        }
                    }
                    add(LocalMusicPlaylist(
                        item.optString("id"),
                        item.optString("name"),
                        trackIds,
                        item.optString("profile", "CURATED MIX"),
                        item.optInt("accentColor", 0xFFFF526F.toInt())
                    ))
                }
            }.filter { it.id.isNotBlank() && it.name.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun track(context: Context, id: String): LocalMusicTrack? =
        tracks(context).firstOrNull { it.id == id }

    fun fileFor(context: Context, track: LocalMusicTrack): File? {
        val file = File(File(context.applicationContext.filesDir, "offline_music"), track.fileName)
        return file.takeIf { it.isFile && it.length() > 0L }
    }

    /** Copies a selected audio document into app-private storage so playback stays offline. */
    fun importAudio(context: Context, uri: Uri): LocalMusicTrack {
        val app = context.applicationContext
        val resolver = app.contentResolver
        val displayName = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Offline track"

        val id = UUID.randomUUID().toString()
        val extension = displayName.substringAfterLast('.', "")
            .lowercase()
            .filter { it.isLetterOrDigit() }
            .take(8)
        val baseName = displayName.substringBeforeLast('.', displayName)
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(54)
            .ifBlank { "track" }
        val storedName = id + "_" + baseName + if (extension.isNotBlank()) ".$extension" else ""
        val directory = File(app.filesDir, "offline_music").apply { mkdirs() }
        val destination = File(directory, storedName)

        try {
            val input = resolver.openInputStream(uri) ?: error("File musik tidak bisa dibaca")
            input.use { source ->
                FileOutputStream(destination).use { output -> source.copyTo(output) }
            }
            if (!destination.isFile || destination.length() <= 0L) {
                error("File musik kosong atau tidak didukung")
            }
        } catch (error: Throwable) {
            destination.delete()
            throw error
        }

        var metadataTitle: String? = null
        var metadataArtist: String? = null
        var duration = 0L
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(destination.absolutePath)
            metadataTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            metadataArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
            // The file may still be playable even when its tags are absent.
        } finally {
            runCatching { retriever.release() }
        }

        val track = LocalMusicTrack(
            id = id,
            title = metadataTitle?.takeIf(String::isNotBlank) ?: baseName.replace('_', ' '),
            artist = metadataArtist?.takeIf(String::isNotBlank) ?: "LOCAL AUDIO",
            fileName = storedName,
            durationMs = duration,
            sizeBytes = destination.length()
        )
        synchronized(this) {
            saveTracks(app, tracks(app) + track)
        }
        return track
    }

    @Synchronized
    fun removeTrack(context: Context, id: String) {
        val app = context.applicationContext
        val removed = tracks(app).firstOrNull { it.id == id }
        if (removed != null) File(File(app.filesDir, "offline_music"), removed.fileName).delete()
        saveTracks(app, tracks(app).filterNot { it.id == id })
        savePlaylists(
            app,
            playlists(app).map { playlist ->
                playlist.copy(trackIds = playlist.trackIds.filterNot { it == id })
            }
        )
    }

    @Synchronized
    fun createPlaylist(
        context: Context,
        name: String,
        trackIds: List<String>,
        profile: String = "CURATED MIX",
        accentColor: Int = 0xFFFF526F.toInt()
    ): LocalMusicPlaylist? {
        val cleanName = name.trim().take(40)
        val available = tracks(context).mapTo(hashSetOf()) { it.id }
        val validIds = trackIds.distinct().filter { it in available }
        if (cleanName.isBlank()) return null
        val playlist = LocalMusicPlaylist(
            UUID.randomUUID().toString(), cleanName, validIds, profile.take(24), accentColor
        )
        savePlaylists(context, playlists(context) + playlist)
        return playlist
    }

    @Synchronized
    fun addTracksToPlaylist(context: Context, id: String, trackIds: List<String>): Int {
        val available = tracks(context).mapTo(hashSetOf()) { it.id }
        val current = playlists(context)
        val target = current.firstOrNull { it.id == id } ?: return 0
        val additions = trackIds.distinct().filter { it in available && it !in target.trackIds }
        if (additions.isEmpty()) return 0
        savePlaylists(context, current.map { playlist ->
            if (playlist.id == id) playlist.copy(trackIds = playlist.trackIds + additions)
            else playlist
        })
        return additions.size
    }

    @Synchronized
    fun removeTrackFromPlaylist(context: Context, playlistId: String, trackId: String): Boolean {
        val current = playlists(context)
        val target = current.firstOrNull { it.id == playlistId } ?: return false
        if (trackId !in target.trackIds) return false
        savePlaylists(context, current.map { playlist ->
            if (playlist.id == playlistId) {
                playlist.copy(trackIds = playlist.trackIds.filterNot { it == trackId })
            } else playlist
        })
        return true
    }

    @Synchronized
    fun moveTrackInPlaylist(
        context: Context,
        playlistId: String,
        fromTrackId: String,
        toTrackId: String
    ): Boolean {
        if (fromTrackId == toTrackId) return false
        val current = playlists(context)
        val target = current.firstOrNull { it.id == playlistId } ?: return false
        val reordered = target.trackIds.toMutableList()
        val fromIndex = reordered.indexOf(fromTrackId)
        if (fromIndex < 0 || toTrackId !in reordered) return false
        val movedId = reordered.removeAt(fromIndex)
        val targetIndex = reordered.indexOf(toTrackId)
        if (targetIndex < 0) return false
        reordered.add(targetIndex, movedId)
        if (reordered == target.trackIds) return false
        savePlaylists(context, current.map { playlist ->
            if (playlist.id == playlistId) playlist.copy(trackIds = reordered) else playlist
        })
        return true
    }

    @Synchronized
    fun deletePlaylist(context: Context, id: String) {
        savePlaylists(context, playlists(context).filterNot { it.id == id })
    }

    @Synchronized
    fun renamePlaylist(context: Context, id: String, newName: String) {
        val name = newName.trim().take(40)
        if (name.isBlank()) return
        savePlaylists(context, playlists(context).map {
            if (it.id == id) it.copy(name = name) else it
        })
    }

    @Synchronized
    fun updatePlaylistProfile(
        context: Context,
        id: String,
        name: String,
        profile: String,
        accentColor: Int
    ): Boolean {
        val cleanName = name.trim().take(40)
        if (cleanName.isBlank()) return false
        val current = playlists(context)
        if (current.none { it.id == id }) return false
        savePlaylists(context, current.map {
            if (it.id == id) it.copy(name = cleanName, profile = profile.take(24), accentColor = accentColor)
            else it
        })
        return true
    }

    fun durationLabel(durationMs: Long): String {
        if (durationMs <= 0L) return "--:--"
        val totalSeconds = durationMs / 1000L
        return "%d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
    }

    private fun saveTracks(context: Context, tracks: List<LocalMusicTrack>) {
        val array = JSONArray()
        tracks.forEach { track ->
            array.put(JSONObject().apply {
                put("id", track.id)
                put("title", track.title)
                put("artist", track.artist)
                put("fileName", track.fileName)
                put("durationMs", track.durationMs)
                put("sizeBytes", track.sizeBytes)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(TRACKS_KEY, array.toString()).apply()
    }

    private fun savePlaylists(context: Context, playlists: List<LocalMusicPlaylist>) {
        val array = JSONArray()
        playlists.forEach { playlist ->
            array.put(JSONObject().apply {
                put("id", playlist.id)
                put("name", playlist.name)
                put("trackIds", JSONArray(playlist.trackIds))
                put("profile", playlist.profile)
                put("accentColor", playlist.accentColor)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(PLAYLISTS_KEY, array.toString()).apply()
    }
}

data class MusicPlaybackSnapshot(
    val track: LocalMusicTrack?,
    val playing: Boolean,
    val preparing: Boolean,
    val repeatTrack: Boolean,
    val repeatPlaylist: Boolean,
    val queueTitle: String,
    val position: Int,
    val queueSize: Int,
    val playlistId: String? = null
)

/**
 * One lightweight MediaPlayer shared by the Library preview and the in-game panel.
 * The caller owns its playback scope; leaving that scope explicitly releases the player.
 */
object GameSuiteMusicPlayer {
    const val OWNER_LIBRARY = "library_preview"
    const val OWNER_GAME = "game_session"
    private const val SETTINGS = "gamesuite_music_settings"
    private const val REPEAT_TRACK_KEY = "repeat_track"
    private const val REPEAT_PLAYLIST_KEY = "repeat_playlist"

    private var player: MediaPlayer? = null
    private var queueIds: List<String> = emptyList()
    private var queueIndex = 0
    private var currentOwner: String? = null
    private var currentQueueTitle = ""
    private var activePlaylistId: String? = null
    private var preparing = false

    fun snapshot(context: Context): MusicPlaybackSnapshot {
        val app = context.applicationContext
        val currentId = queueIds.getOrNull(queueIndex)
        val mediaPlaying = runCatching { player?.isPlaying == true }.getOrDefault(false)
        return MusicPlaybackSnapshot(
            track = currentId?.let { MusicLibraryStore.track(app, it) },
            playing = mediaPlaying,
            preparing = preparing,
            repeatTrack = repeatTrack(app),
            repeatPlaylist = repeatPlaylist(app),
            queueTitle = currentQueueTitle,
            position = if (queueIds.isEmpty()) 0 else queueIndex + 1,
            queueSize = queueIds.size,
            playlistId = activePlaylistId
        )
    }

    fun playTrack(context: Context, trackId: String, owner: String): Boolean {
        val app = context.applicationContext
        val track = MusicLibraryStore.track(app, trackId) ?: return false
        if (MusicLibraryStore.fileFor(app, track) == null) return false
        queueIds = listOf(trackId)
        queueIndex = 0
        currentOwner = owner
        activePlaylistId = null
        currentQueueTitle = "SINGLE TRACK"
        playCurrent(app)
        return true
    }

    fun playPlaylist(context: Context, playlistId: String, owner: String): Boolean {
        val app = context.applicationContext
        val playlist = MusicLibraryStore.playlists(app).firstOrNull { it.id == playlistId } ?: return false
        val validIds = playlist.trackIds.filter { id ->
            MusicLibraryStore.track(app, id)?.let { MusicLibraryStore.fileFor(app, it) != null } == true
        }
        if (validIds.isEmpty()) return false
        queueIds = validIds
        queueIndex = 0
        currentOwner = owner
        activePlaylistId = playlist.id
        currentQueueTitle = playlist.name
        playCurrent(app)
        return true
    }

    fun playPlaylistTrack(context: Context, playlistId: String, trackId: String, owner: String): Boolean {
        val app = context.applicationContext
        val playlist = MusicLibraryStore.playlists(app).firstOrNull { it.id == playlistId } ?: return false
        val validIds = playlist.trackIds.filter { id ->
            MusicLibraryStore.track(app, id)?.let { MusicLibraryStore.fileFor(app, it) != null } == true
        }
        val index = validIds.indexOf(trackId)
        if (index < 0) return false
        queueIds = validIds
        queueIndex = index
        currentOwner = owner
        activePlaylistId = playlist.id
        currentQueueTitle = playlist.name
        playCurrent(app)
        return true
    }

    /**
     * Reconcile a live queue after its playlist is edited. Keep the current song when possible,
     * while making future Next/completion events follow the newly saved order.
     */
    fun onPlaylistChanged(context: Context, playlistId: String) {
        if (activePlaylistId != playlistId) return
        val app = context.applicationContext
        val playlist = MusicLibraryStore.playlists(app).firstOrNull { it.id == playlistId }
        if (playlist == null) {
            stop()
            return
        }

        val previousTrackId = queueIds.getOrNull(queueIndex)
        val previousIndex = queueIndex
        val shouldContinue = preparing || runCatching { player?.isPlaying == true }.getOrDefault(false)
        val validIds = playlist.trackIds.filter { id ->
            MusicLibraryStore.track(app, id)?.let { MusicLibraryStore.fileFor(app, it) != null } == true
        }
        if (validIds.isEmpty()) {
            stop()
            return
        }

        queueIds = validIds
        currentQueueTitle = playlist.name
        val preservedIndex = previousTrackId?.let(validIds::indexOf) ?: -1
        if (preservedIndex >= 0) {
            queueIndex = preservedIndex
        } else {
            queueIndex = previousIndex.coerceIn(0, validIds.lastIndex)
            if (shouldContinue) {
                playCurrent(app)
            } else if (player != null) {
                releasePlayer()
            }
        }
    }

    fun stop() {
        releasePlayer()
        queueIds = emptyList()
        queueIndex = 0
        currentOwner = null
        activePlaylistId = null
        currentQueueTitle = ""
    }

    fun toggle(context: Context, owner: String): Boolean {
        val app = context.applicationContext
        val media = player
        if (media != null && preparing) return false
        if (media != null && runCatching { media.isPlaying }.getOrDefault(false)) {
            runCatching { media.pause() }
            return true
        }
        if (media != null) {
            return runCatching { media.start(); true }.getOrDefault(false)
        }
        if (queueIds.isEmpty()) return false
        currentOwner = owner
        playCurrent(app)
        return true
    }

    fun next(context: Context): Boolean {
        if (queueIds.isEmpty()) return false
        if (queueIndex < queueIds.lastIndex) {
            queueIndex++
            playCurrent(context.applicationContext)
            return true
        }
        if (repeatPlaylist(context)) {
            queueIndex = 0
            playCurrent(context.applicationContext)
            return true
        }
        return false
    }

    fun previous(context: Context): Boolean {
        val media = player
        if (media != null && !preparing) {
            val position = runCatching { media.currentPosition }.getOrDefault(0)
            if (position > 3500) {
                runCatching { media.seekTo(0) }
                return true
            }
        }
        if (queueIndex > 0) queueIndex--
        playCurrent(context.applicationContext)
        return queueIds.isNotEmpty()
    }

    fun setRepeatTrack(context: Context, enabled: Boolean) {
        context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).edit()
            .putBoolean(REPEAT_TRACK_KEY, enabled).apply()
    }

    fun setRepeatPlaylist(context: Context, enabled: Boolean) {
        context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).edit()
            .putBoolean(REPEAT_PLAYLIST_KEY, enabled).apply()
    }

    @Suppress("UNUSED_PARAMETER")
    fun stopIfOwner(context: Context, owner: String) {
        if (currentOwner != owner) return
        stop()
    }

    private fun repeatTrack(context: Context): Boolean =
        context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).getBoolean(REPEAT_TRACK_KEY, false)

    private fun repeatPlaylist(context: Context): Boolean =
        context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).getBoolean(REPEAT_PLAYLIST_KEY, false)

    private fun playCurrent(context: Context) {
        val id = queueIds.getOrNull(queueIndex) ?: run {
            releasePlayer()
            return
        }
        val track = MusicLibraryStore.track(context, id) ?: run {
            releasePlayer()
            return
        }
        val file = MusicLibraryStore.fileFor(context, track) ?: run {
            releasePlayer()
            return
        }

        releasePlayer()
        val media = MediaPlayer()
        player = media
        preparing = true
        try {
            media.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            media.setOnPreparedListener { prepared ->
                if (player === prepared) {
                    preparing = false
                    runCatching { prepared.start() }
                }
            }
            media.setOnCompletionListener { completed ->
                if (player !== completed) return@setOnCompletionListener
                when {
                    repeatTrack(context) -> {
                        runCatching { completed.seekTo(0); completed.start() }
                    }
                    queueIndex < queueIds.lastIndex -> {
                        queueIndex++
                        playCurrent(context)
                    }
                    repeatPlaylist(context) && queueIds.isNotEmpty() -> {
                        queueIndex = 0
                        playCurrent(context)
                    }
                    else -> releasePlayer()
                }
            }
            media.setOnErrorListener { failed, _, _ ->
                if (player === failed) releasePlayer()
                true
            }
            media.setDataSource(file.absolutePath)
            media.prepareAsync()
        } catch (_: Throwable) {
            releasePlayer()
        }
    }

    private fun releasePlayer() {
        val old = player
        player = null
        preparing = false
        runCatching { old?.release() }
    }
}
