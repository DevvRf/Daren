package com.gamespace.app

import kotlin.random.Random

/** The ten self-running events shown only inside Ambient Space. */
enum class AmbientEventType(
    val sfxResource: Int,
    val durationMs: Long,
    val rare: Boolean,
    val selectionWeight: Double,
) {
    UFO_ABDUCTION(R.raw.ambient_event_ufo_abduction, 22_000L, false, 1.35),
    DEEP_SPACE_FLYBY(R.raw.ambient_event_deep_space_flyby, 9_500L, false, 2.0),
    METEOR_DRIFT(R.raw.ambient_event_meteor_drift, 9_000L, false, 1.8),
    LOST_SATELLITE(R.raw.ambient_event_lost_satellite, 11_000L, false, 1.6),
    COSMIC_DOGFIGHT(R.raw.ambient_event_cosmic_dogfight, 12_000L, true, 0.85),
    PLANET_AMBUSH(R.raw.ambient_event_planet_ambush, 11_500L, true, 0.9),
    WORMHOLE_OPENING(R.raw.ambient_event_wormhole_opening, 13_000L, true, 0.8),
    ALIEN_FLEET(R.raw.ambient_event_alien_fleet, 12_500L, true, 0.75),
    ASTEROID_COLLAPSE(R.raw.ambient_event_asteroid_collapse, 10_500L, true, 0.8),
    COSMIC_ENTITY(R.raw.ambient_event_cosmic_entity, 14_000L, true, 0.65),
}

/**
 * Random event scheduler. Cooldowns are per event type, not a fixed global playlist:
 * UFO: exactly one random choice from 30/60/120 seconds; common: >=40 seconds;
 * rare: 2..10 minutes. A quiet gap is also reserved after each full event.
 */
internal class AmbientEventScheduler(
    private val random: Random = Random.Default,
    nowMs: Long,
) {
    private val dueAt = mutableMapOf<AmbientEventType, Long>()
    private var globalReadyAt = nowMs
    private var lastType: AmbientEventType? = null

    init {
        AmbientEventType.values().forEach { type ->
            dueAt[type] = nowMs + firstDelay(type)
        }
    }

    fun nextEvent(nowMs: Long): AmbientEventType? {
        if (nowMs < globalReadyAt) return null
        val ready = AmbientEventType.values().filter { (dueAt[it] ?: Long.MAX_VALUE) <= nowMs }
        if (ready.isEmpty()) return null
        val candidates = if (ready.size > 1 && lastType in ready) ready.filter { it != lastType } else ready
        val totalWeight = candidates.sumOf { it.selectionWeight }
        var ticket = random.nextDouble() * totalWeight
        var selected = candidates.last()
        for (candidate in candidates) {
            ticket -= candidate.selectionWeight
            if (ticket <= 0.0) {
                selected = candidate
                break
            }
        }
        dueAt[selected] = nowMs + nextDelay(selected)
        lastType = selected
        globalReadyAt = nowMs + selected.durationMs + random.nextLong(12_000L, 26_001L)
        return selected
    }

    fun shiftForPause(durationMs: Long) {
        if (durationMs <= 0L) return
        dueAt.keys.toList().forEach { key -> dueAt[key] = (dueAt[key] ?: 0L) + durationMs }
        globalReadyAt += durationMs
    }

    internal fun scheduledTimesForTest(): Map<AmbientEventType, Long> = dueAt.toMap()

    private fun firstDelay(type: AmbientEventType): Long = when (type) {
        AmbientEventType.UFO_ABDUCTION -> ufoDelay()
        else -> nextDelay(type)
    }

    private fun nextDelay(type: AmbientEventType): Long = when {
        type == AmbientEventType.UFO_ABDUCTION -> ufoDelay()
        type.rare -> random.nextLong(120_000L, 600_001L)
        else -> random.nextLong(40_000L, 130_001L)
    }

    private fun ufoDelay(): Long = listOf(30_000L, 60_000L, 120_000L)[random.nextInt(3)]
}
