package icu.samnyan.aqua.sega.maimai2

import icu.samnyan.aqua.sega.maimai2.model.Mai2ChartStat
import icu.samnyan.aqua.sega.maimai2.model.Mai2NationalData
import java.util.concurrent.ConcurrentHashMap

/**
 * Builds the answer for GetGameNationalData.
 *
 * The bundled snapshot (game_national_data.json) is a fixed list of songs and charts. It never learns about new
 * songs, so the catalog is the union of the snapshot and the music metadata. The rates are purely the local
 * players' best scores: a chart nobody played, or nobody reached a rank on, is 0%, and a single player can make a
 * rate 0% or 100%.
 */
object Mai2NationalStats {
    /** The levels the game shows national rates for: Expert, Master, Re:Master. */
    val DEFAULT_LEVELS = setOf(2, 3, 4)

    /** Basic to Re:Master, every level a regular song can have. */
    val ALL_LEVELS = 0..4

    /** Utage charts (id >= 100000) only have level 0, so the game never asks for them. */
    const val UTAGE_MIN_ID = 100_000

    private fun rate(count: Long, total: Long) =
        if (total == 0L) 0 else (count * 1_000_000L / total).toInt()

    /**
     * @param snapshot the bundled national data, used for which songs and charts exist
     * @param levelCounts musicId -> number of charts the music has (from the music metadata; may be empty)
     * @param stats how the players did on every chart somebody played, counted by the database
     */
    fun build(
        snapshot: List<Mai2NationalData>,
        levelCounts: Map<Int, Int>,
        stats: List<Mai2ChartStat>,
        requestedLevels: Set<Int>
    ): List<Map<String, Any>> {
        val byChart = stats.associateBy { it.musicId to it.level }
        val charts = sortedMapOf<Int, MutableSet<Int>>()
        snapshot.forEach { e -> charts.getOrPut(e.musicId.toInt()) { sortedSetOf() }.addAll(e.nationalDataDetailList.map { it.level }) }
        levelCounts.forEach { (id, count) ->
            if (id >= UTAGE_MIN_ID) return@forEach
            charts.getOrPut(id) { sortedSetOf() }.addAll((0 until count).filter { it in DEFAULT_LEVELS })
        }

        return charts.mapNotNull { (id, levels) ->
            val details = levels.filter { it in requestedLevels }.map { level ->
                val s = byChart[id to level]
                val total = s?.total ?: 0
                mapOf(
                    "level" to level,
                    "clearRateAp" to rate(s?.ap ?: 0, total),
                    "clearRateS" to rate(s?.s ?: 0, total),
                    "clearRateSs" to rate(s?.ss ?: 0, total),
                    "clearRateSss" to rate(s?.sss ?: 0, total),
                    "clearRateSssPlus" to rate(s?.sssPlus ?: 0, total)
                )
            }
            if (details.isEmpty()) null else mapOf("musicId" to id.toLong(), "nationalDataDetailList" to details)
        }
    }
}

/**
 * Keeps the finished GetGameNationalData answer per set of requested levels for [ttlMillis]. Every login asks for it
 * and counting reads every player's best scores. While one request recounts, others asking for the same levels wait
 * for it instead of counting too.
 */
class Mai2NationalCache(private val ttlMillis: Long = 5 * 60_000L, private val now: () -> Long = System::currentTimeMillis) {
    private class Entry(val at: Long, val json: String)

    private val entries = ConcurrentHashMap<Set<Int>, Entry>()

    fun get(levels: Set<Int>, build: () -> String): String {
        entries[levels]?.takeIf { now() - it.at < ttlMillis }?.let { return it.json }
        return entries.compute(levels) { _, old ->
            old?.takeIf { now() - it.at < ttlMillis } ?: Entry(now(), build())
        }!!.json
    }
}
