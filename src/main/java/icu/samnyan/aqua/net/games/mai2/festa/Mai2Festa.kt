package icu.samnyan.aqua.net.games.mai2.festa

import ext.*
import icu.samnyan.aqua.net.Feature
import icu.samnyan.aqua.net.FeatureSwitches
import icu.samnyan.aqua.net.components.JWT
import icu.samnyan.aqua.net.games.mai2.circle.Mai2CircleEntity
import icu.samnyan.aqua.net.games.mai2.circle.Mai2CircleMemberRepo
import icu.samnyan.aqua.net.games.mai2.circle.Mai2CircleRepo
import icu.samnyan.aqua.sega.maimai2.model.Mai2GameEvent
import icu.samnyan.aqua.sega.maimai2.model.request.Mai2FestaUpdateUpload
import icu.samnyan.aqua.sega.maimai2.model.request.Mai2ResultFestaUpdateUpload
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.bind.annotation.RequestMethod
import org.springframework.web.bind.annotation.RestController
import java.time.Clock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicLong

/**
 * One festa. The event ids and side ids must match the cabinet's festa data (`festa/festaXXXXXX/Festa.xml`):
 * [openEventId] is open while players earn points, [resultEventId] while they see the final result.
 */
@Entity
@Table(name = "mai2_festa")
class Mai2FestaEntity(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @Column(nullable = false, length = 64)
    var name: String = "",
    @Column(name = "open_event_id", nullable = false, unique = true)
    var openEventId: Int = 0,
    @Column(name = "result_event_id", nullable = false, unique = true)
    var resultEventId: Int = 0,
    /** The three side ids, comma separated. */
    @Column(name = "side_ids", nullable = false, length = 64)
    var sideIds: String = "",
    @Column(name = "start_date", nullable = false)
    var startDate: LocalDateTime = LocalDateTime.now(),
    @Column(name = "end_date", nullable = false)
    var endDate: LocalDateTime = LocalDateTime.now(),
    @Column(name = "result_end_date", nullable = false)
    var resultEndDate: LocalDateTime = LocalDateTime.now(),
    /** While on, a cabinet gives rally points by how its side ranks at that place. */
    @Column(name = "rally_period", nullable = false)
    var rallyPeriod: Boolean = false,
    @Column(name = "circle_join_not_allowed", nullable = false)
    var circleJoinNotAllowed: Boolean = false,
) {
    fun sides(): List<Int> = sideIds.split(',').mapNotNull { it.trim().toIntOrNull() }
}

@Entity
@Table(name = "mai2_festa_circle")
class Mai2FestaCircleEntity(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @Column(name = "festa_id", nullable = false)
    var festaId: Long = 0,
    @Column(name = "circle_id", nullable = false)
    var circleId: Long = 0,
    @Column(name = "festa_side_id", nullable = false)
    var festaSideId: Int = 0,
    /** Kept so the result still shows a name after the circle is gone. */
    @Column(name = "circle_name", nullable = false, length = 32)
    var circleName: String = "",
    @Column(nullable = false)
    var point: Long = 0,
    @Column(name = "record_date", nullable = false, length = 19)
    var recordDate: String = "",
)

@Entity
@Table(name = "mai2_festa_user")
class Mai2FestaUserEntity(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @Column(name = "festa_id", nullable = false)
    var festaId: Long = 0,
    @Column(name = "aime_ext_id", nullable = false)
    var aimeExtId: Long = 0,
    /** The circle and side the player last earned points for. */
    @Column(name = "circle_id", nullable = false)
    var circleId: Long = 0,
    @Column(name = "festa_side_id", nullable = false)
    var festaSideId: Int = 0,
    @Column(nullable = false)
    var point: Long = 0,
    /** The day (yyyy-MM-dd) the player last got the daily bonus. */
    @Column(name = "daily_bonus_date", nullable = false, length = 10)
    var dailyBonusDate: String = "",
    @Column(name = "participation_reward_get", nullable = false)
    var participationRewardGet: Boolean = false,
    @Column(name = "received_reward_border", nullable = false)
    var receivedRewardBorder: Int = 0,
    @Column(name = "result_received_reward_border", nullable = false)
    var resultReceivedRewardBorder: Int = 0,
    @Column(name = "result_reward_get", nullable = false)
    var resultRewardGet: Boolean = false,
    /** The play count of the credit whose points were added last, so a resent save is not counted twice. */
    @Column(name = "last_play_count", nullable = false)
    var lastPlayCount: Int = 0,
    @Column(name = "updated_at", nullable = false)
    var updatedAt: LocalDateTime = LocalDateTime.now(),
)

@Entity
@Table(name = "mai2_festa_place")
class Mai2FestaPlaceEntity(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @Column(name = "festa_id", nullable = false)
    var festaId: Long = 0,
    @Column(name = "place_id", nullable = false)
    var placeId: Int = 0,
    @Column(name = "festa_side_id", nullable = false)
    var festaSideId: Int = 0,
    @Column(nullable = false)
    var point: Long = 0,
)

interface Mai2FestaRepo : JpaRepository<Mai2FestaEntity, Long> {
    fun findByOpenEventId(openEventId: Int): Mai2FestaEntity?
    fun findByResultEventId(resultEventId: Int): Mai2FestaEntity?
}

interface Mai2FestaCircleRepo : JpaRepository<Mai2FestaCircleEntity, Long> {
    fun findByFestaId(festaId: Long): List<Mai2FestaCircleEntity>
    fun findByFestaIdAndCircleId(festaId: Long, circleId: Long): Mai2FestaCircleEntity?
}

interface Mai2FestaUserRepo : JpaRepository<Mai2FestaUserEntity, Long> {
    fun findByFestaIdAndAimeExtId(festaId: Long, aimeExtId: Long): Mai2FestaUserEntity?
    fun countByFestaId(festaId: Long): Long
    @Transactional fun deleteByAimeExtId(aimeExtId: Long)
}

interface Mai2FestaPlaceRepo : JpaRepository<Mai2FestaPlaceEntity, Long> {
    fun findByFestaIdAndPlaceId(festaId: Long, placeId: Int): List<Mai2FestaPlaceEntity>
}

data class FestaInput(
    val id: Long = 0,
    val name: String = "",
    val openEventId: Int = 0,
    val resultEventId: Int = 0,
    val sideIds: List<Int> = emptyList(),
    val startDate: String = "",
    val endDate: String = "",
    val resultEndDate: String = "",
    val rallyPeriod: Boolean = false,
    val circleJoinNotAllowed: Boolean = false,
)

object Mai2FestaRules {
    /** Points one credit may add at most. Far above anything the cabinet hands out, it only stops absurd uploads. */
    const val MAX_CREDIT_POINT = 100_000

    /** A credit that started before the festa ended is still counted when it is saved a little later. */
    const val END_GRACE_MINUTES = 30L

    /** Competition ranking: equal points share a rank. */
    fun rank(points: Long, all: Collection<Long>): Int = all.count { it > points } + 1

    /** Each side's share of [totals] in whole percent, adding up to 100 (largest remainder). All 0 when nobody scored. */
    fun percents(totals: Map<Int, Long>): Map<Int, Int> {
        val sum = totals.values.sum()
        if (sum <= 0) return totals.mapValues { 0 }
        val exact = totals.mapValues { it.value * 100.0 / sum }
        val floor = exact.mapValues { it.value.toInt() }.toMutableMap()
        var left = 100 - floor.values.sum()
        exact.entries.sortedByDescending { it.value - it.value.toInt() }.forEach {
            if (left > 0) { floor[it.key] = floor[it.key]!! + 1; left-- }
        }
        return floor
    }
}

@Service
class Mai2FestaService(
    private val festas: Mai2FestaRepo,
    private val festaCircles: Mai2FestaCircleRepo,
    private val festaUsers: Mai2FestaUserRepo,
    private val festaPlaces: Mai2FestaPlaceRepo,
    private val circles: Mai2CircleRepo,
    private val members: Mai2CircleMemberRepo,
    private val features: FeatureSwitches,
    txManager: PlatformTransactionManager,
) {
    companion object {
        private val EVENT_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        private val RECORD_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        private val DAY_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    }

    /** Festa dates are JST, because that is how cabinets read the event list. Replaceable for tests. */
    internal var clock: Clock = Clock.system(JST_ZONE)

    /** Writes are rare (one per festa credit); one lock keeps side assignment and point sums consistent. */
    private val lock = Any()
    private val tx = TransactionTemplate(txManager)

    /** Goes up when a festa is changed, so cached event lists know when they are out of date. */
    val revision = AtomicLong()

    /** The lock is taken outside the transaction: the next writer must not start before this one has committed. */
    private fun <T : Any> exclusively(block: () -> T): T = synchronized(lock) { tx.execute { block() }!! }

    private fun now(): LocalDateTime = LocalDateTime.now(clock)

    fun enabled() = features.enabled(Feature.MAI2_FESTA)

    /** The festa players are earning points in now. */
    fun openFesta(now: LocalDateTime = now()) = festas.findAll()
        .filter { !now.isBefore(it.startDate) && now.isBefore(it.endDate) }.maxByOrNull { it.startDate }

    /** The festa whose final result is shown now. */
    fun resultFesta(now: LocalDateTime = now()) = festas.findAll()
        .filter { !now.isBefore(it.endDate) && now.isBefore(it.resultEndDate) }.maxByOrNull { it.endDate }

    /**
     * The event list sent to cabinets. Festa events are only controlled here: shipped copies of them are dropped, and
     * with the festa switch on every festa's open and result events are added with their own dates.
     */
    fun adjustEvents(events: List<Mai2GameEvent>): List<Mai2GameEvent> {
        val all = festas.findAll()
        if (all.isEmpty()) return events
        val ids = all.flatMap { listOf(it.openEventId.toLong(), it.resultEventId.toLong()) }.toSet()
        val base = events.filter { it.id !in ids }
        if (!enabled()) return base
        fun event(id: Int, start: LocalDateTime, end: LocalDateTime) = Mai2GameEvent().apply {
            this.id = id.toLong(); startDate = start.format(EVENT_FORMAT); endDate = end.format(EVENT_FORMAT)
        }
        return base + all.flatMap { listOf(event(it.openEventId, it.startDate, it.endDate), event(it.resultEventId, it.endDate, it.resultEndDate)) }
    }

    /** Total points of each side of [festa], in the festa's side order. */
    private fun sideTotals(festa: Mai2FestaEntity, rows: List<Mai2FestaCircleEntity>): Map<Int, Long> {
        val sums = rows.groupBy { it.festaSideId }.mapValues { e -> e.value.sumOf { it.point } }
        return festa.sides().associateWith { sums[it] ?: 0L }
    }

    private fun circleRank(row: Mai2FestaCircleEntity, rows: List<Mai2FestaCircleEntity>) =
        Mai2FestaRules.rank(row.point, rows.filter { it.festaSideId == row.festaSideId }.map { it.point })

    /** The side [circle] fights for in [festa]; a circle new to the festa joins the side with the fewest circles. Call inside [exclusively]. */
    private fun circleRow(festa: Mai2FestaEntity, circle: Mai2CircleEntity): Mai2FestaCircleEntity {
        festaCircles.findByFestaIdAndCircleId(festa.id, circle.id)?.let { return it }
        val rows = festaCircles.findByFestaId(festa.id)
        val counts = rows.groupingBy { it.festaSideId }.eachCount()
        val side = festa.sides().minByOrNull { counts[it] ?: 0 } ?: (500 - "Festa has no sides")
        return festaCircles.save(Mai2FestaCircleEntity(festaId = festa.id, circleId = circle.id, festaSideId = side, circleName = circle.circleName))
    }

    private fun currentCircle(extId: Long): Mai2CircleEntity? =
        members.findByAimeExtId(extId)?.let { circles.findById(it.circleId).orElse(null) }

    private fun noUserFesta(eventId: Int) = mapOf(
        "eventId" to eventId, "circleId" to -1, "festaSideId" to -1, "circleTotalFestaPoint" to 0,
        "currentTotalFestaPoint" to 0, "circleRankInFestaSide" to 0, "circleRecordDate" to "",
        "isDailyBonus" to false, "participationRewardGet" to false, "receivedRewardBorder" to 0,
    )

    private val noResultFesta = mapOf(
        "eventId" to 0, "circleId" to -1, "circleName" to "", "festaSideId" to -1, "circleRankInFestaSide" to 0,
        "receivedRewardBorder" to 0, "circleTotalFestaPoint" to 0, "resultRewardGet" to false,
    )

    private val noGameFesta = mapOf(
        "eventId" to 0, "isRallyPeriod" to false, "isCircleJoinNotAllowed" to false,
        "jackingFestaSideId" to 0, "festaSideDataList" to emptyList<Any>(),
    )

    /** GetGameFestaApi: the running festa's sides as seen from [placeId], and the final result of the last one. */
    @Transactional(readOnly = true)
    fun gameFesta(placeId: Int): Map<String, Any> {
        if (!enabled()) return mapOf("gameFestaData" to noGameFesta, "gameResultFestaData" to mapOf("eventId" to 0, "resultFestaSideDataList" to emptyList<Any>()))
        val now = now()

        val game = openFesta(now)?.let { festa ->
            val totals = sideTotals(festa, festaCircles.findByFestaId(festa.id))
            val percent = Mai2FestaRules.percents(totals)
            val place = festaPlaces.findByFestaIdAndPlaceId(festa.id, placeId).associate { it.festaSideId to it.point }
            val placeTotals = festa.sides().associateWith { place[it] ?: 0L }
            val leader = totals.filter { it.value > 0 }.maxByOrNull { it.value }?.key ?: 0
            mapOf(
                "eventId" to festa.openEventId,
                "isRallyPeriod" to festa.rallyPeriod,
                "isCircleJoinNotAllowed" to festa.circleJoinNotAllowed,
                "jackingFestaSideId" to leader,
                "festaSideDataList" to festa.sides().map { side -> mapOf(
                    "festaSideId" to side,
                    "rankInPlace" to Mai2FestaRules.rank(placeTotals[side]!!, placeTotals.values),
                    "advantagePercent" to percent[side]!!,
                ) },
            )
        } ?: noGameFesta

        val result = resultFesta(now)?.let { festa ->
            val totals = sideTotals(festa, festaCircles.findByFestaId(festa.id))
            val percent = Mai2FestaRules.percents(totals)
            mapOf(
                "eventId" to festa.resultEventId,
                "resultFestaSideDataList" to festa.sides().map { side -> mapOf(
                    "festaSideId" to side,
                    "rank" to Mai2FestaRules.rank(totals[side]!!, totals.values),
                    "advantagePercent" to percent[side]!!,
                ) },
            )
        } ?: mapOf("eventId" to 0, "resultFestaSideDataList" to emptyList<Any>())

        return mapOf("gameFestaData" to game, "gameResultFestaData" to result)
    }

    /** GetUserFestaApi. A player takes part through their circle; without a circle they only see the festa. */
    fun userFesta(extId: Long): Map<String, Any> {
        if (!enabled()) return mapOf("userFestaData" to noUserFesta(0), "userResultFestaData" to noResultFesta)
        val now = now()

        val user = openFesta(now)?.let { festa ->
            val circle = currentCircle(extId) ?: return@let noUserFesta(festa.openEventId)
            val row = festaCircles.findByFestaIdAndCircleId(festa.id, circle.id) ?: exclusively { circleRow(festa, circle) }
            val mine = festaUsers.findByFestaIdAndAimeExtId(festa.id, extId)
            mapOf(
                "eventId" to festa.openEventId,
                "circleId" to circle.id,
                "festaSideId" to row.festaSideId,
                "circleTotalFestaPoint" to row.point.toIntClamped(),
                "currentTotalFestaPoint" to (mine?.point ?: 0L).toIntClamped(),
                "circleRankInFestaSide" to circleRank(row, festaCircles.findByFestaId(festa.id)),
                "circleRecordDate" to row.recordDate,
                "isDailyBonus" to (mine?.dailyBonusDate == now.format(DAY_FORMAT)),
                "participationRewardGet" to (mine?.participationRewardGet ?: false),
                "receivedRewardBorder" to (mine?.receivedRewardBorder ?: 0),
            )
        } ?: noUserFesta(0)

        val result = resultFesta(now)?.let { festa ->
            val mine = festaUsers.findByFestaIdAndAimeExtId(festa.id, extId) ?: return@let null
            val rows = festaCircles.findByFestaId(festa.id)
            val row = rows.firstOrNull { it.circleId == mine.circleId } ?: return@let null
            mapOf(
                "eventId" to festa.resultEventId,
                "circleId" to row.circleId,
                "circleName" to row.circleName,
                "festaSideId" to row.festaSideId,
                "circleRankInFestaSide" to circleRank(row, rows),
                "receivedRewardBorder" to mine.resultReceivedRewardBorder,
                "circleTotalFestaPoint" to row.point.toIntClamped(),
                "resultRewardGet" to mine.resultRewardGet,
            )
        } ?: noResultFesta

        return mapOf("userFestaData" to user, "userResultFestaData" to result)
    }

    /** The festa part of UpsertUserAll. [playCount] tells credits apart, [placeId] is where the credit was played. */
    fun applyUpload(extId: Long, update: Mai2FestaUpdateUpload?, result: Mai2ResultFestaUpdateUpload?, playCount: Int, placeId: Int) {
        if (!enabled()) return
        val now = now()

        // One transaction for everything: if a part fails, a resent save must not find half of the points added.
        exclusively {
            if (update != null && update.eventId > 0) applyPoints(extId, update, playCount, placeId, now)
            if (result != null && result.eventId > 0) applyResult(extId, result, now)
        }
    }

    private fun applyPoints(extId: Long, update: Mai2FestaUpdateUpload, playCount: Int, placeId: Int, now: LocalDateTime) {
        val festa = festas.findByOpenEventId(update.eventId) ?: return
        if (now.isBefore(festa.startDate) || now.isAfter(festa.endDate.plusMinutes(Mai2FestaRules.END_GRACE_MINUTES))) return
        val circle = currentCircle(extId) ?: return
        val row = circleRow(festa, circle)
        val mine = festaUsers.findByFestaIdAndAimeExtId(festa.id, extId)
            ?: Mai2FestaUserEntity(festaId = festa.id, aimeExtId = extId)
        val fresh = mine.id == 0L || mine.lastPlayCount != playCount
        val add = update.festaPoint.coerceIn(0, Mai2FestaRules.MAX_CREDIT_POINT).toLong()
        if (fresh && add > 0) {
            mine.point += add
            row.point += add
            row.recordDate = now.format(RECORD_FORMAT)
            if (placeId > 0) {
                val place = festaPlaces.findByFestaIdAndPlaceId(festa.id, placeId).firstOrNull { it.festaSideId == row.festaSideId }
                    ?: Mai2FestaPlaceEntity(festaId = festa.id, placeId = placeId, festaSideId = row.festaSideId)
                place.point += add
                festaPlaces.save(place)
            }
        }
        mine.lastPlayCount = playCount
        mine.circleId = circle.id
        mine.festaSideId = row.festaSideId
        if (update.dailyBonusPoint > 0) mine.dailyBonusDate = now.format(DAY_FORMAT)
        if (update.participationRewardGet) mine.participationRewardGet = true
        mine.receivedRewardBorder = maxOf(mine.receivedRewardBorder, update.receivedRewardBorder)
        mine.updatedAt = now
        row.circleName = circle.circleName
        festaCircles.save(row)
        festaUsers.save(mine)
    }

    private fun applyResult(extId: Long, result: Mai2ResultFestaUpdateUpload, now: LocalDateTime) {
        val festa = festas.findByResultEventId(result.eventId) ?: return
        val mine = festaUsers.findByFestaIdAndAimeExtId(festa.id, extId) ?: return
        if (result.resultRewardGet) mine.resultRewardGet = true
        mine.resultReceivedRewardBorder = maxOf(mine.resultReceivedRewardBorder, result.receivedRewardBorder)
        mine.updatedAt = now
        festaUsers.save(mine)
    }

    // ---- Admin ----

    private fun parse(value: String, label: String): LocalDateTime =
        try { LocalDateTime.parse(value.trim().take(19), EVENT_FORMAT) } catch (_: Exception) { 400 - "${label}格式应为 yyyy-MM-dd HH:mm:ss" }

    private fun status(f: Mai2FestaEntity, now: LocalDateTime) = when {
        now.isBefore(f.startDate) -> "upcoming"
        now.isBefore(f.endDate) -> "open"
        now.isBefore(f.resultEndDate) -> "result"
        else -> "ended"
    }

    fun view(f: Mai2FestaEntity, now: LocalDateTime = now()): Map<String, Any> {
        val rows = festaCircles.findByFestaId(f.id)
        val totals = sideTotals(f, rows)
        val percent = Mai2FestaRules.percents(totals)
        return mapOf(
            "id" to f.id, "name" to f.name, "openEventId" to f.openEventId, "resultEventId" to f.resultEventId,
            "sideIds" to f.sides(), "startDate" to f.startDate.format(EVENT_FORMAT), "endDate" to f.endDate.format(EVENT_FORMAT),
            "resultEndDate" to f.resultEndDate.format(EVENT_FORMAT), "rallyPeriod" to f.rallyPeriod,
            "circleJoinNotAllowed" to f.circleJoinNotAllowed, "status" to status(f, now),
            "circleCount" to rows.size, "playerCount" to festaUsers.countByFestaId(f.id),
            "sides" to f.sides().map { side -> mapOf(
                "sideId" to side, "point" to totals[side]!!, "percent" to percent[side]!!,
                "rank" to Mai2FestaRules.rank(totals[side]!!, totals.values),
                "circleCount" to rows.count { it.festaSideId == side },
            ) },
        )
    }

    fun list(): List<Map<String, Any>> {
        val now = now()
        return festas.findAll().sortedByDescending { it.startDate }.map { view(it, now) }
    }

    fun save(input: FestaInput): Map<String, Any> = exclusively {
        val name = input.name.trim()
        if (name.isEmpty() || name.length > 64) 400 - "名称不能为空，且不超过 64 个字"
        if (input.openEventId <= 0 || input.resultEventId <= 0) 400 - "开放活动 ID 和结算活动 ID 必须是正整数"
        if (input.openEventId == input.resultEventId) 400 - "开放活动 ID 和结算活动 ID 不能相同"
        val sides = input.sideIds
        if (sides.size != 3 || sides.toSet().size != 3 || sides.any { it <= 0 }) 400 - "需要填写 3 个不同的阵营 ID"
        val start = parse(input.startDate, "开始时间")
        val end = parse(input.endDate, "结束时间")
        val resultEnd = parse(input.resultEndDate, "结算结束时间")
        if (!start.isBefore(end)) 400 - "结束时间必须晚于开始时间"
        if (!end.isBefore(resultEnd)) 400 - "结算结束时间必须晚于结束时间"

        val others = festas.findAll().filter { it.id != input.id }
        val usedIds = others.flatMap { listOf(it.openEventId, it.resultEventId) }.toSet()
        if (input.openEventId in usedIds || input.resultEventId in usedIds) 400 - "活动 ID 已被另一个 Festa 使用"
        // Two festas running or showing results at once would fight over the cabinet's single festa slot.
        if (others.any { start.isBefore(it.resultEndDate) && it.startDate.isBefore(resultEnd) }) 400 - "时间与另一个 Festa 重叠（含结算期）"

        val festa = if (input.id > 0) festas.findById(input.id).orElse(null) ?: (404 - "Festa 不存在") else Mai2FestaEntity()
        if (festa.id > 0 && festa.sides() != sides && festaCircles.findByFestaId(festa.id).isNotEmpty())
            400 - "已有圈子加入阵营，不能再修改阵营 ID"
        festa.apply {
            this.name = name; openEventId = input.openEventId; resultEventId = input.resultEventId
            sideIds = sides.joinToString(","); startDate = start; endDate = end; resultEndDate = resultEnd
            rallyPeriod = input.rallyPeriod; circleJoinNotAllowed = input.circleJoinNotAllowed
        }
        view(festas.save(festa))
    }.also { revision.incrementAndGet() }

    fun delete(id: Long) = exclusively {
        val festa = festas.findById(id).orElse(null) ?: (404 - "Festa 不存在")
        festas.delete(festa)
    }.also { revision.incrementAndGet() }

    /** True while a running festa keeps players from joining circles. */
    fun circleJoinBlocked() = enabled() && openFesta()?.circleJoinNotAllowed == true

    /** Circles of a festa with their side, points and rank in the side. */
    fun circles(festaId: Long): List<Map<String, Any>> {
        val festa = festas.findById(festaId).orElse(null) ?: (404 - "Festa 不存在")
        val rows = festaCircles.findByFestaId(festa.id)
        return rows.sortedByDescending { it.point }.map { row -> mapOf(
            "circleId" to row.circleId, "circleName" to row.circleName, "sideId" to row.festaSideId,
            "point" to row.point, "rank" to circleRank(row, rows), "recordDate" to row.recordDate,
        ) }
    }

    /** Moves a circle to another side. Points it already earned move with it. */
    fun setCircleSide(festaId: Long, circleId: Long, sideId: Int) = exclusively {
        val festa = festas.findById(festaId).orElse(null) ?: (404 - "Festa 不存在")
        if (sideId !in festa.sides()) 400 - "阵营不属于这个 Festa"
        val row = festaCircles.findByFestaIdAndCircleId(festa.id, circleId) ?: run {
            val circle = circles.findById(circleId).orElse(null) ?: (404 - "圈子不存在")
            Mai2FestaCircleEntity(festaId = festa.id, circleId = circle.id, circleName = circle.circleName)
        }
        row.festaSideId = sideId
        festaCircles.save(row)
        // Places keep the points where they were earned; only the circle's own side changes.
    }

    private fun Long.toIntClamped() = coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
}

@RestController
@API("/api/v2/admin/mai2-festa")
class Mai2FestaAdminApi(private val jwt: JWT, private val service: Mai2FestaService) {
    private fun admin(token: Str) = jwt.auth(token).also { if (!it.isAdmin) 403 - "Admin permission required" }

    @API("/list")
    @Doc("All festas with their side standings.", "Festa")
    fun list(@RP token: Str): List<Map<String, Any>> { admin(token); return service.list() }

    @API(value = ["/save"], method = [RequestMethod.POST])
    @Doc("Create or update a festa.", "Festa")
    fun save(@RP token: Str, @RB festa: FestaInput): Map<String, Any> { admin(token); return service.save(festa) }

    @API(value = ["/delete"], method = [RequestMethod.POST])
    @Doc("Delete a festa and everything players earned in it.", "Festa")
    fun delete(@RP token: Str, @RP id: Long): Map<String, Boolean> { admin(token); service.delete(id); return mapOf("success" to true) }

    @API("/circles")
    @Doc("Circles taking part in a festa.", "Festa")
    fun circles(@RP token: Str, @RP id: Long): List<Map<String, Any>> { admin(token); return service.circles(id) }

    @API(value = ["/circle-side"], method = [RequestMethod.POST])
    @Doc("Move a circle to another side of a festa.", "Festa")
    fun circleSide(@RP token: Str, @RP id: Long, @RP circleId: Long, @RP sideId: Int): Map<String, Boolean> {
        admin(token); service.setCircleSide(id, circleId, sideId); return mapOf("success" to true)
    }
}
