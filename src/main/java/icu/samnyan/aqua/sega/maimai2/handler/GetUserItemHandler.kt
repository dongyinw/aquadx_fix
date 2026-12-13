package icu.samnyan.aqua.sega.maimai2.handler

import ext.logger
import ext.toJson
import icu.samnyan.aqua.net.games.GenericMusicMeta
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
    /** The answer for one kind of unlocked items: the full list, and the same list cut into ready-made JSON pages. */
    private class Unlock(val items: List<Map<String, Any>>) {
        val pages: List<String> = items.chunked(PAGE_SIZE).map { it.toJson() }
    }

    private fun unlock(kind: Int, ids: Iterable<Int>) = Unlock(ids.map { item(kind, it, 1) })

    private fun item(kind: Int, id: Int, stock: Int) = mapOf("itemKind" to kind, "itemId" to id, "stock" to stock, "isValid" to true)

    private fun buildMusicUnlock(music: Map<Int, GenericMusicMeta>): Map<Int, Unlock> {
        fun withChart(level: Int) = music.filter { (id, meta) -> id < UTAGE_MIN_ID && meta.notes.getOrNull(level)?.lv != null }.keys
        return mapOf(
            // Utage songs stay in: the cabinet looks locked ones up in this list too.
            5 to unlock(5, music.keys),
            6 to unlock(6, withChart(3)),
            7 to unlock(7, withChart(4)),
            // The cabinet only asks this list about the "Strong" songs, which have ids 20000 to 29999.
            8 to unlock(8, music.keys.filter { it in 20000..29999 }),
        )
    }

    /** Built again when the music metadata was replaced by a newer download. */
    @Volatile private var musicUnlockCache = maimai2.musicMapping.let { it to buildMusicUnlock(it) }

    private fun musicUnlock(): Map<Int, Unlock> {
        val music = maimai2.musicMapping
        musicUnlockCache.takeIf { it.first === music }?.let { return it.second }
        return buildMusicUnlock(music).also { musicUnlockCache = music to it }
    }

    private val itemUnlock = Mai2ItemKind.ALL.filter { it.key in 1..3 || it.key in 9..12 }.mapValues { (kind, kindEnum) ->
        unlock(kind, maimai2.itemMapping[kindEnum.name]?.keys?.mapNotNull { it.toIntOrNull() } ?: emptyList())
    }

    init {
        if (musicUnlock().getValue(5).items.isEmpty()) logger.warn("Mai2 music info is empty")
        if (itemUnlock.getValue(1).items.isEmpty()) logger.warn("Mai2 item info is empty")
    }

    override fun handle(request: Map<String, Any>): Any {
        val userId = (request["userId"] as Number).toLong()
        val nextIndexVal = (request["nextIndex"] as Number).toLong()

        // The cabinet starts at kind * MULT and then sends back whatever nextIndex it got, until that is 0.
        val kind = (nextIndexVal / MULT).toInt()
        val offset = nextIndexVal % MULT
        val kindType = Mai2ItemKind.ALL[kind]?.name

        // Aqua Net game unlock feature
        cardRepo.findByExtId(userId)?.aquaUser?.gameOptions?.let { opt ->
            val unlock = when {
                (kind in 5..8) && opt.mai2UnlockMusic -> musicUnlock().getValue(kind)
                (kind in 1..3 || kind == 11) && opt.mai2UnlockCollectables -> itemUnlock[kind]
                (kind == 12) && opt.mai2UnlockTickets -> itemUnlock[kind]
                (kind == 9) && opt.mai2UnlockChara -> itemUnlock[kind]
                (kind == 10) && opt.mai2UnlockPartners -> itemUnlock[kind]
                else -> null
            }

            // If no items are found, disable the unlock feature
            if (unlock == null || unlock.items.isEmpty()) return@let

            // Tickets are used up, so the ones the player really has (e.g. from a Magical Pass) keep their count.
            if (kind == Mai2ItemKind.ticket.id) {
                val owned = repos.userItem.findByUserCardExtIdAndItemKind(userId, kind).filter { it.stock > 0 }
                    .associate { it.itemId to item(kind, it.itemId, it.stock) }
                return response(userId, kind, (unlock.items.associateBy { it["itemId"] as Int } + owned).values)
            }

            val page = (offset / PAGE_SIZE).toInt()
            val next = if (page + 1 < unlock.pages.size) kind * MULT + (page + 1) * PAGE_SIZE else 0L
            logger.info("Response: ${unlock.items.size} $kindType items, page ${page + 1}/${unlock.pages.size} - All unlock")
            return """{"userId":$userId,"nextIndex":$next,"itemKind":$kind,"userItemList":${unlock.pages.getOrElse(page) { "[]" }}}"""
        }

        return response(userId, kind, repos.userItem.findByUserCardExtIdAndItemKind(userId, kind).apply {
            forEach { it.isValid = true }
            logger.info("Response: $size $kindType items - DB")
        })
    }

    private fun response(userId: Long, kind: Int, items: Collection<Any>) = mapOf(
        "userId" to userId,
        "nextIndex" to 0,
        "itemKind" to kind,
        "userItemList" to items
    )

    companion object {
        val logger = logger()
        const val MULT = 10000000000L
        private const val UTAGE_MIN_ID = 100_000

        /**
         * Unlocked lists longer than this are sent in pages, because the game freezes while it parses a huge answer.
         * Every page costs a round trip during login, so this is large on purpose and shorter lists stay in one piece.
         */
        const val PAGE_SIZE = 2000
    }
}
