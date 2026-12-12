package com.gamespace.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.util.Log
import android.widget.TextView

/** Full-screen ambient experience: only the return-to-Library button remains visible. */
class AmbientSpaceActivity : GameSuiteActivity() {
    override val useArkCubeBackground: Boolean = false

    private data class AmbientTrack(val resourceId: Int, val label: String)

    private val tracks by lazy {
        listOf(
            AmbientTrack(R.raw.ambient_black_hole, "BLACK HOLE"),
            AmbientTrack(R.raw.ambient_space_ship, "SPACE SHIP"),
            AmbientTrack(R.raw.ambient_quiet_star_signals, "QUIET STAR SIGNALS"),
            AmbientTrack(R.raw.ambient_nebula_drift, "NEBULA DRIFT"),
            AmbientTrack(R.raw.ambient_starlight_reverie, "STARLIGHT REVERIE"),
            AmbientTrack(R.raw.ambient_solar_wind, "SOLAR WIND LULLABY"),
            AmbientTrack(R.raw.ambient_orbital_rain, "ORBITAL RAIN"),
            AmbientTrack(R.raw.ambient_aurora_engines, "AURORA ENGINES"),
            AmbientTrack(R.raw.ambient_moonlit_signals, "MOONLIT SIGNALS"),
            AmbientTrack(R.raw.ambient_cosmic_tides, "COSMIC TIDES"),
        )
    }

    private var player: MediaPlayer? = null
    private var shuffledDeck = mutableListOf<AmbientTrack>()
    private var currentTrack: AmbientTrack? = null
    private var eventAudio: AmbientEventAudio? = null
    private var sceneView: AmbientSceneView? = null
    private var backdropView: AmbientBackdropView? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var userPaused = false
    private var pageResumed = false
    private var advancingTrack = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (pageResumed && !userPaused) startTrackSafely()
            }
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> pauseTrackSafely()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ambient_space)

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusListener)
            .setWillPauseWhenDucked(true)
            .build()

        findViewById<TextView>(R.id.btnAmbientBack).setOnClickListener { finish() }
        backdropView = findViewById(R.id.ambientBackdrop)
        sceneView = findViewById(R.id.ambientScene)
        eventAudio = runCatching { AmbientEventAudio(this) }
            .onFailure { Log.e(TAG, "Ambient event SFX unavailable; visual events remain active", it) }
            .getOrNull()
        sceneView?.setEventListener { event -> eventAudio?.play(event) }
        playNextTrack()
    }

    override fun onResume() {
        super.onResume()
        pageResumed = true
        backdropView?.resumeBackdrop()
        sceneView?.resumeScene()
        if (!userPaused) startTrackSafely()
    }

    override fun onPause() {
        pageResumed = false
        backdropView?.pauseBackdrop()
        sceneView?.pauseScene()
        eventAudio?.pause()
        pauseTrackSafely()
        abandonAudioFocus()
        super.onPause()
    }

    override fun onDestroy() {
        sceneView?.setEventListener(null)
        backdropView?.pauseBackdrop()
        backdropView = null
        sceneView = null
        eventAudio?.release()
        eventAudio = null
        releasePlayer()
        abandonAudioFocus()
        super.onDestroy()
    }

    private fun playNextTrack() {
        if (isFinishing || isDestroyed || advancingTrack) return
        advancingTrack = true
        try {
            if (shuffledDeck.isEmpty()) refillDeck()
            val next = shuffledDeck.removeAt(0)
            currentTrack = next
            releasePlayer()
            val created = MediaPlayer.create(this, next.resourceId)
                ?: throw IllegalStateException("MediaPlayer.create returned null for ${next.label}")
            player = created
            created.setVolume(0.45f, 0.45f)
            created.setOnCompletionListener {
                if (!isFinishing && !isDestroyed && !userPaused) playNextTrack()
            }
            created.setOnErrorListener { _, what, extra ->
                Log.e(TAG, "Ambient music error: ${next.label}, what=$what extra=$extra")
                if (!isFinishing && !isDestroyed && !userPaused) {
                    window.decorView.post { playNextTrack() }
                }
                true
            }
        } catch (error: Exception) {
            Log.e(TAG, "Unable to prepare ambient music", error)
            releasePlayer()
            if (shuffledDeck.isNotEmpty() && !isFinishing && !isDestroyed) {
                window.decorView.post { playNextTrack() }
            }
        } finally {
            advancingTrack = false
        }
        if (pageResumed && !userPaused) startTrackSafely()
    }

    private fun refillDeck() {
        val previous = currentTrack
        shuffledDeck = tracks.shuffled().toMutableList()
        if (shuffledDeck.size > 1 && shuffledDeck.first() == previous) {
            val swap = (1 until shuffledDeck.size).random()
            val first = shuffledDeck[0]
            shuffledDeck[0] = shuffledDeck[swap]
            shuffledDeck[swap] = first
        }
    }

    private fun startTrackSafely() {
        val active = player ?: run {
            if (!advancingTrack && !isFinishing && !isDestroyed) playNextTrack()
            return
        }
        if (runCatching { active.isPlaying }.getOrDefault(false)) return
        if (!requestAudioFocus()) return
        runCatching { active.start() }.onFailure { Log.w(TAG, "Ambient music start failed", it) }
    }

    private fun pauseTrackSafely() {
        runCatching { if (player?.isPlaying == true) player?.pause() }
    }

    private fun requestAudioFocus(): Boolean {
        val manager = audioManager ?: return false
        val request = focusRequest ?: return false
        return runCatching {
            manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }.getOrDefault(false)
    }

    private fun abandonAudioFocus() {
        val manager = audioManager ?: return
        val request = focusRequest ?: return
        runCatching { manager.abandonAudioFocusRequest(request) }
    }

    private fun releasePlayer() {
        player?.let { old ->
            runCatching { old.setOnCompletionListener(null) }
            runCatching { old.setOnErrorListener(null) }
            runCatching { old.stop() }
            runCatching { old.release() }
        }
        player = null
    }

    companion object {
        private const val TAG = "GameSuiteAmbient"
    }
}
