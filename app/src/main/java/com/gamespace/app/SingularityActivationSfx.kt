package com.gamespace.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

/** Original four-second dark metallic activation sting with smooth fade envelope. */
object SingularityActivationSfx {
    @Volatile private var playing = false

    fun play(context: Context) {
        if (playing) return
        playing = true
        Thread({
            var track: AudioTrack? = null
            try {
                val rate = 48_000
                val durationMs = 4_000
                val frames = rate * durationMs / 1_000
                val pcm = ShortArray(frames * 2)
                var seed = 0x13579BDF
                var noise = 0.0
                for (i in 0 until frames) {
                    val t = i.toDouble() / rate
                    val p = (t / 4.0).coerceIn(0.0, 1.0)
                    val fadeIn = smooth((t / 0.42).coerceIn(0.0, 1.0))
                    val fadeOut = smooth(((4.0 - t) / 0.58).coerceIn(0.0, 1.0))
                    val sub = sin(2.0 * PI * (43.0 + 15.0 * p) * t) * 0.34
                    val body = sin(2.0 * PI * (71.0 + 38.0 * p) * t) * 0.19
                    val f = 390.0 + 720.0 * p + 24.0 * sin(2.0 * PI * 0.7 * t)
                    val metal = sin(2.0 * PI * f * t) * 0.075 +
                        sin(2.0 * PI * f * 1.503 * t) * 0.038
                    seed = seed * 1_103_515_245 + 12_345
                    val white = (((seed ushr 16) and 0x7fff) / 16384.0) - 1.0
                    noise = noise * 0.91 + white * 0.09
                    val impactWindow = if (t >= 2.82 && t <= 3.42) {
                        sin(PI * ((t - 2.82) / 0.60)).coerceAtLeast(0.0) * 0.12
                    } else 0.0
                    val impact = sin(2.0 * PI * (118.0 - 42.0 * p) * t) * impactWindow
                    val sample = ((sub + body + metal + noise * (0.045 + 0.12 * p) + impact) *
                        (0.30 + 0.70 * p) * fadeIn * fadeOut * 0.72).coerceIn(-0.92, 0.92)
                    val value = (sample * Short.MAX_VALUE).toInt().toShort()
                    pcm[i * 2] = value
                    pcm[i * 2 + 1] = value
                }
                val format = AudioFormat.Builder()
                    .setSampleRate(rate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                track = AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.size * 2)
                    .build()
                if (track.state == AudioTrack.STATE_INITIALIZED && track.write(pcm, 0, pcm.size) > 0) {
                    track.setVolume(0.78f)
                    track.play()
                    Thread.sleep(durationMs.toLong() + 180L)
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (_: Throwable) {
                // Optional confirmation sound must never block profile activation.
            } finally {
                runCatching { track?.stop() }
                runCatching { track?.release() }
                playing = false
            }
        }, "Singularity-Activation-SFX").apply { isDaemon = true }.start()
    }

    private fun smooth(x: Double): Double = x * x * (3.0 - 2.0 * x)
}
