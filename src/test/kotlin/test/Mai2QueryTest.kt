package test

import ext.jsonMap
import ext.toJson
import icu.samnyan.aqua.net.db.AquaUserServices
import icu.samnyan.aqua.net.games.mai2.Mai2SocialService
import icu.samnyan.aqua.sega.maimai2.Mai2NationalStats
import icu.samnyan.aqua.sega.maimai2.model.Mai2ChartStat
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserClaimLog
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserDetail
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserGeneralData
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserGhostEntry
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserMusicDetail
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.hibernate.Hibernate
import org.mockito.Mockito.mock
import org.springframework.data.domain.PageRequest

private fun score(player: Mai2UserDetail, music: Int, level: Int, achievement: Int, combo: Int = 0, plays: Int = 1) = Mai2UserMusicDetail().apply {
    user = player; musicId = music; this.level = level; this.achievement = achievement; comboStatus = combo; playCount = plays
}

/** The maimai queries that replaced loading whole tables, run against a real database. */
class Mai2QueryTest : StringSpec({
    val db = autoClose(TestDatabase())
    val a = db.player(101)
    val b = db.player(102)
    val banned = db.player(103) { p, _, _ -> p.banState = 1 }
    val hidden = db.player(104) { _, _, u -> u.optOutOfLeaderboard = true }
    val unranked = db.player(105) { _, c, _ -> c.rankingBanned = true }

    "national clear rates are counted by the database" {
        db.mai2.userMusicDetail.saveAll(listOf(
            score(a, 8, 3, 1_005_000, combo = 3), score(b, 8, 3, 990_000),
            score(a, 8, 2, 969_999), score(b, 8, 2, 1_010_000, plays = 0), // never played: not counted
            score(a, 8, 0, 1_010_000),                                       // a level that is not asked for
            score(a, 100_018, 2, 1_010_000),                                 // utage
        ))
        val stats = db.mai2.userMusicDetail.chartStats(setOf(2, 3)).sortedBy { it.level }
        stats shouldBe listOf(
            Mai2ChartStat(8, 2, total = 1, ap = 0, s = 0, ss = 0, sss = 0, sssPlus = 0),
            Mai2ChartStat(8, 3, total = 2, ap = 1, s = 2, ss = 2, sss = 1, sssPlus = 1),
        )
        @Suppress("UNCHECKED_CAST")
        val master = (Mai2NationalStats.build(emptyList(), mapOf(8 to 4), stats, setOf(3)).single()["nationalDataDetailList"] as List<Map<String, Any>>).single()
        master["clearRateSssPlus"] shouldBe 500_000
        master["clearRateS"] shouldBe 1_000_000
        db.mai2.userMusicDetail.deleteAll()
    }

    "a rival's scores arrive in pages, every song once and complete" {
        val songs = (1..(Mai2SocialService.RIVAL_PAGE_SIZE + 5)).map { it * 10 }
        db.mai2.userMusicDetail.saveAll(songs.flatMap { listOf(score(b, it, 2, it), score(b, it, 3, it + 1), score(b, it, 0, 1)) } + score(a, 11, 3, 1))
        db.mai2.userGeneralData.save(Mai2UserGeneralData().apply { user = a; propertyKey = "favorite_rival"; propertyValue = "${b.id}" })
        val social = Mai2SocialService(mock(AquaUserServices::class.java), db.mai2, db.repo())
        fun page(next: Any?) = social.gameRivalMusic(101, mapOf(
            "rivalId" to b.id, "nextIndex" to next, "maxCount" to 100, "userRivalMusicLevelList" to listOf(mapOf("level" to 2), mapOf("level" to 3)),
        )).toJson().jsonMap()

        @Suppress("UNCHECKED_CAST")
        fun songsOf(page: Map<String, Any?>) = page["userRivalMusicList"] as List<Map<String, Any?>>
        val first = page(0)
        songsOf(first).size shouldBe Mai2SocialService.RIVAL_PAGE_SIZE
        first["nextIndex"] shouldBe songs[Mai2SocialService.RIVAL_PAGE_SIZE - 1]
        val second = page(first["nextIndex"])
        second["nextIndex"] shouldBe 0
        (songsOf(first) + songsOf(second)).map { it["musicId"] } shouldBe songs
        @Suppress("UNCHECKED_CAST")
        (songsOf(second).last()["userRivalMusicDetailList"] as List<Map<String, Any?>>).map { it["level"] } shouldBe listOf(2, 3)
        db.mai2.userMusicDetail.deleteAll()
    }

    "ghosts of banned and hidden players are never chosen, and are found for the clean-up" {
        fun ghost(player: Mai2UserDetail, music: Int, played: String, notes: Int = 0) = db.mai2.userGhost.save(Mai2UserGhostEntry().apply {
            user = player; musicId = music; difficulty = 3; rate = 1000 + music; playDatetime = played; resultNum = notes; resultBitList = ""
        }).id
        ghost(a, 1, "2026-12-01 10:00:00.0")
        val old = ghost(b, 2, "2026-12-01 10:00:00.0", notes = 5)
        val new = ghost(b, 3, "2026-12-02 10:00:00.0")
        val gone = listOf(banned, hidden, unranked).map { ghost(it, 4, "2026-12-03 10:00:00.0") }
        db.mai2.userGhost.findRecentRefsOfOthers(a.id, PageRequest.of(0, 300)).map { Triple(it.id, it.userId, it.rate) } shouldBe
            listOf(Triple(new, b.id, 1003), Triple(old, b.id, 1002))
        db.mai2.userGhost.findIdsOfHiddenPlayers().toSet() shouldBe gone.toSet()
        db.mai2.userGhost.findScoreOnlyRefs().none { it.id == old } shouldBe true
    }

    "the claim log is read together with its players" {
        db.mai2.userClaimLog.save(Mai2UserClaimLog().apply { user = a; kind = "mile"; detail = "x"; createdAt = java.time.LocalDateTime.now() })
        val log = db.mai2.userClaimLog.findRecentWithUser(PageRequest.of(0, 300)).single()
        // Read outside of any transaction or session, so nothing may be left to load.
        Hibernate.isInitialized(log.user) shouldBe true
        log.user.card?.extId shouldBe 101L
    }

    "names and accounts of several players come from one query each" {
        db.mai2.userData.findNames(listOf(101, 102)).associate { it.extId to it.userName } shouldBe mapOf(101L to "P101", 102L to "P102")
        db.mai2.userData.findWithAccount(listOf(a.id)).single().card?.aquaUser?.username shouldBe "u101"
        db.mai2.userData.findNames(emptyList()) shouldBe emptyList()
    }
})
