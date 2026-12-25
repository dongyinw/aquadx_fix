package test

import icu.samnyan.aqua.net.Feature
import icu.samnyan.aqua.net.components.JWT
import icu.samnyan.aqua.net.db.AquaNetUser
import icu.samnyan.aqua.net.db.AquaNetUserRepo
import icu.samnyan.aqua.net.games.GenericMusicMeta
import icu.samnyan.aqua.net.games.mai2.Mai2RedeemAdminApi
import icu.samnyan.aqua.net.games.mai2.Maimai2
import icu.samnyan.aqua.net.games.mai2.RedeemGrantRequest
import icu.samnyan.aqua.net.utils.ApiException
import icu.samnyan.aqua.sega.maimai2.*
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2ItemKind
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

private const val PLATE = 1
private const val TITLE = 2
private const val ICON = 3
private const val CHARA = 9
private const val TICKET = 12

private class RedeemFixture(vararg off: Feature) : AutoCloseable {
    val db = TestDatabase()
    val music = mock(Maimai2::class.java).also { `when`(it.musicMapping).thenReturn(mapOf(8 to GenericMusicMeta("True Love Song", "1", emptyList()))) }
    val collectables = Mai2Collectables(music, db.mai2)
    val codes = db.repo<Mai2RedeemCodeRepo>()
    val logs = db.repo<Mai2RedeemLogRepo>()
    val users = db.repo<AquaNetUserRepo>()
    val service = Mai2RedeemService(codes, logs, db.mai2, collectables, db.players, testSwitches(*off))
    val admin = account(1)

    fun account(id: Long, ban: Int = 0): AquaNetUser {
        db.player(id) { profile, _, _ -> profile.banState = ban }
        return users.findByUsernameIgnoreCase("u$id")!!
    }
    fun code(vararg items: Mai2Grant, uses: Int = 1) = service.create(admin, items.toList(), 1, uses, null, "note").single()
    fun items(id: Long) = db.mai2.userItem.findByUser_Card_ExtId(id).map { Triple(it.itemKind, it.itemId, it.stock) }
    fun failure(user: AquaNetUser, code: String) = shouldThrow<ApiException> { service.redeem(user, code) }.message
    override fun close() = db.close()
}

class Mai2RedeemTest : StringSpec({
    "the packed list has every section, with names that can be searched" {
        RedeemFixture().use { f ->
            fun count(kind: Mai2ItemKind) = f.collectables.search(kind.id, "").size
            listOf(Mai2ItemKind.title, Mai2ItemKind.icon, Mai2ItemKind.plate, Mai2ItemKind.frame, Mai2ItemKind.partner, Mai2ItemKind.chara)
                .map(::count) shouldContainExactly listOf(4595, 1696, 558, 599, 29, 1490)
            f.collectables.name(10, 11) shouldBe "乙姫"
            f.collectables.name(CHARA, 101) shouldBe "でらっくま"
            f.collectables.name(TICKET, 2) shouldBe "2倍チケット"
            f.collectables.name(5, 8) shouldBe "True Love Song"
            f.collectables.name(PLATE, 987654321) shouldBe null
            // An id comes first, and half-width kana are found by the full-width form.
            f.collectables.search(CHARA, "101").first().id shouldBe 101
            f.collectables.search(TITLE, "ガタンゴトン").map { it.id } shouldBe f.collectables.search(TITLE, "ｶﾞﾀﾝｺﾞﾄﾝ").map { it.id }
            f.collectables.search(TITLE, "ガタンゴトン").any { it.id == 5528 } shouldBe true
            val partner = f.collectables.search(10, "乙姫").first()
            partner.condition shouldBe "乙姫のスタンプを10個集める"
        }
    }

    "a code gives its items, including ids that are not in the list" {
        RedeemFixture().use { f ->
            val player = f.account(10)
            val code = f.code(Mai2Grant(ICON, 987654), Mai2Grant(CHARA, 101), Mai2Grant(TICKET, 2, 3))
            val typed = Mai2RedeemService.format(code.code).lowercase() + " "
            f.service.redeem(player, typed).map { it.alreadyOwned } shouldContainExactly listOf(false, false, false)

            f.items(10) shouldContainExactly listOf(Triple(ICON, 987654, 1), Triple(TICKET, 2, 3))
            f.db.mai2.userCharacter.findByUser_Card_ExtId(10).map { it.characterId to it.level } shouldContainExactly listOf(101 to 1)
            f.codes.findById(code.id).get().usedCount shouldBe 1
            f.logs.findTop50ByAuIdOrderByIdDesc(player.auId).single().code shouldBe code.code
        }
    }

    "a code works once per account and only for as many accounts as allowed" {
        RedeemFixture().use { f ->
            val (a, b, c) = listOf(f.account(10), f.account(11), f.account(12))
            val code = f.code(Mai2Grant(TICKET, 2), uses = 2)
            f.service.redeem(a, code.code)
            f.failure(a, code.code) shouldBe "你已经使用过这个兑换码了"
            f.service.redeem(b, code.code)
            f.failure(c, code.code) shouldBe "这个兑换码已被用完"
            f.items(10) shouldContainExactly listOf(Triple(TICKET, 2, 1))
            f.items(12) shouldBe emptyList()
        }
    }

    "a code without a limit keeps working" {
        RedeemFixture().use { f ->
            val code = f.code(Mai2Grant(PLATE, 1), uses = 0)
            (10L..14L).forEach { f.service.redeem(f.account(it), code.code) }
            f.codes.findById(code.id).get().usedCount shouldBe 5
        }
    }

    "a code is not used up when the player already has everything" {
        RedeemFixture().use { f ->
            val player = f.account(10)
            f.service.grant(f.admin, player, listOf(Mai2Grant(PLATE, 5), Mai2Grant(CHARA, 101)), "")
            val same = f.code(Mai2Grant(PLATE, 5), Mai2Grant(CHARA, 101))
            f.failure(player, same.code) shouldBe "你已经拥有这个兑换码里的全部收藏品，兑换码没有被消耗"
            f.codes.findById(same.id).get().usedCount shouldBe 0

            val more = f.code(Mai2Grant(PLATE, 5), Mai2Grant(PLATE, 6))
            f.service.redeem(player, more.code).map { it.alreadyOwned } shouldContainExactly listOf(true, false)
            f.items(10) shouldContainExactly listOf(Triple(PLATE, 5, 1), Triple(PLATE, 6, 1))
        }
    }

    "disabled, expired, deleted and unknown codes are refused" {
        RedeemFixture().use { f ->
            val player = f.account(10)
            val code = f.code(Mai2Grant(PLATE, 1))
            f.codes.setEnabled(listOf(code.id), false)
            f.failure(player, code.code) shouldBe "这个兑换码已停用"
            f.codes.setEnabled(listOf(code.id), true)
            f.codes.save(f.codes.findById(code.id).get().apply { expiresAt = 1 })
            f.failure(player, code.code) shouldBe "这个兑换码已过期"
            f.codes.deleteByIds(listOf(code.id))
            f.failure(player, code.code) shouldBe "兑换码不存在，请检查是否输入正确"
            f.failure(player, " - ") shouldBe "请输入兑换码"
            f.items(10) shouldBe emptyList()
        }
    }

    "restricted players and a switched off feature are refused" {
        RedeemFixture().use { f ->
            f.failure(f.account(10, ban = 1), f.code(Mai2Grant(PLATE, 1)).code) shouldBe "账号已被限制，无法使用该功能"
        }
        RedeemFixture(Feature.REDEEM).use { f ->
            f.failure(f.account(10), f.code(Mai2Grant(PLATE, 1)).code) shouldBe "管理员已关闭兑换码功能"
        }
    }

    "what an admin enters is checked and each item is kept once" {
        Mai2Grant.clean(listOf(Mai2Grant(PLATE, 1, 9), Mai2Grant(PLATE, 1), Mai2Grant(TICKET, 2, 2), Mai2Grant(TICKET, 2, 3))) shouldContainExactly
            listOf(Mai2Grant(PLATE, 1, 1), Mai2Grant(TICKET, 2, 5))
        val items = listOf(Mai2Grant(PLATE, 1, 1), Mai2Grant(TICKET, 2, 5))
        Mai2Grant.decode(Mai2Grant.encode(items)) shouldBe items
        listOf(emptyList(), listOf(Mai2Grant(99, 1)), listOf(Mai2Grant(PLATE, -1)), listOf(Mai2Grant(TICKET, 2, 0)), List(51) { Mai2Grant(PLATE, it) })
            .forEach { shouldThrow<ApiException> { Mai2Grant.clean(it) } }
    }

    "codes are found by code or note, and only admins can manage them" {
        RedeemFixture().use { f ->
            val jwt = mock(JWT::class.java)
            `when`(jwt.auth("admin")).thenReturn(f.admin.apply { isAdmin = true })
            `when`(jwt.auth("player")).thenReturn(f.account(10))
            val api = Mai2RedeemAdminApi(jwt, f.service, f.codes, f.logs, f.collectables, f.users)
            val first = f.service.create(f.admin, listOf(Mai2Grant(PLATE, 1)), 3, 1, null, "圣诞活动").first()
            f.service.create(f.admin, listOf(Mai2Grant(PLATE, 1)), 2, 1, null, "other")
            api.list("admin", null, null)["total"] shouldBe 5L
            api.list("admin", "圣诞", null)["total"] shouldBe 3L
            api.list("admin", Mai2RedeemService.format(first.code), null)["total"] shouldBe 1L
            shouldThrow<ApiException> { api.list("player", null, null) }.code shouldBe 403

            val result = api.grant("admin", RedeemGrantRequest(listOf(Mai2Grant(ICON, 7)), listOf("U10", "nobody", " u10")))
            result.map { it["success"] } shouldContainExactly listOf(true, false)
            f.items(10) shouldContainExactly listOf(Triple(ICON, 7, 1))
            api.logs("admin", null, "u10", null)["total"] shouldBe 1L
        }
    }
})
