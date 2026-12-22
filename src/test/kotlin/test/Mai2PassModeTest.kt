package test

import icu.samnyan.aqua.net.utils.ApiException
import icu.samnyan.aqua.sega.maimai2.Mai2MagicalPass
import icu.samnyan.aqua.sega.maimai2.Mai2PassMode
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class Mai2PassModeTest : StringSpec({
    val db = autoClose(TestDatabase())
    val shop = Mai2PassMode(db.mai2, db.players)

    fun visit(client: String = "A63E01A0001", login: Long = 1766300000) = mapOf("placeId" to 291, "clientId" to client, "loginDateTime" to login)
    fun order(type: Int = 3, pack: Int = 7002, chara: Int = 700201, client: String = "A63E01A0001") = visit(client, 0) +
        ("userPassList" to listOf(mapOf("passTypeId" to type, "passPackId" to pack, "passCharaId" to chara, "mapId" to 0, "startDate" to null)))
    fun tickets(uid: Long) = db.mai2.userItem.findByUser_Card_ExtId(uid).singleOrNull { it.itemId == Mai2MagicalPass.TICKET_ITEM_ID }?.stock ?: 0
    fun pass(uid: Long) = db.mai2.userGeneralData.findByUser_Card_ExtIdAndPropertyKey(uid, Mai2MagicalPass.STORE_KEY)?.propertyValue.orEmpty()
    fun refused(code: Int, block: () -> Unit) { shouldThrow<ApiException> { block() }.code shouldBe code }

    "a purchase sent again gives the same answer and no more tickets" {
        db.player(501)
        shop.enter(501, visit())["returnCode"] shouldBe 1
        val first = shop.buy(501, order())
        first["returnCode"] shouldBe 1
        shop.buy(501, order()) shouldBe first
        tickets(501) shouldBe 5
        refused(409) { shop.buy(501, order(type = 2)) }
        // Another visit is another purchase.
        shop.enter(501, visit())
        shop.buy(501, order(type = 2, pack = 7001, chara = 700107))
        tickets(501) shouldBe 10
    }

    "leaving without having paid takes the purchase back, and later requests are refused" {
        db.player(502)
        shop.enter(502, visit()); shop.buy(502, order(type = 2))
        val before = pass(502)
        shop.enter(502, visit()); shop.buy(502, order())
        shop.exit(502, visit())["returnCode"] shouldBe 1
        pass(502) shouldBe before
        tickets(502) shouldBe 5
        shop.exit(502, visit())["returnCode"] shouldBe 1
        tickets(502) shouldBe 5
        refused(409) { shop.buy(502, order()) }
        tickets(502) shouldBe 5
    }

    "only an open visit on the same cabinet counts" {
        refused(404) { shop.enter(599, visit()) }
        refused(404) { shop.exit(599, visit()) }
        db.player(503)
        refused(409) { shop.exit(503, visit()) }
        refused(409) { shop.buy(503, order()) }
        refused(400) { shop.enter(503, mapOf("placeId" to 291)) }
        shop.enter(503, visit())
        refused(409) { shop.exit(503, visit(client = "other")) }
        refused(409) { shop.exit(503, visit(login = 1)) }
        refused(409) { shop.buy(503, order(client = "other")) }
        shop.exit(503, visit())["returnCode"] shouldBe 1
    }

    "only passes that are sold can be bought" {
        db.player(504)
        shop.enter(504, visit())
        refused(400) { shop.buy(504, visit()) }
        refused(400) { shop.buy(504, order(type = 9)) }
        refused(400) { shop.buy(504, order(pack = 1)) }
        refused(400) { shop.buy(504, order(chara = 0)) }
        tickets(504) shouldBe 0
        pass(504) shouldBe ""
    }
})
