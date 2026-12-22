package test

import icu.samnyan.aqua.sega.maimai2.Mai2LoginDays
import icu.samnyan.aqua.sega.maimai2.Mai2LoginService
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserPlaylog
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import java.time.LocalDateTime

class Mai2LoginDaysTest : StringSpec({
    val db = autoClose(TestDatabase())
    val service = Mai2LoginService(db.mai2, db.players)
    fun at(day: Int, hour: Int = 12) = LocalDateTime.of(2026, 12, day, hour, 0)
    fun Map<String, Any>.numbers() = listOf(this["loginCount"], this["consecutiveLoginCount"], this["loginId"])

    "days are counted once, and a missed day starts a new row" {
        db.player(601)
        service.login(601, 1, at(1)).let { it.numbers() shouldBe listOf(1, 1, 1L); it["lastLoginDate"] shouldBe Mai2LoginDays.NEVER }
        service.login(601, 1, at(1, 20)).let { it.numbers() shouldBe listOf(1, 1, 2L); it["lastLoginDate"] shouldBe "2026-12-01 12:00:00.0" }
        // The day of the game ends at 07:00.
        service.login(601, 1, at(2, 6)).numbers() shouldBe listOf(1, 1, 3L)
        service.login(601, 1, at(2, 7)).numbers() shouldBe listOf(2, 2, 4L)
        service.login(601, 1, at(4)).numbers() shouldBe listOf(3, 1, 5L)
        service.login(601, 1, at(3)).numbers() shouldBe listOf(3, 1, 6L)
        db.mai2.userRegions.findByUser_Card_ExtId(601).single().let { it.regionId to it.playCount }.first shouldBe 1
    }

    "players from before start with the days they played on" {
        val p = db.player(602) { profile, _, _ -> profile.playCount = 40 }
        listOf("2026-11-20 10:00:00.0", "2026-12-07 10:00:00.0", "2026-12-08 10:00:00.0", "2026-12-08 11:00:00.0", "2026-12-09 23:00:00", "", "2027-05-01 00:00:00.0")
            .forEach { date -> db.mai2.userPlaylog.save(Mai2UserPlaylog().apply { user = p; userPlayDate = date }) }
        service.login(602, null, at(10)).let {
            it.numbers() shouldBe listOf(5, 4, 41L)
            it["lastLoginDate"] shouldBe "2026-12-09 23:00:00.0"
        }
        service.login(602, null, at(10)).numbers() shouldBe listOf(5, 4, 42L)
    }

    "somebody without a save can log in too" {
        service.login(699, 1, at(1)).let { it["returnCode"] shouldBe 1; it.numbers() shouldBe listOf(1, 1, 1L) }
    }
})
