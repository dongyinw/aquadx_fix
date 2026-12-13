package icu.samnyan.aqua.sega.maimai2.handler

import tools.jackson.core.JacksonException
import ext.mapApply
import ext.toJson
import ext.minus
import ext.unique
import icu.samnyan.aqua.net.Feature
import icu.samnyan.aqua.net.FeatureSwitches
import icu.samnyan.aqua.sega.general.BaseHandler
import icu.samnyan.aqua.sega.general.model.CardStatus
import icu.samnyan.aqua.sega.general.service.CardService
import icu.samnyan.aqua.net.games.mai2.circle.Mai2CircleService
import icu.samnyan.aqua.net.games.mai2.festa.Mai2FestaService
import icu.samnyan.aqua.sega.maimai2.Mai2GhostSeeder
import icu.samnyan.aqua.sega.maimai2.Mai2VsGhost
import icu.samnyan.aqua.sega.maimai2.Mai2WeeklyMission
import icu.samnyan.aqua.sega.maimai2.handler.UploadUserPlaylogHandler.Companion.playBacklog
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.sega.maimai2.model.request.Mai2UpsertUserAll
import icu.samnyan.aqua.sega.maimai2.model.request.Mai2UserActivity
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserDetail
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserGeneralData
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
) : BaseHandler {
    fun String.isValidUsername() = isNotBlank() && length <= 8

    @Throws(JacksonException::class)
    override fun handle(request: Map<String, Any>): Any? {
        val upsertUserAll = mapper.convert(request, Mai2UpsertUserAll::class.java)
        val userId = upsertUserAll.userId
        val req = upsertUserAll.upsertUserAll

        // If user is guest, just return OK response.
        if ((userId and 281474976710657L) == 281474976710657L) return SUCCESS

        val userData = repos.userData.findByCardExtId(userId)
        val u = repos.userData.saveAndFlush(req.userData[0].apply {
            id = userData?.id ?: 0
            card = userData?.card ?: cardService.getCardByExtId(userId) ?: (404 - "User not found")
            isNetMember = 1

            userData?.let { current -> keepCurrentCollectionIfUploadReset(this, current) }

            // With renaming switched off, or name review on, a name changed on the cabinet is not kept.
            if (userData != null && (!features.enabled(Feature.RENAME) || features.enabled(Feature.NAME_REVIEW))) userName = userData.userName

            // Validate username
            if (!userName.isValidUsername())
            {
                // Maybe it's encoded
                val decodeUserName = String(userName.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
                if (userName.isValidUsername()) {
                    userName = decodeUserName
                } else {
                    logger.warn("Invalid username: $userName")
                    // Maybe it's from some self-made import tools or modified game
                    // So apply it if user not in database
                    userName = userData?.userName ?: userName
                }
            }

        })

        // Circle points, the circle challenge and the map bonus date of this credit.
        if (req.userCirclePointDataList != null || req.userCircleData != null || req.userCircleChallengeList != null) {
            // Circle bookkeeping must never make the cabinet's whole save fail.
            try {
                circles.applyUpload(userId, req.userCirclePointDataList, req.userCircleData, req.userCircleChallengeList)
            } catch (e: Exception) {
                logger.error("Could not save the circle data of user $userId", e)
            }
        }

        // Festa points and reward flags of this credit. Like the circle data, it must never fail the save.
        if (req.userFestaUpdateData != null || req.userResultFestaUpdateData != null) {
            try {
                festa.applyUpload(userId, req.userFestaUpdateData, req.userResultFestaUpdateData, u.playCount, u.lastPlaceId)
            } catch (e: Exception) {
                logger.error("Could not save the festa data of user $userId", e)
            }
        }

        // If the user was previously migrated to Minato, saving would mark them "migrated and then cleared".
        if (u.card?.status == CardStatus.MIGRATED_TO_MINATO) {
            u.card?.status = CardStatus.NORMAL_MIGRATED_TO_MINATO_AND_THEN_CLEARED
            cardService.cardRepo.save(u.card!!)
        }

        // Check playlog backlog
        if (playBacklog.containsKey(userId)) playBacklog.remove(userId)?.forEach {
            repos.userPlaylog.save(it.playlog.apply { user = u })
        }

        // Set users
        req.run {
            listOfNotNull(
                userExtend, userOption, userCharacterList, userMapList, userLoginBonusList, userItemList,
                userMusicDetailList, userCourseList, userFriendSeasonRankingList, userFavoriteList,
                userKaleidxScopeList, userIntimateList, upsertUserAll.userPlaylogList
            )
        }.flatten().forEach { it.user = u }

        req.userExtend?.getOrNull(0)?.let {
            repos.userExtend.save(it.apply { id = repos.userExtend.findSingleByUser(u)?.id ?: 0 })
        }

        req.userOption?.getOrNull(0)?.let {
            repos.userOption.save(it.apply { id = repos.userOption.findSingleByUser(u)?.id ?: 0 })
        }

        req.userCharacterList?.unique { it.characterId }?.let { news ->
            repos.userCharacter.saveAll(news.mapApply {
                id = repos.userCharacter.findByUserAndCharacterId(u, characterId)?.id ?: 0 }) }

        req.userMapList?.unique { it.mapId }?.let { news ->
            repos.userMap.saveAll(news.mapApply {
                id = repos.userMap.findByUserAndMapId(u, mapId)?.id ?: 0 }) }

        req.userLoginBonusList?.unique { it.bonusId }?.let { news ->
            repos.userLoginBonus.saveAll(news.mapApply {
                id = repos.userLoginBonus.findByUserAndBonusId(u, bonusId)?.id ?: 0 
                isCurrent = false
            }) }

        req.userRatingList?.getOrNull(0)?.let { r ->
            repos.userUdemae.saveAndFlush(r.udemae.apply {
                id = repos.userUdemae.findSingleByUser(u)?.id ?: 0
                user = u
            })

            saveRating(r.ratingList, u, "recent_rating")
            saveRating(r.newRatingList, u, "recent_rating_new")
            saveRating(r.nextRatingList, u, "recent_rating_next")
            saveRating(r.nextNewRatingList, u, "recent_rating_next_new")
        }

        req.userItemList?.unique { it.itemId to it.itemKind }?.let { news ->
            repos.userItem.saveAll(news.mapApply {
                id = repos.userItem.findByUserAndItemKindAndItemId(u, itemKind, itemId)?.id ?: 0 }) }

        // Ghost of the latest play; other players meet it as a VS ghost in friend battle.
        req.userGhost?.firstOrNull()?.let { up ->
            val entry = Mai2VsGhost.toEntry(u, up, repos.userGhost.findByUserAndMusicIdAndDifficulty(u, up.musicId, up.difficulty))
            if (entry != null) {
                repos.userGhost.save(entry)
                repos.userGhost.deleteAll(repos.userGhost.findByUserOrderByPlayDatetimeDescIdDesc(u).drop(Mai2VsGhost.MAX_STORED_PER_USER))
            }
        }

        req.userMusicDetailList?.unique { it.musicId to it.level }?.let { news ->
            repos.userMusicDetail.saveAll(news.mapApply {
                id = repos.userMusicDetail.findByUserAndMusicIdAndLevel(u, musicId, level)?.id ?: 0 }) }

        req.userCourseList?.unique { it.courseId }?.let { news ->
            repos.userCourse.saveAll(news.mapApply {
                id = repos.userCourse.findByUserAndCourseId(u, courseId)?.id ?: 0 }) }

        req.userFriendSeasonRankingList?.unique { it.seasonId }?.let { news ->
            repos.userFriendSeasonRanking.saveAll(news.mapApply {
                id = repos.userFriendSeasonRanking.findByUserAndSeasonId(u, seasonId)?.id ?: 0 }) }

        req.userFavoriteList?.unique { it.itemKind }?.let { news ->
            repos.userFavorite.saveAll(news.mapApply {
                id = repos.userFavorite.findByUserAndItemKind(u, itemKind)?.id ?: 0 }) }

        // Added on 1.50
        req.userKaleidxScopeList?.unique { it.gateId }?.let { lst ->
            repos.userKaleidx.saveAll(lst.mapApply {
                id = repos.userKaleidx.findByUserAndGateId(u, gateId)?.id ?: 0 }) }

        req.userIntimateList?.unique { it.partnerId }?.let { lst ->
            repos.userIntimate.saveAll(lst.mapApply {
                id = repos.userIntimate.findByUserAndPartnerId(u, partnerId)?.id ?: 0 }) }

        // Added on SDGA 1.65 / SDGB 1.53
        upsertUserAll.userPlaylogList?.let(repos.userPlaylog::saveAll)

        // The cabinet uploads its complete activity lists, so they replace what is stored.
        try {
            req.userActivityList?.let { replaceActivity(u, it) }
        } catch (e: Exception) {
            logger.error("Error saving user activity", e)
        }

        // Weekly missions. An empty list means the cabinet has none, so the stored progress is left alone.
        val weekly = req.userWeeklyData
        val missions = req.userMissionDataList
        if (weekly != null && !missions.isNullOrEmpty()) {
            saveGeneralData(u, Mai2WeeklyMission.PROGRESS_STORE_KEY, weekly.toJson())
            saveGeneralData(u, Mai2WeeklyMission.MISSION_STORE_KEY, missions.toJson())
        }

        if(req.isNewFavoritemusicList == "0")
            // According to code, 0 here represents favourite differ and will send complete new list via userFavoritemusicList.
            // Or userFavoritemusicList will be empty
            req.userFavoritemusicList?.let { news ->
                val key = "favorite_music"
                val data = repos.userGeneralData.findByUserAndPropertyKey(u, key)
                    ?: Mai2UserGeneralData().apply { user = u; propertyKey = key }
                repos.userGeneralData.save(data.apply {
                    propertyValue = news.map { it.id }.joinToString(",")
                })
            }

        u.card?.let { cardService.updateCardTimestamp(it, "mai2") }

        // The plays of this credit are saved now, so friend battle opponents can use them straight away.
        ghostSeeder.refreshPlayer(u.id)

        return SUCCESS
    }

    private fun saveGeneralData(u: Mai2UserDetail, key: String, value: String) {
        val row = repos.userGeneralData.findByUserAndPropertyKey(u, key)
            ?: Mai2UserGeneralData().apply { user = u; propertyKey = key }
        repos.userGeneralData.save(row.apply { propertyValue = value })
    }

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

    fun saveRating(itemList: List<Mai2UserRate>, u: Mai2UserDetail, key: String) {
        val sb = itemList.joinToString(",") { "${it.musicId}:${it.level}:${it.romVersion}:${it.achievement}" }
        val data = repos.userGeneralData.findByUserAndPropertyKey(u, key)
            ?: Mai2UserGeneralData().apply { user = u; propertyKey = key }
        repos.userGeneralData.save(data.apply { propertyValue = sb })
    }


    companion object {
        val logger = LoggerFactory.getLogger(UpsertUserAllHandler::class.java)
        const val SUCCESS = """{"returnCode":1,"apiName":"com.sega.maimai2servlet.api.UpsertUserAllApi"}"""
    }
}
