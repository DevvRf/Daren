package com.gamespace.app

import android.content.Context

/**
 * Real, persisted per-game notes — SharedPreferences-backed, keyed by
 * game profile id so notes don't bleed between games.
 */
class NotesStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("game_notes", Context.MODE_PRIVATE)

    fun getNote(gameId: String): String = prefs.getString("note_$gameId", "") ?: ""

    fun saveNote(gameId: String, text: String) {
        prefs.edit().putString("note_$gameId", text).apply()
    }
}
