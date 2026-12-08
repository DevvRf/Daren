package com.gamespace.app

data class DraftHero(
    val name: String, val lanes: Set<String>, val className: String,
    val durability: Int, val damage: Int, val crowdControl: Int, val mobility: Int,
    val utility: Int, val difficulty: Int, val teamfight: Int,
    val engage: Int, val peel: Int, val aoe: Int, val burst: Int,
    val sustain: Int, val poke: Int, val dive: Int, val frontline: Int,
    val objective: Int, val magicDamage: Int, val physicalDamage: Int,
    val tags: Set<String>
)

data class DraftProStats(val picks: Int = 0, val bans: Int = 0, val wins: Int? = null, val winRate: Double? = null)

object DraftHeroDatabase {
    const val ID_GAMES = 215
    const val PH_GAMES = 172
    const val PATCH = "2.2.23 · balance update 2026-12-02"
    const val DATA_SNAPSHOT = "2026-12-08"
    const val MPL_ID_SOURCE = "https://id-mpl.com/id/statistics"
    const val MPL_PH_SOURCE = "https://ph-mpl.com/data"
    const val RANKED_SOURCE = "https://www.mobilelegends.com/rank/newsdetail/1513"
    const val RANKED_SNAPSHOT = "2026-12-07"
    const val PATCH_SOURCE = "https://mlbb.tools/patch-notes/2.2.23"
    const val PATCH_HOTFIX_SOURCE = "https://timesaver.gg/blog/mlbb-patch-notes"

    private val names = """
Masha|Argus|Marcel|Khufra|Diggie|Bruno|Floryn|Minotaur|Sun|Rafaela|Valir|Lolita|Aldous|Irithel|Hanabi|Edith|Aulus|Obsidia|Zhask|Carmilla|Estes|Minsitthar|Gord|Ling|Belerick|Xavier|Lunox|Benedetta|Popol and Kupa|Barats|Fredrinn|Kalea|Gloo|Bane|Cyclops|Silvanna|Saber|Freya|Yve|Hilda|Natalia|Guinevere|Natan|Lukas|Melissa|Kadita|Cecilion|Kagura|Khaleed|Zetian|Terizla|Eudora|Akai|Faramis|Vale|Moskov|Nolan|Brody|Atlas|Hirara|Joy|Johnson|Odette|Ixia|Leomord|Badang|Beatrix|Clint|Alice|Paquito|Hanzo|Yin|Uranus|Dyrroth|X.Borg|Karina|Miya|Kaja|Julian|Angela|Karrie|Zhuxin|Alucard|Sora|Vexana|Layla|Ruby|Aamon|Yu Zhong|Suyou|Thamuz|Alpha|Hylos|Gusion|Selena|Aurora|Cici|Lylia|Yi Sun-shin|Novaria|Phoveus|Lesley|Roger|Chip|Harley|Chang'e|Jawhead|Harith|Hayabusa|Claude|Helcurt|Lapu-Lapu|Kimmy|Arlott|Martis|Wanwan|Esmeralda|Nana|Pharsa|Grock|Luo Yi|Zilong|Balmond|Baxia|Tigreal|Gatotkaca|Mathilda|Chou|Valentina|Franco|Granger|Fanny|Lancelot
    """.trimIndent().split("|").map { it.trim() }

    private val lanes = mapOf(
        "Masha" to "EXP", "Argus" to "EXP", "Marcel" to "ROAM", "Khufra" to "ROAM", "Diggie" to "ROAM",
        "Bruno" to "GOLD", "Floryn" to "ROAM", "Minotaur" to "ROAM", "Sun" to "EXP,JUNGLE", "Rafaela" to "ROAM",
        "Valir" to "MID", "Lolita" to "ROAM", "Aldous" to "EXP,JUNGLE", "Irithel" to "GOLD", "Hanabi" to "GOLD",
        "Edith" to "EXP,ROAM", "Aulus" to "JUNGLE,EXP", "Obsidia" to "GOLD", "Zhask" to "MID", "Carmilla" to "ROAM",
        "Estes" to "ROAM", "Minsitthar" to "EXP,ROAM", "Gord" to "MID", "Ling" to "JUNGLE", "Belerick" to "ROAM",
        "Xavier" to "MID", "Lunox" to "MID,GOLD", "Benedetta" to "EXP,JUNGLE", "Popol and Kupa" to "GOLD,JUNGLE",
        "Barats" to "JUNGLE,EXP", "Fredrinn" to "JUNGLE,EXP", "Kalea" to "ROAM,EXP", "Gloo" to "EXP,ROAM",
        "Bane" to "EXP,JUNGLE", "Cyclops" to "MID,JUNGLE", "Silvanna" to "EXP", "Saber" to "JUNGLE",
        "Freya" to "EXP,JUNGLE", "Yve" to "MID", "Hilda" to "EXP,ROAM", "Natalia" to "ROAM,JUNGLE",
        "Guinevere" to "EXP,JUNGLE", "Natan" to "GOLD", "Lukas" to "EXP,JUNGLE", "Melissa" to "GOLD",
        "Kadita" to "MID,ROAM", "Cecilion" to "MID", "Kagura" to "MID", "Khaleed" to "EXP,ROAM",
        "Zetian" to "MID", "Terizla" to "EXP", "Eudora" to "MID", "Akai" to "ROAM,JUNGLE", "Faramis" to "ROAM,MID",
        "Vale" to "MID", "Moskov" to "GOLD", "Nolan" to "JUNGLE", "Brody" to "GOLD", "Atlas" to "ROAM",
        "Hirara" to "JUNGLE", "Joy" to "JUNGLE,EXP", "Johnson" to "ROAM", "Odette" to "MID",
        "Ixia" to "GOLD", "Leomord" to "JUNGLE,EXP", "Badang" to "EXP", "Beatrix" to "GOLD", "Clint" to "GOLD",
        "Alice" to "EXP,MID", "Paquito" to "EXP,JUNGLE", "Hanzo" to "JUNGLE", "Yin" to "JUNGLE,EXP",
        "Uranus" to "EXP", "Dyrroth" to "EXP,JUNGLE", "X.Borg" to "EXP", "Karina" to "JUNGLE",
        "Miya" to "GOLD", "Kaja" to "ROAM,EXP", "Julian" to "JUNGLE,EXP", "Angela" to "ROAM",
        "Karrie" to "GOLD", "Zhuxin" to "MID", "Alucard" to "JUNGLE", "Sora" to "EXP,JUNGLE",
        "Vexana" to "MID", "Layla" to "GOLD", "Ruby" to "EXP,ROAM", "Aamon" to "JUNGLE", "Yu Zhong" to "EXP",
        "Suyou" to "JUNGLE,EXP", "Thamuz" to "EXP", "Alpha" to "EXP,JUNGLE", "Hylos" to "ROAM,EXP",
        "Gusion" to "JUNGLE", "Selena" to "ROAM,JUNGLE", "Aurora" to "MID", "Cici" to "EXP",
        "Lylia" to "MID", "Yi Sun-shin" to "JUNGLE", "Novaria" to "MID", "Phoveus" to "EXP",
        "Lesley" to "GOLD", "Roger" to "JUNGLE,GOLD", "Chip" to "ROAM", "Harley" to "JUNGLE",
        "Chang'e" to "MID,GOLD", "Jawhead" to "EXP,ROAM", "Harith" to "GOLD,MID", "Hayabusa" to "JUNGLE",
        "Claude" to "GOLD", "Helcurt" to "JUNGLE", "Lapu-Lapu" to "EXP", "Kimmy" to "GOLD,MID",
        "Arlott" to "EXP,ROAM", "Martis" to "JUNGLE,EXP", "Wanwan" to "GOLD", "Esmeralda" to "EXP",
        "Nana" to "MID", "Pharsa" to "MID", "Grock" to "ROAM,EXP", "Luo Yi" to "MID",
        "Zilong" to "EXP,JUNGLE", "Balmond" to "EXP,JUNGLE", "Baxia" to "ROAM,JUNGLE", "Tigreal" to "ROAM",
        "Gatotkaca" to "ROAM,EXP", "Mathilda" to "ROAM", "Chou" to "EXP,ROAM", "Valentina" to "MID",
        "Franco" to "ROAM", "Granger" to "JUNGLE,GOLD", "Fanny" to "JUNGLE", "Lancelot" to "JUNGLE"
    )

    private data class Base(
        val className: String, val durability: Int, val damage: Int, val cc: Int, val mobility: Int,
        val utility: Int, val difficulty: Int, val teamfight: Int, val engage: Int, val peel: Int,
        val aoe: Int, val burst: Int, val sustain: Int, val poke: Int, val dive: Int,
        val frontline: Int, val objective: Int, val magic: Int, val physical: Int
    )

    private val bases = mapOf(
        "EXP" to Base("Fighter",72,73,48,61,59,64,76,67,54,69,66,71,43,69,72,69,32,68),
        "JUNGLE" to Base("Assassin",51,88,36,87,54,81,78,59,38,58,91,53,38,93,40,84,22,86),
        "MID" to Base("Mage",49,82,66,52,71,66,79,52,64,86,82,43,86,43,39,55,91,17),
        "GOLD" to Base("Marksman",43,91,29,52,52,63,74,24,34,42,74,42,71,48,33,78,13,93),
        "ROAM" to Base("Tank/Support",88,42,83,57,89,54,82,84,91,77,42,72,40,53,91,64,45,35)
    )

    private data class Detail(
        val durability: Int, val damage: Int, val cc: Int, val mobility: Int, val utility: Int, val difficulty: Int,
        val teamfight: Int, val engage: Int, val peel: Int, val aoe: Int, val burst: Int, val sustain: Int,
        val poke: Int, val dive: Int, val frontline: Int, val objective: Int, val magic: Int, val physical: Int
    )

    private val details = mapOf(
        "Atlas" to Detail(88,42,98,52,95,62,94,99,72,97,72,52,43,42,94,31,74,26),
        "Freya" to Detail(78,89,45,74,58,69,91,81,46,68,87,96,38,86,79,75,12,88),
        "Hirara" to Detail(77,87,72,83,76,73,91,78,55,84,88,80,56,92,72,83,32,68),
        "Paquito" to Detail(72,86,65,91,58,84,87,76,48,73,91,74,47,96,68,82,8,92),
        "Belerick" to Detail(96,35,87,36,91,47,86,82,94,86,36,84,24,31,94,52,38,62),
        "Nolan" to Detail(49,93,43,98,51,86,82,59,30,51,95,51,41,98,36,86,6,94),
        "Aulus" to Detail(75,91,43,75,55,66,84,55,36,59,86,91,28,76,69,92,5,95),
        "Marcel" to Detail(70,28,96,52,98,40,92,38,98,88,24,42,22,18,58,72,8,32),
        "Sora" to Detail(74,85,59,82,62,75,86,72,43,72,83,73,44,88,73,79,9,91),
        "Xavier" to Detail(46,96,79,44,84,73,88,53,68,95,94,31,98,34,36,67,98,2),
        "Yve" to Detail(51,84,93,49,92,74,89,56,78,99,68,35,97,37,39,58,98,2),
        "Pharsa" to Detail(45,96,52,61,78,66,87,47,41,80,92,27,98,47,31,75,96,4),
        "Masha" to Detail(93,87,31,79,42,70,84,57,26,43,87,96,23,94,88,78,3,97),
        "Gloo" to Detail(99,56,79,61,94,67,84,82,95,74,58,91,28,56,99,54,12,88),
        "Barats" to Detail(92,78,71,54,73,60,88,84,66,76,72,92,35,76,95,81,8,92),
        "Uranus" to Detail(98,55,22,68,56,59,80,31,29,30,56,99,35,51,98,58,8,92),
        "Selena" to Detail(48,89,87,77,75,91,77,60,47,65,89,31,73,91,30,72,18,82),
        "Claude" to Detail(49,93,37,83,67,81,86,39,41,76,90,45,43,98,43,93,2,98),
        "Karrie" to Detail(54,94,24,58,51,61,82,25,29,36,92,55,35,74,44,96,2,98),
        "Diggie" to Detail(55,67,94,68,100,72,85,39,100,88,56,25,68,45,28,68,57,43),
        "Minotaur" to Detail(91,55,96,49,91,57,88,94,84,96,66,80,25,45,96,78,42,58),
        "Mathilda" to Detail(65,63,61,99,100,78,88,49,98,58,55,67,47,72,46,72,28,72),
        "Angela" to Detail(57,46,32,61,98,53,79,24,100,29,35,82,15,38,28,58,54,46),
        "Lolita" to Detail(89,51,92,44,94,58,84,77,96,90,67,64,46,39,87,61,45,55),
        "Khufra" to Detail(92,56,97,81,92,74,91,95,91,88,61,43,37,94,95,72,30,70),
        "Hylos" to Detail(98,51,54,59,78,48,83,82,71,49,53,95,32,52,99,63,22,78),
        "Carmilla" to Detail(90,61,93,55,91,67,87,79,82,98,61,86,31,51,94,62,56,44),
        "Rafaela" to Detail(58,57,42,84,93,45,78,27,95,38,40,79,58,51,38,58,68,32),
        "Tigreal" to Detail(91,57,99,48,92,51,89,99,72,97,75,70,22,41,92,74,26,74),
        "Edith" to Detail(88,82,73,61,78,68,88,81,71,75,78,92,41,70,90,76,28,72),
        "Ruby" to Detail(83,68,82,63,86,58,86,73,87,75,65,96,35,57,86,64,9,91),
        "Yu Zhong" to Detail(83,87,63,79,67,76,90,75,54,72,87,91,28,89,80,75,4,96),
        "Terizla" to Detail(93,83,85,34,69,61,91,85,43,94,88,87,30,54,91,76,8,92),
        "Arlott" to Detail(76,86,87,81,72,78,89,87,55,83,86,79,37,89,68,79,7,93),
        "Zhuxin" to Detail(57,87,96,58,91,83,89,68,85,98,80,48,89,55,37,69,96,4),
        "Valir" to Detail(61,77,90,53,86,59,85,59,98,78,67,43,89,51,40,59,96,4),
        "Luo Yi" to Detail(51,86,96,57,88,85,89,89,72,97,89,35,92,55,39,74,94,6),
        "Lylia" to Detail(54,91,55,82,75,78,87,44,66,88,94,67,95,86,38,81,95,5),
        "Vale" to Detail(46,92,96,47,75,64,86,72,52,92,94,26,89,36,35,59,98,2),
        "Alice" to Detail(91,78,57,68,86,77,86,58,51,73,68,99,43,77,81,72,92,8),
        "Bruno" to Detail(49,96,24,55,57,53,83,21,27,35,94,37,45,64,37,90,2,98),
        "Fanny" to Detail(42,98,34,100,59,99,87,45,31,49,99,48,38,100,29,89,2,98),
        "Kaja" to Detail(72,66,94,62,97,68,86,90,96,89,64,55,30,73,60,62,70,30),
        "Esmeralda" to Detail(91,82,33,67,70,72,85,59,41,48,82,98,44,72,72,68,76,24),
        "Phoveus" to Detail(88,81,74,65,72,72,86,77,50,72,83,93,34,86,76,75,12,88),
        "Chip" to Detail(78,55,66,91,99,62,84,77,96,67,52,71,41,84,35,76,42,58),
        "Gatotkaca" to Detail(93,77,93,57,82,63,90,94,71,94,82,82,31,70,67,82,46,54)
    )

    private data class Axes6(
        val durability: Int, val damage: Int, val cc: Int, val mobility: Int,
        val utility: Int, val difficulty: Int
    )

    // Per-hero 0–100 radar estimates based on role, skill kit and practical teamfight function.
    // They are tactical profile judgments, not official base attributes or match telemetry.
    private val heroAxes = mapOf(
        "Aamon" to Axes6(48, 91, 20, 91, 52, 78),
        "Akai" to Axes6(88, 56, 79, 74, 82, 57),
        "Aldous" to Axes6(80, 96, 42, 54, 62, 69),
        "Alpha" to Axes6(84, 83, 60, 72, 64, 54),
        "Alucard" to Axes6(76, 88, 24, 86, 48, 65),
        "Argus" to Axes6(80, 91, 22, 76, 52, 55),
        "Aurora" to Axes6(50, 88, 90, 42, 77, 58),
        "Badang" to Axes6(75, 84, 78, 57, 54, 65),
        "Balmond" to Axes6(85, 74, 32, 68, 54, 35),
        "Bane" to Axes6(72, 78, 60, 60, 78, 52),
        "Baxia" to Axes6(88, 68, 48, 74, 72, 61),
        "Beatrix" to Axes6(46, 95, 40, 55, 70, 91),
        "Benedetta" to Axes6(65, 85, 45, 95, 56, 93),
        "Brody" to Axes6(52, 92, 38, 52, 59, 65),
        "Cecilion" to Axes6(50, 98, 55, 37, 68, 64),
        "Chang'e" to Axes6(48, 89, 34, 51, 70, 52),
        "Chou" to Axes6(78, 74, 74, 82, 78, 78),
        "Cici" to Axes6(72, 83, 32, 91, 58, 71),
        "Clint" to Axes6(56, 92, 45, 48, 54, 55),
        "Cyclops" to Axes6(50, 86, 58, 55, 66, 38),
        "Dyrroth" to Axes6(74, 88, 42, 74, 48, 51),
        "Estes" to Axes6(52, 38, 18, 36, 100, 32),
        "Eudora" to Axes6(43, 96, 84, 42, 57, 38),
        "Faramis" to Axes6(65, 65, 58, 48, 99, 75),
        "Floryn" to Axes6(50, 54, 25, 47, 100, 40),
        "Franco" to Axes6(92, 54, 95, 48, 90, 58),
        "Fredrinn" to Axes6(96, 70, 75, 59, 79, 61),
        "Gord" to Axes6(46, 98, 65, 37, 67, 65),
        "Granger" to Axes6(52, 94, 35, 67, 50, 60),
        "Grock" to Axes6(93, 70, 82, 72, 64, 70),
        "Guinevere" to Axes6(69, 88, 78, 71, 63, 73),
        "Gusion" to Axes6(46, 97, 44, 90, 59, 96),
        "Hanabi" to Axes6(50, 87, 34, 48, 78, 52),
        "Hanzo" to Axes6(44, 92, 40, 76, 53, 84),
        "Harith" to Axes6(64, 88, 55, 92, 67, 85),
        "Harley" to Axes6(46, 92, 37, 81, 44, 56),
        "Hayabusa" to Axes6(44, 96, 29, 98, 50, 91),
        "Helcurt" to Axes6(50, 91, 50, 88, 61, 84),
        "Hilda" to Axes6(85, 72, 58, 78, 65, 52),
        "Irithel" to Axes6(50, 92, 38, 67, 48, 68),
        "Ixia" to Axes6(45, 98, 65, 44, 57, 75),
        "Jawhead" to Axes6(83, 76, 79, 65, 70, 56),
        "Johnson" to Axes6(90, 74, 68, 69, 78, 68),
        "Joy" to Axes6(60, 87, 53, 96, 55, 91),
        "Julian" to Axes6(70, 89, 76, 84, 73, 88),
        "Kadita" to Axes6(47, 96, 80, 87, 69, 79),
        "Kagura" to Axes6(51, 90, 72, 92, 85, 95),
        "Kalea" to Axes6(84, 74, 89, 72, 95, 70),
        "Karina" to Axes6(52, 90, 30, 87, 55, 70),
        "Khaleed" to Axes6(87, 76, 58, 78, 64, 62),
        "Kimmy" to Axes6(46, 91, 25, 69, 50, 73),
        "Lancelot" to Axes6(45, 97, 30, 98, 52, 95),
        "Lapu-Lapu" to Axes6(85, 85, 68, 73, 70, 74),
        "Layla" to Axes6(38, 96, 23, 35, 38, 25),
        "Leomord" to Axes6(78, 88, 47, 84, 59, 75),
        "Lesley" to Axes6(48, 96, 28, 57, 46, 77),
        "Ling" to Axes6(45, 96, 39, 100, 54, 94),
        "Lukas" to Axes6(75, 87, 74, 83, 71, 82),
        "Lunox" to Axes6(65, 99, 46, 65, 83, 85),
        "Martis" to Axes6(87, 86, 77, 85, 61, 56),
        "Melissa" to Axes6(51, 91, 57, 58, 78, 68),
        "Minsitthar" to Axes6(89, 70, 95, 47, 93, 65),
        "Miya" to Axes6(44, 90, 24, 50, 46, 28),
        "Moskov" to Axes6(52, 94, 57, 77, 62, 81),
        "Nana" to Axes6(49, 86, 69, 55, 83, 40),
        "Natalia" to Axes6(45, 93, 36, 96, 63, 87),
        "Natan" to Axes6(47, 96, 45, 58, 54, 75),
        "Novaria" to Axes6(45, 95, 50, 80, 79, 66),
        "Obsidia" to Axes6(53, 94, 46, 50, 72, 69),
        "Odette" to Axes6(46, 95, 90, 40, 80, 58),
        "Popol and Kupa" to Axes6(68, 82, 72, 58, 95, 70),
        "Roger" to Axes6(76, 90, 36, 90, 50, 75),
        "Saber" to Axes6(48, 97, 84, 75, 51, 41),
        "Silvanna" to Axes6(76, 83, 82, 60, 67, 64),
        "Sun" to Axes6(82, 79, 55, 60, 63, 44),
        "Suyou" to Axes6(73, 93, 60, 85, 63, 90),
        "Thamuz" to Axes6(90, 82, 44, 59, 57, 63),
        "Valentina" to Axes6(53, 87, 66, 71, 96, 91),
        "Vexana" to Axes6(55, 91, 94, 46, 78, 51),
        "Wanwan" to Axes6(49, 95, 47, 100, 65, 100),
        "X.Borg" to Axes6(92, 85, 69, 70, 61, 76),
        "Yi Sun-shin" to Axes6(52, 90, 42, 95, 63, 96),
        "Yin" to Axes6(80, 88, 71, 80, 59, 66),
        "Zetian" to Axes6(50, 90, 86, 45, 90, 72),
        "Zhask" to Axes6(58, 90, 54, 55, 89, 56),
        "Zilong" to Axes6(64, 88, 25, 84, 43, 40),
    )

    private val specialTags = mapOf(
        "Diggie" to setOf("ANTI_ENGAGE", "PEEL"), "Lolita" to setOf("ANTI_PROJECTILE", "PEEL"),
        "Valir" to setOf("ANTI_DIVE", "ANTI_ENGAGE", "PEEL"), "Karrie" to setOf("ANTI_TANK"),
        "Lunox" to setOf("ANTI_TANK", "BURST"), "Claude" to setOf("AOE", "DIVE"),
        "Pharsa" to setOf("POKE", "ZONE"), "Yve" to setOf("POKE", "ZONE"),
        "Xavier" to setOf("POKE", "ZONE"), "Minsitthar" to setOf("ANTI_DASH", "PEEL"),
        "Baxia" to setOf("ANTI_HEAL", "ANTI_SUSTAIN"), "Dominant Ice" to setOf("ANTI_HEAL"),
        "Freya" to setOf("DIVE", "SUSTAIN"), "Atlas" to setOf("ENGAGE", "AOE"),
        "Tigreal" to setOf("ENGAGE", "AOE"), "Minotaur" to setOf("ENGAGE", "AOE", "PEEL"),
        "Carmilla" to setOf("AOE", "SUSTAIN"), "Mathilda" to setOf("PEEL", "DIVE"),
        "Fanny" to setOf("DIVE"), "Nolan" to setOf("DIVE", "BURST"), "Hirara" to setOf("DIVE", "AOE"),
        "Belerick" to setOf("PEEL", "ANTI_DIVE"), "Khufra" to setOf("ANTI_DASH", "ENGAGE"),
        "Franco" to setOf("PICK_OFF", "PEEL"), "Kaja" to setOf("PICK_OFF", "ANTI_DIVE"),
        "Marcel" to setOf("TEAM_SHIELD", "AOE", "PEEL", "CC"),
        "Saber" to setOf("PICK_OFF", "ANTI_DIVE"), "Natalia" to setOf("PICK_OFF", "DIVE"),
        "Baxia" to setOf("ANTI_HEAL", "ANTI_SUSTAIN")
    )

    /** Explicit mechanical counter relationships, used as a bounded bonus rather than a hard veto. */
    private val directCounters = mapOf(
        "Diggie" to setOf("Atlas", "Tigreal", "Minotaur", "Khufra", "Carmilla", "Franco"),
        "Valir" to setOf("Fanny", "Nolan", "Hirara", "Joy", "Lukas", "Freya", "Yu Zhong"),
        "Minsitthar" to setOf("Fanny", "Ling", "Hayabusa", "Joy", "Hirara", "Benedetta", "Wanwan"),
        "Khufra" to setOf("Fanny", "Ling", "Hayabusa", "Joy", "Benedetta", "Wanwan", "Hirara"),
        "Lolita" to setOf("Beatrix", "Bruno", "Moskov", "Ixia", "Hanabi", "Lesley"),
        "Baxia" to setOf("Uranus", "Esmeralda", "Alice", "Ruby", "Yu Zhong", "Thamuz"),
        "Karrie" to setOf("Belerick", "Hylos", "Gloo", "Barats", "Uranus", "Edith"),
        "Lunox" to setOf("Belerick", "Hylos", "Gloo", "Barats", "Uranus", "Edith"),
        "Saber" to setOf("Hirara", "Fanny", "Nolan", "Gusion", "Hanzo", "Aamon"),
        "Natalia" to setOf("Hirara", "Xavier", "Cecilion", "Novaria", "Pharsa", "Yve"),
        "Franco" to setOf("Hirara", "Fanny", "Nolan", "Ling", "Claude", "Joy"),
        "Kaja" to setOf("Hirara", "Fanny", "Nolan", "Ling", "Claude", "Joy"),
        "X.Borg" to setOf("Marcel"), "Ling" to setOf("Marcel"),
        "Phoveus" to setOf("Fanny", "Ling", "Joy", "Benedetta", "Wanwan", "Hirara"),
        "Belerick" to setOf("Claude", "Moskov", "Irithel", "Miya", "Hanabi", "Melissa"),
    )

    fun directCounterTargets(hero: String): Set<String> = directCounters[hero] ?: emptySet()

    private fun build(name: String): DraftHero {
        val laneSet = (lanes[name] ?: "ROAM").split(",").toSet()
        val base = bases[laneSet.first()] ?: bases.getValue("ROAM")
        val d = details[name]
        val axes = heroAxes[name]
        val durability = d?.durability ?: axes?.durability ?: base.durability
        val damage = d?.damage ?: axes?.damage ?: base.damage
        val cc = d?.cc ?: axes?.cc ?: base.cc
        val mobility = d?.mobility ?: axes?.mobility ?: base.mobility
        val utility = d?.utility ?: axes?.utility ?: base.utility
        val difficulty = d?.difficulty ?: axes?.difficulty ?: base.difficulty
        fun v(index: Int) = when (index) {
            0 -> durability
            1 -> damage
            2 -> cc
            3 -> mobility
            4 -> utility
            5 -> difficulty
            // For heroes without a hand-tuned 18-field profile, derive teamfight traits
            // from their individual six-axis assessment rather than reusing a lane-wide constant.
            6 -> d?.teamfight ?: (durability * 0.15 + damage * 0.14 + cc * 0.20 + mobility * 0.08 + utility * 0.25 + (100 - difficulty) * 0.08 + 10).toInt()
            7 -> d?.engage ?: (cc * 0.38 + mobility * 0.22 + damage * 0.16 + utility * 0.16 + durability * 0.08).toInt()
            8 -> d?.peel ?: (utility * 0.42 + cc * 0.25 + durability * 0.20 + mobility * 0.13).toInt()
            9 -> d?.aoe ?: (cc * 0.40 + damage * 0.22 + utility * 0.18 + mobility * 0.10 + 10).toInt()
            10 -> d?.burst ?: (damage * 0.62 + mobility * 0.15 + cc * 0.10 + (100 - durability) * 0.13).toInt()
            11 -> d?.sustain ?: (durability * 0.48 + utility * 0.18 + damage * 0.16 + cc * 0.08 + 10).toInt()
            12 -> d?.poke ?: (damage * 0.44 + utility * 0.20 + cc * 0.10 + 12).toInt()
            13 -> d?.dive ?: (mobility * 0.48 + damage * 0.30 + cc * 0.10 + (100 - durability) * 0.12).toInt()
            14 -> d?.frontline ?: (durability * 0.66 + cc * 0.16 + utility * 0.18).toInt()
            15 -> d?.objective ?: (damage * 0.36 + durability * 0.16 + utility * 0.20 + mobility * 0.12 + 8).toInt()
            16 -> d?.magic ?: when (base.className) { "Mage" -> 88; "Tank/Support" -> 42; else -> 12 }
            else -> d?.physical ?: when (base.className) { "Mage" -> 12; "Tank/Support" -> 58; else -> 88 }
        }.coerceIn(0, 100)
        val tags = buildSet {
            addAll(specialTags[name] ?: emptySet())
            if (v(8) >= 82) add("PEEL")
            if (v(9) >= 88) add("AOE")
            if (v(10) >= 88) add("BURST")
            if (v(11) >= 88) add("SUSTAIN")
            if (v(12) >= 88) add("POKE")
            if (v(13) >= 88) add("DIVE")
            if (v(14) >= 88) add("FRONTLINE")
            if (v(15) >= 88) add("OBJECTIVE")
        }
        return DraftHero(
            name, laneSet, d?.let { base.className } ?: base.className,
            v(0),v(1),v(2),v(3),v(4),v(5),
            v(6),v(7),v(8),v(9),v(10),v(11),
            v(12),v(13),v(14),v(15),v(16),v(17),tags
        )
    }

    val all: List<DraftHero> by lazy { names.map(::build) }
    fun profileCoverage(): Int = all.count { it.durability > 0 && it.damage > 0 && it.crowdControl > 0 && it.mobility > 0 && it.utility > 0 && it.difficulty > 0 }
    private val byName: Map<String, DraftHero> by lazy { all.associateBy { it.name.lowercase() } }
    fun find(name: String?): DraftHero? = name?.trim()?.lowercase()?.let { byName[it] }
    fun namesForLane(lane: String): List<String> = all.filter { it.lanes.contains(lane) }.map { it.name }.sorted()

    private val id = mapOf(
        "Masha" to DraftProStats(27, 88, 14, 52.0),
        "Argus" to DraftProStats(2, 0, 0, 0.0),
        "Marcel" to DraftProStats(35, 114, 23, 66.0),
        "Khufra" to DraftProStats(2, 1, 0, 0.0),
        "Diggie" to DraftProStats(0, 0, null, null),
        "Bruno" to DraftProStats(7, 6, 6, 86.0),
        "Floryn" to DraftProStats(0, 0, null, null),
        "Minotaur" to DraftProStats(44, 29, 18, 41.0),
        "Sun" to DraftProStats(0, 0, null, null),
        "Rafaela" to DraftProStats(39, 44, 20, 51.0),
        "Valir" to DraftProStats(13, 6, 5, 38.0),
        "Lolita" to DraftProStats(0, 0, null, null),
        "Aldous" to DraftProStats(0, 0, null, null),
        "Irithel" to DraftProStats(0, 0, null, null),
        "Hanabi" to DraftProStats(4, 3, 2, 50.0),
        "Edith" to DraftProStats(1, 0, 0, 0.0),
        "Aulus" to DraftProStats(69, 29, 36, 52.0),
        "Obsidia" to DraftProStats(51, 33, 29, 57.0),
        "Zhask" to DraftProStats(0, 0, null, null),
        "Carmilla" to DraftProStats(48, 69, 26, 54.0),
        "Estes" to DraftProStats(4, 7, 3, 75.0),
        "Minsitthar" to DraftProStats(1, 0, 0, 0.0),
        "Gord" to DraftProStats(0, 0, null, null),
        "Ling" to DraftProStats(1, 1, 0, 0.0),
        "Belerick" to DraftProStats(75, 26, 39, 52.0),
        "Xavier" to DraftProStats(0, 0, null, null),
        "Lunox" to DraftProStats(5, 2, 1, 20.0),
        "Benedetta" to DraftProStats(1, 0, 0, 0.0),
        "Popol and Kupa" to DraftProStats(0, 0, null, null),
        "Barats" to DraftProStats(42, 44, 19, 45.0),
        "Fredrinn" to DraftProStats(3, 2, 1, 33.0),
        "Kalea" to DraftProStats(22, 39, 13, 59.0),
        "Gloo" to DraftProStats(50, 47, 31, 62.0),
        "Bane" to DraftProStats(0, 0, null, null),
        "Cyclops" to DraftProStats(0, 0, null, null),
        "Silvanna" to DraftProStats(0, 0, null, null),
        "Saber" to DraftProStats(6, 4, 4, 67.0),
        "Freya" to DraftProStats(62, 149, 33, 53.0),
        "Yve" to DraftProStats(13, 2, 11, 85.0),
        "Hilda" to DraftProStats(5, 2, 4, 80.0),
        "Natalia" to DraftProStats(0, 0, null, null),
        "Guinevere" to DraftProStats(3, 6, 2, 67.0),
        "Natan" to DraftProStats(0, 0, null, null),
        "Lukas" to DraftProStats(19, 28, 11, 58.0),
        "Melissa" to DraftProStats(34, 53, 18, 53.0),
        "Kadita" to DraftProStats(2, 0, 0, 0.0),
        "Cecilion" to DraftProStats(15, 7, 10, 67.0),
        "Kagura" to DraftProStats(2, 0, 1, 50.0),
        "Khaleed" to DraftProStats(5, 1, 2, 40.0),
        "Zetian" to DraftProStats(21, 20, 15, 71.0),
        "Terizla" to DraftProStats(6, 0, 3, 50.0),
        "Eudora" to DraftProStats(51, 33, 29, 57.0),
        "Akai" to DraftProStats(0, 0, null, null),
        "Faramis" to DraftProStats(2, 1, 1, 50.0),
        "Vale" to DraftProStats(0, 0, null, null),
        "Moskov" to DraftProStats(35, 15, 18, 51.0),
        "Nolan" to DraftProStats(74, 60, 43, 58.0),
        "Brody" to DraftProStats(30, 13, 9, 30.0),
        "Atlas" to DraftProStats(66, 133, 33, 50.0),
        "Hirara" to DraftProStats(103, 88, 55, 53.0),
        "Joy" to DraftProStats(2, 0, 0, 0.0),
        "Johnson" to DraftProStats(0, 0, null, null),
        "Odette" to DraftProStats(2, 0, 0, 0.0),
        "Ixia" to DraftProStats(1, 0, 1, 100.0),
        "Leomord" to DraftProStats(4, 1, 2, 50.0),
        "Badang" to DraftProStats(19, 9, 10, 53.0),
        "Beatrix" to DraftProStats(0, 0, null, null),
        "Clint" to DraftProStats(11, 3, 5, 45.0),
        "Alice" to DraftProStats(49, 36, 27, 55.0),
        "Paquito" to DraftProStats(102, 79, 45, 44.0),
        "Hanzo" to DraftProStats(4, 3, 2, 50.0),
        "Yin" to DraftProStats(0, 0, null, null),
        "Uranus" to DraftProStats(56, 60, 25, 45.0),
        "Dyrroth" to DraftProStats(10, 5, 5, 50.0),
        "X.Borg" to DraftProStats(1, 0, 0, 0.0),
        "Karina" to DraftProStats(0, 0, null, null),
        "Miya" to DraftProStats(27, 18, 17, 63.0),
        "Kaja" to DraftProStats(3, 10, 1, 33.0),
        "Julian" to DraftProStats(0, 0, null, null),
        "Angela" to DraftProStats(3, 3, 0, 0.0),
        "Karrie" to DraftProStats(2, 0, 0, 0.0),
        "Zhuxin" to DraftProStats(69, 56, 35, 51.0),
        "Alucard" to DraftProStats(0, 0, null, null),
        "Sora" to DraftProStats(25, 9, 11, 44.0),
        "Vexana" to DraftProStats(2, 5, 1, 50.0),
        "Layla" to DraftProStats(0, 0, null, null),
        "Ruby" to DraftProStats(14, 8, 7, 50.0),
        "Aamon" to DraftProStats(0, 0, null, null),
        "Yu Zhong" to DraftProStats(11, 6, 6, 55.0),
        "Suyou" to DraftProStats(25, 4, 9, 36.0),
        "Thamuz" to DraftProStats(0, 0, null, null),
        "Alpha" to DraftProStats(16, 6, 9, 56.0),
        "Hylos" to DraftProStats(21, 3, 9, 43.0),
        "Gusion" to DraftProStats(0, 0, null, null),
        "Selena" to DraftProStats(52, 53, 21, 40.0),
        "Aurora" to DraftProStats(0, 0, null, null),
        "Cici" to DraftProStats(57, 25, 29, 51.0),
        "Lylia" to DraftProStats(38, 40, 18, 47.0),
        "Yi Sun-shin" to DraftProStats(15, 11, 5, 33.0),
        "Novaria" to DraftProStats(23, 38, 12, 52.0),
        "Phoveus" to DraftProStats(22, 26, 11, 50.0),
        "Lesley" to DraftProStats(3, 6, 2, 67.0),
        "Roger" to DraftProStats(0, 0, null, null),
        "Chip" to DraftProStats(7, 22, 1, 14.0),
        "Harley" to DraftProStats(20, 17, 8, 40.0),
        "Chang'e" to DraftProStats(0, 0, null, null),
        "Jawhead" to DraftProStats(0, 0, null, null),
        "Harith" to DraftProStats(5, 0, 2, 40.0),
        "Hayabusa" to DraftProStats(6, 3, 2, 33.0),
        "Claude" to DraftProStats(65, 11, 32, 49.0),
        "Helcurt" to DraftProStats(0, 0, null, null),
        "Lapu-Lapu" to DraftProStats(1, 0, 1, 100.0),
        "Kimmy" to DraftProStats(53, 13, 27, 51.0),
        "Arlott" to DraftProStats(11, 27, 5, 45.0),
        "Martis" to DraftProStats(0, 0, null, null),
        "Wanwan" to DraftProStats(2, 1, 1, 50.0),
        "Esmeralda" to DraftProStats(37, 83, 15, 41.0),
        "Nana" to DraftProStats(0, 0, null, null),
        "Pharsa" to DraftProStats(6, 0, 2, 33.0),
        "Grock" to DraftProStats(0, 0, null, null),
        "Luo Yi" to DraftProStats(1, 0, 0, 0.0),
        "Zilong" to DraftProStats(0, 0, null, null),
        "Balmond" to DraftProStats(0, 0, null, null),
        "Baxia" to DraftProStats(0, 1, null, null),
        "Tigreal" to DraftProStats(1, 0, 0, 0.0),
        "Gatotkaca" to DraftProStats(33, 11, 18, 55.0),
        "Mathilda" to DraftProStats(23, 51, 11, 48.0),
        "Chou" to DraftProStats(22, 17, 9, 41.0),
        "Valentina" to DraftProStats(43, 33, 15, 35.0),
        "Franco" to DraftProStats(0, 0, null, null),
        "Granger" to DraftProStats(1, 0, 0, 0.0),
        "Fanny" to DraftProStats(23, 131, 13, 57.0),
        "Lancelot" to DraftProStats(1, 0, 0, 0.0),
    )

    private val ph = mapOf(
        "Masha" to DraftProStats(13, 74, 9, 69.23),
        "Argus" to DraftProStats(0, 0, null, null),
        "Marcel" to DraftProStats(47, 75, 26, 55.32),
        "Khufra" to DraftProStats(4, 1, 3, 75.0),
        "Diggie" to DraftProStats(0, 0, null, null),
        "Bruno" to DraftProStats(10, 2, 3, 30.0),
        "Floryn" to DraftProStats(0, 0, null, null),
        "Minotaur" to DraftProStats(56, 20, 26, 46.43),
        "Sun" to DraftProStats(0, 0, null, null),
        "Rafaela" to DraftProStats(29, 44, 19, 65.52),
        "Valir" to DraftProStats(0, 0, null, null),
        "Lolita" to DraftProStats(1, 0, 0, 0.0),
        "Aldous" to DraftProStats(0, 0, null, null),
        "Irithel" to DraftProStats(0, 0, null, null),
        "Hanabi" to DraftProStats(4, 8, 3, 75.0),
        "Edith" to DraftProStats(1, 0, 1, 100.0),
        "Aulus" to DraftProStats(48, 30, 26, 54.17),
        "Obsidia" to DraftProStats(37, 25, 19, 51.35),
        "Zhask" to DraftProStats(0, 0, null, null),
        "Carmilla" to DraftProStats(49, 45, 22, 44.9),
        "Estes" to DraftProStats(3, 2, 3, 100.0),
        "Minsitthar" to DraftProStats(0, 0, null, null),
        "Gord" to DraftProStats(0, 0, null, null),
        "Ling" to DraftProStats(1, 0, 0, 0.0),
        "Belerick" to DraftProStats(68, 25, 36, 52.94),
        "Xavier" to DraftProStats(1, 0, 0, 0.0),
        "Lunox" to DraftProStats(1, 0, 1, 100.0),
        "Benedetta" to DraftProStats(0, 0, null, null),
        "Popol and Kupa" to DraftProStats(0, 0, null, null),
        "Barats" to DraftProStats(54, 62, 31, 57.41),
        "Fredrinn" to DraftProStats(1, 1, 0, 0.0),
        "Kalea" to DraftProStats(29, 21, 11, 37.93),
        "Gloo" to DraftProStats(22, 36, 13, 59.09),
        "Bane" to DraftProStats(0, 0, null, null),
        "Cyclops" to DraftProStats(0, 0, null, null),
        "Silvanna" to DraftProStats(0, 0, null, null),
        "Saber" to DraftProStats(2, 3, 1, 50.0),
        "Freya" to DraftProStats(24, 148, 18, 75.0),
        "Yve" to DraftProStats(10, 4, 7, 70.0),
        "Hilda" to DraftProStats(4, 5, 3, 75.0),
        "Natalia" to DraftProStats(0, 0, null, null),
        "Guinevere" to DraftProStats(1, 0, 0, 0.0),
        "Natan" to DraftProStats(0, 0, null, null),
        "Lukas" to DraftProStats(11, 10, 5, 45.45),
        "Melissa" to DraftProStats(23, 52, 10, 43.48),
        "Kadita" to DraftProStats(0, 0, null, null),
        "Cecilion" to DraftProStats(8, 5, 1, 12.5),
        "Kagura" to DraftProStats(1, 0, 0, 0.0),
        "Khaleed" to DraftProStats(3, 1, 1, 33.33),
        "Zetian" to DraftProStats(10, 5, 4, 40.0),
        "Terizla" to DraftProStats(0, 1, null, null),
        "Eudora" to DraftProStats(64, 30, 32, 50.0),
        "Akai" to DraftProStats(0, 0, null, null),
        "Faramis" to DraftProStats(0, 0, null, null),
        "Vale" to DraftProStats(0, 0, null, null),
        "Moskov" to DraftProStats(20, 10, 7, 35.0),
        "Nolan" to DraftProStats(63, 36, 36, 57.14),
        "Brody" to DraftProStats(28, 21, 7, 25.0),
        "Atlas" to DraftProStats(35, 133, 22, 62.86),
        "Hirara" to DraftProStats(127, 39, 57, 44.88),
        "Joy" to DraftProStats(0, 0, null, null),
        "Johnson" to DraftProStats(0, 0, null, null),
        "Odette" to DraftProStats(0, 0, null, null),
        "Ixia" to DraftProStats(0, 0, null, null),
        "Leomord" to DraftProStats(1, 0, 0, 0.0),
        "Badang" to DraftProStats(10, 12, 3, 30.0),
        "Beatrix" to DraftProStats(4, 2, 3, 75.0),
        "Clint" to DraftProStats(32, 11, 23, 71.88),
        "Alice" to DraftProStats(25, 24, 10, 40.0),
        "Paquito" to DraftProStats(71, 81, 42, 59.15),
        "Hanzo" to DraftProStats(1, 1, 0, 0.0),
        "Yin" to DraftProStats(0, 0, null, null),
        "Uranus" to DraftProStats(42, 72, 21, 50.0),
        "Dyrroth" to DraftProStats(6, 9, 3, 50.0),
        "X.Borg" to DraftProStats(0, 1, null, null),
        "Karina" to DraftProStats(0, 0, null, null),
        "Miya" to DraftProStats(22, 8, 8, 36.36),
        "Kaja" to DraftProStats(6, 11, 4, 66.67),
        "Julian" to DraftProStats(0, 0, null, null),
        "Angela" to DraftProStats(10, 10, 4, 40.0),
        "Karrie" to DraftProStats(6, 0, 3, 50.0),
        "Zhuxin" to DraftProStats(44, 34, 25, 56.82),
        "Alucard" to DraftProStats(0, 0, null, null),
        "Sora" to DraftProStats(7, 4, 3, 42.86),
        "Vexana" to DraftProStats(12, 4, 7, 58.33),
        "Layla" to DraftProStats(0, 0, null, null),
        "Ruby" to DraftProStats(12, 11, 7, 58.33),
        "Aamon" to DraftProStats(0, 0, null, null),
        "Yu Zhong" to DraftProStats(3, 2, 2, 66.67),
        "Suyou" to DraftProStats(30, 5, 17, 56.67),
        "Thamuz" to DraftProStats(1, 0, 0, 0.0),
        "Alpha" to DraftProStats(0, 0, null, null),
        "Hylos" to DraftProStats(31, 6, 15, 48.39),
        "Gusion" to DraftProStats(0, 0, null, null),
        "Selena" to DraftProStats(36, 63, 17, 47.22),
        "Aurora" to DraftProStats(3, 3, 2, 66.67),
        "Cici" to DraftProStats(32, 15, 13, 40.62),
        "Lylia" to DraftProStats(19, 35, 8, 42.11),
        "Yi Sun-shin" to DraftProStats(9, 3, 3, 33.33),
        "Novaria" to DraftProStats(21, 11, 10, 47.62),
        "Phoveus" to DraftProStats(10, 3, 3, 30.0),
        "Lesley" to DraftProStats(0, 0, null, null),
        "Roger" to DraftProStats(0, 0, null, null),
        "Chip" to DraftProStats(0, 0, null, null),
        "Harley" to DraftProStats(13, 17, 4, 30.77),
        "Chang'e" to DraftProStats(0, 0, null, null),
        "Jawhead" to DraftProStats(0, 0, null, null),
        "Harith" to DraftProStats(7, 7, 4, 57.14),
        "Hayabusa" to DraftProStats(4, 2, 1, 25.0),
        "Claude" to DraftProStats(43, 8, 26, 60.47),
        "Helcurt" to DraftProStats(0, 0, null, null),
        "Lapu-Lapu" to DraftProStats(3, 0, 2, 66.67),
        "Kimmy" to DraftProStats(27, 19, 13, 48.15),
        "Arlott" to DraftProStats(5, 5, 3, 60.0),
        "Martis" to DraftProStats(0, 0, null, null),
        "Wanwan" to DraftProStats(0, 0, null, null),
        "Esmeralda" to DraftProStats(28, 56, 11, 39.29),
        "Nana" to DraftProStats(0, 0, null, null),
        "Pharsa" to DraftProStats(10, 2, 8, 80.0),
        "Grock" to DraftProStats(0, 0, null, null),
        "Luo Yi" to DraftProStats(3, 0, 1, 33.33),
        "Zilong" to DraftProStats(0, 0, null, null),
        "Balmond" to DraftProStats(0, 0, null, null),
        "Baxia" to DraftProStats(1, 0, 0, 0.0),
        "Tigreal" to DraftProStats(0, 0, null, null),
        "Gatotkaca" to DraftProStats(54, 12, 22, 40.74),
        "Mathilda" to DraftProStats(26, 38, 12, 46.15),
        "Chou" to DraftProStats(15, 9, 6, 40.0),
        "Valentina" to DraftProStats(46, 34, 21, 45.65),
        "Franco" to DraftProStats(0, 0, null, null),
        "Granger" to DraftProStats(1, 0, 0, 0.0),
        "Fanny" to DraftProStats(15, 96, 7, 46.67),
        "Lancelot" to DraftProStats(0, 0, null, null),
    )

    fun proStats(hero: String, league: String): DraftProStats? = if (league == "ID") id[hero] else ph[hero]

    /** Pro evidence score; small win-rate samples are shrunk toward 50% (12-pick prior). */
    fun proScore(hero: String, league: String): Double {
        val stats = proStats(hero, league) ?: return 50.0
        val games = if (league == "ID") ID_GAMES else PH_GAMES
        if (stats.picks + stats.bans <= 0) return 50.0
        val pickRate = (stats.picks.toDouble() / games * 100.0).coerceIn(0.0, 100.0)
        val banRate = (stats.bans.toDouble() / games * 100.0).coerceIn(0.0, 100.0)
        val rawWin = stats.winRate ?: 50.0
        val posteriorWin = if (stats.picks <= 0) 50.0 else
            (rawWin * stats.picks + 50.0 * 12.0) / (stats.picks + 12.0)
        return (pickRate * 0.30 + banRate * 0.40 + posteriorWin * 0.30).coerceIn(0.0, 100.0)
    }

    /** Coverage is earned by meaningful draft evidence, not merely by a row existing in the table. */
    fun proCoverage(hero: String): Double {
        fun confidence(s: DraftProStats?): Double {
            if (s == null) return 0.0
            val exposure = s.picks + s.bans
            return when {
                exposure >= 20 -> 1.0
                exposure >= 10 -> 0.75
                exposure >= 5 -> 0.50
                exposure > 0 -> 0.25
                else -> 0.0
            }
        }
        return (confidence(id[hero]) + confidence(ph[hero])) / 2.0
    }

    /** Net live-server change signal. Advanced Server-only 2.2.32 changes are intentionally excluded. */
    fun patchModifier(hero: String): Double = when (hero) {
        "Freya" -> 4.0
        "Franco", "Joy", "Mathilda", "Popol and Kupa" -> 3.0
        "Xavier", "Lunox", "Aldous", "Kaja", "Melissa" -> 2.0
        "Atlas", "Masha" -> -2.0
        "Gloo" -> -1.5
        else -> 0.0
    }

    fun rankedSignal(hero: String): Double = DraftRankedMeta.score(hero)

}
