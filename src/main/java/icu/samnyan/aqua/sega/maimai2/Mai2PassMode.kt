package icu.samnyan.aqua.sega.maimai2

import ext.json
import ext.jsonArray
import ext.logger
import ext.millis
import ext.minus
import ext.toJson
import icu.samnyan.aqua.sega.general.PlayerTx
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2ItemKind
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserDetail
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserGeneralData
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserItem
import org.springframework.stereotype.Component

/**
 * The Magical Pass shop of the cabinet.
 *
 * The cabinet sends UserPassModeEnter when the player opens the shop, and lets nobody in without a success. Buying
 * is UpsertUserPassMode. The cabinet takes the credits only after it got the answer; then it goes on without another
 * request. UserPassModeExit comes when the player leaves (or the time runs out) without having paid.
 *
 * So one visit is worth one pass: the same purchase sent again gets the same answer, a purchase that arrives after
 * the exit is refused, and an exit after a purchase means that the player did not pay, so it is taken back.
 *
 * Everything that is not a success throws, which the controller answers with returnCode 0.
 */
@Component
class Mai2PassMode(private val db: Mai2Repos, private val players: PlayerTx) {
    enum class State { OPEN, BOUGHT, CLOSED }

    /** A visit to the shop, stored with the save so that it survives a restart. */
    class Visit {
        var clientId: String = ""
        var loginDateTime: Long = 0
        var enteredAt: Long = 0
        var state: State = State.OPEN
        /** What the purchase of this visit replaced and stored, to take it back. */
        var passBefore: String = ""
        var limitBefore: String = ""
        var passBought: String = ""
    }

    private val log = logger()

    fun enter(uid: Long, data: Map<String, Any?>): Map<String, Any> = players.run(uid) {
        val user = player(uid)
        val visit = Visit().apply {
            clientId = client(data)
            loginDateTime = loginTime(data)
            enteredAt = millis()
        }
        store(user, VISIT_KEY, visit.toJson())
        SUCCESS
    }

    fun exit(uid: Long, data: Map<String, Any?>): Map<String, Any> = players.run(uid) {
        val user = player(uid)
        val visit = visit(user, client(data))
        if (visit.loginDateTime != loginTime(data)) 409 - "This is not the visit that is open"
        if (visit.state == State.BOUGHT) takeBack(user, visit)
        // Closed already: the same exit again, because the answer got lost.
        if (visit.state != State.CLOSED) store(user, VISIT_KEY, visit.apply { state = State.CLOSED }.toJson())
        SUCCESS
    }

    fun buy(uid: Long, data: Map<String, Any?>): Map<String, Any> = players.run(uid) {
        val user = player(uid)
        // The cabinet always sends 0 as loginDateTime here.
        val visit = visit(user, client(data))
        val pass = requested(data)
        when (visit.state) {
            State.CLOSED -> 409 - "The shop was left already"
            State.BOUGHT -> {
                val bought = visit.passBought.jsonArray()
                if (bought.map { it.filterKeys(pass::containsKey) } != listOf(pass)) 409 - "Another pass was bought in this visit"
                return@run answer(user, bought)
            }
            State.OPEN -> if (millis() - visit.enteredAt > MAX_VISIT_MS) 409 - "The visit is too long ago"
        }

        val period = Mai2MagicalPass.newPeriod()
        val bought = listOf(pass + mapOf("startDate" to period.startDate, "endDate" to period.endDate))
        val limit = listOf(mapOf("itemId" to Mai2MagicalPass.TICKET_ITEM_ID, "limitDate" to period.endDate, "lastUsedDate" to ""))
        visit.apply {
            state = State.BOUGHT
            passBefore = stored(user, Mai2MagicalPass.STORE_KEY)
            limitBefore = stored(user, Mai2MagicalPass.TICKET_STORE_KEY)
            passBought = bought.toJson()
        }
        store(user, Mai2MagicalPass.STORE_KEY, visit.passBought)
        store(user, Mai2MagicalPass.TICKET_STORE_KEY, limit.toJson())
        store(user, VISIT_KEY, visit.toJson())
        db.userItem.save(ticket(user).apply { stock += Mai2MagicalPass.TICKETS_PER_PASS; isValid = true })
        answer(user, bought)
    }

    private fun takeBack(user: Mai2UserDetail, visit: Visit) {
        // Changed by something else meanwhile (the website sells passes too): not ours to take back.
        if (stored(user, Mai2MagicalPass.STORE_KEY) != visit.passBought) return
        store(user, Mai2MagicalPass.STORE_KEY, visit.passBefore)
        store(user, Mai2MagicalPass.TICKET_STORE_KEY, visit.limitBefore)
        db.userItem.save(ticket(user).apply { stock = (stock - Mai2MagicalPass.TICKETS_PER_PASS).coerceAtLeast(0) })
        log.info("Took back the unpaid Magical Pass of user ${user.id}")
    }

    /** The pass the cabinet asks for. Type (gold, rainbow) and pack are chosen independently in the game. */
    private fun requested(data: Map<String, Any?>): Map<String, Int> {
        val pass = (data["userPassList"] as? List<*>)?.singleOrNull() as? Map<*, *> ?: (400 - "Exactly one pass can be bought")
        fun number(key: String) = (pass[key] as? Number)?.toInt() ?: 0
        val type = number("passTypeId"); val pack = number("passPackId"); val chara = number("passCharaId")
        if (db.gameData.mai2PassCharges.none { it.passTypeId == type.toLong() && it.price > 0 }) 400 - "Pass type $type is not sold"
        if (pack !in Mai2MagicalPass.SELLING_PACKS) 400 - "Pass pack $pack is not sold"
        if (chara <= 0) 400 - "Invalid pass character"
        return mapOf("passTypeId" to type, "passPackId" to pack, "passCharaId" to chara, "mapId" to number("mapId"))
    }

    private fun answer(user: Mai2UserDetail, passes: List<Map<String, Any?>>) = SUCCESS + mapOf(
        "userPassList" to passes,
        "userItemList" to listOf(ticket(user).let {
            mapOf("itemKind" to it.itemKind, "itemId" to it.itemId, "stock" to it.stock, "isValid" to it.isValid)
        }),
        "userTicketLimitDateList" to stored(user, Mai2MagicalPass.TICKET_STORE_KEY).jsonArray(),
    )

    private fun player(uid: Long) = db.userData.findByCardExtId(uid) ?: (404 - "User not found")

    private fun client(data: Map<String, Any?>) =
        (data["clientId"] as? String)?.takeIf { it.isNotBlank() } ?: (400 - "Invalid clientId")

    private fun loginTime(data: Map<String, Any?>) = (data["loginDateTime"] as? Number)?.toLong() ?: (400 - "Invalid loginDateTime")

    private fun visit(user: Mai2UserDetail, clientId: String): Visit =
        stored(user, VISIT_KEY).json<Visit>()?.takeIf { it.clientId == clientId } ?: (409 - "The shop was not entered on this cabinet")

    private fun ticket(user: Mai2UserDetail) =
        db.userItem.findByUserAndItemKindAndItemId(user, Mai2ItemKind.ticket.id, Mai2MagicalPass.TICKET_ITEM_ID)
            ?: Mai2UserItem().apply { this.user = user; itemKind = Mai2ItemKind.ticket.id; itemId = Mai2MagicalPass.TICKET_ITEM_ID }

    private fun stored(user: Mai2UserDetail, key: String) = db.userGeneralData.findByUserAndPropertyKey(user, key)?.propertyValue.orEmpty()

    private fun store(user: Mai2UserDetail, key: String, value: String) {
        val row = db.userGeneralData.findByUserAndPropertyKey(user, key) ?: Mai2UserGeneralData().apply { this.user = user; propertyKey = key }
        db.userGeneralData.save(row.apply { propertyValue = value })
    }

    companion object {
        const val VISIT_KEY = "aquadx.magical_pass_visit"
        /** The shop closes by itself after 99 seconds, plus time for slow requests. */
        const val MAX_VISIT_MS = 15 * 60 * 1000L
        private val SUCCESS = mapOf<String, Any>("returnCode" to 1)
    }
}
