package test

import icu.samnyan.aqua.net.games.mai2.circle.Mai2CircleService
import icu.samnyan.aqua.sega.general.model.Card
import icu.samnyan.aqua.sega.general.service.CardService
import icu.samnyan.aqua.sega.maimai2.handler.UpsertUserAllHandler
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.sega.maimai2.model.Mai2UserDataRepo
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserDetail
import icu.samnyan.aqua.sega.util.BasicMapper
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.mockito.Mockito.*

class Mai2CirclePointUploadTest : StringSpec({
    "an upload refreshes that player's friend battle ghosts right away" {
        val userId = 123456789L
        val current = Mai2UserDetail(card = Card().apply { extId = userId }, userName = "TEST").also { it.id = 77 }
        val userRepo = mock(Mai2UserDataRepo::class.java)
        val repos = mock(Mai2Repos::class.java)
        val seeder = mock(icu.samnyan.aqua.sega.maimai2.Mai2GhostSeeder::class.java)
        `when`(repos.userData).thenReturn(userRepo)
        `when`(userRepo.findByCardExtId(userId)).thenReturn(current)
        doAnswer { it.getArgument<Mai2UserDetail>(0) }.`when`(userRepo).saveAndFlush(any(Mai2UserDetail::class.java))
        val handler = UpsertUserAllHandler(BasicMapper(), mock(CardService::class.java), repos, mock(Mai2CircleService::class.java), mock(icu.samnyan.aqua.net.games.mai2.festa.Mai2FestaService::class.java), testSwitches(), seeder, testTransactions())
        handler.handle(mapOf("userId" to userId, "upsertUserAll" to mapOf("userData" to listOf(mapOf("userName" to "TEST")))))
        verify(seeder, times(1)).refreshPlayer(77L)
    }

    "circle data of an upload is handed to the circle service" {
        val userId = 123456789L
        val current = Mai2UserDetail(card = Card().apply { extId = userId }, userName = "TEST")
        val userRepo = mock(Mai2UserDataRepo::class.java)
        val repos = mock(Mai2Repos::class.java)
        val circles = mock(Mai2CircleService::class.java)
        `when`(repos.userData).thenReturn(userRepo)
        `when`(userRepo.findByCardExtId(userId)).thenReturn(current)
        doAnswer { it.getArgument<Mai2UserDetail>(0) }.`when`(userRepo).saveAndFlush(any(Mai2UserDetail::class.java))
        val handler = UpsertUserAllHandler(BasicMapper(), mock(CardService::class.java), repos, circles, mock(icu.samnyan.aqua.net.games.mai2.festa.Mai2FestaService::class.java), testSwitches(), mock(icu.samnyan.aqua.sega.maimai2.Mai2GhostSeeder::class.java), testTransactions())
        handler.handle(mapOf(
            "userId" to userId,
            "upsertUserAll" to mapOf(
                "userData" to listOf(mapOf("userName" to "TEST")),
                "userCirclePointDataList" to listOf(mapOf("circleId" to 42, "aggrDate" to "2026-12-01 00:00:00", "point" to 123, "rewardGet" to false)),
                "userCircleData" to mapOf("lastLoginDate" to "2026-12-02 10:00:00", "lastMapBonusDate" to "2026-12-02 10:00:00"),
                "userCircleChallengeList" to listOf(mapOf("circleId" to 42, "updateDate" to "2026-12-01 00:00:00", "achievement" to 2_500_000, "musicId" to 11, "rewardGet" to false)),
            ),
        ))
        val points = org.mockito.ArgumentCaptor.forClass(List::class.java)
        val data = org.mockito.ArgumentCaptor.forClass(icu.samnyan.aqua.sega.maimai2.model.request.Mai2CircleDataUpload::class.java)
        val challenges = org.mockito.ArgumentCaptor.forClass(List::class.java)
        verify(circles, times(1)).applyUpload(eq(userId), points.capture() as List<icu.samnyan.aqua.sega.maimai2.model.request.Mai2CirclePointUpload>?, data.capture(), challenges.capture() as List<icu.samnyan.aqua.sega.maimai2.model.request.Mai2CircleChallengeUpload>?)
        (points.value.single() as icu.samnyan.aqua.sega.maimai2.model.request.Mai2CirclePointUpload).let {
            it.circleId shouldBe 42; it.point shouldBe 123; it.aggrDate shouldBe "2026-12-01 00:00:00"
        }
        data.value.lastMapBonusDate shouldBe "2026-12-02 10:00:00"
        (challenges.value.single() as icu.samnyan.aqua.sega.maimai2.model.request.Mai2CircleChallengeUpload).let {
            it.achievement shouldBe 2_500_000; it.musicId shouldBe 11
        }
    }

    "an upload without circle data does not touch the circle service" {
        val userId = 123456789L
        val current = Mai2UserDetail(card = Card().apply { extId = userId }, userName = "TEST")
        val userRepo = mock(Mai2UserDataRepo::class.java)
        val repos = mock(Mai2Repos::class.java)
        val circles = mock(Mai2CircleService::class.java)
        `when`(repos.userData).thenReturn(userRepo)
        `when`(userRepo.findByCardExtId(userId)).thenReturn(current)
        doAnswer { it.getArgument<Mai2UserDetail>(0) }.`when`(userRepo).saveAndFlush(any(Mai2UserDetail::class.java))
        val handler = UpsertUserAllHandler(BasicMapper(), mock(CardService::class.java), repos, circles, mock(icu.samnyan.aqua.net.games.mai2.festa.Mai2FestaService::class.java), testSwitches(), mock(icu.samnyan.aqua.sega.maimai2.Mai2GhostSeeder::class.java), testTransactions())
        handler.handle(mapOf("userId" to userId, "upsertUserAll" to mapOf("userData" to listOf(mapOf("userName" to "TEST")))))
        verifyNoInteractions(circles)
    }
})
