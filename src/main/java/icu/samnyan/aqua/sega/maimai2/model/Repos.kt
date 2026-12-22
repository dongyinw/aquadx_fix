@file:Suppress("FunctionName")

package icu.samnyan.aqua.sega.maimai2.model

import icu.samnyan.aqua.net.games.GenericPlaylogRepo
import icu.samnyan.aqua.net.games.GenericUserDataRepo
import icu.samnyan.aqua.net.games.GenericUserMusicRepo
import icu.samnyan.aqua.net.games.IUserRepo
import icu.samnyan.aqua.sega.general.model.Card
import icu.samnyan.aqua.sega.maimai2.model.userdata.*
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.NoRepositoryBean
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import icu.samnyan.aqua.sega.util.GameDataService
import icu.samnyan.aqua.sega.util.StaticRepo
import java.util.*

@NoRepositoryBean
interface Mai2UserLinked<T : Any>: JpaRepository<T, Long>, IUserRepo<Mai2UserDetail, T> {
    fun findByUser_Card_ExtId(userId: Long): List<T>
    fun findByUser_Card_ExtId(userId: Long, page: Pageable): Page<T>
    fun findSingleByUser_Card_ExtId(userId: Long): T?
    @Transactional
    fun deleteByUser(user: Mai2UserDetail)
}

interface Mai2MapEncountNpcRepo : Mai2UserLinked<Mai2MapEncountNpc>

interface Mai2UserActRepo : Mai2UserLinked<Mai2UserAct>

/** How many players played a chart, and how many of them reached each mark with their best score. */
data class Mai2ChartStat(
    val musicId: Int, val level: Int, val total: Long,
    val ap: Long, val s: Long, val ss: Long, val sss: Long, val sssPlus: Long,
)

/** The part of a ghost that is needed to choose opponents, without the large recording. */
data class Mai2GhostRef(val id: Long, val userId: Long, val rate: Int)

data class Mai2PlayerName(val extId: Long, val userName: String)

interface Mai2UserCardRepo : Mai2UserLinked<Mai2UserCard> {
    fun findByUserAndCardId(user: Mai2UserDetail, cardId: Int): Mai2UserCard?
}

interface Mai2UserCharacterRepo : Mai2UserLinked<Mai2UserCharacter> {
    fun findByUserAndCharacterIdIn(user: Mai2UserDetail, characterIds: Collection<Int>): List<Mai2UserCharacter>
}

interface Mai2UserChargeRepo : Mai2UserLinked<Mai2UserCharge> {
    fun findByUserAndChargeId(user: Mai2UserDetail, chargeId: Int): Mai2UserCharge?
    fun findByUserAndChargeIdIn(user: Mai2UserDetail, chargeIds: Collection<Int>): List<Mai2UserCharge>
}

interface Mai2UserCourseRepo : Mai2UserLinked<Mai2UserCourse> {
    fun findByUserAndCourseIdIn(user: Mai2UserDetail, courseIds: Collection<Int>): List<Mai2UserCourse>
}

interface Mai2UserDataRepo : GenericUserDataRepo<Mai2UserDetail> {
    fun findByCardExtId(userId: Long): Mai2UserDetail?

    @Query("select new icu.samnyan.aqua.sega.maimai2.model.Mai2PlayerName(c.extId, u.userName) from Maimai2UserData u join u.card c where c.extId in :extIds")
    fun findNames(extIds: Collection<Long>): List<Mai2PlayerName>

    /** Profiles together with the website account they belong to. */
    @Query("select u from Maimai2UserData u left join fetch u.card c left join fetch c.aquaUser where u.id in :ids")
    fun findWithAccount(ids: Collection<Long>): List<Mai2UserDetail>

    @Modifying
    @Transactional
    fun deleteByCard(card: Card): Void
}

interface Mai2UserExtendRepo : Mai2UserLinked<Mai2UserExtend>

interface Mai2UserFavoriteRepo : Mai2UserLinked<Mai2UserFavorite> {
    fun findByUserAndItemKindIn(user: Mai2UserDetail, kinds: Collection<Int>): List<Mai2UserFavorite>

    fun findByUser_Card_ExtIdAndItemKind(userId: Long, kind: Int): Mai2UserFavorite?
}

interface Mai2UserFriendSeasonRankingRepo : Mai2UserLinked<Mai2UserFriendSeasonRanking> {
    fun findByUserAndSeasonIdIn(user: Mai2UserDetail, seasonIds: Collection<Int>): List<Mai2UserFriendSeasonRanking>

    /** Number of rows that rank above the given one in a season: more points, or the same points reached earlier. */
    @Query("""select count(r) from Mai2UserFriendSeasonRanking r
        where r.seasonId = :seasonId and r.point > 0 and (r.point > :point or (r.point = :point and
        (r.recordDate < :recordDate or (r.recordDate = :recordDate and r.id < :id))))""")
    fun countAhead(seasonId: Int, point: Int, recordDate: String, id: Long): Long
}

interface Mai2UserClaimLogRepo : Mai2UserLinked<Mai2UserClaimLog> {
    fun countByUserAndKindAndCreatedAtGreaterThanEqual(user: Mai2UserDetail, kind: String, since: java.time.LocalDateTime): Long
    @Query("select l from Mai2UserClaimLog l join fetch l.user u left join fetch u.card order by l.id desc")
    fun findRecentWithUser(pageable: Pageable): List<Mai2UserClaimLog>
}

interface Mai2UserGhostRepo : Mai2UserLinked<Mai2UserGhostEntry> {
    fun findByUserAndMusicIdAndDifficulty(user: Mai2UserDetail, musicId: Int, difficulty: Int): Mai2UserGhostEntry?
    fun findByUserOrderByPlayDatetimeDescIdDesc(user: Mai2UserDetail): List<Mai2UserGhostEntry>

    /** Ghosts with a note-by-note recording, and those made from a play's score only. */
    fun countByResultNumGreaterThan(resultNum: Int): Long
    fun countByResultNum(resultNum: Int): Long

    @Query("select count(distinct g.user.id) from Mai2UserGhostEntry g")
    fun countPlayers(): Long

    /** The newest ghosts of other players, leaving out everyone who is banned or hidden from the leaderboards. */
    @Query("""select new icu.samnyan.aqua.sega.maimai2.model.Mai2GhostRef(g.id, u.id, g.rate)
        from Mai2UserGhostEntry g join g.user u join u.card c left join c.aquaUser a
        where u.id <> :userId and u.banState = 0 and c.rankingBanned = false and (a is null or a.optOutOfLeaderboard = false)
        order by g.playDatetime desc, g.id desc""")
    fun findRecentRefsOfOthers(userId: Long, page: Pageable): List<Mai2GhostRef>

    /** Ghosts of players who are banned or hidden from the leaderboards. */
    @Query("""select g.id from Mai2UserGhostEntry g join g.user u left join u.card c left join c.aquaUser a
        where u.banState <> 0 or c.rankingBanned = true or a.optOutOfLeaderboard = true""")
    fun findIdsOfHiddenPlayers(): List<Long>

    @Query("select new icu.samnyan.aqua.sega.maimai2.model.Mai2GhostRef(g.id, g.user.id, g.rate) from Mai2UserGhostEntry g where g.resultNum = 0")
    fun findScoreOnlyRefs(): List<Mai2GhostRef>
}

interface Mai2UserGeneralDataRepo : Mai2UserLinked<Mai2UserGeneralData> {
    fun findByUserAndPropertyKey(user: Mai2UserDetail, key: String): Mai2UserGeneralData?

    fun findByUserAndPropertyKeyIn(user: Mai2UserDetail, keys: Collection<String>): List<Mai2UserGeneralData>

    fun findByUser_Card_ExtIdAndPropertyKey(userId: Long, key: String): Mai2UserGeneralData?

    fun findByUser_Card_ExtIdAndPropertyKeyIn(userId: Long, keys: Collection<String>): List<Mai2UserGeneralData>
}

interface Mai2UserItemRepo : Mai2UserLinked<Mai2UserItem> {
    fun findByUserCardExtIdAndItemKind(userId: Long, kind: Int): List<Mai2UserItem>
    fun findByUserAndItemKindAndItemId(user: Mai2UserDetail, itemKind: Int, itemId: Int): Mai2UserItem?
    fun findByUserAndItemKindInAndItemIdIn(user: Mai2UserDetail, itemKinds: Collection<Int>, itemIds: Collection<Int>): List<Mai2UserItem>

    fun findByUser_Card_ExtIdAndItemKind(userId: Long, kind: Int, page: Pageable): Page<Mai2UserItem>
}

interface Mai2UserLoginBonusRepo : Mai2UserLinked<Mai2UserLoginBonus> {
    fun findByUserAndBonusIdIn(user: Mai2UserDetail, bonusIds: Collection<Int>): List<Mai2UserLoginBonus>
}

interface Mai2UserMapRepo : Mai2UserLinked<Mai2UserMap> {
    fun findByUserAndMapIdIn(user: Mai2UserDetail, mapIds: Collection<Int>): List<Mai2UserMap>
}

interface Mai2UserMusicDetailRepo : Mai2UserLinked<Mai2UserMusicDetail>, GenericUserMusicRepo<Mai2UserMusicDetail> {
    fun findByUser_Card_ExtIdAndMusicId(userId: Long, id: Int): List<Mai2UserMusicDetail>

    fun findByUserAndMusicIdAndLevel(user: Mai2UserDetail, musicId: Int, level: Int): Mai2UserMusicDetail?

    fun findByUserAndMusicIdIn(user: Mai2UserDetail, musicIds: Collection<Int>): List<Mai2UserMusicDetail>

    /** The next songs after [afterMusicId] the player has a score on, for paging through a rival's scores. */
    @Query("""select distinct d.musicId from Mai2UserMusicDetail d
        where d.user.id = :userId and d.level in :levels and d.musicId > :afterMusicId order by d.musicId asc""")
    fun findMusicIdsAfter(userId: Long, levels: Collection<Int>, afterMusicId: Int, page: Pageable): List<Int>

    @Query("select d from Mai2UserMusicDetail d where d.user.id = :userId and d.level in :levels and d.musicId in :musicIds")
    fun findByUserIdAndLevelsAndMusicIds(userId: Long, levels: Collection<Int>, musicIds: Collection<Int>): List<Mai2UserMusicDetail>

    /** Counts for the national clear rates, one row per chart somebody played. */
    @Query("""select new icu.samnyan.aqua.sega.maimai2.model.Mai2ChartStat(d.musicId, d.level, count(d.id),
            sum(case when d.comboStatus >= 3 then 1L else 0L end),
            sum(case when d.achievement >= 970000 then 1L else 0L end),
            sum(case when d.achievement >= 990000 then 1L else 0L end),
            sum(case when d.achievement >= 1000000 then 1L else 0L end),
            sum(case when d.achievement >= 1005000 then 1L else 0L end))
        from Mai2UserMusicDetail d
        where d.playCount > 0 and d.musicId < 100000 and d.level in :levels
        group by d.musicId, d.level""")
    fun chartStats(levels: Collection<Int>): List<Mai2ChartStat>

    /** Ids of the regular (non-utage) songs any of these players have played. */
    @Query("select distinct d.musicId from Mai2UserMusicDetail d where d.user.card.extId in :ids and d.musicId < 100000 and d.playCount > 0")
    fun playedMusicIds(@org.springframework.data.repository.query.Param("ids") ids: Collection<Long>): List<Int>
}

interface Mai2UserOptionRepo : Mai2UserLinked<Mai2UserOption>

interface Mai2UserPlaylogRepo : GenericPlaylogRepo<Mai2UserPlaylog>, Mai2UserLinked<Mai2UserPlaylog> {
    fun findByUser_Card_ExtIdAndMusicIdAndLevel(userId: Long, musicId: Int, level: Int): List<Mai2UserPlaylog>
    fun findByUser_Card_ExtIdAndMusicIdAndUserPlayDate(
        userCardExtId: Long,
        musicId: Int,
        userPlayDate: String
    ): MutableList<Mai2UserPlaylog>
    @Query("select p.userPlayDate from Mai2UserPlaylog p where p.user = :user")
    fun findPlayDates(user: Mai2UserDetail): List<String>
    fun findByUserAndUserPlayDateIn(user: Mai2UserDetail, userPlayDates: Collection<String>): List<Mai2UserPlaylog>
    fun findByUserAndUserPlayDateAfter(user: Mai2UserDetail, userPlayDate: String): List<Mai2UserPlaylog>
}

interface Mai2UserPrintDetailRepo : Mai2UserLinked<Mai2UserPrintDetail>

interface Mai2UserUdemaeRepo : Mai2UserLinked<Mai2UserUdemae>

interface MAi2UserKaleidxRepo : Mai2UserLinked<Mai2UserKaleidx> {
    fun findByUserAndGateIdIn(user: Mai2UserDetail, gateIds: Collection<Int>): List<Mai2UserKaleidx>
}

interface MAi2UserIntimateRepo : Mai2UserLinked<Mai2UserIntimate> {
    fun findByUserAndPartnerIdIn(user: Mai2UserDetail, partnerIds: Collection<Int>): List<Mai2UserIntimate>
}

interface Mai2UserRegionsRepo: Mai2UserLinked<UserRegions> {
    fun findByUserAndRegionId(user: Mai2UserDetail, regionId: Int): UserRegions?
}

@Component
class Mai2Repos(
    val mapEncountNpc: Mai2MapEncountNpcRepo,
    val userAct: Mai2UserActRepo,
    val userCard: Mai2UserCardRepo,
    val userCharacter: Mai2UserCharacterRepo,
    val userCharge: Mai2UserChargeRepo,
    val userCourse: Mai2UserCourseRepo,
    val userData: Mai2UserDataRepo,
    val userExtend: Mai2UserExtendRepo,
    val userFavorite: Mai2UserFavoriteRepo,
    val userFriendSeasonRanking: Mai2UserFriendSeasonRankingRepo,
    val userGeneralData: Mai2UserGeneralDataRepo,
    val userGhost: Mai2UserGhostRepo,
    val userClaimLog: Mai2UserClaimLogRepo,
    val userItem: Mai2UserItemRepo,
    val userLoginBonus: Mai2UserLoginBonusRepo,
    val userMap: Mai2UserMapRepo,
    val userMusicDetail: Mai2UserMusicDetailRepo,
    val userOption: Mai2UserOptionRepo,
    val userPlaylog: Mai2UserPlaylogRepo,
    val userPrintDetail: Mai2UserPrintDetailRepo,
    val userUdemae: Mai2UserUdemaeRepo,
    val userKaleidx: MAi2UserKaleidxRepo,
    val userIntimate: MAi2UserIntimateRepo,
    val userRegions: Mai2UserRegionsRepo,
    val gameData: GameDataService
) {
    val gameCharge = StaticRepo(gameData.mai2Charges) { it.orderId }
    val gameEvent = StaticRepo(gameData.mai2Events) { it.id }
    val gameSellingCard = StaticRepo(gameData.mai2SellingCards) { it.cardId }
}
