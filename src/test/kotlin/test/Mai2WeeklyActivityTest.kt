package test

import icu.samnyan.aqua.sega.maimai2.Mai2Activity
import icu.samnyan.aqua.sega.maimai2.Mai2WeeklyMission
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserAct
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import java.time.LocalDateTime

class Mai2WeeklyActivityTest : StringSpec({
    fun act(kind: Int, id: Int, time: Long, p1: Int = 0) =
        Mai2UserAct().apply { this.kind = kind; activityId = id; sortNumber = time; param1 = p1 }

    "week starts on Monday 07:00 JST" {
        // 2026-12-14 is a Monday
        val monday = LocalDateTime.of(2026, 12, 14, 7, 0)
        Mai2WeeklyMission.weekStart(monday) shouldBe monday
        Mai2WeeklyMission.weekStart(monday.minusMinutes(1)) shouldBe monday.minusWeeks(1)
        Mai2WeeklyMission.weekStart(monday.plusDays(6)) shouldBe monday
    }

    "mission data is fixed within a week and the category rotates between weeks" {
        val monday = LocalDateTime.of(2026, 12, 14, 7, 0)
        Mai2WeeklyMission.gameData(monday) shouldBe Mai2WeeklyMission.gameData(monday.plusDays(6))
        Mai2WeeklyMission.gameData(monday)["updateDate"] shouldBe "2026-12-14 07:00:00.0"
        (0L..5L).map { Mai2WeeklyMission.gameData(monday.plusWeeks(it))["missionCategory"] as Int }.toSet() shouldBe (0..5).toSet()
    }

    "stored copies are dropped and the newest entries are returned oldest first" {
        val rows = (1L..20L).flatMap { t -> List(3) { act(1, 20, t, t.toInt()) } }
        Mai2Activity.recent(rows, 1).map { it.sortNumber } shouldBe (6L..20L).toList()
    }

    "only the newest rating entry and the newest play of a song are kept" {
        val rows = listOf(act(1, 60, 1, 100), act(1, 60, 2, 200), act(2, 11, 1), act(2, 11, 3), act(2, 12, 2))
        Mai2Activity.recent(rows, 1).map { it.param1 } shouldBe listOf(200)
        Mai2Activity.recent(rows, 2).map { it.activityId to it.sortNumber } shouldBe listOf(12 to 2L, 11 to 3L)
    }
})
