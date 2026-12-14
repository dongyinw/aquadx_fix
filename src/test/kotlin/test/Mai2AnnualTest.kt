package test

import icu.samnyan.aqua.net.db.AquaNetUser
import icu.samnyan.aqua.net.db.AquaNetUserRepo
import icu.samnyan.aqua.net.games.mai2.Mai2AnnualConfig
import icu.samnyan.aqua.net.games.mai2.Mai2AnnualReportRepo
import icu.samnyan.aqua.net.games.mai2.Mai2AnnualService
import icu.samnyan.aqua.sega.general.dao.PropertyEntryRepository
import icu.samnyan.aqua.sega.maimai2.Mai2AnnualStats
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserDetail
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserPlaylog
import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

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
        ), "me")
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
        val stats = Mai2AnnualStats.compute(emptyList(), "me")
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
})
