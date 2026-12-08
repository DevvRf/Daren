package com.gamespace.app

import android.content.Context
import java.util.Locale

/** Identity and gameplay metadata shown with each hero portrait. */
data class DraftHeroProfile(
    val id: String,
    val name: String,
    val title: String,
    val roles: List<String>,
    val lanes: Set<String>,
    val specialties: List<String>,
    val damageType: String,
    val attackType: String,
    val region: String
) {
    override fun toString(): String = name
}

object DraftHeroProfiles {
    @Volatile private var cached: List<DraftHeroProfile>? = null

    fun all(context: Context): List<DraftHeroProfile> {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val loaded = context.applicationContext.assets.open("draft_hero_profiles.tsv").bufferedReader().useLines { lines ->
                lines.drop(1).mapNotNull { line ->
                    val fields = line.trim().split('\t')
                    if (fields.size != 9) return@mapNotNull null
                    DraftHeroProfile(
                        id = fields[0].trim(),
                        name = fields[1].trim(),
                        title = fields[2].trim(),
                        roles = fields[3].split(',').map(String::trim).filter(String::isNotEmpty),
                        // The Draft Analyzer roster is the source of truth for selectable lanes.
                        // This prevents a profile-feed lane label from contradicting the live draft validator.
                        lanes = DraftHeroDatabase.find(fields[1].trim())?.lanes
                            ?: fields[4].split(',').map { it.trim().uppercase(Locale.ROOT) }.filter(String::isNotEmpty).toSet(),
                        specialties = fields[5].split(',').map(String::trim).filter(String::isNotEmpty),
                        damageType = fields[6].trim(),
                        attackType = fields[7].trim(),
                        region = fields[8].trim()
                    )
                }.toList()
            }
            require(loaded.size == 133) { "Draft hero profile catalog must contain exactly 133 live heroes; found ${loaded.size}." }
            require(loaded.map { it.id }.distinct().size == loaded.size) { "Duplicate hero IDs in draft profile catalog." }
            require(loaded.map { it.name.lowercase(Locale.ROOT) }.toSet() == DraftHeroDatabase.all.map { it.name.lowercase(Locale.ROOT) }.toSet()) {
                "Profile catalog and draft scoring roster do not match."
            }
            require(loaded.all { it.lanes.isNotEmpty() && it.roles.isNotEmpty() && it.specialties.isNotEmpty() }) {
                "Hero profile is missing role, lane, or specialty metadata."
            }
            require(loaded.all { profile -> profile.lanes == DraftHeroDatabase.find(profile.name)?.lanes }) {
                "Profile lane metadata differs from the draft analyzer lane roster."
            }
            cached = loaded
            return loaded
        }
    }

    fun find(context: Context, name: String?): DraftHeroProfile? {
        if (name.isNullOrBlank()) return null
        return all(context).firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }
    }
}
