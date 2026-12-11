package com.gamespace.app

import android.content.Context
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper

/** One-shot audio cue for the in-game arrival animation. The bundled sound is generated in-house. */
object GameLaunchSfx {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activePlayer: MediaPlayer? = null
    private var stopRunnable: Runnable? = null

    fun play(context: Context, durationMs: Long = 6_000L) {
        mainHandler.post {
            releaseCurrent()
            try {
                val player = MediaPlayer.create(context.applicationContext, R.raw.game_launch_engine)
                    ?: return@post
                activePlayer = player
                player.setVolume(0.22f, 0.22f)
                player.isLooping = false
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
                val stop = Runnable {
                    if (activePlayer === player) releaseCurrent()
                }
                stopRunnable = stop
                mainHandler.postDelayed(stop, durationMs.coerceIn(500L, 12_000L))
            } catch (_: Exception) {
                releaseCurrent()
            }
        }
    }

    fun stop() {
        mainHandler.post { releaseCurrent() }
    }

    private fun releaseCurrent() {
        stopRunnable?.let(mainHandler::removeCallbacks)
        stopRunnable = null
        val old = activePlayer
        activePlayer = null
        try { old?.stop() } catch (_: Exception) { }
        try { old?.release() } catch (_: Exception) { }
    }
}
