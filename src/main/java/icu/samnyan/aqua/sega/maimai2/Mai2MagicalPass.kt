package icu.samnyan.aqua.sega.maimai2

import ext.jsonArray
import ext.jstNow
import ext.toJson
import icu.samnyan.aqua.sega.maimai2.model.request.Mai2TicketLimitUpload
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Validity period of a newly bought Magical Pass.
 *
 * The client treats a pass as active only when the cabinet's play time (JST) is
 * between startDate and endDate. Using the purchase second as startDate makes the
 * pass look "not started yet" on cabinets whose clock is a few seconds behind the
 * server, so the start is anchored to the beginning of the game day instead
 * (07:00 JST, ConstParameter.DefaultMaintenanceEndTime in the client).
 */
object Mai2MagicalPass {
    const val TICKET_ITEM_ID = 40001
    /** Tickets that come with one pass, as in the original game. */
    const val TICKETS_PER_PASS = 5
    /** Keys in the general data of a player: the pass, and until when its tickets can be used */
    const val STORE_KEY = "aquadx.magical_pass"
    const val TICKET_STORE_KEY = "aquadx.magical_pass_ticket"
    /** The packs the cabinet offers, with the day each one appeared */
    val SELLING_PACKS = mapOf(7001 to "2026-09-16", 7002 to "2026-09-16", 7003 to "2026-09-16", 2000001 to "2026-09-19")
    const val VALID_DAYS = 14L
    val GAME_DAY_START: LocalTime = LocalTime.of(7, 0)
    val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.S")

    data class Period(val start: LocalDateTime, val end: LocalDateTime) {
        val startDate: String get() = start.format(DATE_FORMAT)
        val endDate: String get() = end.format(DATE_FORMAT)
    }

    fun gameDayStart(now: LocalDateTime): LocalDateTime {
        val today = now.toLocalDate().atTime(GAME_DAY_START)
        return if (now.isBefore(today)) today.minusDays(1) else today
    }

    /**
     * Until when the tickets of a new pass can be used. The game allows one of them a day, so the day of the last
     * use in the [stored] list stays: another pass does not allow another one today.
     */
    fun ticketLimits(stored: String?, endDate: String): List<Map<String, Any?>> = listOf(mapOf(
        "itemId" to TICKET_ITEM_ID,
        "limitDate" to endDate,
        "lastUsedDate" to (stored.orEmpty().jsonArray().firstOrNull { it["itemId"] == TICKET_ITEM_ID }?.get("lastUsedDate") ?: ""),
    ))

    /** The [stored] list with the days of use the cabinet reports. How long the tickets are valid only the server decides. */
    fun withUses(stored: String, uploaded: List<Mai2TicketLimitUpload>): String {
        val uses = uploaded.filter { !it.lastUsedDate.isNullOrBlank() }.associate { it.itemId to it.lastUsedDate }
        return stored.jsonArray().map { row -> uses[row["itemId"]]?.let { row + ("lastUsedDate" to it) } ?: row }.toJson()
    }

    fun newPeriod(now: LocalDateTime = jstNow()) = Period(gameDayStart(now), now.plusDays(VALID_DAYS))
}
