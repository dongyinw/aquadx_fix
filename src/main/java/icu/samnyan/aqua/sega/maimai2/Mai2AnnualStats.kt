package icu.samnyan.aqua.sega.maimai2

import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserPlaylog
import java.time.LocalDate
import java.time.YearMonth

/** Turns one player's playlogs of the report's data period into the numbers of the annual report. */
object Mai2AnnualStats {
    /** Cabinets reopen at 07:00, so a play before that belongs to the night before. */
    private const val DAY_START_HOUR = 7
    private const val UTAGE_LEVEL = 10

    data class Play(val date: String, val time: String, val musicId: Int, val level: Int, val achievement: Int)
    data class Chart(val musicId: Int, val level: Int, val plays: Int, val best: Int, val combo: Int, val sync: Int, val first: String)
    data class Month(val year: Int, val month: Int, val plays: Int, val topMusicId: Int?, val topLevel: Int, val topPlays: Int, val topBest: Int)
    data class Day(val date: String, val plays: Int)
    data class Named(val name: String, val plays: Int)

    data class Stats(
        val plays: Int, val credits: Int, val days: Int, val songs: Int, val longestStreak: Int,
        val notes: Long, val newRecords: Int, val ratingStart: Int, val ratingEnd: Int,
        val grades: Map<String, Int>,
        val months: List<Month>, val hours: List<Int>,
        val firstPlay: Play?, val busiestDay: Day?, val earliest: Play?, val latest: Play?,
        val charts: List<Chart>,
        /** Only for the player: never part of a shared report. */
        val shops: List<Named>, val partners: List<Named>,
    )

    private fun play(p: Mai2UserPlaylog) =
        Play(p.userPlayDate.substring(0, 10), p.userPlayDate.substring(11, 16), p.musicId, p.level, p.achievement)

    /** Minutes since the cabinets opened. */
    private fun minuteOfGameDay(p: Mai2UserPlaylog): Int {
        val hour = p.userPlayDate.substring(11, 13).toIntOrNull() ?: 0
        val minute = p.userPlayDate.substring(14, 16).toIntOrNull() ?: 0
        return Math.floorMod(hour - DAY_START_HOUR, 24) * 60 + minute
    }

    private fun longestStreak(dates: Collection<String>): Int {
        var best = 0
        var run = 0
        var previous: LocalDate? = null
        for (date in dates.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.sorted()) {
            run = if (previous?.plusDays(1) == date) run + 1 else 1
            best = maxOf(best, run)
            previous = date
        }
        return best
    }

    private fun top(names: List<String>) = names.groupingBy { it }.eachCount().entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .take(5).map { Named(it.key, it.value) }

    fun compute(logs: List<Mai2UserPlaylog>, playerName: String, from: YearMonth, to: YearMonth): Stats {
        val plays = logs.filter { !it.isPlayTutorial && it.userPlayDate.length >= 16 }.sortedBy { it.userPlayDate }

        val charts = plays.groupBy { it.musicId to it.level }.map { (key, list) ->
            Chart(key.first, key.second, list.size, list.maxOf { it.achievement },
                list.maxOf { it.comboStatus }, list.maxOf { it.syncStatus }, list.first().userPlayDate.substring(0, 10))
        }.sortedWith(compareByDescending<Chart> { it.plays }.thenByDescending { it.best }.thenBy { it.musicId })

        val normal = charts.filter { it.level != UTAGE_LEVEL }
        // SSS and SSS+ are separate ranks; an AP also counts as AP/FC, the way the clear lamps include each other.
        val grades = linkedMapOf(
            "sssPlus" to normal.count { it.best >= 1005000 },
            "sss" to normal.count { it.best in 1000000 until 1005000 },
            "apPlus" to normal.count { it.combo >= 4 },
            "ap" to normal.count { it.combo >= 3 },
            "fcPlus" to normal.count { it.combo >= 2 },
            "fc" to normal.count { it.combo >= 1 },
        )

        val byMonth = plays.groupBy { it.userPlayDate.substring(0, 7) }
        val months = generateSequence(from) { it.plusMonths(1) }.takeWhile { it <= to }.toList().map { month ->
            val list = byMonth[month.toString()].orEmpty()
            val favourite = list.groupBy { it.musicId to it.level }.values
                .maxWithOrNull(compareBy<List<Mai2UserPlaylog>> { it.size }.thenBy { l -> l.maxOf { it.achievement } })
            Month(month.year, month.monthValue, list.size, favourite?.first()?.musicId, favourite?.first()?.level ?: 0,
                favourite?.size ?: 0, favourite?.maxOf { it.achievement } ?: 0)
        }

        val hours = IntArray(24)
        plays.forEach { p -> p.userPlayDate.substring(11, 13).toIntOrNull()?.takeIf { it in 0..23 }?.let { hours[it]++ } }

        val byDay = plays.groupBy { it.userPlayDate.substring(0, 10) }

        return Stats(
            plays = plays.size,
            credits = plays.map { it.loginDate }.distinct().size,
            days = byDay.size,
            songs = plays.map { it.musicId }.distinct().size,
            longestStreak = longestStreak(byDay.keys),
            notes = plays.sumOf {
                (it.tapCriticalPerfect + it.tapPerfect + it.tapGreat + it.tapGood +
                    it.holdCriticalPerfect + it.holdPerfect + it.holdGreat + it.holdGood +
                    it.slideCriticalPerfect + it.slidePerfect + it.slideGreat + it.slideGood +
                    it.touchCriticalPerfect + it.touchPerfect + it.touchGreat + it.touchGood +
                    it.breakCriticalPerfect + it.breakPerfect + it.breakGreat + it.breakGood).toLong()
            },
            newRecords = plays.count { it.isAchieveNewRecord },
            ratingStart = plays.firstOrNull { it.beforeRating > 0 }?.beforeRating ?: 0,
            ratingEnd = plays.lastOrNull { it.afterRating > 0 }?.afterRating ?: 0,
            grades = grades,
            months = months,
            hours = hours.toList(),
            firstPlay = plays.firstOrNull()?.let(::play),
            busiestDay = byDay.entries.maxByOrNull { it.value.size }?.let { Day(it.key, it.value.size) },
            earliest = plays.minByOrNull(::minuteOfGameDay)?.let(::play),
            latest = plays.maxByOrNull(::minuteOfGameDay)?.let(::play),
            charts = charts,
            // These columns can be NULL in the database, whatever the type of the properties says.
            shops = top(plays.mapNotNull { it.placeName as String? }.filter { it.isNotBlank() }),
            partners = top(plays.flatMap { listOf<String?>(it.playedUserName1, it.playedUserName2, it.playedUserName3) }
                .filterNotNull().filter { it.isNotBlank() && it != playerName }),
        )
    }
}
