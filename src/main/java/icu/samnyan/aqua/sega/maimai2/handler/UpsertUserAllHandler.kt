package icu.samnyan.aqua.sega.maimai2.handler

import tools.jackson.core.JacksonException
import ext.mapApply
import ext.toJson
import ext.minus
import ext.unique
import icu.samnyan.aqua.net.Feature
import icu.samnyan.aqua.net.FeatureSwitches
import icu.samnyan.aqua.sega.general.BaseHandler
import icu.samnyan.aqua.sega.general.PlayerTx
import icu.samnyan.aqua.sega.general.model.CardStatus
import icu.samnyan.aqua.sega.general.service.CardService
import icu.samnyan.aqua.net.games.mai2.circle.Mai2CircleService
import icu.samnyan.aqua.net.games.mai2.festa.Mai2FestaService
import icu.samnyan.aqua.sega.maimai2.Mai2GhostSeeder
import icu.samnyan.aqua.sega.maimai2.Mai2MagicalPass
import icu.samnyan.aqua.sega.maimai2.Mai2VsGhost
import icu.samnyan.aqua.sega.maimai2.Mai2WeeklyMission
import icu.samnyan.aqua.sega.maimai2.handler.UploadUserPlaylogHandler.BacklogEntry
import icu.samnyan.aqua.sega.maimai2.handler.UploadUserPlaylogHandler.Companion.playBacklog
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.sega.maimai2.model.Mai2UserLinked
import icu.samnyan.aqua.sega.maimai2.model.request.Mai2UpsertUserAll
import icu.samnyan.aqua.sega.maimai2.model.request.Mai2UserActivity
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserDetail
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserEntity
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserGeneralData
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserPlaylog
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserRate
import icu.samnyan.aqua.sega.util.BasicMapper
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * @author samnyan (privateamusement@protonmail.com)
 */
@Component("Maimai2UpsertUserAllHandler")
class UpsertUserAllHandler(
    val mapper: BasicMapper,
    val cardService: CardService,
    val repos: Mai2Repos,
    val circles: Mai2CircleService,
    val festa: Mai2FestaService,
    val features: FeatureSwitches,
    val ghostSeeder: Mai2GhostSeeder,
    val players: PlayerTx,
) : BaseHandler {
    @Throws(JacksonException::class)
    override fun handle(request: Map<String, Any>): Any? {
        val upload = mapper.convert(request, Mai2UpsertUserAll::class.java)
        val userId = upload.userId
        val req = upload.upsertUserAll

        // If user is guest, just return OK response.
        if (isGuest(userId)) return SUCCESS

        // Everything the player must not lose is saved completely or, if a part fails, not at all, so a save the
        // cabinet sends again starts from a clean state.
        val backlog = playBacklog[userId]
        val u = players.run(userId) { save(userId, upload, backlog.orEmpty()) }
        // Only now: after a failed save the plays have to be there for the next try.
        if (backlog != null) playBacklog.remove(userId, backlog)

        // The rest must never make the whole save fail. It runs after the commit, because a failure inside the
        // transaction would undo the save even if it was caught.
        if (req.userCirclePointDataList != null || req.userCircleData != null || req.userCircleChallengeList != null) attempt("circle data", userId) {
            circles.applyUpload(userId, req.userCirclePointDataList, req.userCircleData, req.userCircleChallengeList)
        }
        if (req.userFestaUpdateData != null || req.userResultFestaUpdateData != null) attempt("festa data", userId) {
            festa.applyUpload(userId, req.userFestaUpdateData, req.userResultFestaUpdateData, u.playCount, u.lastPlaceId)
        }
        // The cabinet uploads its complete activity lists, so they replace what is stored.
        req.userActivityList?.let { attempt("activity", userId) { players.run(userId) { replaceActivity(u, it) } } }
        // The plays of this credit are saved now, so friend battle opponents can use them straight away.
        attempt("ghosts", userId) { ghostSeeder.refreshPlayer(u.id) }

        return SUCCESS
    }

    private fun attempt(what: String, userId: Long, block: () -> Unit) = try { block() } catch (e: Exception) {
        logger.error("Could not save the $what of user $userId", e)
    }

    private fun save(userId: Long, upload: Mai2UpsertUserAll, backlog: List<BacklogEntry>): Mai2UserDetail {
        val req = upload.upsertUserAll
        val userData = repos.userData.findByCardExtId(userId)
        val u = repos.userData.saveAndFlush(req.userData[0].apply {
            id = userData?.id ?: 0
            card = userData?.card ?: cardService.getCardByExtId(userId) ?: (404 - "User not found")
            isNetMember = 1
            // Never part of an upload, only the administrators change it
            banState = userData?.banState ?: 0

            userData?.let { current -> keepCurrentCollectionIfUploadReset(this, current) }

            // With renaming switched off, or name review on, a name changed on the cabinet is not kept.
            if (userData != null && (!features.enabled(Feature.RENAME) || features.enabled(Feature.NAME_REVIEW))) userName = userData.userName

            // Validate username
            if (!userName.isValidUsername())
            {
                // Maybe it's encoded
                val decodeUserName = decodeUsername(userName)
                if (decodeUserName != null) {
                    userName = decodeUserName
                } else {
                    logger.warn("Invalid username: $userName")
                    // Maybe it's from some self-made import tools or modified game
                    // So apply it if user not in database
                    userName = userData?.userName ?: userName
                }
            }

        })

        // If the user was previously migrated to Minato, saving would mark them "migrated and then cleared".
        if (u.card?.status == CardStatus.MIGRATED_TO_MINATO) {
            u.card?.status = CardStatus.NORMAL_MIGRATED_TO_MINATO_AND_THEN_CLEARED
            cardService.cardRepo.save(u.card!!)
        }

        // Set users
        req.run {
            listOfNotNull(
                userExtend, userOption, userCharacterList, userMapList, userLoginBonusList, userItemList,
                userMusicDetailList, userCourseList, userFriendSeasonRankingList, userFavoriteList,
                userKaleidxScopeList, userIntimateList, userChargeList
            )
        }.flatten().forEach { it.user = u }

        req.userExtend?.getOrNull(0)?.let {
            repos.userExtend.save(it.apply { id = repos.userExtend.findSingleByUser(u)?.id ?: 0 })
        }

        req.userOption?.getOrNull(0)?.let {
            repos.userOption.save(it.apply { id = repos.userOption.findSingleByUser(u)?.id ?: 0 })
        }

        repos.userCharacter.replace(req.userCharacterList, { it.characterId }) { news ->
            findByUserAndCharacterIdIn(u, news.map { it.characterId }) }

        repos.userMap.replace(req.userMapList, { it.mapId }) { news ->
            findByUserAndMapIdIn(u, news.map { it.mapId }) }

        // isCurrent is cleared on purpose: while a bonus is current, the game does not let the player select another one.
        repos.userLoginBonus.replace(req.userLoginBonusList?.mapApply { isCurrent = false }, { it.bonusId }) { news ->
            findByUserAndBonusIdIn(u, news.map { it.bonusId }) }

        // Tickets bought with credits. The cabinet reports a purchase with UpsertUserChargelog and the use of it here.
        repos.userCharge.replace(req.userChargeList?.filter { it.chargeId != 0 }, { it.chargeId }) { news ->
            findByUserAndChargeIdIn(u, news.map { it.chargeId }) }

        repos.userItem.replace(req.userItemList, { it.itemId to it.itemKind }) { news ->
            findByUserAndItemKindInAndItemIdIn(u, news.map { it.itemKind }.toSet(), news.map { it.itemId }.toSet()) }

        // Ghost of the latest play; other players meet it as a VS ghost in friend battle.
        req.userGhost?.firstOrNull()?.let { up ->
            val entry = Mai2VsGhost.toEntry(u, up, repos.userGhost.findByUserAndMusicIdAndDifficulty(u, up.musicId, up.difficulty))
            if (entry != null) {
                repos.userGhost.save(entry)
                repos.userGhost.deleteAll(repos.userGhost.findByUserOrderByPlayDatetimeDescIdDesc(u).drop(Mai2VsGhost.MAX_STORED_PER_USER))
            }
        }

        repos.userMusicDetail.replace(req.userMusicDetailList, { it.musicId to it.level }) { news ->
            findByUserAndMusicIdIn(u, news.map { it.musicId }.toSet()) }

        repos.userCourse.replace(req.userCourseList, { it.courseId }) { news ->
            findByUserAndCourseIdIn(u, news.map { it.courseId }) }

        repos.userFriendSeasonRanking.replace(req.userFriendSeasonRankingList, { it.seasonId }) { news ->
            findByUserAndSeasonIdIn(u, news.map { it.seasonId }) }

        repos.userFavorite.replace(req.userFavoriteList, { it.itemKind }) { news ->
            findByUserAndItemKindIn(u, news.map { it.itemKind }) }

        // Added on 1.50
        repos.userKaleidx.replace(req.userKaleidxScopeList, { it.gateId }) { news ->
            findByUserAndGateIdIn(u, news.map { it.gateId }) }

        repos.userIntimate.replace(req.userIntimateList, { it.partnerId }) { news ->
            findByUserAndPartnerIdIn(u, news.map { it.partnerId }) }

        // userPlaylogList was added on SDGA 1.65 / SDGB 1.53
        savePlaylogs(u, backlog.map { it.playlog } + upload.userPlaylogList.orEmpty())

        val properties = mutableMapOf<String, String>()

        req.userRatingList?.getOrNull(0)?.let { r ->
            repos.userUdemae.saveAndFlush(r.udemae.apply {
                id = repos.userUdemae.findSingleByUser(u)?.id ?: 0
                user = u
            })

            properties["recent_rating"] = ratingText(r.ratingList)
            properties["recent_rating_new"] = ratingText(r.newRatingList)
            properties["recent_rating_next"] = ratingText(r.nextRatingList)
            properties["recent_rating_next_new"] = ratingText(r.nextNewRatingList)
        }

        // Weekly missions. An empty list means the cabinet has none, so the stored progress is left alone.
        val weekly = req.userWeeklyData
        val missions = req.userMissionDataList
        if (weekly != null && !missions.isNullOrEmpty()) {
            properties[Mai2WeeklyMission.PROGRESS_STORE_KEY] = weekly.toJson()
            properties[Mai2WeeklyMission.MISSION_STORE_KEY] = missions.toJson()
        }

        // One ticket of the Magical Pass can be used a day; the cabinet checks that with the date of the last use.
        req.userTicketLimitDateList?.takeIf { it.isNotEmpty() }?.let { uploaded ->
            repos.userGeneralData.findByUserAndPropertyKey(u, Mai2MagicalPass.TICKET_STORE_KEY)?.propertyValue?.let {
                properties[Mai2MagicalPass.TICKET_STORE_KEY] = Mai2MagicalPass.withUses(it, uploaded)
            }
        }

        if(req.isNewFavoritemusicList == "0")
            // According to code, 0 here represents favourite differ and will send complete new list via userFavoritemusicList.
            // Or userFavoritemusicList will be empty
            req.userFavoritemusicList?.let { news -> properties["favorite_music"] = news.map { it.id }.joinToString(",") }

        saveProperties(u, properties)

        u.card?.let { cardService.updateCardTimestamp(it, "mai2") }
        return u
    }

    /**
     * Saves the uploaded rows over the stored ones with the same [key]. The stored rows come from one query, [find],
     * instead of one per row.
     */
    private fun <T : Mai2UserEntity, R : Mai2UserLinked<T>> R.replace(uploaded: List<T>?, key: (T) -> Any, find: R.(List<T>) -> List<T>) {
        val news = uploaded?.unique(key)?.takeIf { it.isNotEmpty() } ?: return
        val ids = news.chunked(500).flatMap { find(it) }.associate { key(it) to it.id }
        saveAll(news.onEach { it.id = ids[key(it)] ?: 0 })
    }

    /** A play can arrive more than once: cabinets send plays alone and with the save, and repeat what failed. */
    private fun savePlaylogs(u: Mai2UserDetail, plays: List<Mai2UserPlaylog>) {
        if (plays.isEmpty()) return
        fun key(p: Mai2UserPlaylog) = p.musicId to p.userPlayDate
        val stored = repos.userPlaylog.findByUserAndUserPlayDateIn(u, plays.map { it.userPlayDate }.toSet()).mapTo(HashSet(), ::key)
        repos.userPlaylog.saveAll(plays.filter { stored.add(key(it)) }.onEach { it.id = 0; it.user = u })
    }

    private fun saveProperties(u: Mai2UserDetail, values: Map<String, String>) {
        if (values.isEmpty()) return
        val stored = repos.userGeneralData.findByUserAndPropertyKeyIn(u, values.keys).associateBy { it.propertyKey }
        repos.userGeneralData.saveAll(values.map { (key, value) ->
            (stored[key] ?: Mai2UserGeneralData().apply { user = u; propertyKey = key }).apply { propertyValue = value }
        })
    }

    private fun ratingText(itemList: List<Mai2UserRate>) =
        itemList.joinToString(",") { "${it.musicId}:${it.level}:${it.romVersion}:${it.achievement}" }

    /** Stores the uploaded lists in place of the old ones, reusing row ids and deleting what is left over. */
    private fun replaceActivity(u: Mai2UserDetail, uploaded: List<Mai2UserActivity>) {
        val news = uploaded.flatMap { it.musicList + it.playList }
            .filter { it.kind != 0 && it.activityId != 0 }
            .sortedBy { it.sortNumber }
        if (news.isEmpty()) return

        // A kind that was not uploaded keeps its rows.
        val kinds = news.map { it.kind }.toSet()
        val oldIds = repos.userAct.findByUser(u).filter { it.kind in kinds }.map { it.id }
        repos.userAct.saveAll(news.mapIndexed { i, act -> act.apply { id = oldIds.getOrElse(i) { 0 }; user = u } })
        oldIds.drop(news.size).chunked(500).forEach(repos.userAct::deleteAllByIdInBatch)
    }

    private fun keepCurrentCollectionIfUploadReset(uploaded: Mai2UserDetail, current: Mai2UserDetail) {
        fun keepIfReset(uploadedValue: Int, savedValue: Int, resetValues: Set<Int>): Int {
            return if (savedValue !in resetValues && uploadedValue in resetValues) savedValue else uploadedValue
        }

        // Icon 10 selects the user's custom portrait and must be saved as a valid choice.
        uploaded.iconId = keepIfReset(uploaded.iconId, current.iconId, setOf(0))
        uploaded.plateId = keepIfReset(uploaded.plateId, current.plateId, setOf(0, 1))
        uploaded.titleId = keepIfReset(uploaded.titleId, current.titleId, setOf(0, 1))
        uploaded.partnerId = keepIfReset(uploaded.partnerId, current.partnerId, setOf(0, 1, 38))
        uploaded.frameId = keepIfReset(uploaded.frameId, current.frameId, setOf(0, 1))

        // Icon 10 is the custom portrait; while it is switched off nobody can select it (or stay on it).
        if (!features.enabled(Feature.CUSTOM_AVATAR) && uploaded.iconId == 10) {
            uploaded.iconId = if (current.iconId != 10) current.iconId else 1
        }
    }

    companion object {
        private const val GUEST_BITS = 281474976710657L
        fun isGuest(userId: Long) = (userId and GUEST_BITS) == GUEST_BITS

        /** A name whose UTF-8 bytes were read as Latin-1, or null when [name] is not one (or not a valid name even then). */
        fun decodeUsername(name: String): String? {
            if (name.any { it.code > 0xFF }) return null
            val decoded = String(name.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
            return decoded.takeIf { it.isValidUsername() && '\uFFFD' !in it }
        }

        private fun String.isValidUsername() = isNotBlank() && length <= 8

        val logger = LoggerFactory.getLogger(UpsertUserAllHandler::class.java)
        const val SUCCESS = """{"returnCode":1,"apiName":"com.sega.maimai2servlet.api.UpsertUserAllApi"}"""
    }
}
