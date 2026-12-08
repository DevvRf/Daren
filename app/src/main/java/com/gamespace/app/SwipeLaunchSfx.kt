package com.gamespace.app

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool

/** Dedicated gesture audio: start cue, progress loop, and launch confirmation. */
class SwipeLaunchSfx(context: Context) {
    private val appContext = context.applicationContext
    private val soundPool = SoundPool.Builder()
        .setMaxStreams(2)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        ).build()

    private val startId = soundPool.load(appContext, R.raw.swipe_start, 1)
    private val chargeId = soundPool.load(appContext, R.raw.swipe_charge, 1)
    private var chargeStream = 0
    private var released = false

    fun start() {
        if (released) return
        soundPool.play(startId, 0.22f, 0.22f, 2, 0, 1f)
        chargeStream = soundPool.play(chargeId, 0.015f, 0.015f, 1, -1, 1f)
    }

    fun progress(value: Float) {
        if (released || chargeStream == 0) return
        val normalized = value.coerceIn(0f, 1f)
        val volume = 0.015f + normalized * 0.075f
        soundPool.setVolume(chargeStream, volume, volume)
        soundPool.setRate(chargeStream, 0.82f + normalized * 0.48f)
    }

    fun cancel() {
        if (released) return
        if (chargeStream != 0) soundPool.stop(chargeStream)
        chargeStream = 0
    }

    fun complete() {
        if (released) return
        cancel()
        playLaunchConfirmation(appContext)
    }

    fun release() {
        if (released) return
        cancel()
        released = true
        soundPool.release()
    }

    companion object {
        // The launch cue must survive the detail Activity being closed by startActivity().
        @Volatile private var activeLaunchPlayer: MediaPlayer? = null

        @Synchronized
        private fun playLaunchConfirmation(context: Context) {
            try {
                activeLaunchPlayer?.release()
                val player = MediaPlayer.create(context, R.raw.swipe_launch) ?: return
                activeLaunchPlayer = player
                player.setVolume(0.18f, 0.18f)
                player.setOnCompletionListener { completed ->
                    synchronized(this) {
                        if (activeLaunchPlayer === completed) activeLaunchPlayer = null
                    }
                    try { completed.release() } catch (_: Exception) { }
                }
                player.setOnErrorListener { failed, _, _ ->
                    synchronized(this) {
                        if (activeLaunchPlayer === failed) activeLaunchPlayer = null
                    }
                    try { failed.release() } catch (_: Exception) { }
                    true
                }
                player.start()
            } catch (_: Exception) {
                try { activeLaunchPlayer?.release() } catch (_: Exception) { }
                activeLaunchPlayer = null
            }
        }
    }
}
