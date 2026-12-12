package com.gamespace.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Procedural ArcCube reactor cue used by both the full-screen startup and game deployment.
 * It is intentionally one shared sound identity, synchronized to either scene's duration.
 */
object GameLaunchSfx {
    private const val SAMPLE_RATE = 48_000
    private val lock = Any()
    @Volatile private var generation = 0
    private var activeTrack: AudioTrack? = null
    private var playbackThread: Thread? = null

    fun play(context: Context, durationMs: Long = 6_000L) {
        stop()
        val runId = synchronized(lock) { ++generation }
        val safeDuration = durationMs.coerceIn(1_000L, 12_000L)
        val durationSeconds = safeDuration / 1_000.0
        val frames = (SAMPLE_RATE * safeDuration / 1_000L).toInt()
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

        val impacts = doubleArrayOf(.07, .23, .39, .55, .69, .82)
        val metalFrequencies = doubleArrayOf(740.0, 980.0, 620.0, 1120.0, 840.0, 1480.0)
        val thread = Thread({
            val pcm = ShortArray(bufferFrames * 2)
            try {
                track.play()
                var frame = 0
                while (frame < frames && generation == runId && !Thread.currentThread().isInterrupted) {
                    val count = min(bufferFrames, frames - frame)
                    for (i in 0 until count) {
                        val t = (frame + i).toDouble() / SAMPLE_RATE
                        val p = (t / durationSeconds).coerceIn(0.0, 1.0)
                        val fadeIn = (t / .045).coerceIn(0.0, 1.0)
                        val fadeOut = ((durationSeconds - t) / .24).coerceIn(0.0, 1.0)

                        // Heavy reactor housing rumble with a gradually rising mechanical harmonic.
                        val bassPhase = 2.0 * PI * (43.0 * t + 5.5 * t * t)
                        val bass = .19 * sin(bassPhase) + .075 * sin(bassPhase * 1.51 + .4)
                        val motorHz = 76.0 + 112.0 * p * p
                        val motor = .075 * sin(2.0 * PI * motorHz * t + .3 * sin(2.0 * PI * 2.2 * t))

                        // Electrical energy rises in pitch as the cube approaches full charge.
                        val riseHz = 118.0 + 760.0 * p * p
                        val risePhase = 2.0 * PI * (118.0 * t + (760.0 / (3.0 * durationSeconds)) * t * t * t)
                        val energyRise = .095 * sin(risePhase) + .035 * sin(risePhase * 2.01)

                        // Short, damped metallic lock impacts at the same milestones as the visual clamps.
                        var metal = 0.0
                        for (index in impacts.indices) {
                            val hitAt = impacts[index] * durationSeconds
                            val local = t - hitAt
                            if (local >= 0.0 && local < .22) {
                                val envelope = exp(-local * 20.0) * (local / .003).coerceIn(0.0, 1.0)
                                val frequency = metalFrequencies[index]
                                metal += .095 * envelope * (
                                    sin(2.0 * PI * frequency * local) +
                                        .36 * sin(2.0 * PI * frequency * 2.73 * local)
                                    )
                            }
                        }

                        // A broad, warm ignition thump followed by a glassy red-plasma shimmer.
                        val ignitionAt = durationSeconds * .76
                        val impactTime = t - ignitionAt
                        val impact = if (impactTime >= 0.0 && impactTime < .72) {
                            val envelope = exp(-impactTime * 6.5)
                            .23 * envelope * sin(2.0 * PI * (58.0 * impactTime + 18.0 * impactTime * impactTime)) +
                                .10 * envelope * sin(2.0 * PI * 410.0 * impactTime)
                        } else 0.0
                        val shimmerEnvelope = (p / .54).coerceIn(0.0, 1.0) *
                            ((1.0 - p) / .12).coerceIn(0.0, 1.0)
                        val shimmer = shimmerEnvelope * .028 * (
                            sin(2.0 * PI * (1540.0 * t + 38.0 * sin(2.0 * PI * 3.1 * t))) +
                                .42 * sin(2.0 * PI * 2310.0 * t)
                            )

                        // Light filtered-noise texture gives the power-up some electrical grain.
                        val noiseSeed = ((frame + i) * 1103515245L + 12345L)
                        val noise = (((noiseSeed ushr 16) and 0x7fffL).toDouble() / 16384.0 - 1.0)
                        val sparks = noise * .014 * (
                            (p * 3.4).coerceIn(0.0, 1.0) *
                                (.3 + .7 * sin(PI * p).coerceAtLeast(0.0))
                            )

                        val signal = bass + motor + energyRise + metal + impact + shimmer + sparks
                        val limited = (tanh(signal * 1.48) * fadeIn * fadeOut * 0.82)
                            .coerceIn(-.95, .95)
                        val sample = (limited * 32767.0).toInt().toShort()
                        pcm[i * 2] = sample
                        pcm[i * 2 + 1] = (sample.toInt() * .985).toInt().toShort()
                    }
                    val written = track.write(pcm, 0, count * 2, AudioTrack.WRITE_BLOCKING)
                    if (written < 0) break
                    frame += count
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (_: Exception) {
                // Audio output is optional; a mixer failure must never block the actual launch.
            } finally {
                synchronized(lock) {
                    if (activeTrack === track) activeTrack = null
                    if (playbackThread === Thread.currentThread()) playbackThread = null
                }
                runCatching { if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop() }
                runCatching { track.release() }
            }
        }, "ArkCube-ReactorSfx").apply { isDaemon = true }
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
