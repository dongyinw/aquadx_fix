package test

import icu.samnyan.aqua.net.db.AquaUserServices
import icu.samnyan.aqua.net.games.chu3.Chusan
import icu.samnyan.aqua.sega.chusan.ChusanController
import icu.samnyan.aqua.sega.chusan.ChusanProps
import icu.samnyan.aqua.sega.chusan.ChusanVersionHelper
import icu.samnyan.aqua.sega.chusan.model.Chu3Repos
import icu.samnyan.aqua.sega.general.GameMusicPopularity
import icu.samnyan.aqua.sega.general.dao.CardRepository
import icu.samnyan.aqua.sega.general.service.CardService
import icu.samnyan.aqua.sega.ongeki.OngekiController
import icu.samnyan.aqua.sega.ongeki.OngekiGameRepos
import icu.samnyan.aqua.sega.ongeki.OngekiUserRepos
import icu.samnyan.aqua.sega.util.BasicMapper
import icu.samnyan.aqua.sega.util.StringMapper
import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import jakarta.servlet.http.HttpServletRequest
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

/** Saves of CHUNITHM and O.N.G.E.K.I. that are sent again or break in the middle. */
class SaveRetryTest : StringSpec({
    val db = autoClose(TestDatabase())
    val us = mock(AquaUserServices::class.java).also { `when`(it.cardRepo).thenReturn(db.repo<CardRepository>()) }
    val request = mock(HttpServletRequest::class.java)
    val cards = mock(CardService::class.java)
    val broken = mock(CardService::class.java) { throw IllegalStateException("broken") }

    val chu3 = db.repos<Chu3Repos>()
    val chusan = mock(Chusan::class.java).also { `when`(it.features).thenReturn(testSwitches()) }
    fun chusan(cards: CardService) = ChusanController(StringMapper(), BasicMapper(), chu3, us, cards, ChusanVersionHelper(chu3),
        ChusanProps(), mock(GameMusicPopularity::class.java), chusan, db.players)

    val ongeki = db.repos<OngekiUserRepos>()
    fun ongeki(cards: CardService) = OngekiController(BasicMapper(), ongeki, OngekiGameRepos(TestDatabase.gameData), us,
        mock(GameMusicPopularity::class.java), cards, testSwitches(), db.players)

    fun chuSave(uid: Long, score: Int, vararg plays: Map<String, Any>, cab: CardService = cards) = chusan(cab).handle("UpsertUserAllApi", mutableMapOf(
        "userId" to uid, "upsertUserAll" to mapOf(
            "userData" to listOf(mapOf("userName" to "TEST", "playCount" to score)),
            "userMusicDetailList" to listOf(mapOf("musicId" to 3, "level" to 3, "scoreMax" to score)),
            "userItemList" to listOf(5, 6).map { mapOf("itemKind" to 1, "itemId" to it, "stock" to score) },
            "userPlaylogList" to plays.toList(),
            "userNetBattlelogList" to plays.map { mapOf("roomId" to 1, "track" to it["track"]) },
        )), "2.40", request)
    fun chuPlay(music: Int, track: Int) = mapOf("musicId" to music, "level" to 3, "track" to track, "regionId" to 1, "userPlayDate" to "2026-12-13 10:0$track:00")

    "a CHUNITHM save sent again changes the stored rows and adds no plays" {
        db.player(701)
        val plays = arrayOf(chuPlay(3, 1), chuPlay(4, 2))
        chuSave(701, 1, *plays)
        chu3.userData.save(chu3.userData.findByCard_ExtId(701)!!.apply { banState = 2 })
        chuSave(701, 2, *plays)
        chuSave(701, 3, *plays, chuPlay(3, 3))
        chu3.userData.findByCard_ExtId(701)!!.let { it.playCount shouldBe 3; it.banState shouldBe 2 }
        chu3.userPlaylog.findByUser_Card_ExtId(701).map { it.track } shouldBe listOf(1, 2, 3)
        chu3.netBattleLog.findByUser_Card_ExtId(701).map { it.track to it.musicId } shouldBe listOf(1 to 3, 2 to 4, 3 to 3)
        chu3.userMusicDetail.findByUser_Card_ExtId(701).single().scoreMax shouldBe 3
        chu3.userItem.findByUser_Card_ExtId(701).map { it.itemId to it.stock } shouldBe listOf(5 to 3, 6 to 3)
        // Two credits with new plays
        chu3.userRegions.findByUser_Card_ExtId(701).single().playCount shouldBe 2
    }

    "a CHUNITHM save that fails leaves nothing behind" {
        db.player(702)
        chuSave(702, 1)
        shouldThrowAny { chuSave(702, 2, chuPlay(3, 1), cab = broken) }
        chu3.userData.findByCard_ExtId(702)!!.playCount shouldBe 1
        chu3.userMusicDetail.findByUser_Card_ExtId(702).single().scoreMax shouldBe 1
        chu3.userPlaylog.findByUser_Card_ExtId(702) shouldBe emptyList()
    }

    fun ogkSave(uid: Long, score: Int, vararg plays: Map<String, Any>, cab: CardService = cards) = ongeki(cab).handle("UpsertUserAllApi", mutableMapOf(
        "userId" to uid, "regionId" to 1, "upsertUserAll" to mapOf(
            "userData" to listOf(mapOf("userName" to "TEST", "playCount" to score)),
            "userMusicDetailList" to listOf(mapOf("musicId" to 3, "level" to 3, "techScoreMax" to score)),
            "userItemList" to listOf(5, 6).map { mapOf("itemKind" to 1, "itemId" to it, "stock" to score) },
            "userPlaylogList" to plays.toList(),
        )), null, request)
    fun ogkPlay(music: Int, minute: Int) = mapOf("musicId" to music, "level" to 3, "sortNumber" to minute, "userPlayDate" to "2026-12-13 10:0$minute:00.0")

    "an O.N.G.E.K.I. save sent again changes the stored rows and adds no plays" {
        db.player(711)
        ogkSave(711, 1, ogkPlay(3, 1), ogkPlay(4, 2))
        ogkSave(711, 2, ogkPlay(3, 1), ogkPlay(4, 2))
        ongeki.data.findByCard_ExtId(711)!!.playCount shouldBe 2
        ongeki.playlog.findByUser_Card_ExtId(711).map { it.musicId } shouldBe listOf(3, 4)
        ongeki.musicDetail.findByUser_Card_ExtId(711).single().techScoreMax shouldBe 2
        ongeki.item.findByUser_Card_ExtId(711).map { it.itemId to it.stock } shouldBe listOf(5 to 2, 6 to 2)
        ongeki.regions.findByUser_Card_ExtId(711).single().playCount shouldBe 1
    }

    "an O.N.G.E.K.I. save that fails leaves nothing behind" {
        db.player(712)
        ogkSave(712, 1)
        shouldThrowAny { ogkSave(712, 2, ogkPlay(3, 1), cab = broken) }
        ongeki.data.findByCard_ExtId(712)!!.playCount shouldBe 1
        ongeki.musicDetail.findByUser_Card_ExtId(712).single().techScoreMax shouldBe 1
        ongeki.playlog.findByUser_Card_ExtId(712) shouldBe emptyList()
    }
})
