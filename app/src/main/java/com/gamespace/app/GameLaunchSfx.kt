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

/** Procedurally synthesised Game Suite arrival cue; no external recordings or sample packs. */
object GameLaunchSfx {
    private const val SAMPLE_RATE = 48_000
    private val lock = Any()
    @Volatile private var generation = 0
    private var activeTrack: AudioTrack? = null
    private var playbackThread: Thread? = null

    fun play(context: Context, durationMs: Long = 6_000L) {
        stop()
        val runId = synchronized(lock) { ++generation }
        val frames = (SAMPLE_RATE * durationMs.coerceIn(500L, 12_000L) / 1_000L).toInt()
        val bufferFrames = 768
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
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
                .setBufferSizeInBytes(bufferFrames * 4)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Exception) {
            return
        }
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            return
        }
        synchronized(lock) { activeTrack = track }
        val pings = arrayOf(
            floatArrayOf(0.42f, 660f, 0.105f),
            floatArrayOf(0.86f, 990f, 0.075f),
            floatArrayOf(1.36f, 1320f, 0.060f),
            floatArrayOf(2.10f, 880f, 0.075f),
            floatArrayOf(2.62f, 1175f, 0.070f),
            floatArrayOf(3.18f, 1568f, 0.060f),
            floatArrayOf(4.02f, 1175f, 0.070f),
            floatArrayOf(4.48f, 1480f, 0.060f),
            floatArrayOf(5.05f, 1760f, 0.045f)
        )
        val thread = Thread({
            val pcm = ShortArray(bufferFrames * 2)
            try {
                track.play()
                var frame = 0
                while (frame < frames && generation == runId && !Thread.currentThread().isInterrupted) {
                    val count = minOf(bufferFrames, frames - frame)
                    for (i in 0 until count) {
                        val t = (frame + i).toDouble() / SAMPLE_RATE
                        val fadeIn = (t / 0.035).coerceIn(0.0, 1.0)
                        val fadeOut = ((durationMs / 1000.0 - t) / 0.22).coerceIn(0.0, 1.0)
                        val sub1x = (t - 0.12).coerceAtLeast(0.0)
                        val sub1 = if (t >= 0.12) {
                            0.22 * (1.0 - exp(-sub1x / 0.04)) * exp(-sub1x / 1.8) *
                                sin(2.0 * PI * (48.0 * t + 22.0 * t * t))
                        } else 0.0
                        val sub2x = (t - 4.65).coerceAtLeast(0.0)
                        val sub2 = if (t >= 4.65) {
                            0.16 * (1.0 - exp(-sub2x / 0.015)) * exp(-sub2x / 0.55) *
                                sin(2.0 * PI * (37.0 * t + 12.0 * t * t))
                        } else 0.0
                        val riseFrequency = 150.0 + 980.0 * (t / 4.5).coerceIn(0.0, 1.0).let { it * it }
                        val carrierPhase = 2.0 * PI * (150.0 * t + (980.0 / 3.0) * t * t / 4.5)
                        val swell = 0.095 * sin(carrierPhase * (riseFrequency / 640.0)) *
                            sin(PI * (t / (durationMs / 1000.0)).coerceIn(0.0, 1.0)).let { max(0.0, it) }
                        var ping = 0.0
                        for (tone in pings) {
                            val x = t - tone[0]
                            if (x >= 0.0 && x < 0.42) {
                                val envelope = exp(-x * 7.2) * (x / 0.012).coerceIn(0.0, 1.0)
                                ping += tone[2] * envelope *
                                    sin(2.0 * PI * tone[1] * x + 0.7 * sin(2.0 * PI * tone[1] * 0.37 * x))
                            }
                        }
                        val release = ((t - 4.2) / 0.2).coerceIn(0.0, 1.0)
                        val tail = 0.035 * release * sin(2.0 * PI * (1250.0 - 850.0 * ((t - 4.2) / 1.8).coerceIn(0.0, 1.0)) * t)
                        val shimmer = 0.022 * ((t - 3.4) / 0.4).coerceIn(0.0, 1.0) *
                            ((durationMs / 1000.0 - t) / 0.42).coerceIn(0.0, 1.0) *
                            sin(2.0 * PI * (2200.0 * t + 65.0 * sin(2.0 * PI * 3.1 * t)))
                        val signal = sub1 + sub2 + swell + ping + tail + shimmer
                        val mono = tanh(signal * 1.18) * fadeIn * fadeOut
                        val limited = (max(-0.95, minOf(0.95, mono)) * 32767.0).toInt().toShort()
                        pcm[i * 2] = limited
                        pcm[i * 2 + 1] = (limited.toInt() * 0.985).toInt().toShort()
                    }
                    val written = track.write(pcm, 0, count * 2, AudioTrack.WRITE_BLOCKING)
                    if (written < 0) break
                    frame += count
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (_: Exception) {
                // Audio output is optional; a device mixer failure must not block game launch.
            } finally {
                synchronized(lock) {
                    if (activeTrack === track) activeTrack = null
                    if (playbackThread === Thread.currentThread()) playbackThread = null
                }
                runCatching { if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop() }
                runCatching { track.release() }
            }
        }, "GameSuite-ArrivalSfx").apply { isDaemon = true }
        synchronized(lock) { playbackThread = thread }
        thread.start()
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
