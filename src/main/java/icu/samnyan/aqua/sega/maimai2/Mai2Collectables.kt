package icu.samnyan.aqua.sega.maimai2

import ext.minus
import icu.samnyan.aqua.net.games.mai2.Maimai2
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2ItemKind
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserCharacter
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserDetail
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserItem
import icu.samnyan.aqua.sega.util.GameDataService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.io.File
import java.text.Normalizer

/** Something a player can be given. [amount] only matters for tickets; everything else is owned or not. */
data class Mai2Grant(val kind: Int = 0, val id: Int = 0, val amount: Int = 1) {
    companion object {
        const val MAX_ITEMS = 50
        const val MAX_AMOUNT = 1_000_000

        /** Checks what an admin entered and brings it into its stored form: each item once, one of everything but tickets. */
        fun clean(items: List<Mai2Grant>): List<Mai2Grant> {
            if (items.isEmpty()) 400 - "请至少选择一个收藏品"
            items.forEach {
                if (Mai2ItemKind.ALL[it.kind] == null) 400 - "未知的物品类型：${it.kind}"
                if (it.id < 0) 400 - "物品 ID 不能为负数"
                if (it.amount !in 1..MAX_AMOUNT) 400 - "数量必须在 1 到 $MAX_AMOUNT 之间"
            }
            val merged = items.groupBy { it.kind to it.id }.map { (key, same) ->
                val amount = if (key.first == Mai2ItemKind.ticket.id) same.sumOf { it.amount.toLong() }.coerceAtMost(MAX_AMOUNT.toLong()).toInt() else 1
                Mai2Grant(key.first, key.second, amount)
            }
            if (merged.size > MAX_ITEMS) 400 - "一次最多 $MAX_ITEMS 个物品"
            return merged
        }

        fun encode(items: List<Mai2Grant>) = items.joinToString(",") { "${it.kind}:${it.id}:${it.amount}" }
        fun decode(text: String) = text.split(',').filter { it.isNotBlank() }.map { part ->
            part.split(':').map { it.toInt() }.let { (kind, id, amount) -> Mai2Grant(kind, id, amount) }
        }
    }
}

/** Whether [grant] was new for the player, or something they already had. */
data class Mai2GrantResult(val grant: Mai2Grant, val alreadyOwned: Boolean)

data class Mai2Collectable(val kind: Int, val id: Int, val name: String, val genre: String = "", val version: String = "", val condition: String = "") {
    val searchName = Mai2CollectableList.fold(name)
    val searchText = Mai2CollectableList.fold("$name $genre $version $condition")
}

object Mai2CollectableList {
    /** Section names of the list file. Photo frames are not in here: the game has no way to own one. */
    private val SECTIONS = mapOf(
        "Title" to Mai2ItemKind.title, "Icon" to Mai2ItemKind.icon, "Plate" to Mai2ItemKind.plate,
        "Frame" to Mai2ItemKind.frame, "Partner" to Mai2ItemKind.partner, "Chara" to Mai2ItemKind.chara,
    )
    private val SECTION = Regex("""^=+ \[\d+] .*\((\w+)\)""")

    /** Upper/lower case and full/half width do not matter in a search. */
    fun fold(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase()

    /** Reads the tab-separated list: sections with a title line, a line with the column names and one item per line. */
    fun parse(lines: Sequence<String>): List<Mai2Collectable> {
        val result = mutableListOf<Mai2Collectable>()
        var kind: Mai2ItemKind? = null
        var columns: Map<String, Int> = emptyMap()
        for (line in lines) {
            SECTION.find(line)?.let { kind = SECTIONS[it.groupValues[1]]; columns = emptyMap() }
            val cells = line.trimEnd('\r').split('\t')
            if (cells[0] == "ID") columns = cells.withIndex().associate { (i, name) -> name to i }
            val id = cells[0].toIntOrNull()
            val current = kind
            if (id == null || current == null || columns.isEmpty()) continue
            fun cell(name: String) = columns[name]?.let(cells::getOrNull).orEmpty()
            result += Mai2Collectable(current.id, id, cell("名称"), cell("分类"), cell("版本"), cell("获取条件"))
        }
        return result
    }
}

/** Knows the names of the game's collectables and puts them into a player's save. */
@Service
class Mai2Collectables(private val maimai2: Maimai2, private val repos: Mai2Repos) {
    private val log = LoggerFactory.getLogger(Mai2Collectables::class.java)

    private val listed: List<Mai2Collectable> by lazy {
        val name = "data/game/maimai2/collectables.txt"
        val stream = File(name).takeIf { it.exists() }?.inputStream() ?: javaClass.getResourceAsStream("/$name")
        val items = stream?.bufferedReader()?.useLines { Mai2CollectableList.parse(it) }.orEmpty()
        if (items.isEmpty()) log.warn("The list of maimai collectables is missing or empty")
        val tickets = GameDataService.load<Map<String, Any?>>("maimai2", "game_ticket.json")
            .map { Mai2Collectable(Mai2ItemKind.ticket.id, (it["id"] as Number).toInt(), it["name"].toString()) }.filter { it.id != 0 }
        items + tickets
    }
    private val byKey by lazy { listed.associateBy { it.kind to it.id } }

    private fun isSong(kind: Int) = kind in Mai2ItemKind.musicUnlock.id..Mai2ItemKind.musicStrongUnlock.id

    fun name(kind: Int, id: Int): String? =
        if (isSong(kind)) maimai2.musicMapping[id]?.name else byKey[kind to id]?.name

    /** Items of [kind] that match every word of [query], or have it as their id. Best matches first. */
    fun search(kind: Int, query: String): List<Mai2Collectable> {
        val all = if (isSong(kind)) maimai2.musicMapping.map { (id, song) -> Mai2Collectable(kind, id, song.name.orEmpty()) }
            else listed.filter { it.kind == kind }
        val words = Mai2CollectableList.fold(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return all
        val id = words.singleOrNull()?.toIntOrNull()
        return all.filter { item -> item.id == id || words.all { it in item.searchText } }
            .sortedBy { item -> if (item.id == id) 0 else if (words.all { it in item.searchName }) 1 else 2 }
    }

    /** Gives [items] to the player. Must run in a transaction, see [icu.samnyan.aqua.sega.general.PlayerTx]. */
    fun grant(profile: Mai2UserDetail, items: List<Mai2Grant>): List<Mai2GrantResult> = items.map { Mai2GrantResult(it, !add(profile, it)) }

    /** Returns false if the player already had it. */
    private fun add(profile: Mai2UserDetail, grant: Mai2Grant): Boolean {
        // The cabinet reads travel partners from their own table, not from the items.
        if (grant.kind == Mai2ItemKind.chara.id) {
            if (repos.userCharacter.findByUserAndCharacterIdIn(profile, listOf(grant.id)).isNotEmpty()) return false
            repos.userCharacter.save(Mai2UserCharacter().apply { user = profile; characterId = grant.id; level = 1 })
            return true
        }
        val existing = repos.userItem.findByUserAndItemKindAndItemId(profile, grant.kind, grant.id)
        val item = existing ?: Mai2UserItem().apply { user = profile; itemKind = grant.kind; itemId = grant.id }
        val ticket = grant.kind == Mai2ItemKind.ticket.id
        item.stock = if (ticket) (item.stock.toLong() + grant.amount).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else item.stock.coerceAtLeast(1)
        item.isValid = true
        repos.userItem.save(item)
        return ticket || existing == null
    }
}
