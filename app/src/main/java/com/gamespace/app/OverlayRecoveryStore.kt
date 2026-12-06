package com.gamespace.app

import android.content.Context

/** Persists whether the active auto-applied game session may recreate the floating panel. */
object OverlayRecoveryStore {
    private const val PREFS = "overlay_recovery_state"
    private const val KEY_ACTIVE_GAME = "active_game_id"
    private const val KEY_DISMISSED_GAME = "dismissed_game_id"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun read(context: Context): OverlayRecoveryState {
        val p = prefs(context)
        return OverlayRecoveryState(
            activeGameId = p.getString(KEY_ACTIVE_GAME, null),
            dismissedGameId = p.getString(KEY_DISMISSED_GAME, null),
        )
    }

    private fun write(context: Context, state: OverlayRecoveryState) {
        val edit = prefs(context).edit().remove(KEY_ACTIVE_GAME).remove(KEY_DISMISSED_GAME)
        state.activeGameId?.let { edit.putString(KEY_ACTIVE_GAME, it) }
        state.dismissedGameId?.let { edit.putString(KEY_DISMISSED_GAME, it) }
        // apply() updates the in-process view immediately without blocking the 3s game-monitor poll.
        edit.apply()
    }

    @Synchronized
    fun beginGame(context: Context, profileId: String) = write(context, read(context).beginGame(profileId))

    @Synchronized
    fun dismissForCurrentGame(context: Context) {
        val state = read(context)
        val fallback = state.activeGameId ?: GameSessionManager.currentProfileId
        if (fallback != null) write(context, (if (state.activeGameId == null) state.copy(activeGameId = fallback) else state).dismissCurrent())
    }

    @Synchronized
    fun allowRecoveryForCurrentGame(context: Context) = write(context, read(context).allowCurrent())

    @Synchronized
    fun shouldRecover(context: Context, profileId: String): Boolean = read(context).shouldRecover(profileId)

    @Synchronized
    fun endGame(context: Context) {
        val current = read(context)
        if (current.activeGameId == null && current.dismissedGameId == null) return
        write(context, current.endGame())
    }
}
