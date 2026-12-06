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
 * Independent randomized cooldowns per event type. Multiple due events may launch together,
 * with a hard cap of three active visual events; UFO/common/rare minimum intervals are preserved.
 */
internal class AmbientEventScheduler(
    private val random: Random = Random.Default,
    nowMs: Long,
) {
    private val dueAt = mutableMapOf<AmbientEventType, Long>()
    private var lastTypes: List<AmbientEventType> = emptyList()

    init {
        AmbientEventType.values().forEach { type ->
            dueAt[type] = nowMs + firstDelay(type)
        }
    }

    /** Returns a randomized batch of 1-3 ready event types; cooldowns remain independent per type. */
    fun nextEvents(nowMs: Long, availableSlots: Int = MAX_OVERLAPPING_EVENTS): List<AmbientEventType> {
        if (availableSlots <= 0) return emptyList()
        val ready = AmbientEventType.values().filter { (dueAt[it] ?: Long.MAX_VALUE) <= nowMs }
        if (ready.isEmpty()) return emptyList()
        val slots = minOf(MAX_OVERLAPPING_EVENTS, availableSlots, ready.size)
        val desiredCount = when {
            slots <= 1 -> 1
            slots == 2 -> if (random.nextInt(100) < 62) 1 else 2
            else -> when (random.nextInt(100)) {
                in 0..43 -> 1
                in 44..82 -> 2
                else -> 3
            }
        }.coerceAtMost(slots)

        val pool = ready.toMutableList()
        if (pool.size > 1 && lastTypes.isNotEmpty()) {
            val alternatives = pool.filterNot { it in lastTypes }
            if (alternatives.isNotEmpty()) {
                pool.removeAll(lastTypes.toSet())
            }
        }
        val selected = mutableListOf<AmbientEventType>()
        repeat(desiredCount) {
            if (pool.isEmpty()) return@repeat
            val totalWeight = pool.sumOf { it.selectionWeight }
            var ticket = random.nextDouble() * totalWeight
            var chosen = pool.last()
            for (candidate in pool) {
                ticket -= candidate.selectionWeight
                if (ticket <= 0.0) {
                    chosen = candidate
                    break
                }
            }
            selected += chosen
            pool.remove(chosen)
            dueAt[chosen] = nowMs + nextDelay(chosen)
        }
        if (selected.isNotEmpty()) lastTypes = selected.toList()
        return selected
    }

    /** Compatibility helper for single-event deterministic tests. */
    fun nextEvent(nowMs: Long): AmbientEventType? = nextEvents(nowMs, 1).firstOrNull()

    fun shiftForPause(durationMs: Long) {
        if (durationMs <= 0L) return
        dueAt.keys.toList().forEach { key -> dueAt[key] = (dueAt[key] ?: 0L) + durationMs }
    }

    internal fun scheduledTimesForTest(): Map<AmbientEventType, Long> = dueAt.toMap()

    companion object {
        const val MAX_OVERLAPPING_EVENTS = 3
    }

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
