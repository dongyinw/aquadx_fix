package icu.samnyan.aqua.net

import ext.*
import icu.samnyan.aqua.net.components.JWT
import icu.samnyan.aqua.net.db.AquaNetUser
import icu.samnyan.aqua.net.db.AquaNetUserRepo
import icu.samnyan.aqua.net.db.AquaUserServices
import icu.samnyan.aqua.net.db.ResetPasswordRepo
import icu.samnyan.aqua.sega.allnet.KeychipSessionRepo
import icu.samnyan.aqua.sega.allnet.UserKeychip
import icu.samnyan.aqua.sega.allnet.UserKeychipRepo
import icu.samnyan.aqua.sega.general.dao.CardRepository
import icu.samnyan.aqua.sega.general.model.Card
import icu.samnyan.aqua.sega.general.model.CardStatus
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2ItemKind
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserDetail
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserItem
import icu.samnyan.aqua.sega.chusan.model.Chu3Repos
import icu.samnyan.aqua.sega.chusan.model.userdata.Chu3UserData
import icu.samnyan.aqua.sega.ongeki.OngekiRepos
import icu.samnyan.aqua.sega.ongeki.model.UserData as OngekiUserData
import icu.samnyan.aqua.net.games.IUserData
import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import jakarta.transaction.Transactional
import org.slf4j.LoggerFactory
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.RequestMethod
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.util.Locale

data class AdminPasswordResetRequest(val password: String)

/** Administrative operations for the MikuNet web console. */
@RestController
@API("/api/v2/admin")
class AdminApi(
    val jwt: JWT,
    val userRepo: AquaNetUserRepo,
    val cardRepo: CardRepository,
    val userKeychipRepo: UserKeychipRepo,
    val keychipSessionRepo: KeychipSessionRepo,
    val mai2: Mai2Repos,
    val chu3: Chu3Repos,
    val ongeki: OngekiRepos,
    val accountDeletion: AccountDeletionService,
    val userServices: AquaUserServices,
    val resetPasswordRepo: ResetPasswordRepo,
) {
    @PersistenceContext
    lateinit var em: EntityManager

    companion object {
        private val log = LoggerFactory.getLogger(AdminApi::class.java)
        private val keychipPattern = Regex("^[A-Z\\d]{15}$")
        private const val DEFAULT_MAI2_ICON = 1
        /** The name a profile gets when an admin resets it, per game. */
        private val PLACEHOLDER_CARD_PREFIXES = listOf("Migrated data of ", "Unmigrated data of ")
    private fun isPlaceholderCard(card: Card) = !card.isGhost && PLACEHOLDER_CARD_PREFIXES.any { card.luid.startsWith(it) }

    private val DEFAULT_GAME_NAMES = mapOf("mai2" to "maimai", "chu3" to "CHUNITHM", "ongeki" to "ONGEKI")
        /** Icon 10 makes the cabinet show the user's custom portrait. */
        private const val CUSTOM_PORTRAIT_ICON = 10
    }

    private fun admin(token: Str): AquaNetUser = jwt.auth(token).also {
        if (!it.isAdmin) 403 - "Admin permission required"
    }

    private fun user(auId: Long): AquaNetUser =
        userRepo.findByAuId(auId) ?: (404 - "User not found")

    /** Only the super admin may touch the super admin's account (password, profile). */
    private fun guardSuperAdmin(actor: AquaNetUser, target: AquaNetUser) {
        if (target.isSuperAdmin && !actor.isSuperAdmin) 403 - "Only the super admin can modify the super admin"
    }

    private fun userSummary(u: AquaNetUser): Map<String, Any?> = mapOf(
        "auId" to u.auId,
        "username" to u.username,
        "displayName" to u.computedName,
        "email" to u.email,
        "lastLogin" to u.lastLogin,
        "regTime" to u.regTime,
        "keychipCount" to u.keychips.size,
        "isAdmin" to u.isAdmin,
        "isSuperAdmin" to u.isSuperAdmin,
    )

    private fun mai2Payload(profile: Mai2UserDetail): Map<String, Any?> = mapOf(
        "cardExtId" to profile.card?.extId,
        "userName" to profile.userName,
        "banState" to profile.banState,
        "iconId" to profile.iconId,
        "plateId" to profile.plateId,
        "titleId" to profile.titleId,
        "partnerId" to profile.partnerId,
        "frameId" to profile.frameId,
        "playerRating" to profile.playerRating,
        "highestRating" to profile.highestRating,
        "playCount" to profile.playCount,
        "firstPlayDate" to profile.firstPlayDate,
        "lastPlayDate" to profile.lastPlayDate,
        "lastClientId" to profile.lastClientId,
        "lastPlaceId" to profile.lastPlaceId,
        "lastPlaceName" to profile.lastPlaceName,
        "lastRomVersion" to profile.lastRomVersion,
        "lastDataVersion" to profile.lastDataVersion,
    )

    private fun cardSummary(card: Card, includeOwner: Boolean = false): Map<String, Any?> = mapOf(
        "id" to card.id,
        "luid" to card.luid,
        "extId" to card.extId,
        "registerTime" to card.registerTime,
        "accessTime" to card.accessTime,
        "isGhost" to card.isGhost,
        "rankingBanned" to card.rankingBanned,
        "status" to card.status.name,
        "owner" to if (includeOwner) card.aquaUser?.let(::userSummary) else null,
        "mai2" to mai2.userData.findByCardExtId(card.extId)?.let(::mai2Payload),
        "chu3" to chu3.userData.findByCard_ExtId(card.extId)?.let(::gamePayload),
        "ongeki" to ongeki.u.data.findByCard_ExtId(card.extId)?.let(::gamePayload),
    )

    private fun gamePayload(profile: IUserData): Map<String, Any?> = mapOf(
        "cardExtId" to profile.card?.extId,
        "userName" to profile.userName,
        "banState" to (profile as? Chu3UserData)?.banState,
        "playerRating" to profile.playerRating,
        "highestRating" to profile.highestRating,
        "playCount" to when (profile) {
            is Chu3UserData -> profile.playCount
            is OngekiUserData -> profile.playCount
            else -> null
        },
        "firstPlayDate" to profile.firstPlayDate,
        "lastPlayDate" to profile.lastPlayDate,
        "lastClientId" to profile.lastClientId,
        "lastRomVersion" to profile.lastRomVersion,
        "lastDataVersion" to null,
    )

    private fun itemPayload(profile: Mai2UserDetail) =
        mai2.userItem.findByUser(profile).map { item ->
            mapOf<String, Any?>(
                "itemKind" to item.itemKind,
                "itemId" to item.itemId,
                "stock" to item.stock,
                "isValid" to item.isValid,
            )
        }

    private fun recentPlaylogs(card: Card) =
        mai2.userPlaylog.findByUserCardExtId(
            card.extId,
            PageRequest.of(0, 12, Sort.by(Sort.Direction.DESC, "userPlayDate")),
        ).content.map { playlog ->
            mapOf<String, Any?>(
                "id" to playlog.id,
                "playlogId" to playlog.playlogId,
                "placeId" to playlog.placeId,
                "placeName" to playlog.placeName,
                "loginDate" to playlog.loginDate,
                "playDate" to playlog.playDate,
                "userPlayDate" to playlog.userPlayDate,
                "musicId" to playlog.musicId,
                "level" to playlog.level,
                "achievement" to playlog.achievement,
                "afterRating" to playlog.afterRating,
            )
        }

    private fun mai2Profile(auId: Long): Mai2UserDetail? =
        cardRepo.findAllByAquaUserAuId(auId)
            .asSequence()
            .sortedBy { it.isGhost }
            .mapNotNull { mai2.userData.findByCardExtId(it.extId) }
            .firstOrNull()

    private fun chu3Profile(auId: Long): Chu3UserData? =
        cardRepo.findAllByAquaUserAuId(auId)
            .asSequence()
            .sortedBy { it.isGhost }
            .mapNotNull { chu3.userData.findByCard_ExtId(it.extId) }
            .firstOrNull()

    private fun ongekiProfile(auId: Long): OngekiUserData? =
        cardRepo.findAllByAquaUserAuId(auId)
            .asSequence()
            .sortedBy { it.isGhost }
            .mapNotNull { ongeki.u.data.findByCard_ExtId(it.extId) }
            .firstOrNull()

    private fun dateBound(value: String?, end: Boolean = false): Long? = value?.trim()?.takeIf { it.isNotEmpty() }?.let {
        val date = try {
            LocalDate.parse(it)
        } catch (_: DateTimeParseException) {
            400 - "Registration date must use YYYY-MM-DD"
        }
        (if (end) date.plusDays(1) else date).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    private fun registrationRange(regFrom: Str?, regTo: Str?): Pair<Long?, Long?> {
        val from = dateBound(regFrom)
        val to = dateBound(regTo, end = true)
        if (from != null && to != null && from >= to) 400 - "Registration start date must not be after end date"
        return from to to
    }

    private fun inDateRange(value: Long, from: Long?, to: Long?) =
        (from == null || value >= from) && (to == null || value < to)

    @API("/users")
    @Transactional
    fun users(
        @RP token: Str,
        @RP(required = false) query: Str? = null,
        @RP(required = false) regFrom: Str? = null,
        @RP(required = false) regTo: Str? = null,
    ): List<Map<String, Any?>> {
        admin(token)
        val q = query.orEmpty().trim().lowercase(Locale.ROOT)
        val (from, to) = registrationRange(regFrom, regTo)
        return userRepo.findAll().sortedWith(compareByDescending<AquaNetUser> { it.regTime }.thenByDescending { it.auId }).asSequence()
            .filter { u ->
                inDateRange(u.regTime, from, to) &&
                (q.isBlank() || listOf(
                    u.auId.toString(), u.username, u.displayName, u.email,
                    u.cards.joinToString(" ") { it.luid },
                    u.keychips.joinToString(" ") { it.keychipId },
                ).any { it.lowercase(Locale.ROOT).contains(q) })
            }
            .take(100)
            .map(::userSummary)
            .toList()
    }

    @API("/cards")
    @Transactional
    fun cards(
        @RP token: Str,
        @RP(required = false) query: Str? = null,
        @RP(required = false) regFrom: Str? = null,
        @RP(required = false) regTo: Str? = null,
    ): List<Map<String, Any?>> {
        admin(token)
        val q = query.orEmpty().trim().lowercase(Locale.ROOT)
        val (from, to) = registrationRange(regFrom, regTo)
        return cardRepo.findAll().sortedWith(compareByDescending<Card> { it.registerTime }.thenByDescending { it.id }).asSequence()
            .filter { card ->
                val owner = card.aquaUser
                // Placeholder cards that only hold migrated/orphaned old profiles are hidden unless searched for
                (q.isNotBlank() || !isPlaceholderCard(card)) &&
                inDateRange(card.registerTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), from, to) &&
                (q.isBlank() || listOf(
                    card.id.toString(), card.extId.toString(), card.luid, card.status.name,
                    owner?.auId?.toString().orEmpty(), owner?.username.orEmpty(), owner?.email.orEmpty(),
                ).any { it.lowercase(Locale.ROOT).contains(q) })
            }
            .take(200)
            .map { cardSummary(it, includeOwner = true) }
            .toList()
    }

    @API("/analytics")
    fun analytics(
        @RP token: Str,
        @RP(required = false) from: Str? = null,
        @RP(required = false) to: Str? = null,
    ): Map<String, Any?> {
        admin(token)
        fun bound(value: String?, end: Boolean = false) = value?.trim()?.takeIf { it.isNotEmpty() }?.let {
            val date = try { LocalDate.parse(it) } catch (_: DateTimeParseException) { 400 - "Date must use YYYY-MM-DD" }
            (if (end) date.plusDays(1) else date).atStartOfDay()
        }
        val start = bound(from) ?: LocalDate.now().minusDays(6).atStartOfDay()
        val end = bound(to, true) ?: LocalDate.now().plusDays(1).atStartOfDay()
        if (!start.isBefore(end)) 400 - "Start date must be before end date"
        if (java.time.Duration.between(start, end).toDays() > 366) 400 - "Date range cannot exceed 366 days"

        val summary = em.createNativeQuery("""
            SELECT COUNT(*), COUNT(DISTINCT p.user_id),
                   COUNT(DISTINCT CASE WHEN sc.is_ghost = 1 THEN p.user_id END),
                   COALESCE(SUM(p.achievement), 0), COALESCE(AVG(p.achievement), 0)
            FROM maimai2_user_playlog p
            JOIN maimai2_user_detail md ON md.id = p.user_id
            JOIN sega_card sc ON sc.id = md.aime_card_id
            WHERE STR_TO_DATE(p.user_play_date, '%Y-%m-%d') >= :startDate
              AND STR_TO_DATE(p.user_play_date, '%Y-%m-%d') < :endDate
        """.trimIndent())
            .setParameter("startDate", start.toLocalDate().toString())
            .setParameter("endDate", end.toLocalDate().toString())
            .singleResult as Array<*>
        // Players whose very first recorded play falls on each day of the range.
        val newPlayersByDay = em.createNativeQuery("""
            SELECT DATE_FORMAT(t.first_day, '%Y-%m-%d'), COUNT(*)
            FROM (SELECT p.user_id, MIN(STR_TO_DATE(p.user_play_date, '%Y-%m-%d')) AS first_day
                  FROM maimai2_user_playlog p GROUP BY p.user_id) t
            WHERE t.first_day >= :startDate AND t.first_day < :endDate
            GROUP BY 1
        """.trimIndent())
            .setParameter("startDate", start.toLocalDate().toString())
            .setParameter("endDate", end.toLocalDate().toString())
            .resultList.associate { row ->
                val values = row as Array<*>
                values[0].toString() to (values[1] as Number).toLong()
            }
        // Plays per hour of the day (cabinet clock), summed over the whole range.
        val playsByHour = em.createNativeQuery("""
            SELECT CAST(SUBSTRING(p.user_play_date, 12, 2) AS UNSIGNED) AS play_hour, COUNT(*)
            FROM maimai2_user_playlog p
            WHERE STR_TO_DATE(p.user_play_date, '%Y-%m-%d') >= :startDate
              AND STR_TO_DATE(p.user_play_date, '%Y-%m-%d') < :endDate
            GROUP BY play_hour
        """.trimIndent())
            .setParameter("startDate", start.toLocalDate().toString())
            .setParameter("endDate", end.toLocalDate().toString())
            .resultList.associate { row ->
                val values = row as Array<*>
                (values[0] as Number).toInt() to (values[1] as Number).toLong()
            }
        val hours = (0..23).map { mapOf("hour" to it, "plays" to (playsByHour[it] ?: 0L)) }
        val trend = em.createNativeQuery("""
            SELECT DATE_FORMAT(STR_TO_DATE(p.user_play_date, '%Y-%m-%d'), '%Y-%m-%d'),
                   COUNT(*), COUNT(DISTINCT p.user_id),
                   COUNT(DISTINCT CASE WHEN sc.is_ghost = 1 THEN p.user_id END),
                   COALESCE(AVG(p.achievement), 0)
            FROM maimai2_user_playlog p
            JOIN maimai2_user_detail md ON md.id = p.user_id
            JOIN sega_card sc ON sc.id = md.aime_card_id
            WHERE STR_TO_DATE(p.user_play_date, '%Y-%m-%d') >= :startDate
              AND STR_TO_DATE(p.user_play_date, '%Y-%m-%d') < :endDate
            GROUP BY 1 ORDER BY 1
        """.trimIndent())
            .setParameter("startDate", start.toLocalDate().toString())
            .setParameter("endDate", end.toLocalDate().toString())
            .resultList.map { row ->
                val values = row as Array<*>
                mapOf("date" to values[0].toString(), "plays" to (values[1] as Number).toLong(),
                    "players" to (values[2] as Number).toLong(), "guestPlayers" to (values[3] as Number).toLong(),
                    "newPlayers" to (newPlayersByDay[values[0].toString()] ?: 0L),
                    "averageAchievement" to (values[4] as Number).toDouble() / 10000.0)
            }
        val ranking = em.createNativeQuery("""
            SELECT music_id, COUNT(*) AS play_count, COALESCE(AVG(achievement), 0)
            FROM maimai2_user_playlog
            WHERE STR_TO_DATE(user_play_date, '%Y-%m-%d') >= :startDate
              AND STR_TO_DATE(user_play_date, '%Y-%m-%d') < :endDate
            GROUP BY music_id ORDER BY play_count DESC, music_id ASC LIMIT 20
        """.trimIndent())
            .setParameter("startDate", start.toLocalDate().toString())
            .setParameter("endDate", end.toLocalDate().toString())
            .resultList.mapIndexed { index, row ->
                val values = row as Array<*>
                mapOf("rank" to index + 1, "musicId" to (values[0] as Number).toInt(),
                    "plays" to (values[1] as Number).toLong(), "averageAchievement" to (values[2] as Number).toDouble() / 10000.0)
            }
        val totalPlays = (summary[0] as Number).toLong()
        return mapOf("from" to start.toLocalDate().toString(), "to" to end.minusDays(1).toLocalDate().toString(),
            "totalPlays" to totalPlays, "players" to (summary[1] as Number).toLong(),
            "guestPlayers" to (summary[2] as Number).toLong(),
            "averageAchievement" to (summary[4] as Number).toDouble() / 10000.0,
            "achievementRate" to (summary[3] as Number).toDouble() / (totalPlays.coerceAtLeast(1) * 10000.0),
            "newPlayers" to newPlayersByDay.values.sum(),
            "days" to java.time.Duration.between(start, end).toDays(),
            "trend" to trend, "hours" to hours, "ranking" to ranking)
    }

    /** The players behind one bar of the trend chart: who played on a day, with their game user ID. */
    @API("/analytics/day")
    fun analyticsDay(@RP token: Str, @RP date: Str): List<Map<String, Any?>> {
        admin(token)
        val day = try { LocalDate.parse(date.trim()) } catch (_: DateTimeParseException) { 400 - "Date must use YYYY-MM-DD" }
        return em.createNativeQuery("""
            SELECT sc.ext_id, md.user_name, sc.is_ghost, COUNT(*), COALESCE(AVG(p.achievement), 0),
                   MIN(p.user_play_date), MAX(p.user_play_date)
            FROM maimai2_user_playlog p
            JOIN maimai2_user_detail md ON md.id = p.user_id
            JOIN sega_card sc ON sc.id = md.aime_card_id
            WHERE STR_TO_DATE(p.user_play_date, '%Y-%m-%d') = :day
            GROUP BY sc.ext_id, md.user_name, sc.is_ghost
            ORDER BY COUNT(*) DESC, sc.ext_id ASC
            LIMIT 300
        """.trimIndent())
            .setParameter("day", day.toString())
            .resultList.map { row ->
                val v = row as Array<*>
                mapOf(
                    "userId" to (v[0] as Number).toLong(), "userName" to v[1].toString(),
                    // The driver returns TINYINT(1) as a Boolean.
                    "guest" to (v[2] == true || (v[2] is Number && (v[2] as Number).toInt() != 0)),
                    "plays" to (v[3] as Number).toLong(),
                    "averageAchievement" to (v[4] as Number).toDouble() / 10000.0,
                    "firstPlay" to v[5].toString(), "lastPlay" to v[6].toString(),
                )
            }
    }

    @API("/card")
    @Transactional
    fun cardDetail(@RP token: Str, @RP cardId: Long): Map<String, Any?> {
        admin(token)
        val card = cardRepo.findById(cardId).orElse(null) ?: (404 - "Card not found")
        val profile = mai2.userData.findByCardExtId(card.extId)
        val owner = card.aquaUser
        return mapOf(
            "card" to cardSummary(card),
            "user" to owner?.let(::userSummary),
            "keychips" to (owner?.keychips?.map {
                mapOf<String, Any?>("id" to it.id, "keychipId" to it.keychipId, "enabled" to it.enabled, "placeName" to it.placeName)
            } ?: emptyList<Map<String, Any?>>()),
            "mai2" to profile?.let(::mai2Payload),
            "chu3" to chu3.userData.findByCard_ExtId(card.extId)?.let(::gamePayload),
            "ongeki" to ongeki.u.data.findByCard_ExtId(card.extId)?.let(::gamePayload),
            "items" to (profile?.let(::itemPayload) ?: emptyList<Map<String, Any?>>()),
            "playlogs" to recentPlaylogs(card),
        )
    }

    @API("/user")
    @Transactional
    fun userDetail(@RP token: Str, @RP auId: Long): Map<String, Any?> {
        admin(token)
        val u = user(auId)
        val cards = cardRepo.findAllByAquaUserAuId(auId)
        val mai2User = mai2Profile(auId)
        val chu3User = chu3Profile(auId)
        val ongekiUser = ongekiProfile(auId)

        return mapOf(
            "user" to mapOf(
                "auId" to u.auId,
                "username" to u.username,
                "email" to u.email,
                "displayName" to u.displayName,
                "computedName" to u.computedName,
                "country" to u.country,
                "region" to u.region,
                "profileLocation" to u.profileLocation,
                "profileBio" to u.profileBio,
                "emailConfirmed" to u.emailConfirmed,
                "canModifyKeychips" to u.canModifyKeychips,
                "isAdmin" to u.isAdmin,
                "isSuperAdmin" to u.isSuperAdmin,
                "lastLogin" to u.lastLogin,
                "regTime" to u.regTime,
            ),
            "cards" to cards.map { cardSummary(it) },
            "keychips" to u.keychips.map {
                mapOf("id" to it.id, "keychipId" to it.keychipId, "enabled" to it.enabled, "placeName" to it.placeName)
            },
            "mai2" to mai2User?.let(::mai2Payload),
            "chu3" to chu3User?.let(::gamePayload),
            "ongeki" to ongekiUser?.let(::gamePayload),
            "items" to (mai2User?.let(::itemPayload) ?: emptyList<Map<String, Any?>>()),
        )
    }

    @Transactional
    @API(value = ["/user/password-reset"], method = [RequestMethod.POST])
    fun resetUserPassword(
        @RP token: Str,
        @RP auId: Long,
        @RB request: AdminPasswordResetRequest,
    ): Map<String, Any> {
        val actor = admin(token)
        val target = user(auId)
        guardSuperAdmin(actor, target)
        target.pwHash = userServices.checkPwHash(request.password)
        userRepo.save(target)
        userServices.clearAllSessions(target)
        resetPasswordRepo.deleteAll(resetPasswordRepo.findByAquaNetUserAuId(target.auId))
        log.info("Admin {} reset password for user {}", actor.auId, target.auId)
        return mapOf("success" to true)
    }

    @Transactional
    @API("/user/profile-set")
    fun profileSet(
        @RP token: Str,
        @RP auId: Long,
        @RP field: Str,
        @RP value: Str,
    ): Map<String, Any> {
        val actor = admin(token)
        val target = user(auId)
        guardSuperAdmin(actor, target)
        when (field) {
            "displayName" -> target.displayName = value
            "profileLocation" -> target.profileLocation = value
            "profileBio" -> target.profileBio = value
            "country" -> target.country = value
            "region" -> target.region = value
            "emailConfirmed" -> target.emailConfirmed = parseBoolean(value)
            "canModifyKeychips" -> target.canModifyKeychips = parseBoolean(value)
            "isAdmin" -> {
                val enabled = parseBoolean(value)
                // Admin permissions are the super admin's to give and take; the super admin's own can never change.
                if (!actor.isSuperAdmin) 403 - "Only the super admin can change admin permissions"
                if (target.isSuperAdmin && !enabled) 400 - "The super admin cannot be demoted"
                target.isAdmin = enabled
            }
            else -> 400 - "Unsupported profile field"
        }
        userRepo.save(target)
        log.info("Admin {} changed user {} field {}", actor.auId, target.auId, field)
        return mapOf("success" to true)
    }

    @Transactional
    @API("/user/game-profile-set")
    fun gameProfileSet(
        @RP token: Str,
        @RP auId: Long,
        @RP game: Str,
        @RP field: Str,
        @RP value: Str,
    ): Map<String, Any> {
        val actor = admin(token)
        val target = user(auId)
        when (game) {
            "mai2" -> {
                val data = mai2Profile(target.auId) ?: (404 - "Maimai profile not found")
                setMai2Field(data, field, value)
                mai2.userData.save(data)
            }
            "chu3" -> {
                val data = chu3Profile(target.auId) ?: (404 - "Chuni profile not found")
                setChu3Field(data, field, value)
                chu3.userData.save(data)
            }
            "ongeki" -> {
                val data = ongekiProfile(target.auId) ?: (404 - "Ongeki profile not found")
                if (field != "userName") 400 - "Unsupported Ongeki profile field"
                data.userName = value
                ongeki.u.data.save(data)
            }
            else -> 400 - "Unsupported game"
        }
        log.info("Admin {} changed {} profile {} field {}", actor.auId, game, target.auId, field)
        return mapOf("success" to true)
    }

    /** Puts the user's in-game name of the given game back to that game's default name. */
    @Transactional
    @API("/user/game-reset-name")
    fun gameResetName(@RP token: Str, @RP auId: Long, @RP game: Str): Map<String, Any> {
        val actor = admin(token)
        val target = user(auId)
        val name = DEFAULT_GAME_NAMES[game] ?: (400 - "Unsupported game")
        when (game) {
            "mai2" -> mai2.userData.save((mai2Profile(target.auId) ?: (404 - "Maimai profile not found")).apply { userName = name })
            "chu3" -> chu3.userData.save((chu3Profile(target.auId) ?: (404 - "Chuni profile not found")).apply { userName = name })
            else -> ongeki.u.data.save((ongekiProfile(target.auId) ?: (404 - "Ongeki profile not found")).apply { userName = name })
        }
        log.info("Admin {} reset the {} name of user {}", actor.auId, game, target.auId)
        return mapOf("success" to true, "userName" to name)
    }

    /** Puts the user's maimai DX icon back to the default one. */
    @Transactional
    @API("/user/mai2-reset-icon")
    fun mai2ResetIcon(@RP token: Str, @RP auId: Long): Map<String, Any> {
        val actor = admin(token)
        val target = user(auId)
        val data = mai2Profile(target.auId) ?: (404 - "Maimai profile not found")
        data.iconId = DEFAULT_MAI2_ICON
        mai2.userData.save(data)
        log.info("Admin {} reset the maimai icon of user {}", actor.auId, target.auId)
        return mapOf("success" to true, "iconId" to DEFAULT_MAI2_ICON)
    }

    /**
     * Removes the user's custom portrait: the picture uploaded on the website (which the cabinet shows as the custom
     * portrait) and the pictures cabinets uploaded for the user's cards. An icon set to the custom portrait goes back
     * to the default one, since there is nothing left to show.
     */
    @Transactional
    @API("/user/mai2-reset-custom-portrait")
    fun mai2ResetCustomPortrait(@RP token: Str, @RP auId: Long): Map<String, Any> {
        val actor = admin(token)
        val target = user(auId)
        accountDeletion.resetCustomPortrait(target, cardRepo.findAllByAquaUserAuId(target.auId).map { it.extId })
        mai2Profile(target.auId)?.takeIf { it.iconId == CUSTOM_PORTRAIT_ICON }?.let {
            it.iconId = DEFAULT_MAI2_ICON
            mai2.userData.save(it)
        }
        log.info("Admin {} reset the custom portrait of user {}", actor.auId, target.auId)
        return mapOf("success" to true)
    }

    @Transactional
    @API("/card/game-profile-set")
    fun cardGameProfileSet(
        @RP token: Str,
        @RP cardId: Long,
        @RP game: Str,
        @RP field: Str,
        @RP value: Str,
    ): Map<String, Any> {
        val actor = admin(token)
        val card = cardRepo.findById(cardId).orElse(null) ?: (404 - "Card not found")
        when (game) {
            "mai2" -> {
                val data = mai2.userData.findByCardExtId(card.extId) ?: (404 - "Maimai profile not found")
                setMai2Field(data, field, value)
                mai2.userData.save(data)
            }
            "chu3" -> {
                val data = chu3.userData.findByCard_ExtId(card.extId) ?: (404 - "Chuni profile not found")
                setChu3Field(data, field, value)
                chu3.userData.save(data)
            }
            "ongeki" -> {
                val data = ongeki.u.data.findByCard_ExtId(card.extId) ?: (404 - "Ongeki profile not found")
                if (field != "userName") 400 - "Unsupported Ongeki profile field"
                data.userName = value
                ongeki.u.data.save(data)
            }
            else -> 400 - "Unsupported game"
        }
        log.info("Admin {} changed {} card {} field {}", actor.auId, game, card.id, field)
        return mapOf("success" to true)
    }

    private fun setMai2Field(data: Mai2UserDetail, field: Str, value: Str) {
        when (field) {
            "userName" -> data.userName = value
            "banState" -> data.banState = value.toIntOrNull() ?: (400 - "Invalid banState")
            "iconId" -> data.iconId = value.toIntOrNull() ?: (400 - "Invalid iconId")
            "plateId" -> data.plateId = value.toIntOrNull() ?: (400 - "Invalid plateId")
            "titleId" -> data.titleId = value.toIntOrNull() ?: (400 - "Invalid titleId")
            "partnerId" -> data.partnerId = value.toIntOrNull() ?: (400 - "Invalid partnerId")
            "frameId" -> data.frameId = value.toIntOrNull() ?: (400 - "Invalid frameId")
            else -> 400 - "Unsupported game profile field"
        }
    }

    private fun setChu3Field(data: Chu3UserData, field: Str, value: Str) {
        when (field) {
            "userName" -> data.userName = value
            "banState" -> data.banState = value.toIntOrNull() ?: (400 - "Invalid banState")
            else -> 400 - "Unsupported Chuni profile field"
        }
    }

    @Transactional
    @API("/user/item-grant")
    fun itemGrant(
        @RP token: Str,
        @RP auId: Long,
        @RP game: Str,
        @RP itemKind: Int,
        @RP itemId: Int,
        @RP amount: Int,
    ): Map<String, Any> {
        val actor = admin(token)
        val target = user(auId)
        if (game != "mai2") 400 - "Only mai2 is supported"
        val data = mai2Profile(target.auId) ?: (404 - "Maimai profile not found")
        val stock = grantMai2Item(data, itemKind, itemId, amount)
        log.info("Admin {} granted mai2 item {}/{} x{} to {}", actor.auId, itemKind, itemId, amount, target.auId)
        return mapOf("success" to true, "stock" to stock)
    }

    @Transactional
    @API("/card/item-grant")
    fun cardItemGrant(
        @RP token: Str,
        @RP cardId: Long,
        @RP game: Str,
        @RP itemKind: Int,
        @RP itemId: Int,
        @RP amount: Int,
    ): Map<String, Any> {
        val actor = admin(token)
        val card = cardRepo.findById(cardId).orElse(null) ?: (404 - "Card not found")
        if (game != "mai2") 400 - "Only mai2 is supported"
        val data = mai2.userData.findByCardExtId(card.extId) ?: (404 - "Maimai profile not found")
        val stock = grantMai2Item(data, itemKind, itemId, amount)
        log.info("Admin {} granted mai2 item {}/{} x{} to card {}", actor.auId, itemKind, itemId, amount, card.id)
        return mapOf("success" to true, "stock" to stock)
    }

    private fun grantMai2Item(data: Mai2UserDetail, itemKind: Int, itemId: Int, amount: Int): Int {
        if (Mai2ItemKind.ALL[itemKind] == null) 400 - "Invalid item kind"
        if (itemId < 0 || amount <= 0 || amount > 1_000_000) 400 - "Invalid item grant"
        val item = mai2.userItem.findByUserAndItemKindAndItemId(data, itemKind, itemId)
            ?: Mai2UserItem().apply {
                user = data
                this.itemKind = itemKind
                this.itemId = itemId
            }
        item.stock += amount
        item.isValid = true
        mai2.userItem.save(item)
        return item.stock
    }

    @Transactional
    @API("/user/keychip-set")
    fun keychipSet(@RP token: Str, @RP keychipId: Str, @RP enabled: Boolean): Map<String, Any> {
        val actor = admin(token)
        val keychip = userKeychipRepo.findByKeychipId(normalizeKeychip(keychipId))
            ?: (404 - "Keychip not found")
        keychip.enabled = enabled
        userKeychipRepo.save(keychip)
        if (!enabled) keychipSessionRepo.deleteAllByKeychipId(keychip.keychipId)
        log.info("Admin {} set keychip {} enabled={}", actor.auId, keychip.keychipId, enabled)
        return mapOf("success" to true, "enabled" to enabled)
    }

    @Transactional
    @API("/user/keychip-place")
    fun keychipPlace(@RP token: Str, @RP keychipId: Str, @RP(required = false) placeName: Str?): Map<String, Any> {
        val actor = admin(token)
        val keychip = userKeychipRepo.findByKeychipId(normalizeKeychip(keychipId))
            ?: (404 - "Keychip not found")
        val name = placeName?.trim() ?: ""
        if (name.length > 32) 400 - "店名最多 32 个字"
        // These would break the key=value reply the cabinet reads at power on.
        if (name.any { it == '&' || it == '=' || it.isISOControl() }) 400 - "店名不能包含 & = 或换行"
        keychip.placeName = name
        userKeychipRepo.save(keychip)
        log.info("Admin {} set keychip {} placeName={}", actor.auId, keychip.keychipId, name)
        return mapOf("success" to true, "placeName" to name)
    }

    @Transactional
    @API("/user/keychip-add")
    fun keychipAdd(@RP token: Str, @RP auId: Long, @RP keychipId: Str): Map<String, Any> {
        val actor = admin(token)
        val target = user(auId)
        val normalized = normalizeKeychip(keychipId)
        if (userKeychipRepo.existsByKeychipId(normalized)) 400 - "Keychip already exists"
        userKeychipRepo.save(UserKeychip(user = target, keychipId = normalized))
        log.info("Admin {} added keychip {} to user {}", actor.auId, normalized, target.auId)
        return mapOf("success" to true, "keychipId" to normalized)
    }

    @Transactional
    @API("/user/keychip-delete")
    fun keychipDelete(@RP token: Str, @RP keychipId: Str): Map<String, Any> {
        val actor = admin(token)
        val normalized = normalizeKeychip(keychipId)
        keychipSessionRepo.deleteAllByKeychipId(normalized)
        val keychip = userKeychipRepo.findByKeychipId(normalized) ?: (404 - "Keychip not found")
        userKeychipRepo.delete(keychip)
        log.info("Admin {} deleted keychip {}", actor.auId, normalized)
        return mapOf("success" to true)
    }

    @Transactional
    @API("/user/delete")
    fun userDelete(@RP token: Str, @RP auId: Long): Map<String, Any> {
        val actor = admin(token)
        if (actor.auId == auId) 400 - "You cannot delete your own account"
        val target = user(auId)
        if (target.isSuperAdmin) 400 - "The super admin account cannot be deleted"
        // Deleting an admin account would take their admin permission away.
        if (target.isAdmin && !actor.isSuperAdmin) 403 - "Only the super admin can delete another admin"
        val cleanup = accountDeletion.deleteDatabaseData(auId)
        accountDeletion.deleteUploadedFiles(cleanup)
        log.info("Admin {} deleted user {}", actor.auId, auId)
        return mapOf("success" to true)
    }

    @Transactional
    @API("/card/delete")
    fun cardDelete(@RP token: Str, @RP cardId: Long): Map<String, Any> {
        val actor = admin(token)
        val card = cardRepo.findById(cardId).orElse(null) ?: (404 - "Card not found")
        if (card.isGhost) 400 - "The ghost card can only be removed with its Net account"
        card.status = CardStatus.DELETED
        card.aquaUser = null
        cardRepo.saveAndFlush(card)
        log.info("Admin {} deleted card {}", actor.auId, card.id)
        return mapOf("success" to true)
    }

    private fun normalizeKeychip(value: Str): String {
        val normalized = value.trim().uppercase().replace("-", "")
        if (!keychipPattern.matches(normalized)) 400 - "Invalid keychip ID"
        return normalized
    }

    private fun parseBoolean(value: Str): Boolean = when (value.lowercase()) {
        "true", "1", "yes", "on" -> true
        "false", "0", "no", "off" -> false
        else -> 400 - "Invalid boolean value"
    }
}
