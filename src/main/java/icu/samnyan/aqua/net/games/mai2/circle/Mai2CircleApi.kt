package icu.samnyan.aqua.net.games.mai2.circle

import ext.*
import icu.samnyan.aqua.net.db.AquaNetUser
import icu.samnyan.aqua.net.db.AquaUserServices
import icu.samnyan.aqua.net.games.mai2.festa.Mai2FestaService
import icu.samnyan.aqua.sega.general.model.Card
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.sega.maimai2.model.request.Mai2CircleChallengeUpload
import icu.samnyan.aqua.sega.maimai2.model.request.Mai2CircleDataUpload
import icu.samnyan.aqua.sega.maimai2.model.request.Mai2CirclePointUpload
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

@Entity
@Table(name = "mai2_circle")
class Mai2CircleEntity(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @Column(name = "circle_name", nullable = false, length = 32)
    var circleName: String = "",
    @Column(name = "circle_code", nullable = false, unique = true, length = 16)
    var circleCode: String = "",
    @Column(name = "owner_ext_id", nullable = false, unique = true)
    var ownerExtId: Long = 0,
    @Column(name = "is_public", nullable = false)
    var isPublic: Boolean = true,
    @Column(name = "allow_anyone_join", nullable = false)
    var isAllowAnyoneJoin: Boolean = false,
    @Column(name = "circle_comment", nullable = false, length = 500)
    var comment: String = "",
    @Column(name = "circle_class", nullable = false)
    var circleClass: Int = 0,
    @Column(name = "is_place", nullable = false)
    var isPlace: Boolean = false,
    @Column(name = "place_id", nullable = false)
    var placeId: Int = 0,
    @Column(name = "created_at", nullable = false)
    var createdAt: LocalDateTime = LocalDateTime.now(),
    @Column(name = "updated_at", nullable = false)
    var updatedAt: LocalDateTime = LocalDateTime.now(),
)

@Entity
@Table(name = "mai2_circle_member")
class Mai2CircleMemberEntity(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @Column(name = "circle_id", nullable = false)
    var circleId: Long = 0,
    @Column(name = "aime_ext_id", nullable = false, unique = true)
    var aimeExtId: Long = 0,
    @Column(name = "joined_at", nullable = false)
    var joinedAt: LocalDateTime = LocalDateTime.now(),
    @Column(name = "last_login_date", nullable = false, length = 19)
    var lastLoginDate: String = "",
    /** Points of the running month, see [point_month]; the cabinet adds to it and uploads the new sum. */
    @Column(nullable = false)
    var point: Int = 0,
    /** The month [point] belongs to, as a month key. Empty only for rows from before months were tracked. */
    @Column(name = "point_month", nullable = false, length = 19)
    var pointMonth: String = "",
    /** The player's points of the month that was settled last, and which month that was. */
    @Column(name = "last_point", nullable = false)
    var lastPoint: Int = 0,
    @Column(name = "last_point_month", nullable = false, length = 19)
    var lastPointMonth: String = "",
    /** The month whose result screen and rewards the player has already got. */
    @Column(name = "reward_month", nullable = false, length = 19)
    var rewardMonth: String = "",
    @Column(name = "last_map_bonus_date", nullable = false, length = 32)
    var lastMapBonusDate: String = "",
    /** The player's share of the circle challenge: start of the challenge it counts for, achievement and reward flag. */
    @Column(name = "challenge_date", nullable = false, length = 19)
    var challengeDate: String = "",
    @Column(name = "challenge_achievement", nullable = false)
    var challengeAchievement: Int = 0,
    @Column(name = "challenge_reward_get", nullable = false)
    var challengeRewardGet: Boolean = false,
    /** The song the player proposed for the next challenge after their last credit. */
    @Column(name = "challenge_candidate", nullable = false)
    var challengeCandidate: Int = 0,
)

@Entity
@Table(name = "mai2_circle_join_request")
class Mai2CircleJoinRequestEntity(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @Column(name = "circle_id", nullable = false)
    var circleId: Long = 0,
    @Column(name = "aime_ext_id", nullable = false, unique = true)
    var aimeExtId: Long = 0,
    @Column(name = "requested_at", nullable = false)
    var requestedAt: LocalDateTime = LocalDateTime.now(),
)

interface Mai2CircleRepo : JpaRepository<Mai2CircleEntity, Long> {
    fun findByCircleCodeIgnoreCase(circleCode: String): Mai2CircleEntity?
    @Query("select c from Mai2CircleEntity c where :q = '' or lower(c.circleName) like lower(concat('%', :q, '%')) or lower(c.circleCode) = lower(:q)")
    fun search(@Param("q") q: String, pageable: org.springframework.data.domain.Pageable): org.springframework.data.domain.Page<Mai2CircleEntity>
    @Query("select c from Mai2CircleEntity c where c.isPlace = true and c.placeId = :placeId")
    fun findPlace(@Param("placeId") placeId: Int): Mai2CircleEntity?
}

interface Mai2CircleMemberRepo : JpaRepository<Mai2CircleMemberEntity, Long> {
    fun findByAimeExtId(aimeExtId: Long): Mai2CircleMemberEntity?
    fun findByCircleId(circleId: Long, pageable: org.springframework.data.domain.Pageable): org.springframework.data.domain.Page<Mai2CircleMemberEntity>
    fun findByCircleIdOrderByPointDescJoinedAtAsc(circleId: Long): List<Mai2CircleMemberEntity>
    fun countByCircleId(circleId: Long): Long
    fun findAllByCircleId(circleId: Long): List<Mai2CircleMemberEntity>
    @Query("select coalesce(sum(m.point), 0) from Mai2CircleMemberEntity m where m.circleId = :circleId")
    fun sumPoint(@Param("circleId") circleId: Long): Long
    fun findFirstByCircleIdAndAimeExtIdNotOrderByJoinedAtAscIdAsc(circleId: Long, aimeExtId: Long): Mai2CircleMemberEntity?
    fun findByPointMonth(pointMonth: String): List<Mai2CircleMemberEntity>
    @Query("select min(m.pointMonth) from Mai2CircleMemberEntity m where m.pointMonth <> '' and m.pointMonth < :current")
    fun oldestPendingMonth(@Param("current") current: String): String?
    @Transactional fun deleteByCircleIdAndAimeExtId(circleId: Long, aimeExtId: Long)
}

interface Mai2CircleJoinRequestRepo : JpaRepository<Mai2CircleJoinRequestEntity, Long> {
    fun findByAimeExtId(aimeExtId: Long): Mai2CircleJoinRequestEntity?
    fun findByCircleId(circleId: Long, pageable: org.springframework.data.domain.Pageable): org.springframework.data.domain.Page<Mai2CircleJoinRequestEntity>
    fun countByCircleId(circleId: Long): Long
    @Transactional fun deleteByCircleIdAndAimeExtId(circleId: Long, aimeExtId: Long)
}

data class CircleInput(
    val circleId: Long = 0,
    val circleName: String = "",
    val circleCode: String = "",
    val circleClass: Int = 0,
    val isPlace: Boolean = false,
    val placeId: Int = 0,
    val aggrDate: String = "",
    val isPublic: Boolean = true,
    val isAllowAnyoneJoin: Boolean = false,
    val comment: String = "",
)

data class CirclePage<T>(
    val content: List<T>,
    val totalElements: Long,
    val totalPages: Int,
    val page: Int,
)

private val CABINET_DATE = Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}(\.\d{1,6})?""")

@Service
class Mai2CircleService(
    private val us: AquaUserServices,
    private val mai2: Mai2Repos,
    private val circles: Mai2CircleRepo,
    private val members: Mai2CircleMemberRepo,
    private val requests: Mai2CircleJoinRequestRepo,
    private val results: Mai2CircleResultRepo,
    private val challenges: Mai2CircleChallengeRepo,
    private val season: Mai2CircleSeasonService,
    private val festa: Mai2FestaService,
    txManager: PlatformTransactionManager,
) {
    private val tx = TransactionTemplate(txManager)

    /** Runs [block] in a transaction that starts after a pending month was settled, so it never sees last month's points. */
    private fun <T> settled(block: () -> T): T {
        season.ensureSettled()
        @Suppress("UNCHECKED_CAST")
        return tx.execute { block() } as T
    }

    /** Like [settled], for blocks that show the circle challenge of the player: starts the next one first if it is due. */
    private fun <T> withChallenge(extId: Long, block: () -> T): T {
        season.ensureSettled()
        members.findByAimeExtId(extId)?.let { circles.findById(it.circleId).orElse(null) }?.takeIf { !it.isPlace }?.let(season::ensureChallenge)
        return settled(block)
    }

    private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    private fun nowString() = LocalDateTime.now().format(dateFormat)

    private fun <T> withPlayer(token: String, aimeId: String, action: (Card, Long, String) -> T): T =
        us.jwt.auth(token) { account ->
            val card = us.cardRepo.findByLuid(aimeId)
                ?: aimeId.toLongOrNull()?.let(us.cardRepo::findByExtId)
                ?: (404 - "Card not found")
            if (card.aquaUser?.auId != account.auId) (403 - "Card is not linked to this account")
            // Linked physical cards use the same account profile as the game server.
            val profileCard = account.ghostCard
            val profile = mai2.userData.findByCardExtId(profileCard.extId)
                ?: (404 - "Maimai DX profile not found on this account")
            action(profileCard, profile.id, profile.userName)
        }

    private fun pageIndex(page: Int?) = (page ?: 0).coerceIn(0, 100_000)

    private fun circleView(circle: Mai2CircleEntity) = mapOf(
        "circleId" to circle.id,
        "circleClass" to circle.circleClass,
        "circleName" to circle.circleName,
        "isPlace" to circle.isPlace,
        "placeId" to circle.placeId,
        "isPublic" to circle.isPublic,
        "aggrDate" to "",
        "circleCode" to circle.circleCode,
        "comment" to circle.comment,
        "isAllowAnyoneJoin" to circle.isAllowAnyoneJoin,
        "memberCount" to members.countByCircleId(circle.id),
        "circlePoint" to season.currentTotal(circle.id),
    )

    private fun memberView(member: Mai2CircleMemberEntity, ownerExtId: Long = 0): Map<String, Any?> {
        val user = mai2.userData.findByCardExtId(member.aimeExtId)
        return mapOf(
            "userCode" to member.aimeExtId.toString(),
            "isOwner" to (member.aimeExtId == ownerExtId),
            "userProfile" to mapOf(
                "userName" to (user?.userName ?: "Unknown player"),
                "playerRating" to (user?.playerRating ?: 0),
                "lastPlayDate" to (user?.lastPlayDate ?: ""),
            ),
            "userCircleData" to mapOf(
                "id" to member.id,
                "circleId" to member.circleId,
                "lastLoginDate" to member.lastLoginDate,
            ),
            "userCirclePointData" to mapOf(
                "id" to member.id,
                "circleId" to member.circleId,
                "userName" to (user?.userName ?: "Unknown player"),
                "aggrDate" to "",
                "point" to member.point,
                "recordDate" to member.lastLoginDate,
                "rewardGet" to false,
            ),
            "userCircleChallenge" to null,
        )
    }

    private fun requireOwner(circle: Mai2CircleEntity, extId: Long) {
        if (circle.ownerExtId != extId) (403 - "Circle owner permission required")
    }

    private fun requireNoCircle(extId: Long) {
        if (members.findByAimeExtId(extId) != null) (409 - "This card already belongs to a circle")
    }

    // The login check writes to the session, so it stays out of the transaction: the website sends several requests at
    // once, and their transactions would run into each other there.
    fun userCircleInfo(token: String, aimeId: String): Map<String, Any?> =
        withPlayer(token, aimeId) { card, _, userName -> withChallenge(card.extId) { circleInfoOf(card, userName) } }

    private fun circleInfoOf(card: Card, userName: String): Map<String, Any?> {
        val member = members.findByAimeExtId(card.extId)
        val circle = member?.let { circles.findById(it.circleId).orElse(null) }
        val challenge = circle?.let(season::challengeOf)
        val challengeView = if (circle != null && member != null && challenge != null) mapOf(
            "musicId" to challenge.musicId,
            "updateDate" to challenge.updateDate,
            "achievement" to season.challengeTotal(circle.id, challenge),
            "target" to Mai2CircleRules.CHALLENGE_TARGET,
            "userAchievement" to if (member.challengeDate == challenge.updateDate) member.challengeAchievement else 0,
            "completed" to challenge.rewardStatus,
        ) else null
        return mapOf(
            "joinedCircle" to circle?.let(::circleView),
            "circleChallenge" to challengeView,
            "userCircleData" to member?.let { mapOf("id" to it.id, "circleId" to it.circleId, "lastLoginDate" to it.lastLoginDate) },
            "userCirclePointData" to member?.let { mapOf("id" to it.id, "circleId" to it.circleId, "userName" to userName, "aggrDate" to season.currentMonth(), "point" to it.point, "recordDate" to it.lastLoginDate, "rewardGet" to false) },
            "userCirclePointRankingResult" to if (circle != null && member != null) pointRankingOf(card.extId) else null,
            "userCircleChallenge" to challengeView,
            "isCircleOwner" to (circle?.ownerExtId == card.extId),
        )
    }

    @Transactional(readOnly = true)
    fun publicCircles(token: String, aimeId: String, page: Int?): CirclePage<Map<String, Any?>> = withPlayer(token, aimeId) { _, _, _ ->
        val p = pageIndex(page)
        // Every circle is listed on the website, whether or not it is flagged public.
        val result = circles.findAll(PageRequest.of(p, 10, Sort.by(Sort.Direction.DESC, "createdAt")))
        CirclePage(result.content.map(::circleView), result.totalElements, result.totalPages, p)
    }

    @Transactional(readOnly = true)
    fun circleMembers(token: String, aimeId: String, page: Int?): CirclePage<Map<String, Any?>> = withPlayer(token, aimeId) { card, _, _ ->
        val member = members.findByAimeExtId(card.extId) ?: (404 - "Circle not found")
        val circle = circles.findById(member.circleId).orElse(null) ?: (404 - "Circle not found")
        requireOwner(circle, card.extId)
        val p = pageIndex(page)
        val result = members.findByCircleId(circle.id, PageRequest.of(p, 10, Sort.by(Sort.Direction.ASC, "joinedAt")))
        CirclePage(result.content.map { memberView(it, circle.ownerExtId) }, result.totalElements, result.totalPages, p)
    }

    @Transactional(readOnly = true)
    fun joinRequests(token: String, aimeId: String, page: Int?): CirclePage<Map<String, Any?>> = withPlayer(token, aimeId) { card, _, _ ->
        val member = members.findByAimeExtId(card.extId) ?: (404 - "Circle not found")
        val circle = circles.findById(member.circleId).orElse(null) ?: (404 - "Circle not found")
        requireOwner(circle, card.extId)
        val p = pageIndex(page)
        val result = requests.findByCircleId(circle.id, PageRequest.of(p, 10, Sort.by(Sort.Direction.ASC, "requestedAt")))
        CirclePage(result.content.map { request ->
            val user = mai2.userData.findByCardExtId(request.aimeExtId)
            mapOf(
                "userCode" to request.aimeExtId.toString(),
                "requestTime" to request.requestedAt.format(dateFormat),
                "userProfile" to mapOf(
                    "userName" to (user?.userName ?: "Unknown player"),
                    "playerRating" to (user?.playerRating ?: 0),
                    "lastPlayDate" to (user?.lastPlayDate ?: ""),
                ),
            )
        }, result.totalElements, result.totalPages, p)
    }

    @Transactional
    fun createCircle(token: String, aimeId: String, input: CircleInput): Boolean = withPlayer(token, aimeId) { card, _, _ ->
        requireNoCircle(card.extId)
        if (input.circleName.isBlank() || input.circleName.trim().length > 32) (400 - "Circle name must be 1-32 characters")
        val circle = circles.saveAndFlush(Mai2CircleEntity(
            circleName = input.circleName.trim(), circleCode = newCode(), ownerExtId = card.extId,
            isPublic = input.isPublic, isAllowAnyoneJoin = input.isAllowAnyoneJoin,
            comment = input.comment.trim().take(500), createdAt = LocalDateTime.now(), updatedAt = LocalDateTime.now(),
        ))
        members.save(Mai2CircleMemberEntity(circleId = circle.id, aimeExtId = card.extId, lastLoginDate = nowString(), pointMonth = season.currentMonth()))
        true
    }

    @Transactional
    fun updateCircle(token: String, aimeId: String, input: CircleInput): Boolean = withPlayer(token, aimeId) { card, _, _ ->
        val circle = ownerCircle(card.extId)
        if (input.circleName.isBlank() || input.circleName.trim().length > 32) (400 - "Circle name must be 1-32 characters")
        circle.circleName = input.circleName.trim()
        circle.comment = input.comment.trim().take(500)
        circle.isPublic = input.isPublic
        circle.isAllowAnyoneJoin = input.isAllowAnyoneJoin
        circle.updatedAt = LocalDateTime.now()
        circles.save(circle)
        true
    }

    @Transactional
    fun requestJoin(token: String, aimeId: String, circleId: Long): Boolean = withPlayer(token, aimeId) { card, _, _ ->
        requireNoCircle(card.extId)
        val circle = circles.findById(circleId).orElse(null) ?: (404 - "Circle not found")
        join(circle, card.extId)
        true
    }

    @Transactional
    fun requestJoinByCode(token: String, aimeId: String, circleCode: String): Boolean = withPlayer(token, aimeId) { card, _, _ ->
        val circle = circles.findByCircleCodeIgnoreCase(circleCode.trim()) ?: (404 - "Circle not found")
        requireNoCircle(card.extId)
        join(circle, card.extId)
        true
    }

    @Transactional
    fun approve(token: String, aimeId: String, userCode: String): Boolean = withPlayer(token, aimeId) { card, _, _ ->
        val circle = ownerCircle(card.extId)
        val extId = userCode.toLongOrNull() ?: (400 - "Invalid player code")
        val request = requests.findByAimeExtId(extId) ?: (404 - "Join request not found")
        if (request.circleId != circle.id) (404 - "Join request not found")
        requireNoCircle(extId)
        requireJoinAllowed()
        addMember(circle.id, extId)
        requests.delete(request)
        true
    }

    @Transactional
    fun reject(token: String, aimeId: String, userCode: String): Boolean = withPlayer(token, aimeId) { card, _, _ ->
        val circle = ownerCircle(card.extId)
        val extId = userCode.toLongOrNull() ?: (400 - "Invalid player code")
        requests.deleteByCircleIdAndAimeExtId(circle.id, extId)
        true
    }

    @Transactional
    fun kick(token: String, aimeId: String, userCode: String): Boolean = withPlayer(token, aimeId) { card, _, _ ->
        val circle = ownerCircle(card.extId)
        val extId = userCode.toLongOrNull() ?: (400 - "Invalid player code")
        if (extId == circle.ownerExtId) (400 - "The circle owner cannot be removed")
        members.deleteByCircleIdAndAimeExtId(circle.id, extId)
        true
    }

    @Transactional
    fun exitCircle(token: String, aimeId: String): Boolean = withPlayer(token, aimeId) { card, _, _ ->
        val member = members.findByAimeExtId(card.extId) ?: (404 - "Circle not found")
        val circle = circles.findById(member.circleId).orElse(null) ?: (404 - "Circle not found")
        if (circle.ownerExtId == card.extId) (400 - "The owner must dissolve the circle")
        members.delete(member)
        true
    }

    @Transactional
    fun dissolveCircle(token: String, aimeId: String): Boolean = withPlayer(token, aimeId) { card, _, _ ->
        circles.delete(ownerCircle(card.extId))
        true
    }

    /**
     * Takes a player whose account is deleted out of the circles. A circle they own goes to the member who has been
     * there the longest, or is dissolved when nobody is left.
     */
    @Transactional
    fun forgetPlayer(extId: Long) {
        requests.findByAimeExtId(extId)?.let(requests::delete)
        val member = members.findByAimeExtId(extId) ?: return
        members.delete(member)
        val circle = circles.findById(member.circleId).orElse(null)?.takeIf { it.ownerExtId == extId } ?: return
        val next = members.findFirstByCircleIdAndAimeExtIdNotOrderByJoinedAtAscIdAsc(circle.id, extId)
        if (next == null) circles.delete(circle)
        else circles.save(circle.also { it.ownerExtId = next.aimeExtId; it.updatedAt = LocalDateTime.now() })
    }

    private fun ownerCircle(extId: Long): Mai2CircleEntity {
        val member = members.findByAimeExtId(extId) ?: (404 - "Circle not found")
        val circle = circles.findById(member.circleId).orElse(null) ?: (404 - "Circle not found")
        requireOwner(circle, extId)
        return circle
    }

    private fun requireJoinAllowed() {
        if (festa.circleJoinBlocked()) (403 - "Circles cannot be joined during the current festa")
    }

    private fun join(circle: Mai2CircleEntity, extId: Long) {
        requireJoinAllowed()
        if (circle.isAllowAnyoneJoin) return addMember(circle.id, extId)
        val existing = requests.findByAimeExtId(extId)
        if (existing?.circleId == circle.id) (409 - "Join request already exists")
        // A player has one request at most (unique key). Deleting it and inserting a new one fails, because Hibernate
        // sends the insert first, so the request is moved to the new circle instead.
        requests.save(existing?.also { it.circleId = circle.id; it.requestedAt = LocalDateTime.now() }
            ?: Mai2CircleJoinRequestEntity(circleId = circle.id, aimeExtId = extId))
    }

    private fun addMember(circleId: Long, extId: Long) {
        requests.findByAimeExtId(extId)?.let(requests::delete)
        members.save(Mai2CircleMemberEntity(circleId = circleId, aimeExtId = extId, lastLoginDate = nowString(), pointMonth = season.currentMonth()))
    }

    private fun newCode(): String {
        repeat(5) {
            val code = UUID.randomUUID().toString().replace("-", "").take(8).uppercase()
            if (circles.findByCircleCodeIgnoreCase(code) == null) return code
        }
        throw IllegalStateException("Unable to generate a circle code")
    }

    fun gameUserCircleData(extId: Long): Map<String, Any?> = settled { circleDataOf(extId) }

    private fun circleDataOf(extId: Long): Map<String, Any?> {
        val none = mapOf("circleId" to 0, "circleName" to "一緒に歌おう！", "isPlace" to false, "circleClass" to 0, "lastLoginDate" to "", "circlePointRankingList" to emptyList<Any>(), "mapBonusId" to 0, "lastMapBonusDate" to "")
        val member = members.findByAimeExtId(extId) ?: return none
        val circle = circles.findById(member.circleId).orElse(null) ?: return none
        member.lastLoginDate = nowString()
        members.save(member)
        val all = members.findByCircleIdOrderByPointDescJoinedAtAsc(circle.id)
        val names = mai2.userData.findNames(all.map { it.aimeExtId }).associate { it.extId to it.userName }
        val ranking = all.mapIndexed { index, entry ->
            mapOf("userId" to entry.aimeExtId, "userName" to (names[entry.aimeExtId] ?: ""), "rank" to index + 1, "point" to entry.point)
        }
        return mapOf(
            "circleId" to circle.id, "circleName" to circle.circleName, "isPlace" to circle.isPlace, "circleClass" to circle.circleClass,
            "lastLoginDate" to member.lastLoginDate, "circlePointRankingList" to ranking,
            "mapBonusId" to Mai2CircleRules.mapBonusId(all.size), "lastMapBonusDate" to member.lastMapBonusDate,
        )
    }

    @Transactional(readOnly = true)
    fun gamePlaceCircleData(placeId: Int): Map<String, Any> {
        val circle = circles.findPlace(placeId)
        return mapOf("returnCode" to 0, "circleId" to (circle?.id ?: 0L), "aggrDate" to "")
    }

    fun gameUserCircleChallenge(extId: Long): Map<String, Any?> = withChallenge(extId) { challengeOf(extId) }

    private fun challengeOf(extId: Long): Map<String, Any?> {
        val none = mapOf("userId" to extId, "userCircleChallenge" to null, "circleCircleChallenge" to null, "achievement" to 0)
        val member = members.findByAimeExtId(extId) ?: return none
        val circle = circles.findById(member.circleId).orElse(null)?.takeIf { !it.isPlace } ?: return none
        val challenge = season.challengeOf(circle) ?: return none
        val mine = member.challengeDate == challenge.updateDate
        return mapOf(
            "userId" to extId,
            "userCircleChallenge" to mapOf(
                "circleId" to circle.id, "updateDate" to challenge.updateDate, "achievement" to if (mine) member.challengeAchievement else 0,
                "musicId" to member.challengeCandidate, "rewardGet" to (mine && member.challengeRewardGet),
            ),
            "circleCircleChallenge" to mapOf("circleId" to circle.id, "updateDate" to challenge.updateDate, "musicId" to challenge.musicId, "rewardStatus" to challenge.rewardStatus),
            "achievement" to season.challengeTotal(circle.id, challenge),
        )
    }

    /** The running month's entry the cabinet adds its points to, plus last month's with the "already rewarded" flag. */
    fun gameUserCirclePointData(extId: Long): Map<String, Any?> = settled { pointDataOf(extId) }

    private fun pointDataOf(extId: Long): Map<String, Any?> {
        val member = members.findByAimeExtId(extId)
        val circle = member?.let { circles.findById(it.circleId).orElse(null) }
        val userName = mai2.userData.findByCardExtId(extId)?.userName ?: ""
        val current = season.currentMonth()
        val list = if (member == null || circle == null) emptyList() else buildList {
            add(mapOf("id" to member.id, "circleId" to circle.id, "userName" to userName, "aggrDate" to current, "point" to member.point, "recordDate" to member.lastLoginDate, "rewardGet" to false))
            if (member.lastPointMonth == season.previousMonth()) {
                add(mapOf("id" to member.id, "circleId" to circle.id, "userName" to userName, "aggrDate" to member.lastPointMonth, "point" to member.lastPoint, "recordDate" to member.lastLoginDate, "rewardGet" to (member.rewardMonth == member.lastPointMonth)))
            }
        }
        return mapOf("userId" to extId, "aggrDate" to current, "userCirclePointDataList" to list)
    }

    /** How the player's circle did last month: its rank among all circles and its total. Empty when it has no result to show. */
    fun gameUserCirclePointRanking(extId: Long): Map<String, Any?> = settled { pointRankingOf(extId) }

    private fun pointRankingOf(extId: Long): Map<String, Any?> {
        val member = members.findByAimeExtId(extId)
        val circle = member?.let { circles.findById(it.circleId).orElse(null) }
            ?: return mapOf("circleId" to 0, "circleName" to "一緒に歌おう！", "aggrDate" to "", "lastMonthCircleRank" to 0, "lastMonthPoint" to 0)
        val last = season.previousMonth()
        // Only members who were there when the month was settled get to see it.
        val result = if (member.lastPointMonth == last) results.findByCircleIdAndAggrDate(circle.id, last) else null
        return mapOf(
            "circleId" to circle.id, "circleName" to circle.circleName, "aggrDate" to (result?.let { last } ?: ""),
            "lastMonthCircleRank" to (result?.circleRank ?: 0), "lastMonthPoint" to (result?.totalPoint ?: 0),
        )
    }

    /** What the cabinet uploads at the end of a credit that concerns circles. */
    fun applyUpload(extId: Long, points: List<Mai2CirclePointUpload>?, data: Mai2CircleDataUpload?, challengeList: List<Mai2CircleChallengeUpload>?) =
        settled { saveUpload(extId, points, data, challengeList) }

    private fun saveUpload(extId: Long, points: List<Mai2CirclePointUpload>?, data: Mai2CircleDataUpload?, challengeList: List<Mai2CircleChallengeUpload>?) {
        val member = members.findByAimeExtId(extId) ?: return
        val current = season.currentMonth()
        val circle = circles.findById(member.circleId).orElse(null) ?: return
        points?.let { list ->
            // The sum for the running month; entries of another month come from a credit that began before the turn of the month.
            list.lastOrNull { it.circleId == member.circleId && (it.aggrDate.isNullOrBlank() || it.aggrDate == current) && (it.point ?: -1) >= 0 }
                // Within a month the sum only grows; a smaller one is an old save sent again.
                ?.point?.let { member.point = maxOf(member.point, it) }
            if (list.any { it.circleId == member.circleId && it.rewardGet == true && member.lastPointMonth.isNotEmpty() && it.aggrDate == member.lastPointMonth }) {
                member.rewardMonth = member.lastPointMonth
            }
        }
        // The cabinet writes 'yyyy-MM-dd HH:mm:ss.f'; keep it as it is, but only when it really is a date.
        data?.lastMapBonusDate?.trim()?.takeIf { CABINET_DATE.matches(it) && it > member.lastMapBonusDate }?.let { member.lastMapBonusDate = it }
        val entry = challengeList?.lastOrNull { it.circleId == member.circleId }
        if (entry != null) {
            val challenge = challenges.findByCircleId(circle.id)
            entry.musicId?.takeIf { it in 1 until 100000 }?.let { member.challengeCandidate = it }
            if (challenge != null && entry.updateDate == challenge.updateDate) {
                val sameChallenge = member.challengeDate == challenge.updateDate
                member.challengeDate = challenge.updateDate
                member.challengeAchievement = maxOf(if (sameChallenge) member.challengeAchievement else 0, (entry.achievement ?: 0).coerceIn(0, Mai2CircleRules.CHALLENGE_TARGET))
                member.challengeRewardGet = (sameChallenge && member.challengeRewardGet) || entry.rewardGet == true
                members.save(member)
                season.checkChallengeDone(circle.id, challenge)
                return
            }
        }
        members.save(member)
    }
}

@RestController
@API("api/game/maimai2")
class Mai2CircleApi(private val service: Mai2CircleService) {
    @API("circle")
    fun circle(@RP token: String, @RP aimeId: String, @RP(required = false) page: Int?) = service.publicCircles(token, aimeId, page)

    @API("circleMemberUser")
    fun circleMemberUser(@RP token: String, @RP aimeId: String, @RP(required = false) page: Int?) = service.circleMembers(token, aimeId, page)

    @API("requestJoinCircleList")
    fun requestJoinCircleList(@RP token: String, @RP aimeId: String, @RP(required = false) page: Int?) = service.joinRequests(token, aimeId, page)

    @API("userCircleInfo")
    fun userCircleInfo(@RP token: String, @RP aimeId: String) = service.userCircleInfo(token, aimeId)

    @API("createCircle")
    fun createCircle(@RP token: String, @RP aimeId: String, @RB circle: CircleInput) = service.createCircle(token, aimeId, circle)

    @API("updateCircle")
    fun updateCircle(@RP token: String, @RP aimeId: String, @RB circle: CircleInput) = service.updateCircle(token, aimeId, circle)

    @API("requestJoinCircle")
    fun requestJoinCircle(@RP token: String, @RP aimeId: String, @RP circleId: Long) = service.requestJoin(token, aimeId, circleId)

    @API("requestJoinCircleByCode")
    fun requestJoinCircleByCode(@RP token: String, @RP aimeId: String, @RP circleCode: String) = service.requestJoinByCode(token, aimeId, circleCode)

    @API("deleteUserToCircle")
    fun deleteUserToCircle(@RP token: String, @RP aimeId: String, @RP userCode: String) = service.kick(token, aimeId, userCode)

    @API("exitCircle")
    fun exitCircle(@RP token: String, @RP aimeId: String) = service.exitCircle(token, aimeId)

    @API("dissolveCircle")
    fun dissolveCircle(@RP token: String, @RP aimeId: String) = service.dissolveCircle(token, aimeId)

    @API("approveUserJoinCircle")
    fun approveUserJoinCircle(@RP token: String, @RP aimeId: String, @RP userCode: String) = service.approve(token, aimeId, userCode)

    @API("rejectUserJoinCircle")
    fun rejectUserJoinCircle(@RP token: String, @RP aimeId: String, @RP userCode: String) = service.reject(token, aimeId, userCode)
}
