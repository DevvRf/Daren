package com.gamespace.app

import android.content.Context
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper

/** Small original one-shot sound shared by the splash screen and game-entry intro. */
object GameSuiteSfx {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activePlayer: MediaPlayer? = null

    fun play(context: Context) {
        mainHandler.post {
            releaseCurrent()
            try {
                val player = MediaPlayer.create(context.applicationContext, R.raw.gamesuite_sfx) ?: return@post
                activePlayer = player
                player.setVolume(0.72f, 0.72f)
                player.setOnCompletionListener { completed ->
                    if (activePlayer === completed) activePlayer = null
                    try { completed.release() } catch (_: Exception) { }
                }
                player.setOnErrorListener { failed, _, _ ->
                    if (activePlayer === failed) activePlayer = null
                    try { failed.release() } catch (_: Exception) { }
                    true
                }
                player.start()
            } catch (_: Exception) {
                releaseCurrent()
            }
        }
    }

    private fun releaseCurrent() {
        val old = activePlayer
        activePlayer = null
        try { old?.stop() } catch (_: Exception) { }
        try { old?.release() } catch (_: Exception) { }
    }
}
