package com.gamespace.app

import android.content.Context
import android.media.MediaPlayer

/** Original four-second dark activation cue generated with the build assets. */
object SingularityActivationSfx {
    @Volatile private var activePlayer: MediaPlayer? = null

    @Synchronized
    fun play(context: Context) {
        releaseCurrent()
        try {
            val player = MediaPlayer.create(context.applicationContext, R.raw.singularity_activation) ?: return
            activePlayer = player
            player.setVolume(0.78f, 0.78f)
            player.setOnCompletionListener { completed ->
                synchronized(this) { if (activePlayer === completed) activePlayer = null }
                runCatching { completed.release() }
            }
            player.setOnErrorListener { failed, _, _ ->
                synchronized(this) { if (activePlayer === failed) activePlayer = null }
                runCatching { failed.release() }
                true
            }
            player.start()
        } catch (_: Exception) { releaseCurrent() }
    }

    @Synchronized
    fun stop() = releaseCurrent()

    private fun releaseCurrent() {
        val old = activePlayer
        activePlayer = null
        runCatching { old?.stop() }
        runCatching { old?.release() }
    }
}
