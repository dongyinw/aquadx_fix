package test

import ext.jsonArray
import icu.samnyan.aqua.net.components.JWT
import icu.samnyan.aqua.net.db.AquaUserServices
import icu.samnyan.aqua.net.games.GenericMusicMeta
import icu.samnyan.aqua.net.games.GenericNoteMeta
import icu.samnyan.aqua.net.games.mai2.Mai2MusicDetailImport
import icu.samnyan.aqua.net.games.mai2.Maimai2
import icu.samnyan.aqua.net.games.mai2.circle.Mai2CircleService
import icu.samnyan.aqua.net.games.mai2.festa.Mai2FestaService
import icu.samnyan.aqua.net.utils.ApiException
import icu.samnyan.aqua.sega.general.service.CardService
import icu.samnyan.aqua.sega.maimai2.Mai2ClaimService
import icu.samnyan.aqua.sega.maimai2.Mai2GhostSeeder
import icu.samnyan.aqua.sega.maimai2.Mai2MagicalPass
import icu.samnyan.aqua.sega.maimai2.Mai2PassMode
import icu.samnyan.aqua.sega.maimai2.handler.UploadUserPlaylogHandler
import icu.samnyan.aqua.sega.maimai2.handler.UpsertUserAllHandler
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserDetail
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserMusicDetail
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserPlaylog
import icu.samnyan.aqua.sega.util.BasicMapper
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

private fun saver(db: TestDatabase) = UpsertUserAllHandler(BasicMapper(), mock(CardService::class.java), db.mai2,
    mock(Mai2CircleService::class.java), mock(Mai2FestaService::class.java), testSwitches(), mock(Mai2GhostSeeder::class.java), db.players)

private fun UpsertUserAllHandler.save(extId: Long, all: Map<String, Any?>, plays: List<Map<String, Any>> = emptyList()) = handle(mapOf(
    "userId" to extId, "userPlaylogList" to plays, "upsertUserAll" to mapOf("userData" to listOf(mapOf("userName" to "TEST"))) + all,
))

private fun play(music: Int, date: String) = mapOf("musicId" to music, "level" to 3, "userPlayDate" to date, "achievement" to 990000)

class Mai2SaveTest : StringSpec({
    val db = autoClose(TestDatabase())

    "saving again changes the stored rows instead of adding new ones" {
        val p = db.player(301)
        val handler = saver(db)
        fun save(stock: Int) = handler.save(301, mapOf(
            "userItemList" to listOf(1, 2).map { mapOf("itemKind" to it, "itemId" to 5, "stock" to stock, "isValid" to true) },
            "userChargeList" to listOf(mapOf("chargeId" to 2, "stock" to stock, "purchaseDate" to "2026-12-13 10:00:00.0", "validDate" to "2027-03-13 04:00:00")),
            "userMusicDetailList" to listOf(mapOf("musicId" to 8, "level" to 3, "achievement" to 900_000 + stock, "playCount" to 1)),
            "isNewFavoritemusicList" to "0", "userFavoritemusicList" to listOf(mapOf("orderId" to 0, "id" to 100 + stock)),
        ))
        save(1); save(0)
        db.mai2.userItem.findByUser_Card_ExtId(301).map { it.itemKind to it.stock }.sortedBy { it.first } shouldBe listOf(1 to 0, 2 to 0)
        db.mai2.userCharge.findByUser_Card_ExtId(301).single().let { it.chargeId shouldBe 2; it.stock shouldBe 0 }
        db.mai2.userMusicDetail.findByUser_Card_ExtId(301).single().achievement shouldBe 900_000
        db.mai2.userGeneralData.findByUserAndPropertyKey(p, "favorite_music")?.propertyValue shouldBe "100"
    }

    "a save does not lift a ban, whatever it says" {
        db.player(306) { profile, _, _ -> profile.banState = 2 }
        saver(db).save(306, emptyMap())
        db.mai2.userData.findByCardExtId(306)!!.banState shouldBe 2
        saver(db).save(306, mapOf("userData" to listOf(mapOf("userName" to "TEST", "banState" to 0))))
        db.mai2.userData.findByCardExtId(306)!!.banState shouldBe 2
    }

    "the day a pass ticket was used is kept, also when another pass is bought" {
        val used = "2026-12-22 12:00:00.0"
        fun limits() = db.mai2.userGeneralData.findByUser_Card_ExtIdAndPropertyKey(307, Mai2MagicalPass.TICKET_STORE_KEY)?.propertyValue?.jsonArray()
        fun save(date: String?, item: Int = 40001) = saver(db).save(307, mapOf("userTicketLimitDateList" to
            listOf(mapOf("itemId" to item, "limitDate" to "2099-01-01 00:00:00.0", "lastUsedDate" to date))))
        db.player(307)
        // Somebody without a pass does not get one this way.
        save(used)
        limits() shouldBe null

        val shop = Mai2PassMode(db.mai2, db.players)
        val visit = mapOf("clientId" to "A", "loginDateTime" to 1L)
        fun buy() {
            shop.enter(307, visit)
            shop.buy(307, visit + ("userPassList" to listOf(mapOf("passTypeId" to 2, "passPackId" to 7001, "passCharaId" to 700107))))
        }
        buy()
        val end = limits()!!.single()["limitDate"]
        limits()!!.single()["lastUsedDate"] shouldBe ""
        save(used)
        limits()!!.single() shouldBe mapOf("itemId" to 40001, "limitDate" to end, "lastUsedDate" to used)
        // Nothing reported, or another ticket: nothing changes.
        save(""); save(null); save("2027-01-01 00:00:00.0", item = 5); saver(db).save(307, emptyMap())
        limits()!!.single()["lastUsedDate"] shouldBe used
        buy()
        limits()!!.single()["lastUsedDate"] shouldBe used
    }

    "a play is stored once, however often and by which way it arrives" {
        val p = db.player(302)
        val old = "2026-12-13 10:00:00.0"
        db.mai2.userPlaylog.save(Mai2UserPlaylog().apply { user = p; musicId = 8; userPlayDate = old })
        UploadUserPlaylogHandler.playBacklog[302] = listOf(9, 10).map {
            UploadUserPlaylogHandler.BacklogEntry(0, Mai2UserPlaylog().apply { musicId = it; userPlayDate = old })
        }
        val plays = listOf(play(8, old), play(9, old), play(8, "2026-12-13 10:05:00.0"), play(8, "2026-12-13 10:05:00.0"))
        saver(db).save(302, emptyMap(), plays)
        saver(db).save(302, emptyMap(), plays)
        db.mai2.userPlaylog.findByUser_Card_ExtId(302).map { it.musicId to it.userPlayDate }.sortedBy { "$it" } shouldBe
            listOf(10 to old, 8 to old, 8 to "2026-12-13 10:05:00.0", 9 to old)
        UploadUserPlaylogHandler.playBacklog.containsKey(302) shouldBe false
    }

    "a save that fails leaves nothing behind and keeps the waiting plays" {
        db.player(303, name = "OLD")
        UploadUserPlaylogHandler.playBacklog[303] = listOf(UploadUserPlaylogHandler.BacklogEntry(0, Mai2UserPlaylog().apply { musicId = 1; userPlayDate = "x" }))
        val handler = UpsertUserAllHandler(BasicMapper(), mock(CardService::class.java) { throw IllegalStateException("broken") }, db.mai2, mock(Mai2CircleService::class.java), mock(Mai2FestaService::class.java), testSwitches(), mock(Mai2GhostSeeder::class.java), db.players)
        shouldThrow<IllegalStateException> { handler.save(303, mapOf("userCourseList" to listOf(mapOf("courseId" to 4)))) }
        db.mai2.userData.findByCardExtId(303)?.userName shouldBe "OLD"
        db.mai2.userCourse.findByUser_Card_ExtId(303) shouldBe emptyList()
        db.mai2.userPlaylog.findByUser_Card_ExtId(303) shouldBe emptyList()
        UploadUserPlaylogHandler.playBacklog.remove(303)!!.size shouldBe 1
    }

    "a name that was read with the wrong encoding is repaired, real names are left alone" {
        fun mangled(s: String) = String(s.toByteArray(), Charsets.ISO_8859_1)
        UpsertUserAllHandler.decodeUsername(mangled("舞萌ＤＸ")) shouldBe "舞萌ＤＸ"
        UpsertUserAllHandler.decodeUsername("九文字以上の長い名前だ") shouldBe null
        UpsertUserAllHandler.decodeUsername("ééééééééé") shouldBe null
        UpsertUserAllHandler.decodeUsername(mangled("九文字以上の長い名前だ")) shouldBe null
    }

    "imported scores are merged into one row per chart, and impossible ones are left out" {
        val p = db.player(304)
        val jwt = mock(JWT::class.java).also { `when`(it.auth("token")).thenReturn(p.card!!.aquaUser!!) }
        val us = mock(AquaUserServices::class.java).also { `when`(it.jwt).thenReturn(jwt) }
        val mai2 = mock(Maimai2::class.java).also {
            `when`(it.musicMapping).thenReturn(mapOf(8 to GenericMusicMeta("Song", "1", List(4) { GenericNoteMeta(8.0) })))
        }
        val claims = Mai2ClaimService(db.mai2, mai2, testSwitches(), db.em, db.transactions, 20, 3)
        val api = Mai2MusicDetailImport(us, db.mai2, mock(CardService::class.java), mai2, claims, db.transactions)
        fun row(level: Int = 3, ach: Int = 990_000, combo: Int = 0, dx: Int = 0, music: Int = 8, rowId: Long = 0) = Mai2UserMusicDetail().apply {
            id = rowId; musicId = music; this.level = level; achievement = ach; comboStatus = combo; deluxscoreMax = dx; playCount = 2; scoreRank = 13
        }
        fun import(vararg rows: Mai2UserMusicDetail) = api.importMusicDetail("token", rows.toList())
        fun stored() = db.mai2.userMusicDetail.findByUser_Card_ExtId(304)

        val foreign = db.mai2.userMusicDetail.save(row(ach = 1).also { it.user = db.player(305) })
        import(
            row(ach = 980_000, dx = 1500, rowId = foreign.id), row(ach = 990_000, combo = 1, dx = 1200),
            row(ach = 2_000_000), row(level = 4), row(music = 999), row(ach = 900_000, combo = 4), row(level = -1),
        )
        stored().single().let {
            it.achievement shouldBe 990_000; it.comboStatus shouldBe 1; it.deluxscoreMax shouldBe 1500
            it.scoreRank shouldBe 10 // worked out from the achievement, not taken from the file
        }
        db.mai2.userMusicDetail.findById(foreign.id).get().achievement shouldBe 1
        db.mai2.userClaimLog.findByUser_Card_ExtId(304).single().let { it.kind shouldBe "import"; it.newValue shouldBe 1 }

        // A lower score changes nothing, and nothing changed is not worth a log entry.
        import(row(ach = 900_000))
        stored().single().achievement shouldBe 990_000
        db.mai2.userClaimLog.findByUser_Card_ExtId(304).size shouldBe 1
        shouldThrow<ApiException> { import(row(ach = 2_000_000)) }.code shouldBe 400

        db.tx { db.mai2.userData.findByCardExtId(304)!!.banState = 1 }
        shouldThrow<ApiException> { import(row(ach = 1_000_000)) }.code shouldBe 403
    }
})
