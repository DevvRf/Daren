package com.gamespace.app

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlin.math.PI
import kotlin.math.sin

/** Records and plays back a local mic sample only; it does not replace another app's mic input. */
object VoicePreviewEngine {
    private const val SAMPLE_RATE = 16000

    fun record(durationMs: Int = 3000): ShortArray {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        require(minBuffer > 0) { "Format audio mic tidak didukung" }
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuffer * 2
        )
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord gagal diinisialisasi" }
            val totalSamples = SAMPLE_RATE * durationMs / 1000
            val buffer = ShortArray(totalSamples)
            recorder.startRecording()
            var offset = 0
            while (offset < totalSamples) {
                val count = recorder.read(buffer, offset, totalSamples - offset)
                if (count <= 0) break
                offset += count
            }
            check(offset > 0) { "Tidak ada data audio dari mikrofon" }
            return if (offset == buffer.size) buffer else buffer.copyOf(offset)
        } finally {
            try { if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop() } catch (_: Exception) { }
            recorder.release()
        }
    }

    fun play(input: ShortArray, effect: String) {
        require(input.isNotEmpty()) { "Belum ada rekaman" }
        val output = when (effect) {
            "PITCH UP" -> pitchShift(input, 1.4)
            "PITCH DOWN" -> pitchShift(input, 0.75)
            "DEEP" -> pitchShift(input, 0.6)
            "ROBOT" -> robot(input)
            else -> input
        }
        val minBuffer = AudioTrack.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        require(minBuffer > 0) { "Format audio output tidak didukung" }
        val track = AudioTrack.Builder()
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuffer * 2, output.size * 2))
            .build()
        try {
            check(track.state == AudioTrack.STATE_INITIALIZED) { "AudioTrack gagal diinisialisasi" }
            track.play()
            var offset = 0
            while (offset < output.size) {
                val written = track.write(output, offset, output.size - offset)
                if (written <= 0) break
                offset += written
            }
            // Give AudioTrack time to play all queued frames before stopping/releasing it.
            val playbackMs = (offset * 1000L / SAMPLE_RATE).coerceAtMost(30_000L)
            if (playbackMs > 0L) Thread.sleep(playbackMs)
        } finally {
            try { if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.stop() } catch (_: Exception) { }
            track.release()
        }
    }

    private fun pitchShift(input: ShortArray, factor: Double): ShortArray {
        val length = (input.size / factor).toInt().coerceAtLeast(1)
        return ShortArray(length) { index -> input[(index * factor).toInt().coerceIn(0, input.lastIndex)] }
    }

    private fun robot(input: ShortArray): ShortArray {
        return ShortArray(input.size) { index ->
            val carrier = sin(2.0 * PI * 80.0 * index / SAMPLE_RATE)
            (input[index] * carrier).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }
}
