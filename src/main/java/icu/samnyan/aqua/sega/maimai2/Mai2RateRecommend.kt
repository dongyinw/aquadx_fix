package icu.samnyan.aqua.sega.maimai2

import icu.samnyan.aqua.net.games.GenericMusicMeta
import kotlin.math.roundToInt

/**
 * The songs of the "raise your rating" folder in the song selection.
 *
 * A player's rating is the sum of their best 35 charts of older versions and best 15 of the current one. Recommended
 * are the charts that raise it the most with a result the player is able to get.
 */
object Mai2RateRecommend {
    const val MAX_RECOMMENDED = 30
    private const val OLD_SLOTS = 35
    private const val NEW_SLOTS = 15
    /** Utage charts do not count for the rating. */
    private const val FIRST_UTAGE_ID = 100000
    /** So many charts of a level with a result show that the player can get it. */
    private const val PROOF = 3
    /** This little is missing (0.5%): the player can get there, whatever the level is. */
    private const val CLOSE = 5000

    /** Lowest achievement of each rank from S on, with the factor for the rating times ten. */
    private val RANKS = listOf(
        1005000 to 224, 1000000 to 216, 995000 to 211, 990000 to 208, 980000 to 203, 970000 to 200,
        940000 to 168, 900000 to 152, 800000 to 136, 750000 to 120, 700000 to 112, 600000 to 96, 500000 to 80,
    )
    private val GOALS = RANKS.map { it.first }.filter { it >= 970000 }

    data class Score(val musicId: Int, val level: Int, val achievement: Int)

    /** The cabinet shows a song only while the player's achievement is below [averageAchievement], here the goal. */
    data class Recommended(val musicId: Int, val level: Int, val averageAchievement: Int)

    fun rating(lv: Double, achievement: Int): Int {
        val factor = RANKS.firstOrNull { achievement >= it.first }?.second ?: return 0
        return ((lv * 10).roundToInt().toLong() * achievement.coerceAtMost(1005000) * factor / 100_000_000).toInt()
    }

    /** Reads the lists that UpsertUserAll stores: musicId:level:romVersion:achievement,... */
    fun parseList(stored: String?): List<Score> = stored.orEmpty().split(",").mapNotNull { entry ->
        val n = entry.split(":").map { it.toIntOrNull() ?: return@mapNotNull null }
        if (n.size == 4) Score(n[0], n[1], n[3]) else null
    }

    fun pick(music: Map<Int, GenericMusicMeta>, scores: List<Score>, bestOld: List<Score>, bestNew: List<Score>): List<Recommended> {
        fun lv(id: Int, level: Int) = music[id]?.notes?.getOrNull(level)?.lv?.takeIf { it > 0 }
        val achievements = scores.filter { it.musicId < FIRST_UTAGE_ID }.associate { (it.musicId to it.level) to it.achievement }

        // For every goal the highest level the player reached it on often enough
        val played = achievements.mapNotNull { (chart, achievement) -> lv(chart.first, chart.second)?.let { it to achievement } }
        val reach = GOALS.associateWith { goal ->
            played.filter { it.second >= goal }.map { it.first }.sortedDescending().getOrNull(PROOF - 1) ?: 0.0
        }

        // The cabinet decides what counts as new, so its version is the one of the songs it put on that list.
        val newVersions = bestNew.mapNotNull { music[it.musicId]?.ver }.toSet().ifEmpty { setOfNotNull(music.values.maxOfOrNull { it.ver }) }
        val newest = newVersions.maxOrNull() ?: return emptyList()

        fun ratings(best: List<Score>) = best.mapNotNull { s -> lv(s.musicId, s.level)?.let { (s.musicId to s.level) to rating(it, s.achievement) } }.toMap()
        val old = ratings(bestOld); val new = ratings(bestNew)
        // While there are free places every result counts in full.
        val oldFloor = if (old.size < OLD_SLOTS) 0 else old.values.min()
        val newFloor = if (new.size < NEW_SLOTS) 0 else new.values.min()

        data class Option(val pick: Recommended, val gain: Int, val achievement: Int, val isNew: Boolean)
        val options = music.asSequence().filter { (id, meta) -> id < FIRST_UTAGE_ID && meta.ver <= newest }.flatMap { (id, meta) ->
            val isNew = meta.ver in newVersions
            meta.notes.indices.mapNotNull { level ->
                val lv = lv(id, level) ?: return@mapNotNull null
                val chart = id to level
                val achievement = achievements[chart] ?: 0
                val goal = GOALS.firstOrNull { it > achievement && (lv <= reach.getValue(it) || it - achievement <= CLOSE) } ?: return@mapNotNull null
                val now = (if (isNew) new else old)[chart] ?: if (isNew) newFloor else oldFloor
                Option(Recommended(id, level, goal), rating(lv, goal) - now, achievement, isNew)
            }
        }.filter { it.gain > 0 }
            .sortedWith(compareByDescending<Option> { it.gain }.thenByDescending { it.achievement }.thenBy { it.pick.musicId })
            // Of several charts of one song the cabinet would only show the easiest.
            .distinctBy { it.pick.musicId }.toList()

        // More songs of the current version than count would only push out the older ones.
        val counting = options.filter { it.isNew }.take(NEW_SLOTS).toSet()
        return options.filter { !it.isNew || it in counting }.take(MAX_RECOMMENDED).map { it.pick }
    }
}
