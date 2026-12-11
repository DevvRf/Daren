package com.gamespace.app

import android.content.Context
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper

/** Separate premium mechanical start-up sound for the game-entry transition. */
object GameLaunchSfx {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activePlayer: MediaPlayer? = null

    fun play(context: Context, durationMs: Long = 6_000L) {
        mainHandler.post {
            releaseCurrent()
            try {
                val player = MediaPlayer.create(context.applicationContext, R.raw.game_launch_engine)
                    ?: return@post
                activePlayer = player
                player.setVolume(0.18f, 0.18f)
                player.isLooping = true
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
                mainHandler.postDelayed({
                    if (activePlayer === player) releaseCurrent()
                }, durationMs.coerceIn(1_000L, 12_000L))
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
