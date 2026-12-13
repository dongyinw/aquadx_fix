package icu.samnyan.aqua.sega.maimai2

import ext.*
import icu.samnyan.aqua.net.components.JWT
import icu.samnyan.aqua.sega.general.dao.PropertyEntryRepository
import icu.samnyan.aqua.sega.general.model.PropertyEntry
import icu.samnyan.aqua.sega.maimai2.model.Mai2GameEvent
import icu.samnyan.aqua.sega.util.BasicMapper
import icu.samnyan.aqua.sega.util.GameDataService
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.RequestMethod
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicLong

data class Mai2EventOverride(
    val id: Long = 0,
    val type: Int = 0,
    val startDate: String = "",
    val endDate: String = "",
    val enabled: Boolean = true,
    val deleted: Boolean = false,
)

/**
 * One row of the admin list. [custom] events were added by an admin; the others ship with the game data.
 * [status] is active / upcoming / ended / permanent (shipped with no dates) / disabled.
 */
data class Mai2EventView(
    val id: Long,
    val type: Int,
    val startDate: String,
    val endDate: String,
    val enabled: Boolean,
    val custom: Boolean,
    val status: String,
)

@Service
class Mai2EventManagement(val properties: PropertyEntryRepository, val mapper: BasicMapper, val gameData: GameDataService) {
    private val key = "maimai2_event_overrides"
    private val dateFormat = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")
    private val extraBuiltinId = 261016011L

    /** Goes up with every change, so cached event lists know when they are out of date. */
    val revision = AtomicLong()

    fun overrides(): List<Mai2EventOverride> = properties.findByPropertyKey(key)?.let {
        mapper.read<List<Mai2EventOverride>>(it.propertyValue)
    } ?: emptyList()

    fun customEvents(): List<Mai2EventOverride> = overrides().filterNot { it.deleted }.sortedByDescending { it.id }

    fun events(): List<Mai2GameEvent> {
        val base = gameData.mai2Events.associateBy { it.id }.toMutableMap()
        base.putIfAbsent(261016011, Mai2GameEvent().apply {
            id = 261016011; startDate = "2026-11-04 04:00:00"; endDate = "2026-12-01 04:00:00"
        })
        overrides().forEach { entry ->
            if (!entry.enabled || entry.deleted) base.remove(entry.id)
            else base[entry.id] = Mai2GameEvent().apply {
                id = entry.id; type = entry.type; startDate = entry.startDate; endDate = entry.endDate
            }
        }
        return base.values.toList()
    }

    fun managedEvents(): List<Mai2EventOverride> {
        val entries = events().map { Mai2EventOverride(it.id, it.type, it.startDate ?: "", it.endDate ?: "") }.associateBy { it.id }.toMutableMap()
        overrides().forEach { if (!it.deleted) entries[it.id] = it }
        return entries.values.sortedByDescending { it.id }
    }

    private fun builtinIds() = gameData.mai2Events.map { it.id }.toSet() + extraBuiltinId

    /** Every event the game can receive, built-in and custom, disabled ones included. Cabinets read event dates as JST. */
    fun overview(now: LocalDateTime = jstNow()): List<Mai2EventView> {
        val builtin = builtinIds()
        val current = now.format(dateFormat)
        return managedEvents().map { e ->
            // Shipped events without their own dates carry the 2019..2029 placeholder window.
            val permanent = e.id in builtin && e.startDate.startsWith("2019-01-01") && e.endDate.startsWith("2029-01-01")
            val status = when {
                !e.enabled -> "disabled"
                permanent -> "permanent"
                current < e.startDate.take(19) -> "upcoming"
                current > e.endDate.take(19) -> "ended"
                else -> "active"
            }
            Mai2EventView(e.id, e.type, e.startDate.take(19), e.endDate.take(19), e.enabled, e.id !in builtin, status)
        }
    }

    /** Switch an event on or off without touching its dates. Shipped events are switched off with an override. */
    @Synchronized
    fun setEnabled(id: Long, enabled: Boolean) {
        val current = managedEvents().find { it.id == id } ?: (404 - "活动不存在")
        val existing = properties.findByPropertyKey(key) ?: PropertyEntry(key, "[]")
        val entries = mapper.read<List<Mai2EventOverride>>(existing.propertyValue).filterNot { it.id == id } +
            current.copy(enabled = enabled, deleted = false)
        existing.propertyValue = mapper.write(entries)
        properties.saveAndFlush(existing)
        revision.incrementAndGet()
    }

    @Synchronized
    fun save(entry: Mai2EventOverride) {
        if (entry.deleted) 400 - "请通过删除接口删除活动"
        if (entry.id <= 0 || entry.id > Int.MAX_VALUE || entry.type < 0) 400 - "无效的活动 ID 或类型"
        val start = try { LocalDateTime.parse(entry.startDate, dateFormat) } catch (_: Exception) { 400 - "开始时间格式应为 yyyy-MM-dd HH:mm:ss" }
        val end = try { LocalDateTime.parse(entry.endDate, dateFormat) } catch (_: Exception) { 400 - "结束时间格式应为 yyyy-MM-dd HH:mm:ss" }
        if (!start.isBefore(end)) 400 - "结束时间必须晚于开始时间"
        val existing = properties.findByPropertyKey(key) ?: PropertyEntry(key, "[]")
        val entries = mapper.read<List<Mai2EventOverride>>(existing.propertyValue).filterNot { it.id == entry.id } + entry
        existing.propertyValue = mapper.write(entries)
        properties.saveAndFlush(existing)
        revision.incrementAndGet()
    }

    @Synchronized
    fun delete(id: Long) {
        val current = managedEvents().find { it.id == id } ?: (404 - "活动不存在")
        val existing = properties.findByPropertyKey(key) ?: PropertyEntry(key, "[]")
        val entries = mapper.read<List<Mai2EventOverride>>(existing.propertyValue).filterNot { it.id == id } + current.copy(enabled = false, deleted = true)
        existing.propertyValue = mapper.write(entries)
        properties.saveAndFlush(existing)
        revision.incrementAndGet()
    }
}

/** The finished GetGameEvent answer. [Key] holds everything the answer depends on, so a change of any of it rebuilds the list. */
class Mai2EventCache {
    data class Key(val eventRevision: Long, val festaRevision: Long, val festaEnabled: Boolean)

    @Volatile private var cached: Pair<Key, String>? = null

    fun get(key: Key, build: () -> String): String =
        cached?.takeIf { it.first == key }?.second ?: build().also { cached = key to it }
}

@RestController
@API("/api/v2/game/mai2/event")
class Mai2EventAdminApi(val jwt: JWT, val events: Mai2EventManagement) {
    private fun admin(token: Str) = jwt.auth(token).also { if (!it.isAdmin) 403 - "Admin permission required" }

    @API("admin/list")
    fun list(@RP token: Str): List<Mai2EventOverride> { admin(token); return events.customEvents() }

    @API("admin/overview")
    fun overview(@RP token: Str): List<Mai2EventView> { admin(token); return events.overview() }

    @API(value = ["admin/toggle"], method = [RequestMethod.POST])
    fun toggle(@RP token: Str, @RP id: Long, @RP enabled: Boolean): Map<String, Boolean> {
        admin(token); events.setEnabled(id, enabled); return mapOf("success" to true)
    }

    @API(value = ["admin/save"], method = [RequestMethod.POST])
    fun save(@RP token: Str, @RB event: Mai2EventOverride): Map<String, Boolean> {
        admin(token); events.save(event); return mapOf("success" to true)
    }

    @API(value = ["admin/delete"], method = [RequestMethod.POST])
    fun delete(@RP token: Str, @RP id: Long): Map<String, Boolean> {
        admin(token); events.delete(id); return mapOf("success" to true)
    }
}
