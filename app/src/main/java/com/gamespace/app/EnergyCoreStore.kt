package com.gamespace.app

import android.content.Context
import kotlin.math.min

enum class EnergyLaunchResult { STARTED, SESSION_ACTIVE, NEEDS_REFILL }

data class EnergyCoreState(val percent: Int, val nextRechargeMillis: Long)

/** Persistent Energy Core balance and two-hour session gate. */
object EnergyCoreStore {
    const val SESSION_COST = 40
    const val AD_REWARD = 40
    const val RECHARGE_PER_HOUR = 10
    const val SESSION_DURATION_MS = 2L * 60L * 60L * 1000L
    private const val HOUR_MS = 60L * 60L * 1000L
    private const val MAX_ENERGY = 100
    private const val PREFS = "cubereactor_energy_core"
    private const val KEY_ENERGY = "energy_percent"
    private const val KEY_LAST_RECHARGE = "last_recharge_at"
    private val lock = Any()

    fun state(context: Context): EnergyCoreState = synchronized(lock) {
        refreshLocked(context.applicationContext)
    }

    fun hasActiveSession(context: Context, gameId: String): Boolean = synchronized(lock) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getLong(sessionKey(gameId), 0L) > System.currentTimeMillis()
    }

    fun beginSession(context: Context, gameId: String): EnergyLaunchResult = synchronized(lock) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val key = sessionKey(gameId)
        if (prefs.getLong(key, 0L) > now) {
            return@synchronized EnergyLaunchResult.SESSION_ACTIVE
        }

        // Developer Edition follows the same two-hour navigation gate but pays no Energy cost.
        if (BuildConfig.IS_DEVELOPER_EDITION) {
            prefs.edit().putLong(key, now + SESSION_DURATION_MS).apply()
            return@synchronized EnergyLaunchResult.STARTED
        }

        val current = refreshLocked(app)
        if (current.percent < SESSION_COST) return@synchronized EnergyLaunchResult.NEEDS_REFILL

        prefs.edit()
            .putInt(KEY_ENERGY, current.percent - SESSION_COST)
            .putLong(key, now + SESSION_DURATION_MS)
            .apply()
        EnergyLaunchResult.STARTED
    }

    /** Call only after the provider confirms the rewarded-ad earned-reward callback. */
    fun addRewardedEnergy(context: Context): EnergyCoreState = synchronized(lock) {
        if (BuildConfig.IS_DEVELOPER_EDITION) return@synchronized EnergyCoreState(MAX_ENERGY, HOUR_MS)
        val app = context.applicationContext
        val current = refreshLocked(app)
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_ENERGY, min(MAX_ENERGY, current.percent + AD_REWARD)).apply()
        refreshLocked(app)
    }

    /** Refund only a session charge that has not successfully launched. */
    fun cancelSession(context: Context, gameId: String): Unit = synchronized(lock) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = sessionKey(gameId)
        if (prefs.getLong(key, 0L) <= System.currentTimeMillis()) return@synchronized
        if (BuildConfig.IS_DEVELOPER_EDITION) {
            prefs.edit().remove(key).apply()
            return@synchronized Unit
        }
        val current = refreshLocked(app)
        prefs.edit()
            .putInt(KEY_ENERGY, min(MAX_ENERGY, current.percent + SESSION_COST))
            .remove(key)
            .apply()
        Unit
    }

    private fun refreshLocked(context: Context): EnergyCoreState {
        if (BuildConfig.IS_DEVELOPER_EDITION) return EnergyCoreState(MAX_ENERGY, HOUR_MS)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!prefs.contains(KEY_ENERGY)) {
            prefs.edit().putInt(KEY_ENERGY, MAX_ENERGY).putLong(KEY_LAST_RECHARGE, now).apply()
        }
        var energy = prefs.getInt(KEY_ENERGY, MAX_ENERGY).coerceIn(0, MAX_ENERGY)
        var last = prefs.getLong(KEY_LAST_RECHARGE, now)
        if (now < last) {
            last = now
            prefs.edit().putLong(KEY_LAST_RECHARGE, now).apply()
        }
        val elapsedHours = ((now - last) / HOUR_MS).coerceAtLeast(0L)
        if (elapsedHours > 0L) {
            energy = min(MAX_ENERGY, energy + (elapsedHours * RECHARGE_PER_HOUR).toInt())
            last = if (energy >= MAX_ENERGY) now else last + elapsedHours * HOUR_MS
            prefs.edit().putInt(KEY_ENERGY, energy).putLong(KEY_LAST_RECHARGE, last).apply()
        }
        val elapsedInCycle = (now - last).coerceAtLeast(0L) % HOUR_MS
        val next = if (energy >= MAX_ENERGY) HOUR_MS else (HOUR_MS - elapsedInCycle).coerceAtLeast(0L)
        return EnergyCoreState(energy, next)
    }

    private fun sessionKey(gameId: String): String =
        "session_until_" + gameId.filter { it.isLetterOrDigit() || it == '_' || it == '-' }
}
