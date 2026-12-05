package com.gamespace.app

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/** One short original SFX per event. A soft envelope prevents abrupt starts/stops. */
internal class AmbientEventAudio(context: Context) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val loadedSamples = mutableSetOf<Int>()
    private val soundIds = mutableMapOf<AmbientEventType, Int>()
    private var pendingEvent: AmbientEventType? = null
    private var pendingSince = 0L
    private var activeStream = 0
    private var activeStartedAt = 0L
    private var activeEvent: AmbientEventType? = null
    private var released = false

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(1)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val envelope = object : Runnable {
        override fun run() {
            if (released || activeStream == 0) return
            val event = activeEvent ?: return
            val elapsed = (SystemClock.uptimeMillis() - activeStartedAt).coerceAtLeast(0L)
            val duration = SFX_DURATION_MS
            if (elapsed >= duration) {
                stopStreamNow()
                return
            }
            val volume = AmbientSfxEnvelope.volumeAt(
                elapsedMs = elapsed,
                durationMs = duration,
                peakVolume = eventVolume(event),
                fadeInMs = FADE_IN_MS,
                fadeOutMs = FADE_OUT_MS,
            )
            runCatching { soundPool.setVolume(activeStream, volume, volume) }
            handler.postDelayed(this, ENVELOPE_TICK_MS)
        }
    }

    init {
        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            // Serialize SoundPool callbacks onto the same main-thread queue as event playback.
            handler.post { handleSampleLoaded(sampleId, status) }
        }
        AmbientEventType.values().forEach { type ->
            runCatching { soundPool.load(appContext, type.sfxResource, 1) }
                .onSuccess { sampleId ->
                    if (sampleId != 0) soundIds[type] = sampleId
                    else Log.w(TAG, "SoundPool returned an invalid sample id for ${type.name}")
                }
                .onFailure { Log.w(TAG, "Unable to load SFX for ${type.name}", it) }
        }
    }

    private fun handleSampleLoaded(sampleId: Int, status: Int) {
        if (released) return
        if (status == 0) {
            loadedSamples += sampleId
            val waiting = pendingEvent ?: return
            val age = SystemClock.uptimeMillis() - pendingSince
            if (age >= PENDING_MAX_AGE_MS) {
                pendingEvent = null
                return
            }
            val soundId = soundIds[waiting]
            if (soundId == sampleId) {
                pendingEvent = null
                playLoaded(waiting, soundId)
            }
        } else {
            Log.w(TAG, "Event SFX load failed: sample=$sampleId status=$status")
        }
    }

    fun play(event: AmbientEventType) {
        if (released) return
        stopStreamNow()
        val soundId = soundIds[event] ?: return
        if (soundId in loadedSamples) {
            playLoaded(event, soundId)
        } else {
            pendingEvent = event
            pendingSince = SystemClock.uptimeMillis()
        }
    }

    /** Effects are intentionally stopped, not resumed, when the page leaves the foreground. */
    fun pause() {
        pendingEvent = null
        stopStreamNow()
    }

    fun release() {
        if (released) return
        released = true
        handler.removeCallbacksAndMessages(null)
        pendingEvent = null
        if (activeStream != 0) runCatching { soundPool.stop(activeStream) }
        activeStream = 0
        activeEvent = null
        runCatching { soundPool.setOnLoadCompleteListener(null) }
        runCatching { soundPool.release() }
    }

    private fun playLoaded(event: AmbientEventType, soundId: Int) {
        if (released) return
        stopStreamNow()
        val stream = runCatching { soundPool.play(soundId, 0f, 0f, 1, 0, 1f) }.getOrDefault(0)
        if (stream == 0) {
            Log.w(TAG, "SoundPool could not start SFX for ${event.name}")
            return
        }
        activeStream = stream
        activeEvent = event
        activeStartedAt = SystemClock.uptimeMillis()
        handler.removeCallbacks(envelope)
        handler.post(envelope)
    }

    private fun stopStreamNow() {
        handler.removeCallbacks(envelope)
        if (activeStream != 0) runCatching {
            soundPool.setVolume(activeStream, 0f, 0f)
            soundPool.stop(activeStream)
        }
        activeStream = 0
        activeEvent = null
    }

    private fun eventVolume(event: AmbientEventType): Float = when (event) {
        AmbientEventType.UFO_ABDUCTION -> 0.30f
        AmbientEventType.DEEP_SPACE_FLYBY -> 0.25f
        AmbientEventType.METEOR_DRIFT -> 0.23f
        AmbientEventType.LOST_SATELLITE -> 0.22f
        AmbientEventType.COSMIC_DOGFIGHT -> 0.27f
        AmbientEventType.PLANET_AMBUSH -> 0.25f
        AmbientEventType.WORMHOLE_OPENING -> 0.28f
        AmbientEventType.ALIEN_FLEET -> 0.25f
        AmbientEventType.ASTEROID_COLLAPSE -> 0.24f
        AmbientEventType.COSMIC_ENTITY -> 0.26f
    }

    companion object {
        private const val TAG = "GameSuiteAmbientSFX"
        private const val SFX_DURATION_MS = 8_400L
        private const val FADE_IN_MS = 720L
        private const val FADE_OUT_MS = 1_100L
        private const val ENVELOPE_TICK_MS = 55L
        private const val PENDING_MAX_AGE_MS = 1_500L
    }
}

/** Pure envelope calculation; tested at attack, sustain and release boundaries. */
internal object AmbientSfxEnvelope {
    fun volumeAt(
        elapsedMs: Long,
        durationMs: Long,
        peakVolume: Float,
        fadeInMs: Long,
        fadeOutMs: Long,
    ): Float {
        if (durationMs <= 0L || elapsedMs <= 0L || elapsedMs >= durationMs) return 0f
        val attack = (elapsedMs.toFloat() / fadeInMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        val release = ((durationMs - elapsedMs).toFloat() / fadeOutMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        return (peakVolume.coerceIn(0f, 1f) * minOf(attack, release)).coerceIn(0f, 1f)
    }
}
