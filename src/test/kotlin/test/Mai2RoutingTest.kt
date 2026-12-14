package test

import ext.toJson
import icu.samnyan.aqua.net.games.mai2.Mai2SocialService
import icu.samnyan.aqua.net.games.mai2.Maimai2
import icu.samnyan.aqua.net.games.mai2.circle.Mai2CircleService
import icu.samnyan.aqua.net.games.mai2.festa.Mai2FestaService
import icu.samnyan.aqua.sega.general.model.GameEncryptionKey
import icu.samnyan.aqua.sega.maimai2.Mai2EventManagement
import icu.samnyan.aqua.sega.maimai2.Mai2TournamentService
import icu.samnyan.aqua.sega.maimai2.Maimai2ServletController
import icu.samnyan.aqua.sega.maimai2.handler.*
import icu.samnyan.aqua.sega.util.BasicMapper
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import jakarta.servlet.http.HttpServletRequest
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.security.MessageDigest

private const val SALT = "00ff10ab"

@OptIn(ExperimentalStdlibApi::class)
private fun hashed(api: String) = MessageDigest.getInstance("MD5").digest(api.toByteArray() + SALT.hexToByteArray()).toHexString()

class Mai2RoutingTest : StringSpec({
    val db = autoClose(TestDatabase())
    db.mai2.gameData.mai2GameEncryption = listOf(GameEncryptionKey().apply { code = "SDEZ"; salt = SALT })
    val save = mock(UpsertUserAllHandler::class.java)
    val items = mock(GetUserItemHandler::class.java)
    val print = mock(UpsertUserPrintHandler::class.java)
    val controller = Maimai2ServletController(
        save, items, mock(GetUserRatingHandler::class.java), mock(UploadUserPhotoHandler::class.java), mock(UploadUserPlaylogHandler::class.java),
        mock(GetUserPortraitHandler::class.java), mock(UploadUserPortraitHandler::class.java), print, mock(GetUserFavoriteItemHandler::class.java),
        mock(GetUserCharacterHandler::class.java), mock(GetGameRankingHandler::class.java), db.mai2, mock(Maimai2::class.java),
        mock(Mai2CircleService::class.java), mock(Mai2SocialService::class.java), mock(Mai2TournamentService::class.java),
        mock(Mai2EventManagement::class.java), mock(Mai2FestaService::class.java),
    )
    val request = mock(HttpServletRequest::class.java)
    db.mai2.gameData.mai2GameEncryption = emptyList()

    "handlers with a class of their own are reached by the plain and by the hashed name" {
        val data = mapOf<String, Any>("userId" to 1L)
        `when`(save.handle(data)).thenReturn("saved")
        `when`(items.handle(data)).thenReturn(mapOf("items" to 1))
        `when`(print.handle(data)).thenReturn("printed")
        for (name in listOf("UpsertUserAllApi", hashed("UpsertUserAllApi"))) controller.handle(name, data, request) shouldBe "saved"
        for (name in listOf("GetUserItemApi", "CMGetUserItemApi")) {
            controller.handle(name, data, request) shouldBe mapOf("items" to 1).toJson()
            controller.handle(hashed(name), data, request) shouldBe mapOf("items" to 1).toJson()
        }
        controller.handle(hashed("CMUpsertUserPrintApi"), data, request) shouldBe "printed"
        verify(save, org.mockito.Mockito.times(2)).handle(data)
    }

    "every endpoint has a hashed name" {
        val plain = controller.handlers.keys.filter { it.endsWith("Api") }
        plain.filter { hashed(it) !in controller.handlers } shouldBe emptyList()
        listOf("GetGameRankingApi", "GetUserCharacterApi", "GetUserPortraitApi", "GetUserRatingApi", "UploadUserPhotoApi", "UploadUserPlaylogApi",
            "UploadUserPortraitApi", "CMGetUserCardApi", "CMGetUserCardPrintErrorApi", "CMGetUserDataApi", "GetUserFavoriteItemApi").filter { it !in plain } shouldBe emptyList()
    }

    "a bought ticket is stored until the save reports it used" {
        db.player(401)
        fun buy(stock: Int) = controller.handle("UpsertUserChargelogApi", mapOf(
            "userId" to 401, "userChargelog" to mapOf("chargeId" to 3, "price" to 2),
            "userCharge" to mapOf("chargeId" to 3, "stock" to stock, "purchaseDate" to "2026-12-13 10:00:00.0", "validDate" to "2027-03-13 04:00:00"),
        ), request)
        buy(1); buy(2)
        db.mai2.userCharge.findByUser_Card_ExtId(401).single().let { it.chargeId shouldBe 3; it.stock shouldBe 2; it.validDate shouldBe "2027-03-13 04:00:00" }
        // A guest has no profile to store it in, but the purchase must still go through.
        (controller.handle("UpsertUserChargelogApi", mapOf("userId" to 999, "userCharge" to mapOf("chargeId" to 3, "stock" to 1)), request) as String)
            .contains("\"returnCode\":1") shouldBe true
    }

    "a hundred players finishing at once do not disturb the waiting plays" {
        val handler = UploadUserPlaylogHandler(db.mai2.userData, mock(icu.samnyan.aqua.sega.maimai2.model.Mai2UserPlaylogRepo::class.java).also {
            `when`(it.findByUser_Card_ExtIdAndMusicIdAndUserPlayDate(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyString() ?: "")).thenReturn(mutableListOf())
        }, BasicMapper(), mock(icu.samnyan.aqua.sega.general.service.CardService::class.java),
            mock(icu.samnyan.aqua.sega.allnet.UserKeychipRepo::class.java))
        val backlog = UploadUserPlaylogHandler.playBacklog
        fun play(uid: Long, music: Int) = handler.handle(mapOf("userId" to uid, "userPlaylog" to mapOf("musicId" to music, "userPlayDate" to "d$music")))
        (1L..100L).toList().parallelStream().forEach { id -> (1..4).forEach { play(5000 + id, it) }; handler.cleanBacklog() }
        (1L..100L).map { backlog[5000 + it]?.size } shouldBe List(100) { 4 }
        // Too many plays without a profile are dropped, old ones expire.
        (5..7).forEach { play(5001, it) }
        backlog.containsKey(5001) shouldBe false
        backlog[5002] = backlog[5002]!!.map { it.copy(time = it.time - UploadUserPlaylogHandler.BACKLOG_MILLIS - 1) }
        handler.cleanBacklog()
        backlog.containsKey(5002) shouldBe false
        backlog.containsKey(5003) shouldBe true
        backlog.clear()
    }
})
