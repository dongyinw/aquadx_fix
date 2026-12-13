package test

import ext.jsonMap
import ext.toJson
import icu.samnyan.aqua.net.db.AquaGameOptions
import icu.samnyan.aqua.net.db.AquaNetUser
import icu.samnyan.aqua.net.games.GenericItemMeta
import icu.samnyan.aqua.net.games.GenericMusicMeta
import icu.samnyan.aqua.net.games.GenericNoteMeta
import icu.samnyan.aqua.net.games.mai2.Maimai2
import icu.samnyan.aqua.sega.general.dao.CardRepository
import icu.samnyan.aqua.sega.general.model.Card
import icu.samnyan.aqua.sega.maimai2.handler.GetUserItemHandler
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.sega.maimai2.model.Mai2UserItemRepo
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserItem
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

private fun song(levels: Int) = GenericMusicMeta("S", "1", List(levels) { GenericNoteMeta(8.0) })

class Mai2UnlockItemTest : StringSpec({
    val options = AquaGameOptions(mai2UnlockMusic = true, mai2UnlockCollectables = true, mai2UnlockTickets = true)
    val cards = mock(CardRepository::class.java)
    `when`(cards.findByExtId(1)).thenReturn(Card(extId = 1, aquaUser = AquaNetUser(gameOptions = options)))
    val owned = mock(Mai2UserItemRepo::class.java)
    val repos = mock(Mai2Repos::class.java)
    `when`(repos.userItem).thenReturn(owned)
    val meta = mock(Maimai2::class.java)
    `when`(meta.musicMapping).thenReturn(mapOf(1 to song(4), 2 to song(5), 20001 to song(4), 100001 to song(1)))
    `when`(meta.itemMapping).thenReturn(mapOf(
        "title" to (1..4500).associate { "$it" to GenericItemMeta() },
        "icon" to (1..2000).associate { "$it" to GenericItemMeta() },
        "ticket" to listOf(6, 40001).associate { "$it" to GenericItemMeta() },
    ))
    val handler = GetUserItemHandler(repos, meta, cards)

    fun page(next: Long) = handler.handle(mapOf("userId" to 1L, "nextIndex" to next, "maxCount" to 100)).let { if (it is String) it else it.toJson() }.jsonMap()
    @Suppress("UNCHECKED_CAST") fun items(page: Map<String, Any?>) = page["userItemList"] as List<Map<String, Any?>>
    fun number(page: Map<String, Any?>) = (page["nextIndex"] as Number).toLong()
    fun ids(kind: Int) = items(page(kind * GetUserItemHandler.MULT)).map { it["itemId"] }

    "a long list comes in pages that together hold every item once" {
        val seen = mutableListOf<Any?>()
        var next = 2 * GetUserItemHandler.MULT
        var pages = 0
        do {
            val p = page(next)
            p["itemKind"] shouldBe 2
            seen.addAll(items(p).map { it["itemId"] })
            next = number(p)
            pages++
        } while (next != 0L)
        pages shouldBe 3
        seen shouldBe (1..4500).toList()
    }

    "a list that fits stays in one piece" {
        page(3 * GetUserItemHandler.MULT).let { items(it).size shouldBe 2000; number(it) shouldBe 0L }
    }

    "each music list only holds songs that have such a chart" {
        ids(5) shouldBe listOf(1, 2, 20001, 100001)
        ids(6) shouldBe listOf(1, 2, 20001)
        ids(7) shouldBe listOf(2)
        ids(8) shouldBe listOf(20001)
    }

    "new music metadata is noticed" {
        `when`(meta.musicMapping).thenReturn(mapOf(3 to song(5)))
        ids(5) shouldBe listOf(3)
    }

    "owned tickets keep their number next to the unlocked ones" {
        `when`(owned.findByUserCardExtIdAndItemKind(1, 12)).thenReturn(listOf(
            Mai2UserItem().apply { itemKind = 12; itemId = 40001; stock = 7 }, Mai2UserItem().apply { itemKind = 12; itemId = 6; stock = 0 },
        ))
        items(page(12 * GetUserItemHandler.MULT)).associate { it["itemId"] to it["stock"] } shouldBe mapOf(6 to 1, 40001 to 7)
    }
})
