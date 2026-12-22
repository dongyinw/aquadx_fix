package test

import icu.samnyan.aqua.net.db.AquaNetUser
import icu.samnyan.aqua.net.db.AquaNetUserRepo
import icu.samnyan.aqua.net.games.mai2.Mai2AnnualConfig
import icu.samnyan.aqua.net.games.mai2.Mai2AnnualReportRepo
import icu.samnyan.aqua.net.games.mai2.Mai2AnnualService
import icu.samnyan.aqua.sega.general.dao.PropertyEntryRepository
import icu.samnyan.aqua.sega.general.model.PropertyEntry
import icu.samnyan.aqua.sega.maimai2.Mai2AnnualStats
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserDetail
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserPlaylog
import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import java.time.YearMonth

private fun log(owner: Mai2UserDetail, date: String, music: Int, achv: Int, combo: Int = 0, place: String = "机厅") =
    Mai2UserPlaylog().apply {
        user = owner; userPlayDate = date; playDate = date.take(10); musicId = music; level = 3
        achievement = achv; comboStatus = combo; placeName = place; loginDate = date.take(10).hashCode().toLong()
    }

class Mai2AnnualTest : StringSpec({
    "statistics of a year" {
        val owner = Mai2UserDetail(userName = "me")
        val stats = Mai2AnnualStats.compute(listOf(
            log(owner, "2026-03-01 10:00:00", 1, 990000),
            log(owner, "2026-03-02 02:30:00", 1, 1006000, combo = 3),
            log(owner, "2026-03-02 09:00:00", 2, 1000000, combo = 1),
            log(owner, "2026-05-10 12:00:00", 2, 800000),
        ), "me", YearMonth.of(2026, 1), YearMonth.of(2026, 12))
        stats.plays shouldBe 4
        stats.days shouldBe 3
        stats.songs shouldBe 2
        stats.longestStreak shouldBe 2
        stats.grades["sssPlus"] shouldBe 1
        stats.grades["sss"] shouldBe 1
        stats.grades["ap"] shouldBe 1
        stats.grades["fc"] shouldBe 2
        stats.months[2].plays shouldBe 3
        stats.months[2].topMusicId shouldBe 1
        // 02:30 is the end of the night before, so it is the latest play; 09:00 is the earliest.
        stats.latest!!.time shouldBe "02:30"
        stats.earliest!!.time shouldBe "09:00"
    }

    "an empty year has no highlights" {
        val stats = Mai2AnnualStats.compute(emptyList(), "me", YearMonth.of(2026, 1), YearMonth.of(2026, 12))
        stats.plays shouldBe 0
        stats.busiestDay shouldBe null
        stats.months.size shouldBe 12
    }

    "views are counted while open, sharing hides shops, and closing blocks players" {
        TestDatabase().use { db ->
            val profile = db.player(1) { _, _, _ -> }
            db.tx { db.em.persist(log(profile, "2026-02-02 12:00:00", 5, 1000000)) }
            val users = db.repo<AquaNetUserRepo>()
            val service = Mai2AnnualService(db.repo<PropertyEntryRepository>(), db.repo<Mai2AnnualReportRepo>(), users, db.mai2, db.em)
            val user: AquaNetUser = users.findByUsernameIgnoreCase("u1")!!

            // Off by default.
            shouldThrowAny { service.report(user) }

            db.tx { service.saveConfig(Mai2AnnualConfig(enabled = true, year = 2026)) }
            db.tx { service.report(user) }
            db.tx { service.report(user) }
            val code = db.tx { service.share(user) }["shareCode"] as String
            val shared = db.tx { service.shared(code) }
            (shared["stats"] as Mai2AnnualStats.Stats).shops shouldBe emptyList()

            val views = db.tx { service.viewStats(2026) }
            views["viewers"] shouldBe 1
            views["views"] shouldBe 2
            views["shareViews"] shouldBe 1

            db.tx { service.saveConfig(Mai2AnnualConfig(enabled = true, year = 2026, endDate = "2000-01-01 00:00:00")) }
            shouldThrowAny { service.report(user) }
            shouldThrowAny { service.shared(code) }
        }
    }

    "admins choose which plays are counted, across a new year" {
        TestDatabase().use { db ->
            val profile = db.player(1) { _, _, _ -> }
            db.tx {
                for (date in listOf("2025-11-30 23:59:59", "2025-12-01 00:00:00", "2026-01-05 12:00:00.0",
                    "2026-11-30 23:59:59.0", "2026-12-01 00:00:00")) db.em.persist(log(profile, date, 5, 1000000))
            }
            val properties = db.repo<PropertyEntryRepository>()
            val users = db.repo<AquaNetUserRepo>()
            val service = Mai2AnnualService(properties, db.repo<Mai2AnnualReportRepo>(), users, db.mai2, db.em)
            val user = users.findByUsernameIgnoreCase("u1")!!
            fun stats() = db.tx { service.report(user) }["stats"] as Mai2AnnualStats.Stats

            // Settings from before the data period existed keep working and count the calendar year.
            db.tx { properties.save(PropertyEntry("mai2_annual_config", "true|2026||")) }
            stats().plays shouldBe 3

            val config = Mai2AnnualConfig(enabled = true, year = 2026, dataStart = "2025-12-01 00:00:00", dataEnd = "2026-11-30 23:59:59")
            db.tx { service.saveConfig(config) }
            service.config() shouldBe config
            stats().plays shouldBe 3
            stats().months.map { it.year to it.month }.let { it.first() to it.last() } shouldBe ((2025 to 12) to (2026 to 11))
            stats().months.sumOf { it.plays } shouldBe 3

            shouldThrowAny { service.saveConfig(config.copy(dataEnd = "2025-11-01 00:00:00")) }
            shouldThrowAny { service.saveConfig(config.copy(dataEnd = "2026-12-01 00:00:00")) }
            shouldThrowAny { service.saveConfig(config.copy(dataEnd = "2026-02-30 00:00:00")) }
        }
    }
})
