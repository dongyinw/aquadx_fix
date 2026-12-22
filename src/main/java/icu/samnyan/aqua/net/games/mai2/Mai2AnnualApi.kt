package icu.samnyan.aqua.net.games.mai2

import ext.*
import icu.samnyan.aqua.net.AnnouncementService
import icu.samnyan.aqua.net.components.JWT
import icu.samnyan.aqua.net.db.AquaNetUser
import icu.samnyan.aqua.net.db.AquaNetUserRepo
import icu.samnyan.aqua.sega.general.dao.PropertyEntryRepository
import icu.samnyan.aqua.sega.general.model.PropertyEntry
import icu.samnyan.aqua.sega.maimai2.Mai2AnnualStats
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EntityManager
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.RestController
import java.security.SecureRandom
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/** One account's use of the annual report of one year. */
@Entity
@Table(name = "maimai2_annual_report", uniqueConstraints = [UniqueConstraint(columnNames = ["au_id", "year"])])
class Mai2AnnualReport(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    var auId: Long = 0,
    var year: Int = 0,
    var viewCount: Int = 0,
    var shareViewCount: Int = 0,
    @Column(unique = true)
    var shareCode: String? = null,
    var message: String = "",
    var firstViewedAt: LocalDateTime? = null,
    var lastViewedAt: LocalDateTime? = null,
)

interface Mai2AnnualReportRepo : JpaRepository<Mai2AnnualReport, Long> {
    fun findByAuIdAndYear(auId: Long, year: Int): Mai2AnnualReport?
    fun findByShareCode(shareCode: String): Mai2AnnualReport?
    fun findByYear(year: Int): List<Mai2AnnualReport>

    // Counted in the database so that two views at once cannot overwrite each other.
    @Modifying @Transactional
    @Query("""update Mai2AnnualReport r set r.viewCount = r.viewCount + 1, r.lastViewedAt = :now,
        r.firstViewedAt = coalesce(r.firstViewedAt, :now) where r.auId = :auId and r.year = :year""")
    fun countView(auId: Long, year: Int, now: LocalDateTime): Int

    @Modifying @Transactional
    @Query("update Mai2AnnualReport r set r.shareViewCount = r.shareViewCount + 1 where r.id = :id")
    fun countShareView(id: Long): Int
}

/**
 * Whether the report is offered, for which year, and during which time (Beijing time, empty = no limit).
 * [dataStart] and [dataEnd] are the first and last second of the plays it counts; empty = start / end of [year].
 */
data class Mai2AnnualConfig(
    val enabled: Boolean = false,
    val year: Int = 2026,
    val startDate: String = "",
    val endDate: String = "",
    val dataStart: String = "",
    val dataEnd: String = "",
) {
    fun dataFrom() = dataStart.ifBlank { "$year-01-01 00:00:00" }
    fun dataTo() = dataEnd.ifBlank { "$year-12-31 23:59:59" }
    fun isOpen(now: String) = enabled && (startDate.isBlank() || now >= startDate) && (endDate.isBlank() || now <= endDate)
}

@Service
class Mai2AnnualService(
    private val properties: PropertyEntryRepository,
    private val reports: Mai2AnnualReportRepo,
    private val users: AquaNetUserRepo,
    private val repos: Mai2Repos,
    private val em: EntityManager,
) {
    companion object {
        private const val KEY = "mai2_annual_config"
        private const val CACHE_MILLIS = 5 * 60_000L
        private const val CACHE_MAX = 200
        private val DATE_REGEX = Regex("""^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$""")
        private val log = LoggerFactory.getLogger(Mai2AnnualService::class.java)
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT)
        private fun parseDate(date: String): LocalDateTime = try {
            LocalDateTime.parse(date, DATE_FORMAT)
        } catch (_: DateTimeParseException) {
            400 - "日期不存在：$date"
        }
        private fun now() = LocalDateTime.now(AnnouncementService.ZONE)
    }

    fun config(): Mai2AnnualConfig {
        val v = properties.findByPropertyKey(KEY)?.propertyValue?.split('|') ?: return Mai2AnnualConfig()
        // Settings saved before the data period existed have 4 parts.
        if (v.size != 4 && v.size != 6) return Mai2AnnualConfig()
        return Mai2AnnualConfig(v[0] == "true", v[1].toIntOrNull() ?: 2026, v[2], v[3], v.getOrElse(4) { "" }, v.getOrElse(5) { "" })
    }

    fun saveConfig(next: Mai2AnnualConfig): Mai2AnnualConfig {
        if (next.year !in 2015..2100) 400 - "年份不正确"
        for (date in listOf(next.startDate, next.endDate, next.dataStart, next.dataEnd)) {
            if (date.isNotBlank() && !DATE_REGEX.matches(date)) 400 - "时间格式需要是 yyyy-MM-dd HH:mm:ss"
        }
        if (next.startDate.isNotBlank() && next.endDate.isNotBlank() && next.endDate < next.startDate) 400 - "结束时间不能早于开始时间"
        val from = parseDate(next.dataFrom())
        val to = parseDate(next.dataTo())
        if (to < from) 400 - "数据结束时间不能早于数据开始时间"
        if (to >= from.plusYears(1)) 400 - "数据采集范围最长为一年"
        val entry = properties.findByPropertyKey(KEY) ?: PropertyEntry(KEY, "")
        entry.propertyValue = listOf(next.enabled, next.year, next.startDate, next.endDate, next.dataStart, next.dataEnd)
            .joinToString("|")
        properties.saveAndFlush(entry)
        return next
    }

    fun isOpen() = config().isOpen(AnnouncementService.now())

    /** Admins can look at the report before it opens, to check it. */
    private fun requireOpen(user: AquaNetUser?): Mai2AnnualConfig {
        val config = config()
        if (!config.isOpen(AnnouncementService.now()) && user?.isAdmin != true) 403 - "年度报告活动未开放"
        return config
    }

    private fun row(auId: Long, year: Int): Mai2AnnualReport = reports.findByAuIdAndYear(auId, year) ?: try {
        reports.saveAndFlush(Mai2AnnualReport(auId = auId, year = year))
    } catch (e: DataIntegrityViolationException) {
        // Created by a request that came in at the same moment.
        reports.findByAuIdAndYear(auId, year) ?: throw e
    }

    private data class CacheKey(val auId: Long, val config: Mai2AnnualConfig)
    private val cache = ConcurrentHashMap<CacheKey, Pair<Long, Map<String, Any?>>>()

    /** Reading a year of plays is expensive and a shared link is open to anyone, so a report is kept for a few minutes. */
    private fun build(user: AquaNetUser, config: Mai2AnnualConfig, shared: Boolean): Map<String, Any?> {
        val now = System.currentTimeMillis()
        val key = CacheKey(user.auId, config)
        val body = cache[key]?.takeIf { now - it.first < CACHE_MILLIS }?.second ?: compute(user, config).also {
            cache.values.removeIf { old -> now - old.first >= CACHE_MILLIS }
            if (cache.size >= CACHE_MAX) cache.clear()
            cache[key] = now to it
        }
        if (!shared) return body
        return body + ("stats" to (body["stats"] as Mai2AnnualStats.Stats).copy(shops = emptyList(), partners = emptyList()))
    }

    private fun compute(user: AquaNetUser, config: Mai2AnnualConfig): Map<String, Any?> {
        val profile = repos.userData.findByCard(user.ghostCard) ?: (404 - "还没有舞萌 DX 游戏档案，去机台游玩一次吧")
        val logs = em.createQuery(
            """select p from Mai2UserPlaylog p where p.user.id = :uid
               and p.userPlayDate >= :since and p.userPlayDate < :until""",
            icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserPlaylog::class.java
        ).setParameter("uid", profile.id).setParameter("since", config.dataFrom())
            // Play dates can end in ".0", so compare with the next second instead of "<= dataTo".
            .setParameter("until", parseDate(config.dataTo()).plusSeconds(1).format(DATE_FORMAT)).resultList
        val stats = Mai2AnnualStats.compute(logs, profile.userName,
            YearMonth.from(parseDate(config.dataFrom())), YearMonth.from(parseDate(config.dataTo())))
        val extra = repos.userGeneralData.findByUser_Card_ExtId(user.ghostCard.extId)
            .associate { it.propertyKey to it.propertyValue }
        fun composition(key: String) = extra[key]?.split(',')?.filter { it.isNotBlank() } ?: emptyList()

        return mapOf(
            "year" to config.year,
            "dataStart" to config.dataFrom(),
            "dataEnd" to config.dataTo(),
            "player" to mapOf("name" to profile.userName, "rating" to profile.playerRating, "highestRating" to profile.highestRating),
            "stats" to stats,
            "best35" to composition("recent_rating"),
            "best15" to composition("recent_rating_new"),
        )
    }

    /** The player's own report; counted as a view unless an admin is previewing a closed activity. */
    fun report(user: AquaNetUser): Map<String, Any?> {
        val config = requireOpen(user)
        val body = build(user, config, false)
        if (config.isOpen(AnnouncementService.now())) {
            row(user.auId, config.year)
            reports.countView(user.auId, config.year, now())
        }
        val saved = reports.findByAuIdAndYear(user.auId, config.year)
        return body + mapOf("message" to (saved?.message ?: ""), "shareCode" to saved?.shareCode)
    }

    fun setMessage(user: AquaNetUser, message: String): Map<String, Any> {
        val config = requireOpen(user)
        val text = message.trim()
        if (text.length > 100) 400 - "最多 100 个字"
        val row = row(user.auId, config.year)
        row.message = text
        reports.save(row)
        return mapOf("message" to text)
    }

    fun share(user: AquaNetUser): Map<String, Any> {
        val config = requireOpen(user)
        val row = row(user.auId, config.year)
        val code = row.shareCode ?: Base64.getUrlEncoder().withoutPadding()
            .encodeToString(ByteArray(12).also { SecureRandom().nextBytes(it) })
            .also { row.shareCode = it; reports.save(row) }
        return mapOf("shareCode" to code)
    }

    fun unshare(user: AquaNetUser) {
        val config = config()
        reports.findByAuIdAndYear(user.auId, config.year)?.let { it.shareCode = null; reports.save(it) }
    }

    /** What anyone with the link sees; no shop or partner names. */
    fun shared(code: String): Map<String, Any?> {
        val config = requireOpen(null)
        val row = reports.findByShareCode(code)?.takeIf { it.year == config.year } ?: (404 - "分享链接不存在或已关闭")
        val user = users.findById(row.auId).orElse(null) ?: (404 - "分享链接不存在或已关闭")
        val body = build(user, config, true)
        reports.countShareView(row.id)
        return body + mapOf("message" to row.message, "shareCode" to code)
    }

    fun viewStats(year: Int): Map<String, Any> {
        val rows = reports.findByYear(year)
        val viewed = rows.filter { it.viewCount > 0 }
        val today = now().toLocalDate()
        val recent = viewed.sortedByDescending { it.lastViewedAt }.take(100)
        val names = users.findAllById(recent.map { it.auId }).associateBy { it.auId }
        return mapOf(
            "year" to year,
            "viewers" to viewed.size,
            "views" to viewed.sumOf { it.viewCount },
            "newToday" to viewed.count { it.firstViewedAt?.toLocalDate() == today },
            "shared" to rows.count { it.shareCode != null },
            "shareViews" to rows.sumOf { it.shareViewCount },
            "daily" to viewed.mapNotNull { it.firstViewedAt?.toLocalDate()?.toString() }
                .groupingBy { it }.eachCount().toSortedMap().map { mapOf("date" to it.key, "viewers" to it.value) },
            "recent" to recent.map {
                mapOf(
                    "auId" to it.auId,
                    "username" to (names[it.auId]?.username ?: "#${it.auId}"),
                    "viewCount" to it.viewCount,
                    "shareViewCount" to it.shareViewCount,
                    "firstViewedAt" to it.firstViewedAt?.toString(),
                    "lastViewedAt" to it.lastViewedAt?.toString(),
                )
            },
        )
    }

    fun logChange(actor: Long, config: Mai2AnnualConfig) = log.info("Admin {} set the annual report to {}", actor, config)
}

@RestController
@API("/api/v2/game/mai2/annual")
class Mai2AnnualApi(private val jwt: JWT, private val service: Mai2AnnualService) {
    @API("status")
    @Doc("Whether the annual report is currently open, and for which year.", "Activity status")
    fun status(): Map<String, Any> {
        val config = service.config()
        return mapOf("open" to config.isOpen(AnnouncementService.now()), "year" to config.year,
            "startDate" to config.startDate, "endDate" to config.endDate)
    }

    @API("report")
    @Doc("The logged in player's annual report.", "Report")
    fun report(@RP token: Str) = service.report(jwt.auth(token))

    @API("message")
    @Doc("Save the letter to next year shown in the report.", "The saved message")
    fun message(@RP token: Str, @RP message: Str) = service.setMessage(jwt.auth(token), message)

    @API("share")
    @Doc("Create (or return) the public link of the player's report.", "Share code")
    fun share(@RP token: Str) = service.share(jwt.auth(token))

    @API("unshare")
    @Doc("Disable the public link.", "Success")
    fun unshare(@RP token: Str) = service.unshare(jwt.auth(token)).let { mapOf("success" to true) }

    @API("shared")
    @Doc("A report somebody shared.", "Report")
    fun shared(@RP code: Str) = service.shared(code)
}

@RestController
@API("/api/v2/admin/mai2-annual")
class Mai2AnnualAdminApi(private val jwt: JWT, private val service: Mai2AnnualService) {
    private fun admin(token: Str) = jwt.auth(token).also { if (!it.isAdmin) 403 - "Admin permission required" }

    @API("config")
    @Doc("Switch, validity period and data period of the annual report.", "Config")
    fun config(@RP token: Str): Mai2AnnualConfig {
        admin(token)
        return service.config()
    }

    @API("save")
    @Doc("Save the switch, validity period and data period.", "Config")
    fun save(@RP token: Str, @RP enabled: Boolean, @RP year: Int, @RP(required = false) startDate: Str?,
             @RP(required = false) endDate: Str?, @RP(required = false) dataStart: Str?,
             @RP(required = false) dataEnd: Str?): Mai2AnnualConfig {
        val actor = admin(token)
        val config = service.saveConfig(Mai2AnnualConfig(enabled, year, startDate?.trim() ?: "", endDate?.trim() ?: "",
            dataStart?.trim() ?: "", dataEnd?.trim() ?: ""))
        service.logChange(actor.auId, config)
        return config
    }

    @API("views")
    @Doc("How many players have viewed the report.", "View statistics")
    fun views(@RP token: Str, @RP(required = false) year: Int?): Map<String, Any> {
        admin(token)
        return service.viewStats(year ?: service.config().year)
    }
}
