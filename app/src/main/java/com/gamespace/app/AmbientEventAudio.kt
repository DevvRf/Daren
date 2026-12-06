package com.gamespace.app

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/** Ambient-only SFX mixer. Up to three simultaneous event sounds, each with its own soft envelope. */
internal class AmbientEventAudio(context: Context) {
    private data class ActiveEffect(
        val streamId: Int,
        val event: AmbientEventType,
        val startedAt: Long,
        val pan: Float,
        var forcedFadeAt: Long? = null,
    )

    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val loadedSamples = mutableSetOf<Int>()
    private val soundIds = mutableMapOf<AmbientEventType, Int>()
    private val pendingEvents = linkedMapOf<AmbientEventType, Long>()
    private val queuedEvents = ArrayDeque<AmbientEventType>()
    private val activeEffects = linkedMapOf<Int, ActiveEffect>()
    private var released = false

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(MAX_STREAMS)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val envelope = object : Runnable {
        override fun run() {
            if (released || activeEffects.isEmpty()) return
            val now = SystemClock.uptimeMillis()
            val iterator = activeEffects.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                val effect = entry.value
                val elapsed = (now - effect.startedAt).coerceAtLeast(0L)
                val forcedFadeElapsed = effect.forcedFadeAt?.let { (now - it).coerceAtLeast(0L) }
                if (elapsed >= SFX_DURATION_MS || (forcedFadeElapsed != null && forcedFadeElapsed >= FORCED_FADE_MS)) {
                    runCatching { soundPool.stop(effect.streamId) }
                    iterator.remove()
                    continue
                }
                val naturalGain = AmbientSfxEnvelope.volumeAt(
                    elapsedMs = elapsed,
                    durationMs = SFX_DURATION_MS,
                    peakVolume = eventVolume(effect.event),
                    fadeInMs = FADE_IN_MS,
                    fadeOutMs = FADE_OUT_MS,
                )
                val forcedGain = forcedFadeElapsed?.let {
                    (1f - it.toFloat() / FORCED_FADE_MS.toFloat()).coerceIn(0f, 1f)
                } ?: 1f
                val gain = naturalGain * forcedGain
                val left = (gain * (1f - maxOf(0f, effect.pan))).coerceIn(0f, 1f)
                val right = (gain * (1f + minOf(0f, effect.pan))).coerceIn(0f, 1f)
                runCatching { soundPool.setVolume(effect.streamId, left, right) }
            }
            drainQueuedEvents()
            if (activeEffects.isNotEmpty() || queuedEvents.isNotEmpty()) handler.postDelayed(this, ENVELOPE_TICK_MS)
        }
    }

    init {
        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            handler.post { handleSampleLoaded(sampleId, status) }
        }
        AmbientEventType.values().forEach { type ->
            runCatching { soundPool.load(appContext, type.sfxResource, 1) }
                .onSuccess { sampleId ->
                    if (sampleId != 0) soundIds[type] = sampleId
                    else Log.w(TAG, "SoundPool returned invalid sample id for ${type.name}")
                }
                .onFailure { Log.w(TAG, "Unable to load SFX for ${type.name}", it) }
        }
    }

    private fun handleSampleLoaded(sampleId: Int, status: Int) {
        if (released) return
        if (status != 0) {
            Log.w(TAG, "Event SFX load failed: sample=$sampleId status=$status")
            return
        }
        loadedSamples += sampleId
        val now = SystemClock.uptimeMillis()
        val ready = pendingEvents.entries.filter { (event, started) ->
            soundIds[event] == sampleId && now - started < PENDING_MAX_AGE_MS
        }.map { it.key }
        ready.forEach { event ->
            pendingEvents.remove(event)
            playLoaded(event, sampleId)
        }
        pendingEvents.entries.removeAll { now - it.value >= PENDING_MAX_AGE_MS }
    }

    fun play(event: AmbientEventType) {
        if (released) return
        val soundId = soundIds[event] ?: return
        if (soundId in loadedSamples) playLoaded(event, soundId)
        else pendingEvents[event] = SystemClock.uptimeMillis()
    }

    fun pause() {
        pendingEvents.clear()
        queuedEvents.clear()
        stopAllStreams()
    }

    fun release() {
        if (released) return
        released = true
        handler.removeCallbacksAndMessages(null)
        pendingEvents.clear()
        queuedEvents.clear()
        stopAllStreams()
        runCatching { soundPool.setOnLoadCompleteListener(null) }
        runCatching { soundPool.release() }
    }

    private fun playLoaded(event: AmbientEventType, soundId: Int) {
        if (released) return
        if (activeEffects.size >= MAX_STREAMS) {
            if (!queuedEvents.contains(event)) queuedEvents.add(event)
            // Fade the oldest clip out instead of abruptly cutting it when the mixer is full.
            activeEffects.values
                .filter { it.forcedFadeAt == null }
                .minByOrNull { it.startedAt }
                ?.forcedFadeAt = SystemClock.uptimeMillis()
            ensureEnvelopeRunning()
            return
        }
        startLoadedNow(event, soundId)
        ensureEnvelopeRunning()
    }

    private fun startLoadedNow(event: AmbientEventType, soundId: Int) {
        if (released || activeEffects.size >= MAX_STREAMS) return
        val pan = ((event.ordinal % 5) - 2) * 0.075f
        val stream = runCatching {
            soundPool.play(soundId, 0f, 0f, eventPriority(event), 0, eventRate(event))
        }.getOrDefault(0)
        if (stream == 0) {
            Log.w(TAG, "SoundPool could not start SFX for ${event.name}")
            return
        }
        activeEffects[stream] = ActiveEffect(stream, event, SystemClock.uptimeMillis(), pan)
    }

    private fun drainQueuedEvents() {
        while (!released && activeEffects.size < MAX_STREAMS && queuedEvents.isNotEmpty()) {
            val event = queuedEvents.removeFirst()
            val sampleId = soundIds[event] ?: continue
            if (sampleId in loadedSamples) startLoadedNow(event, sampleId)
            else pendingEvents[event] = SystemClock.uptimeMillis()
        }
    }

    private fun ensureEnvelopeRunning() {
        handler.removeCallbacks(envelope)
        if (!released && (activeEffects.isNotEmpty() || queuedEvents.isNotEmpty())) handler.post(envelope)
    }

    private fun stopAllStreams() {
        activeEffects.keys.toList().forEach { stream ->
            runCatching { soundPool.setVolume(stream, 0f, 0f) }
            runCatching { soundPool.stop(stream) }
        }
        activeEffects.clear()
        handler.removeCallbacks(envelope)
    }

    private fun eventVolume(event: AmbientEventType): Float = when (event) {
        AmbientEventType.UFO_ABDUCTION -> 0.34f
        AmbientEventType.DEEP_SPACE_FLYBY -> 0.18f
        AmbientEventType.METEOR_DRIFT -> 0.16f
        AmbientEventType.LOST_SATELLITE -> 0.13f
        AmbientEventType.COSMIC_DOGFIGHT -> 0.28f
        AmbientEventType.PLANET_AMBUSH -> 0.21f
        AmbientEventType.WORMHOLE_OPENING -> 0.32f
        AmbientEventType.ALIEN_FLEET -> 0.20f
        AmbientEventType.ASTEROID_COLLAPSE -> 0.25f
        AmbientEventType.COSMIC_ENTITY -> 0.29f
    }

    private fun eventPriority(event: AmbientEventType): Int = (eventVolume(event) * 10f).toInt().coerceIn(1, 5)
    private fun eventRate(event: AmbientEventType): Float = when (event) {
        AmbientEventType.COSMIC_ENTITY, AmbientEventType.WORMHOLE_OPENING -> 0.96f
        AmbientEventType.METEOR_DRIFT, AmbientEventType.DEEP_SPACE_FLYBY -> 1.03f
        else -> 1f
    }

    companion object {
        private const val TAG = "GameSuiteAmbientSFX"
        private const val MAX_STREAMS = 4
        private const val SFX_DURATION_MS = 8_400L
        private const val FADE_IN_MS = 820L
        private const val FADE_OUT_MS = 1_450L
        private const val ENVELOPE_TICK_MS = 55L
        private const val FORCED_FADE_MS = 720L
        private const val PENDING_MAX_AGE_MS = 1_800L
    }
}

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
