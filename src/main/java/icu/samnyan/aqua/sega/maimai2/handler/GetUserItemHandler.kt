package icu.samnyan.aqua.sega.maimai2.handler

import ext.logger
import icu.samnyan.aqua.net.games.mai2.Maimai2
import icu.samnyan.aqua.sega.general.BaseHandler
import icu.samnyan.aqua.sega.general.dao.CardRepository
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2ItemKind
import org.springframework.stereotype.Component

/**
 * @author samnyan (privateamusement@protonmail.com)
 */
@Component("Maimai2GetUserItemHandler")
class GetUserItemHandler(
    val repos: Mai2Repos,
    val maimai2: Maimai2,
    val cardRepo: CardRepository,
) : BaseHandler {
    val musicUnlock = (5..8).associateWith { kind ->
        maimai2.musicMapping.map { mapOf(
            "itemKind" to kind,
            "itemId" to it.key,
            "stock" to 1,
            "isValid" to true,
        ) } }

    val itemUnlock = Mai2ItemKind.ALL.filter { it.key in 1..3 || it.key in 9..12 }
        .mapValues { (kind, kindEnum) -> maimai2.itemMapping[kindEnum.name]?.map { (id, item) ->
        mapOf(
            "itemKind" to kind,
            "itemId" to id,
            "stock" to 1,
            "isValid" to true,
        ) } ?: emptyList() }

    init {
        if (musicUnlock[5].isNullOrEmpty()) logger.warn("Mai2 music info is empty")
        if (itemUnlock[1].isNullOrEmpty()) logger.warn("Mai2 item info is empty")
    }

    /**
     * The client asks for items of one kind at a time. `nextIndex` is `kind * MULT + offset`, and the client keeps
     * requesting with the `nextIndex` we return until it is 0. Cutting big lists (the all-unlock lists have thousands
     * of entries) into pages keeps each JSON small, so the game does not freeze while parsing one huge response.
     */
    private fun page(userId: Long, kind: Int, offset: Int, maxCount: Int, items: List<Any>, tag: String): Map<String, Any> {
        val from = offset.coerceIn(0, items.size)
        val to = (from.toLong() + maxOf(maxCount, MIN_PAGE)).coerceAtMost(items.size.toLong()).toInt()
        val next = if (to >= items.size) 0L else kind * MULT + to
        logger.info("Response: ${to - from}/${items.size} ${Mai2ItemKind.ALL[kind]?.name} items - $tag" + (if (from > 0) " (from $from)" else ""))
        return mapOf(
            "userId" to userId,
            "nextIndex" to next,
            "itemKind" to kind,
            "userItemList" to items.subList(from, to)
        )
    }

    override fun handle(request: Map<String, Any>): Any {
        val userId = (request["userId"] as Number).toLong()
        val nextIndexVal = (request["nextIndex"] as Number).toLong()
        val maxCount = (request["maxCount"] as? Number)?.toInt() ?: 0

        val kind = (nextIndexVal / MULT).toInt()
        val offset = (nextIndexVal % MULT).toInt()

        // Aqua Net game unlock feature
        cardRepo.findByExtId(userId)?.aquaUser?.gameOptions?.let { opt ->
            val items = when {
                (kind in 5..8) && opt.mai2UnlockMusic -> musicUnlock.getValue(kind)
                (kind in 1..3 || kind == 11) && opt.mai2UnlockCollectables -> itemUnlock[kind]
                (kind == 12) && opt.mai2UnlockTickets -> itemUnlock[kind]
                (kind == 9) && opt.mai2UnlockChara -> itemUnlock[kind]
                (kind == 10) && opt.mai2UnlockPartners -> itemUnlock[kind]
                else -> emptyList()
            }

            // If no items are found, disable the unlock feature
            if (items.isNullOrEmpty()) return@let

            return page(userId, kind, offset, maxCount, items, "All unlock")
        }

        // Sort so that the pages stay consistent between requests
        val items = repos.userItem.findByUserCardExtIdAndItemKind(userId, kind).sortedBy { it.itemId }
        items.forEach { it.isValid = true }
        return page(userId, kind, offset, maxCount, items, "DB")
    }

    companion object {
        val logger = logger()
        const val MULT = 10000000000L

        /** The client asks for 100 per page, but every page is a round trip, so never go below this */
        const val MIN_PAGE = 1000
    }
}
