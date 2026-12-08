package com.gamespace.app

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val DRAFT_LANES = listOf("EXP", "JUNGLE", "MID", "GOLD", "ROAM")

data class DraftTeamReport(
    val name: String,
    val score: Int,
    val teamfight: Int,
    val frontline: Int,
    val engage: Int,
    val control: Int,
    val peel: Int,
    val sustain: Int,
    val objective: Int,
    val dive: Int,
    val poke: Int,
    val damageBalance: Int,
    val magicShare: Int,
    val physicalShare: Int,
    val strengths: List<String>,
    val gaps: List<String>
)

data class DraftPickAdvice(
    val hero: DraftHero,
    val lane: String,
    val score: Int,
    val proScore: Int,
    val idProScore: Int,
    val phProScore: Int,
    val rankedScore: Int,
    val patchScore: Int,
    val fitScore: Int,
    val counterScore: Int,
    val confidence: Int,
    val reasons: List<String>
)

data class DraftAnalysis(
    val ally: DraftTeamReport,
    val enemy: DraftTeamReport,
    val allySuggestions: List<DraftPickAdvice>,
    val enemySuggestions: List<DraftPickAdvice>,
    val tacticalNote: String
)

/**
 * Deterministic, offline-first draft engine. Exactly 65% of the pick score comes from
 * MPL ID S18 and MPL PH S18 (32.5% each). Ranked (10%), live patch (10%), team fit (10%)
 * and direct matchup/counter advantage (5%) account for the remaining 35%.
 * Teamfight vectors are documented tactical assessments, not invented per-hero match telemetry.
 */
object DraftAnalyzer {
    private fun average(values: List<Int>, fallback: Int = 50): Double =
        if (values.isEmpty()) fallback.toDouble() else values.average()

    private fun clamp(value: Double): Int = value.coerceIn(0.0, 100.0).roundToInt()

    private fun selectedHeroes(draft: Map<String, String>): List<DraftHero> =
        draft.values.mapNotNull { DraftHeroDatabase.find(it) }.distinctBy { it.name }

    fun analyze(allyDraft: Map<String, String>, enemyDraft: Map<String, String>): DraftAnalysis {
        val allies = selectedHeroes(allyDraft)
        val enemies = selectedHeroes(enemyDraft)
        val ally = report("YOUR TEAM", allyDraft, allies)
        val enemy = report("ENEMY TEAM", enemyDraft, enemies)
        val allyAdvice = suggestions(allyDraft, enemyDraft, allies, enemies)
        val enemyAdvice = suggestions(enemyDraft, allyDraft, enemies, allies)
        val note = when {
            allies.size < 3 || enemies.size < 3 -> "Masukkan lebih banyak hero untuk membaca pola teamfight 5v5 dengan lebih stabil."
            ally.engage >= 75 && enemy.peel >= 75 -> "Engage tim kamu kuat, tetapi lawan punya peel tinggi. Paksa skill peel keluar sebelum commit ultimate besar."
            ally.frontline < 55 -> "Frontline tim kamu tipis. Cari EXP/ROAM yang bisa menahan ruang, bukan hanya menambah damage."
            ally.damageBalance < 55 -> "Damage terlalu berat ke satu tipe. Lawan bisa menumpuk satu jenis defense; cari sumber damage campuran."
            ally.control < 55 -> "Kontrol teamfight kurang. Prioritaskan CC area, zoning, atau pick-off yang bisa membuka objektif."
            ally.peel < 50 -> "Backline rentan ditembus diver. Simpan counter-engage dan jangan habiskan semua CC untuk membuka fight."
            else -> "Win condition draft terlihat seimbang. Sinkronkan engage, follow-up AoE, dan secure objektif; jangan menilai hero hanya dari win rate."
        }
        return DraftAnalysis(ally, enemy, allyAdvice, enemyAdvice, note)
    }

    private fun report(name: String, draft: Map<String, String>, team: List<DraftHero>): DraftTeamReport {
        if (team.isEmpty()) return DraftTeamReport(
            name = name, score = 0, teamfight = 0, frontline = 0, engage = 0,
            control = 0, peel = 0, sustain = 0, objective = 0, dive = 0,
            poke = 0, damageBalance = 50, magicShare = 50, physicalShare = 50,
            strengths = emptyList(), gaps = listOf("Belum ada hero dipilih")
        )

        val frontline = average(team.map { it.frontline })
        val engage = average(team.map { it.engage })
        val control = average(team.map { maxOf(it.crowdControl, it.aoe) })
        val peel = average(team.map { it.peel })
        val sustain = average(team.map { it.sustain })
        val objective = average(team.map { it.objective })
        val dive = average(team.map { it.dive })
        val poke = average(team.map { it.poke })

        // These are hero profile weights, not measured in-game damage totals.
        val magic = team.sumOf { it.magicDamage.toDouble() }
        val physical = team.sumOf { it.physicalDamage.toDouble() }
        val totalProfile = (magic + physical).coerceAtLeast(1.0)
        val magicShare = magic / totalProfile * 100.0
        val physicalShare = 100.0 - magicShare
        val damageBalance = 100.0 - abs(magicShare - 50.0) * 2.0
        val heroFight = average(team.map { it.teamfight })
        val laneCoverage = (draft.keys.count { it in DRAFT_LANES } / 5.0 * 100.0)

        val synergy = synergyBonus(team)
        val fight = clamp(
            heroFight * 0.34 + control * 0.15 + engage * 0.13 + frontline * 0.10 +
                peel * 0.09 + sustain * 0.08 + objective * 0.06 + damageBalance * 0.05 +
                laneCoverage * 0.10 + synergy
        )
        val score = clamp(
            fight * 0.34 + frontline * 0.12 + engage * 0.12 + control * 0.12 +
                peel * 0.09 + sustain * 0.08 + objective * 0.06 + damageBalance * 0.07
        )

        val strengths = mutableListOf<String>()
        val gaps = mutableListOf<String>()
        if (frontline >= 70) strengths += "Frontline tebal"
        if (engage >= 70) strengths += "Inisiasi teamfight kuat"
        if (control >= 70) strengths += "CC / AoE control tinggi"
        if (peel >= 70) strengths += "Proteksi backline kuat"
        if (sustain >= 70) strengths += "Sustain fight panjang"
        if (damageBalance >= 70) strengths += "Profil damage campuran"
        if (synergy >= 5) strengths += "Ada combo engage + follow-up"
        if (frontline < 55) gaps += "Frontline tipis"
        if (engage < 55) gaps += "Engage kurang tegas"
        if (control < 55) gaps += "CC area terbatas"
        if (peel < 50) gaps += "Backline rawan dive"
        if (sustain < 50) gaps += "Kurang sustain untuk fight panjang"
        if (damageBalance < 55) gaps += "Damage terlalu satu tipe"
        if (laneCoverage < 100) gaps += "Masih ada role draft yang kosong"
        if (strengths.isEmpty()) strengths += "Komposisi fleksibel; timing eksekusi jadi penentu"
        if (gaps.isEmpty()) gaps += "Tidak ada lubang besar yang terdeteksi"

        return DraftTeamReport(
            name, score, fight, clamp(frontline), clamp(engage), clamp(control), clamp(peel),
            clamp(sustain), clamp(objective), clamp(dive), clamp(poke), clamp(damageBalance),
            clamp(magicShare), clamp(physicalShare), strengths, gaps
        )
    }

    /** Pair-level patterns give a bonus only when the draft actually contains both pieces. */
    private fun synergyBonus(team: List<DraftHero>): Double {
        if (team.size < 2) return 0.0
        val names = team.map { it.name }.toSet()
        val combos = listOf(
            "Atlas" to setOf("Claude", "Odette", "Pharsa", "Yve", "Xavier", "Ixia", "Luo Yi", "Lylia"),
            "Tigreal" to setOf("Claude", "Odette", "Pharsa", "Yve", "Xavier", "Ixia", "Luo Yi", "Lylia"),
            "Minotaur" to setOf("Claude", "Odette", "Pharsa", "Yve", "Xavier", "Ixia", "Luo Yi"),
            "Carmilla" to setOf("Odette", "Lylia", "Claude", "Ixia", "Pharsa"),
            "Marcel" to setOf("Hanabi", "Ixia", "Saber", "Claude", "Bruno"),
            "Khufra" to setOf("Pharsa", "Xavier", "Yve", "Cecilion", "Brody"),
            "Mathilda" to setOf("Freya", "Paquito", "Yu Zhong", "Lapu-Lapu", "Claude", "Fanny"),
            "Chip" to setOf("Yu Zhong", "Freya", "Paquito", "Fanny", "Nolan", "Lukas")
        )
        val pairHits = combos.count { (initiator, followUps) -> initiator in names && names.any { it in followUps } }
        val roleMix = (if (team.any { it.frontline >= 82 } && team.any { it.peel >= 80 }) 2.0 else 0.0) +
            (if (team.count { it.dive >= 82 } >= 2) 1.5 else 0.0) +
            (if (team.count { it.crowdControl >= 82 } >= 2) 1.5 else 0.0)
        return (pairHits * 2.0 + roleMix).coerceAtMost(12.0)
    }

    private fun suggestions(
        ownDraft: Map<String, String>, enemyDraft: Map<String, String>,
        own: List<DraftHero>, enemy: List<DraftHero>
    ): List<DraftPickAdvice> {
        val picked = (ownDraft.values + enemyDraft.values)
            .map { it.lowercase(Locale.ROOT) }.toSet()
        val openLanes = DRAFT_LANES.filter { ownDraft[it].isNullOrBlank() }
        val lanesToScore = if (openLanes.isNotEmpty()) openLanes else DRAFT_LANES
        val ownReport = report("YOUR TEAM", ownDraft, own)
        val enemyReport = report("ENEMY TEAM", enemyDraft, enemy)
        val candidates = DraftHeroDatabase.all.filter { it.name.lowercase(Locale.ROOT) !in picked }

        return lanesToScore.flatMap { lane ->
            candidates.filter { lane in it.lanes }.map { hero ->
                val fit = fitScore(hero, own, ownReport, enemyReport)
                val counter = counterScore(hero, enemy)
                val id = DraftHeroDatabase.proScore(hero.name, "ID")
                val ph = DraftHeroDatabase.proScore(hero.name, "PH")
                val ranked = DraftRankedMeta.score(hero.name)
                val patch = (50.0 + DraftHeroDatabase.patchModifier(hero.name) * 5.0).coerceIn(0.0, 100.0)
                // Locked source mix: 65% MPL + 10% ranked + 10% patch + 10% team fit + 5% direct counter.
                val final = id * 0.325 + ph * 0.325 + ranked * 0.10 + patch * 0.10 + fit * 0.10 + counter * 0.05
                val reasons = mutableListOf<String>()
                val idStats = DraftHeroDatabase.proStats(hero.name, "ID")
                val phStats = DraftHeroDatabase.proStats(hero.name, "PH")
                if (idStats != null && idStats.picks + idStats.bans > 0)
                    reasons += "ID ${idStats.picks} pick / ${idStats.bans} ban"
                if (phStats != null && phStats.picks + phStats.bans > 0)
                    reasons += "PH ${phStats.picks} pick / ${phStats.bans} ban"
                if (hero.engage >= 78 && ownReport.engage < 65) reasons += "Menambah inisiasi teamfight"
                if (hero.frontline >= 82 && ownReport.frontline < 65) reasons += "Menebalkan garis depan"
                if (hero.peel >= 80 && ownReport.peel < 60) reasons += "Melindungi backline dari dive"
                if (hero.aoe >= 85 && ownReport.control < 65) reasons += "Memberi kontrol area untuk 5v5"
                if (hero.sustain >= 85 && ownReport.sustain < 65) reasons += "Kuat untuk fight panjang"
                val directTargets = enemy.filter { it.name in DraftHeroDatabase.directCounterTargets(hero.name) }.map { it.name }
                if (directTargets.isNotEmpty()) reasons += "Matchup mekanik cukup baik vs ${directTargets.take(2).joinToString(" / ")}"
                else if (counter >= 68) reasons += "Punya jawaban terhadap pola hero lawan"
                if (DraftHeroDatabase.patchModifier(hero.name) >= 2.0) reasons += "Terbantu balance update live"
                if (DraftHeroDatabase.patchModifier(hero.name) <= -1.5) reasons += "Perlu penyesuaian pasca-nerf live"
                if (reasons.isEmpty()) reasons += "Mengisi kebutuhan lane dan profil teamfight tim"
                DraftPickAdvice(
                    hero = hero,
                    lane = lane,
                    score = clamp(final),
                    proScore = clamp((id + ph) / 2.0),
                    idProScore = clamp(id),
                    phProScore = clamp(ph),
                    rankedScore = clamp(ranked),
                    patchScore = clamp(patch),
                    fitScore = clamp(fit),
                    counterScore = clamp(counter),
                    confidence = clamp(DraftHeroDatabase.proCoverage(hero.name) * 100.0),
                    reasons = reasons.take(4)
                )
            }
        }.sortedWith(compareByDescending<DraftPickAdvice> { it.score }.thenByDescending { it.fitScore })
            .distinctBy { it.hero.name }
            .take(8)
    }

    private fun fitScore(
        hero: DraftHero,
        own: List<DraftHero>,
        ownReport: DraftTeamReport,
        enemyReport: DraftTeamReport
    ): Double {
        var score = 50.0 + (hero.teamfight - 70) * 0.18
        if (ownReport.frontline < 62 && hero.frontline >= 75) score += 9
        if (ownReport.engage < 62 && hero.engage >= 76) score += 8
        if (ownReport.control < 62 && maxOf(hero.crowdControl, hero.aoe) >= 78) score += 8
        if (ownReport.peel < 58 && hero.peel >= 78) score += 7
        if (ownReport.sustain < 58 && hero.sustain >= 78) score += 6
        if (ownReport.objective < 58 && hero.objective >= 78) score += 5
        if (ownReport.damageBalance < 58) {
            if (ownReport.magicShare < 35 && hero.magicDamage >= 70) score += 8
            if (ownReport.physicalShare < 35 && hero.physicalDamage >= 70) score += 8
        }
        if (enemyReport.frontline >= 72 && ("ANTI_TANK" in hero.tags || hero.damage >= 88)) score += 6
        if (enemyReport.dive >= 70 && ("ANTI_DIVE" in hero.tags || "PEEL" in hero.tags || hero.peel >= 86)) score += 7
        if (enemyReport.sustain >= 75 && ("ANTI_HEAL" in hero.tags || "ANTI_SUSTAIN" in hero.tags)) score += 7
        if (enemyReport.poke >= 75 && hero.engage >= 78) score += 4
        if (enemyReport.poke >= 75 && hero.mobility >= 78) score += 3
        if (own.any { it.engage >= 78 } && hero.aoe >= 78) score += 4
        if (own.any { it.name in setOf("Atlas", "Tigreal", "Minotaur", "Carmilla") } && hero.aoe >= 82) score += 4
        return score.coerceIn(0.0, 100.0)
    }

    private fun counterScore(hero: DraftHero, enemy: List<DraftHero>): Double {
        if (enemy.isEmpty()) return 50.0
        var score = 50.0
        if (enemy.any { it.dive >= 78 } && ("ANTI_DIVE" in hero.tags || "PEEL" in hero.tags || hero.peel >= 86)) score += 18
        if (enemy.any { it.frontline >= 82 } && ("ANTI_TANK" in hero.tags || hero.damage >= 90)) score += 12
        if (enemy.any { it.sustain >= 82 } && ("ANTI_HEAL" in hero.tags || "ANTI_SUSTAIN" in hero.tags)) score += 18
        if (enemy.any { it.mobility >= 88 } && ("ANTI_DASH" in hero.tags || "ANTI_ENGAGE" in hero.tags)) score += 14
        if (enemy.any { it.poke >= 82 } && hero.engage >= 80) score += 8
        if (enemy.any { it.burst >= 86 } && hero.durability >= 82) score += 6
        if (enemy.any { it.damage >= 88 && it.physicalDamage >= 80 } && "ANTI_PROJECTILE" in hero.tags) score += 8
        val directHits = enemy.filter { it.name in DraftHeroDatabase.directCounterTargets(hero.name) }
        score += (directHits.size.coerceAtMost(2) * 10.0)
        return score.coerceIn(0.0, 100.0)
    }
}
