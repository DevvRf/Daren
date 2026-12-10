package com.gamespace.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/** A locally synthesized dark confirmation sting, about three seconds long. */
object SingularityActivationSfx {
    @Volatile private var playing = false
    fun play(context: android.content.Context) {
        if (playing) return
        playing = true
        Thread({
            var track: AudioTrack? = null
            try {
                val sampleRate = 44100
                val seconds = 3.0
                val count = (sampleRate * seconds).toInt()
                val pcm = ShortArray(count)
                val random = Random(0x51A6)
                var phase = 0.0
                for (i in 0 until count) {
                    val t = i.toDouble() / sampleRate
                    phase += 2.0 * PI * (62.0 - 24.0 * (t / seconds)) / sampleRate
                    val sub = sin(phase)
                    val descending = sin(2.0 * PI * (126.0 * t - 14.0 * t * t))
                    val metallic = sin(2.0 * PI * (247.0 * t - 25.0 * t * t))
                    val whisper = (random.nextFloat() * 2.0 - 1.0) *
                        sin(PI * (t / seconds).coerceIn(0.0, 1.0)).let { it * it } * exp(-0.9 * t)
                    val pulse = 0.78 + 0.22 * sin(2.0 * PI * 1.7 * t)
                    val impactAge = t - 2.48
                    val impact = if (impactAge >= 0.0) {
                        sin(2.0 * PI * (43.0 * impactAge - 19.0 * impactAge * impactAge)) * exp(-8.0 * impactAge)
                    } else 0.0
                    val fadeIn = (t / 0.045).coerceIn(0.0, 1.0)
                    val fadeOut = ((seconds - t) / 0.24).coerceIn(0.0, 1.0)
                    val raw = (0.42 * sub + 0.17 * descending + 0.075 * metallic + 0.045 * whisper + 0.24 * impact) * pulse * fadeIn * fadeOut
                    pcm[i] = (tanh(raw * 1.7) * 24500.0).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val format = AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
                track = AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                if (track.write(pcm, 0, pcm.size) > 0) {
                    track.setVolume(0.66f)
                    track.play()
                    Thread.sleep(3150L)
                }
            } catch (_: Throwable) {
                // Cosmetic confirmation never blocks or rolls back mode activation.
            } finally {
                try { track?.stop() } catch (_: Throwable) { }
                try { track?.release() } catch (_: Throwable) { }
                playing = false
            }
        }, "gamesuite-singularity-sfx").apply {
            isDaemon = true
            start()
        }
    }
}
