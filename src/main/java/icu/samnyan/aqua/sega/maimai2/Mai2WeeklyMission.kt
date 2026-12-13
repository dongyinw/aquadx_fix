package icu.samnyan.aqua.sega.maimai2

import ext.jstNow
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Weekly missions of maimai DX.
 *
 * The cabinet builds the missions itself. It starts a new set whenever updateDate is newer than the player's
 * lastLoginWeek, so updateDate must stay the same for a whole week and the player's progress must be kept.
 */
object Mai2WeeklyMission {
    const val PROGRESS_STORE_KEY = "aquadx.weekly_data"
    const val MISSION_STORE_KEY = "aquadx.weekly_mission"
    /** Genres 101 (POPS) to 106 (ONGEKI & CHUNITHM); the cabinet adds 101 to the category. */
    const val CATEGORY_COUNT = 6
    private val FIRST_MONDAY: LocalDate = LocalDate.of(1970, 1, 5)

    /** Monday 07:00 JST of the current week. The cabinet shows the Sunday after it as the deadline. */
    fun weekStart(now: LocalDateTime): LocalDateTime =
        Mai2MagicalPass.gameDayStart(now).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun gameData(now: LocalDateTime = jstNow()): Map<String, Any> {
        val start = weekStart(now)
        val week = ChronoUnit.WEEKS.between(FIRST_MONDAY, start.toLocalDate())
        return mapOf(
            "missionCategory" to (week % CATEGORY_COUNT).toInt(),
            "updateDate" to start.format(Mai2MagicalPass.DATE_FORMAT),
            "beforeDate" to start.minusWeeks(1).format(Mai2MagicalPass.DATE_FORMAT),
        )
    }
}
