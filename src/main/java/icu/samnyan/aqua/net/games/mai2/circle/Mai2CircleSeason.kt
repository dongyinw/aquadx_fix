package icu.samnyan.aqua.net.games.mai2.circle

import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.random.Random

@Entity
@Table(name = "mai2_circle_result")
class Mai2CircleResultEntity(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @Column(name = "circle_id", nullable = false)
    var circleId: Long = 0,
    @Column(name = "aggr_date", nullable = false, length = 19)
    var aggrDate: String = "",
    @Column(name = "total_point", nullable = false)
    var totalPoint: Int = 0,
    @Column(name = "circle_rank", nullable = false)
    var circleRank: Int = 0,
    @Column(name = "circle_class", nullable = false)
    var circleClass: Int = 0,
)

@Entity
@Table(name = "mai2_circle_challenge")
class Mai2CircleChallengeEntity(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @Column(name = "circle_id", nullable = false)
    var circleId: Long = 0,
    @Column(name = "update_date", nullable = false, length = 19)
    var updateDate: String = "",
    @Column(name = "music_id", nullable = false)
    var musicId: Int = 0,
    @Column(name = "reward_status", nullable = false)
    var rewardStatus: Boolean = false,
)

interface Mai2CircleResultRepo : JpaRepository<Mai2CircleResultEntity, Long> {
    fun findByCircleIdAndAggrDate(circleId: Long, aggrDate: String): Mai2CircleResultEntity?
}

interface Mai2CircleChallengeRepo : JpaRepository<Mai2CircleChallengeEntity, Long> {
    fun findByCircleId(circleId: Long): Mai2CircleChallengeEntity?
    /** Only the date, which unlike the entity is always read from the database again. */
    @Query("select c.updateDate from Mai2CircleChallengeEntity c where c.circleId = :circleId")
    fun findUpdateDate(@Param("circleId") circleId: Long): String?
}

/**
 * The rules of circle classes, monthly settlement, the circle challenge and the map bonus. The cabinet only displays
 * what the server says, so these are the server's rules; the class table (points and percentages) is the one the
 * cabinet itself ships (`CircleClassIDEnum`).
 */
object Mai2CircleRules {
    const val WHITE = 0
    const val GREEN = 1
    const val YELLOW = 2
    const val RED = 3
    const val VIOLET = 4
    const val BRONZE = 5
    const val SILVER = 6
    const val GOLD = 7
    const val RAINBOW = 8

    /** Monthly circle points needed for Green, Yellow and Red. */
    private val LOW_CLASSES = listOf(RED to 7000, YELLOW to 4000, GREEN to 2000)

    /** Points a circle needs to take part in the ranked classes (Violet and above). */
    const val RANKED_POINT = 10000

    /** Bronze, Silver and Gold go to the top 70%, 40% and 20% of the circles that reached [RANKED_POINT]. */
    const val BRONZE_PERCENT = 70
    const val SILVER_PERCENT = 40
    const val GOLD_PERCENT = 20

    /** Rainbow goes to the ten best circles, as long as they are in the Gold band as well. */
    const val RAINBOW_RANK = 10

    class Outcome(val circleId: Long, val totalPoint: Int, val rank: Int, val circleClass: Int)

    /**
     * Class of a circle with [point] points. [rankedPosition] is its place (1 = best) among the [rankedCount] circles
     * that reached [RANKED_POINT]; it is ignored below that.
     */
    fun classOf(point: Int, rankedPosition: Int, rankedCount: Int): Int {
        if (point < RANKED_POINT) return LOW_CLASSES.firstOrNull { point >= it.second }?.first ?: WHITE
        fun within(percent: Int) = rankedPosition <= (rankedCount * percent + 99) / 100
        return when {
            within(GOLD_PERCENT) && rankedPosition <= RAINBOW_RANK -> RAINBOW
            within(GOLD_PERCENT) -> GOLD
            within(SILVER_PERCENT) -> SILVER
            within(BRONZE_PERCENT) -> BRONZE
            else -> VIOLET
        }
    }

    /**
     * Settles one month. [totals] is every circle with its points of the month; the result lists every circle again,
     * best first. Circles without points get rank 0 (the cabinet shows no result for them) and White. A tie goes to
     * the earlier entry of [totals], so callers order it by age.
     */
    fun settle(totals: List<Pair<Long, Int>>): List<Outcome> {
        val ranked = totals.filter { it.second > 0 }.sortedByDescending { it.second }
        val rankedCount = ranked.count { it.second >= RANKED_POINT }
        val outcomes = ranked.mapIndexed { index, (id, point) ->
            Outcome(id, point, index + 1, classOf(point, index + 1, rankedCount))
        }
        return outcomes + totals.filter { it.second <= 0 }.map { Outcome(it.first, 0, 0, WHITE) }
    }

    /** Circle map bonus level (1-3, 4 = max) by the number of members; 0 when the circle is too small. */
    fun mapBonusId(memberCount: Int): Int = when {
        memberCount >= 10 -> 4
        memberCount >= 7 -> 3
        memberCount >= 4 -> 2
        memberCount >= 2 -> 1
        else -> 0
    }

    /** A circle's challenge is done when its members together reach 1000% (the cabinet counts in 1/10000 %). */
    const val CHALLENGE_TARGET = 10_000_000

    const val CHALLENGE_DAYS = 14L

    private val MONTH_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun monthKey(date: LocalDate): String = date.withDayOfMonth(1).atStartOfDay().format(MONTH_FORMAT)

    fun nextMonth(key: String): String = monthKey(LocalDateTime.parse(key, MONTH_FORMAT).toLocalDate().plusMonths(1))

    fun previousMonth(key: String): String = monthKey(LocalDateTime.parse(key, MONTH_FORMAT).toLocalDate().minusMonths(1))

    fun dayKey(date: LocalDate): String = date.atStartOfDay().format(MONTH_FORMAT)

    /** True when a challenge that started at [updateDate] has run its [CHALLENGE_DAYS] by [now]. Unreadable dates count as over. */
    fun challengeOver(updateDate: String, now: LocalDateTime): Boolean =
        runCatching { !now.isBefore(LocalDateTime.parse(updateDate, MONTH_FORMAT).plusDays(CHALLENGE_DAYS)) }.getOrDefault(true)
}

/**
 * Keeps the circle seasons going: at the turn of every month it settles the last month (circle ranking, class,
 * points back to zero), and it hands out the circle challenge songs. Everything is also done lazily when a player
 * asks for it, so a server that was off at midnight catches up on the first request.
 */
@Service
class Mai2CircleSeasonService(
    private val mai2: Mai2Repos,
    private val circles: Mai2CircleRepo,
    private val members: Mai2CircleMemberRepo,
    private val results: Mai2CircleResultRepo,
    private val challenges: Mai2CircleChallengeRepo,
    txManager: PlatformTransactionManager,
    @Value("\${game.circle.zone:Asia/Shanghai}") zone: String,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    /** Always its own transaction: [settledMonth] is remembered right after it, so no caller may still undo it. */
    private val tx = TransactionTemplate(txManager).apply { propagationBehavior = TransactionDefinition.PROPAGATION_REQUIRES_NEW }

    /** Replaceable for tests. */
    internal var clock: Clock = Clock.system(ZoneId.of(zone))

    @Volatile private var settledMonth = ""

    private fun now(): LocalDateTime = LocalDateTime.now(clock)

    fun currentMonth(): String = Mai2CircleRules.monthKey(now().toLocalDate())

    fun previousMonth(): String = Mai2CircleRules.previousMonth(currentMonth())

    @Scheduled(cron = "\${game.circle.settle-cron:0 1 0 * * *}", zone = "\${game.circle.zone:Asia/Shanghai}")
    fun scheduled() = ensureSettled()

    @EventListener(ApplicationReadyEvent::class)
    fun onStart() = ensureSettled()

    /**
     * Settles every finished month that is still open. Cheap when nothing changed, so call it freely, but before the
     * caller's own transaction: one that is already open may keep reading, and saving, the members as they were before.
     */
    fun ensureSettled() {
        if (settledMonth != currentMonth()) settle()
    }

    @Synchronized
    private fun settle() {
        val current = currentMonth()
        if (settledMonth == current) return
        try {
            tx.execute { settlePending(current) }
            settledMonth = current
        } catch (e: Exception) {
            log.error("Circle settlement failed", e)
        }
    }

    private fun settlePending(current: String) {
        // Points from before the months were tracked count for the current month.
        members.findByPointMonth("").forEach { members.save(it.also { m -> m.pointMonth = current }) }
        repeat(36) {
            val month = members.oldestPendingMonth(current) ?: return
            settleMonth(month)
        }
    }

    private fun settleMonth(month: String) {
        val inMonth = members.findByPointMonth(month)
        val totals = inMonth.groupBy { it.circleId }.mapValues { entry -> entry.value.sumOf { it.point } }
        val all = circles.findAll().filter { !it.isPlace }.sortedWith(compareBy({ it.createdAt }, { it.id }))
        val outcomes = Mai2CircleRules.settle(all.map { it.id to (totals[it.id] ?: 0) })
        val byId = all.associateBy { it.id }
        for (o in outcomes) {
            val circle = byId[o.circleId] ?: continue
            if (results.findByCircleIdAndAggrDate(circle.id, month) == null) {
                results.save(Mai2CircleResultEntity(circleId = circle.id, aggrDate = month, totalPoint = o.totalPoint, circleRank = o.rank, circleClass = o.circleClass))
            }
            circle.circleClass = o.circleClass
            circles.save(circle)
        }
        val next = Mai2CircleRules.nextMonth(month)
        for (m in inMonth) {
            m.lastPoint = m.point
            m.lastPointMonth = month
            m.point = 0
            m.pointMonth = next
            members.save(m)
        }
        log.info("Circle month {} settled: {} circles, {} members", month, outcomes.size, inMonth.size)
    }

    /** What this circle's members scored together in the running month. */
    fun currentTotal(circleId: Long): Int = members.sumPoint(circleId).toInt()

    // ---- circle challenge ----

    /** The challenge the circle is working on. Null while there was no song to pick. Call [ensureChallenge] before. */
    fun challengeOf(circle: Mai2CircleEntity): Mai2CircleChallengeEntity? = challenges.findByCircleId(circle.id)

    private val challengeLock = Any()

    private fun needsChallenge(circleId: Long) =
        challenges.findUpdateDate(circleId)?.let { Mai2CircleRules.challengeOver(it, now()) } ?: true

    /**
     * Starts a new challenge when the circle has none or the last one has run out. Members can ask at the same time,
     * so this is done by one request at a time and committed before the next one looks. Like [ensureSettled], call it
     * before the caller's own transaction.
     */
    fun ensureChallenge(circle: Mai2CircleEntity) {
        if (!needsChallenge(circle.id)) return
        try {
            synchronized(challengeLock) { tx.executeWithoutResult { _ -> if (needsChallenge(circle.id)) startChallenge(circle) } }
        } catch (e: Exception) {
            log.error("Could not start a challenge for circle ${circle.id}", e)
        }
    }

    private fun startChallenge(circle: Mai2CircleEntity) {
        val current = challenges.findByCircleId(circle.id)
        val music = pickChallengeMusic(circle, current?.musicId) ?: return
        val next = (current ?: Mai2CircleChallengeEntity(circleId = circle.id)).also {
            it.updateDate = Mai2CircleRules.dayKey(now().toLocalDate())
            it.musicId = music
            it.rewardStatus = false
        }
        challenges.save(next)
    }

    /** Songs the members proposed after their last credits come first; without any, a song a member has played. */
    private fun pickChallengeMusic(circle: Mai2CircleEntity, previous: Int?): Int? {
        val all = members.findAllByCircleId(circle.id)
        if (all.isEmpty()) return null
        fun choose(pool: Collection<Int>): Int? =
            pool.filter { it != previous }.ifEmpty { pool }.toList().let { if (it.isEmpty()) null else it[Random.nextInt(it.size)] }
        choose(all.map { it.challengeCandidate }.filter { it in 1 until 100000 }.toSet())?.let { return it }
        return choose(mai2.userMusicDetail.playedMusicIds(all.map { it.aimeExtId }).toSet())
    }

    /** What the members together reached on the running challenge. */
    fun challengeTotal(circleId: Long, challenge: Mai2CircleChallengeEntity): Int =
        members.findAllByCircleId(circleId).filter { it.challengeDate == challenge.updateDate }.sumOf { it.challengeAchievement }

    /** Marks the challenge done once the members' sum reached the target. */
    fun checkChallengeDone(circleId: Long, challenge: Mai2CircleChallengeEntity) {
        if (!challenge.rewardStatus && challengeTotal(circleId, challenge) >= Mai2CircleRules.CHALLENGE_TARGET) {
            challenge.rewardStatus = true
            challenges.save(challenge)
        }
    }
}
