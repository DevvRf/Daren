package com.gamespace.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/**
 * Minimal, immersive sound room. GameSuiteActivity supplies the exact shared animated
 * spaceship background used by the other screens; this Activity only adds a discreet player.
 * Ten original locally bundled soundscapes rotate in a shuffled deck with no immediate repeat.
 */
class AmbientSpaceActivity : GameSuiteActivity() {

    private data class AmbientTrack(
        val title: String,
        val description: String,
        val resourceId: Int,
    )

    private val tracks by lazy {
        listOf(
            AmbientTrack("BLACK HOLE", "Deep gravity · distant cosmic resonance", R.raw.ambient_black_hole),
            AmbientTrack("SPACE SHIP", "Quiet engine room · slow orbital travel", R.raw.ambient_space_ship),
            AmbientTrack("QUIET STAR SIGNALS", "Gentle distant radio tones · soft celestial ambience", R.raw.ambient_quiet_star_signals),
            AmbientTrack("NEBULA DRIFT", "Original relaxation ambience · warm drifting pads", R.raw.ambient_nebula_drift),
            AmbientTrack("STARLIGHT REVERIE", "Original relaxation ambience · gentle celestial shimmer", R.raw.ambient_starlight_reverie),
            AmbientTrack("SOLAR WIND LULLABY", "Soft solar wind · warm drifting harmonics", R.raw.ambient_solar_wind),
            AmbientTrack("ORBITAL RAIN", "Distant orbital glints · quiet glassy tones", R.raw.ambient_orbital_rain),
            AmbientTrack("AURORA ENGINES", "Gentle starship hum · slow glowing pads", R.raw.ambient_aurora_engines),
            AmbientTrack("MOONLIT SIGNALS", "Soft distant signals · calm celestial chimes", R.raw.ambient_moonlit_signals),
            AmbientTrack("COSMIC TIDES", "Deep warm atmosphere · slow cosmic waves", R.raw.ambient_cosmic_tides),
        )
    }

    private var player: MediaPlayer? = null
    private var shuffledDeck = mutableListOf<AmbientTrack>()
    private var currentTrack: AmbientTrack? = null
    private var volume = 0.45f
    private var userPaused = false
    private var audioFocusHeld = false
    private lateinit var audioManager: AudioManager
    private lateinit var focusRequest: AudioFocusRequest

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                audioFocusHeld = true
                if (!userPaused && player != null && !player!!.isPlaying) {
                    runCatching { player?.start() }
                    updatePlayButton()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                audioFocusHeld = false
                runCatching { if (player?.isPlaying == true) player?.pause() }
                updatePlayButton()
            }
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
        findViewById<TextView>(R.id.btnAmbientPlayPause).setOnClickListener { togglePlayback() }
        findViewById<TextView>(R.id.btnAmbientNext).setOnClickListener { playNextTrack() }
        findViewById<SeekBar>(R.id.seekAmbientVolume).apply {
            max = 100
            progress = (volume * 100).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    volume = progress.coerceIn(0, 100) / 100f
                    applyVolume()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        playNextTrack()
    }

    override fun onResume() {
        super.onResume()
        if (!userPaused && player != null && !runCatching { player?.isPlaying == true }.getOrDefault(false)) {
            if (requestAudioFocus()) runCatching { player?.start() }
        }
        updatePlayButton()
    }

    override fun onPause() {
        if (player?.isPlaying == true) {
            runCatching { player?.pause() }
        }
        abandonAudioFocus()
        updatePlayButton()
        super.onPause()
    }

    override fun onDestroy() {
        releasePlayer()
        abandonAudioFocus()
        super.onDestroy()
    }

    private fun togglePlayback() {
        val active = player ?: run {
            userPaused = false
            playNextTrack()
            return
        }
        if (runCatching { active.isPlaying }.getOrDefault(false)) {
            userPaused = true
            runCatching { active.pause() }
            abandonAudioFocus()
        } else {
            userPaused = false
            if (requestAudioFocus()) runCatching { active.start() }
        }
        updatePlayButton()
    }

    private fun playNextTrack() {
        if (shuffledDeck.isEmpty()) refillDeck()
        val next = shuffledDeck.removeAt(0)
        currentTrack = next
        userPaused = false
        releasePlayer()

        findViewById<TextView>(R.id.txtAmbientTrackName).text = next.title
        findViewById<TextView>(R.id.txtAmbientTrackDescription).text = next.description

        try {
            val created = MediaPlayer.create(this, next.resourceId)
                ?: throw IllegalStateException("MediaPlayer.create returned null")
            player = created
            // MediaPlayer.create() already configures the standard media/music audio attributes.
            created.setVolume(volume, volume)
            created.setOnCompletionListener {
                // Each of the ten soundscapes plays once per shuffled round; then a new random round begins.
                if (!isFinishing && !isDestroyed && !userPaused) playNextTrack()
            }
            created.setOnErrorListener { _, what, extra ->
                Log.e(TAG, "Ambient track error: title=${next.title}, what=$what, extra=$extra")
                if (!isFinishing && !isDestroyed) window.decorView.post { playNextTrack() }
                true
            }
            if (requestAudioFocus()) created.start()
            updatePlayButton()
        } catch (error: Exception) {
            Log.e(TAG, "Unable to start ambient track ${next.title}", error)
            Toast.makeText(this, R.string.ambient_audio_unavailable, Toast.LENGTH_SHORT).show()
            window.decorView.post { if (!isFinishing && !isDestroyed) playNextTrack() }
        }
    }

    private fun refillDeck() {
        val previous = currentTrack
        shuffledDeck = tracks.shuffled().toMutableList()
        if (shuffledDeck.size > 1 && shuffledDeck.first() == previous) {
            val alternativeIndex = (1 until shuffledDeck.size).random()
            val first = shuffledDeck[0]
            shuffledDeck[0] = shuffledDeck[alternativeIndex]
            shuffledDeck[alternativeIndex] = first
        }
    }

    private fun requestAudioFocus(): Boolean {
        val result = audioManager.requestAudioFocus(focusRequest)
        audioFocusHeld = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return audioFocusHeld
    }

    private fun abandonAudioFocus() {
        runCatching { audioManager.abandonAudioFocusRequest(focusRequest) }
        audioFocusHeld = false
    }

    private fun applyVolume() {
        runCatching { player?.setVolume(volume, volume) }
    }

    private fun updatePlayButton() {
        val button = findViewById<TextView>(R.id.btnAmbientPlayPause) ?: return
        val isPlaying = runCatching { player?.isPlaying == true }.getOrDefault(false)
        button.text = if (isPlaying) getString(R.string.ambient_pause) else getString(R.string.ambient_play)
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
