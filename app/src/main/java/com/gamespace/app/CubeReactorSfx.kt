package com.gamespace.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Original CubeReactor activation cues.
 * The engine-start and AI-scan cues are generated at 44.1 kHz and last exactly four seconds.
 */
object CubeReactorSfx {
    const val DURATION_MS = 4_000L
    const val CARD_SELECT_DURATION_MS = 3_350L
    private const val SAMPLE_RATE = 44_100
    private const val CHUNK_FRAMES = 512

    private enum class Cue { STARTUP, SCAN, CARD_SELECT }
    private val lock = Any()
    @Volatile private var generation = 0
    private var activeTrack: AudioTrack? = null
    private var playbackThread: Thread? = null

    fun playStartup(context: Context) = play(context.applicationContext, Cue.STARTUP)
    fun playScan(context: Context) = play(context.applicationContext, Cue.SCAN)
    fun playCardSelect(context: Context) = play(context.applicationContext, Cue.CARD_SELECT)

    private fun play(context: Context, cue: Cue) {
        stop()
        val runId = synchronized(lock) { generation }
        val durationMs = if (cue == Cue.CARD_SELECT) CARD_SELECT_DURATION_MS else DURATION_MS
        val totalFrames = (SAMPLE_RATE.toLong() * durationMs / 1_000L).toInt()
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(CHUNK_FRAMES * 4 * 4)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Exception) { return }

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            return
        }
        synchronized(lock) { activeTrack = track }

        val thread = Thread({
            val pcm = ShortArray(CHUNK_FRAMES * 2)
            try {
                track.play()
                var frame = 0
                while (frame < totalFrames && generation == runId && !Thread.currentThread().isInterrupted) {
                    val count = minOf(CHUNK_FRAMES, totalFrames - frame)
                    for (i in 0 until count) {
                        val index = frame + i
                        val t = index.toDouble() / SAMPLE_RATE
                        val signal = when (cue) {
                            Cue.STARTUP -> startupSample(t, index)
                            Cue.SCAN -> scanSample(t, index)
                            Cue.CARD_SELECT -> cardSelectSample(t, index)
                        }
                        val fadeIn = smoothStep(t / 0.055)
                        val fadeOut = smoothStep((durationMs / 1_000.0 - t) / 0.16)
                        val limited = (tanh(signal * 1.55) * fadeIn * fadeOut * 0.82)
                            .coerceIn(-0.94, 0.94)
                        val sample = (limited * 32767.0).toInt().toShort()
                        pcm[i * 2] = sample
                        pcm[i * 2 + 1] = (sample.toInt() * 0.985).toInt().toShort()
                    }
                    val written = track.write(pcm, 0, count * 2, AudioTrack.WRITE_BLOCKING)
                    if (written <= 0) break
                    frame += max(1, written / 2)
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (_: Exception) {
                // Audio is optional; a playback failure must never block the animation.
            } finally {
                synchronized(lock) {
                    if (activeTrack === track) activeTrack = null
                    if (playbackThread === Thread.currentThread()) playbackThread = null
                }
                runCatching { if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop() }
                runCatching { track.release() }
            }
        }, when (cue) {
            Cue.STARTUP -> "CubeReactor-EngineStart"
            Cue.SCAN -> "CubeReactor-AIScan"
            Cue.CARD_SELECT -> "CubeReactor-CardSelect"
        }).apply {
            isDaemon = true
        }
        synchronized(lock) { playbackThread = thread }
        thread.start()
    }

    /** Machine spin-up, energy accumulation, then a sustained reactor ignition peak. */
    private fun startupSample(t: Double, frame: Int): Double {
        val engine = smoothStep((t - 0.16) / 0.58)
        val charge = smoothStep((t - 0.76) / 2.10)
        val peak = smoothStep((t - 2.92) / 0.32)
        val engineHz = 38.0 + 47.0 * smoothStep(t / 1.15)
        val enginePhase = 2.0 * PI * (engineHz * t + 2.8 * t * t)
        val motor = engine * (
            0.145 * sin(enginePhase) +
            0.055 * sin(enginePhase * 1.97 + 0.4) +
            0.032 * sin(2.0 * PI * 31.0 * t)
        )
        val riseHz = 115.0 + 690.0 * charge * charge
        val chargePhase = 2.0 * PI * (115.0 * t + 115.0 * t * t + 57.5 * t * t * t)
        val energy = charge * (0.105 * sin(chargePhase) + 0.042 * sin(chargePhase * 2.02))
        val pressure = charge * 0.055 * sin(2.0 * PI * riseHz * t)
        val ignitionAge = t - 3.05
        val ignition = if (ignitionAge >= 0.0) {
            0.31 * exp(-ignitionAge * 2.0) * sin(2.0 * PI * (54.0 * ignitionAge + 24.0 * ignitionAge * ignitionAge)) +
                0.13 * exp(-ignitionAge * 3.2) * sin(2.0 * PI * 740.0 * ignitionAge)
        } else 0.0
        val peakTone = peak * (0.065 * sin(2.0 * PI * 980.0 * t) + 0.035 * sin(2.0 * PI * 1_470.0 * t))
        val noiseBits = frame.toLong() * 1_103_515_245L + 12_345L
        val grain = (((noiseBits ushr 16) and 0x7fffL).toDouble() / 16_384.0 - 1.0) *
            (0.008 + 0.016 * charge) * (1.0 - 0.38 * peak)
        return motor + energy + pressure + ignition + peakTone + grain
    }

    /** Shorter, focused activation cue for Session Control card selection (3.35 s). */
    private fun cardSelectSample(t: Double, frame: Int): Double {
        val sweepPhase = 2.0 * PI * (92.0 * t + 138.0 * t * t)
        val sweep = 0.085 * sin(sweepPhase) + 0.035 * sin(sweepPhase * 2.03)
        val low = 0.095 * sin(2.0 * PI * (58.0 * t + 4.0 * t * t))
        var pings = 0.0
        val p0 = t - 0.22
        if (p0 >= 0.0 && p0 < 0.19) pings += 0.095 * exp(-p0 * 19.0) * sin(2.0 * PI * 740.0 * p0)
        val p1 = t - 0.78
        if (p1 >= 0.0 && p1 < 0.19) pings += 0.095 * exp(-p1 * 19.0) * sin(2.0 * PI * 920.0 * p1)
        val p2 = t - 1.46
        if (p2 >= 0.0 && p2 < 0.19) pings += 0.095 * exp(-p2 * 19.0) * sin(2.0 * PI * 1_180.0 * p2)
        val p3 = t - 2.18
        if (p3 >= 0.0 && p3 < 0.19) pings += 0.095 * exp(-p3 * 19.0) * sin(2.0 * PI * 1_420.0 * p3)
        val charge = smoothStep((t - 1.75) / 1.05)
        val chargeTone = charge * (0.045 * sin(2.0 * PI * 510.0 * t) + 0.025 * sin(2.0 * PI * 1_020.0 * t))
        val lockAge = t - 2.78
        val lock = if (lockAge >= 0.0) {
            0.14 * exp(-lockAge * 4.0) *
                (sin(2.0 * PI * 82.0 * lockAge) + 0.42 * sin(2.0 * PI * 1_320.0 * lockAge))
        } else 0.0
        val noiseBits = frame.toLong() * 1_664_525L + 1_013_904_223L
        val noise = (((noiseBits ushr 16) and 0x7fffL).toDouble() / 16_384.0 - 1.0) * 0.006
        return low + sweep + pings + chargeTone + lock + noise
    }

    /** Layered scanning sweeps, target pings and a final system-lock confirmation. */
    private fun scanSample(t: Double, frame: Int): Double {
        val pulseTimes = doubleArrayOf(0.42, 1.12, 1.88, 2.62, 3.24)
        val frequencies = doubleArrayOf(620.0, 820.0, 1_040.0, 1_320.0, 1_680.0)
        var impacts = 0.0
        for (i in pulseTimes.indices) {
            val local = t - pulseTimes[i]
            if (local >= 0.0 && local < 0.24) {
                val env = exp(-local * 16.0)
                impacts += 0.10 * env * (sin(2.0 * PI * frequencies[i] * local) +
                    0.34 * sin(2.0 * PI * frequencies[i] * 2.18 * local))
            }
        }
        val sweepPhase = 2.0 * PI * (165.0 * t + 148.0 * t * t)
        val scan = 0.075 * sin(sweepPhase) + 0.03 * sin(sweepPhase * 2.01)
        val low = 0.095 * sin(2.0 * PI * (66.0 * t + 3.2 * t * t))
        val shimmerEnv = smoothStep(t / 0.25) * smoothStep((3.85 - t) / 0.4)
        val shimmer = shimmerEnv * 0.025 * (sin(2.0 * PI * 1_560.0 * t) +
            0.45 * sin(2.0 * PI * 2_240.0 * t))
        val lockAge = t - 3.36
        val lockTone = if (lockAge >= 0.0) {
            0.11 * exp(-lockAge * 2.8) *
                (sin(2.0 * PI * 92.0 * lockAge) + 0.42 * sin(2.0 * PI * 1_240.0 * lockAge))
        } else 0.0
        val noiseBits = frame.toLong() * 1_664_525L + 1_013_904_223L
        val noise = (((noiseBits ushr 16) and 0x7fffL).toDouble() / 16_384.0 - 1.0)
        return low + scan + impacts + shimmer + lockTone + noise * 0.009
    }

    private fun smoothStep(value: Double): Double {
        val x = value.coerceIn(0.0, 1.0)
        return x * x * (3.0 - 2.0 * x)
    }

    fun stop() {
        val track: AudioTrack?
        val thread: Thread?
        synchronized(lock) {
            generation++
            track = activeTrack
            activeTrack = null
            thread = playbackThread
            playbackThread = null
        }
        thread?.interrupt()
        if (track != null) {
            runCatching { if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause() }
            runCatching { track.flush() }
        }
    }
}
