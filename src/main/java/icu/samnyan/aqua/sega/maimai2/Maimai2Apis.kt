@file:Suppress("UNCHECKED_CAST")

package icu.samnyan.aqua.sega.maimai2

import ext.*
import icu.samnyan.aqua.sega.general.model.CardStatus
import icu.samnyan.aqua.sega.maimai2.model.UserRivalMusic
import icu.samnyan.aqua.sega.maimai2.model.UserRivalMusicDetail
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2ItemKind
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserCharge
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserGeneralData
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserItem
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserKaleidx
import icu.samnyan.aqua.sega.maimai2.model.userdata.UserRegions
import org.springframework.data.domain.PageRequest

private val ghostServed = Mai2GhostServed()
private val nationalCache = Mai2NationalCache()
private val eventCache = Mai2EventCache()

fun Maimai2ServletController.initApis() {
    val log = logger()
    val magicalPassStoreKey = "aquadx.magical_pass"
    val magicalPassTicketStoreKey = "aquadx.magical_pass_ticket"

    // APIs with a handler class of their own. They are registered here like all others, so that the encrypted (hashed)
    // endpoint names work for them too.
    "GetGameRanking" { getGameRanking.handle(data) }
    "GetUserCharacter" { getUserCharacter.handle(data) }
    "GetUserItem" { getUserItem.handle(data) }
    "GetUserPortrait" { getUserPortrait.handle(data) }
    "GetUserRating" { getUserRating.handle(data) }
    "GetUserFavoriteItem" { getUserFavoriteItem.handle(data) }
    "UploadUserPhoto" { uploadUserPhoto.handle(data) }
    "UploadUserPlaylog" { uploadUserPlaylog.handle(data) }
    "UploadUserPortrait" { uploadUserPortrait.handle(data) }
    "UpsertUserAll" { upsertUserAll.handle(data) }

    // The card maker's names for the same things
    "CMGetUserCard" { initH["GetUserCardApi"]!!(this) }
    "CMGetUserCardPrintError" { initH["GetUserCardPrintErrorApi"]!!(this) }
    "CMGetUserData" { initH["GetUserDataApi"]!!(this) }
    "CMGetUserItem" { getUserItem.handle(data) }
    "CMUpsertUserPrint" { upsertUserPrint.handle(data) }

    "GetUserExtend" { mapOf(
        "userId" to uid,
        "userExtend" to (db.userExtend.findSingleByUser_Card_ExtId(uid) ?: (404 - "User not found"))
    ) }

    "GetUserData" {
        val user = db.userData.findByCardExtId(uid) ?: (404 - "User not found")
        mapOf(
            "userId" to uid,
            "userData" to user,
            "banState" to user.banState
        )
    }

    "GetUserLoginBonus".unpaged { db.userLoginBonus.findByUser_Card_ExtId(uid) }
    "GetUserMap".unpaged { db.userMap.findByUser_Card_ExtId(uid) }
    "GetUserCard".unpaged { db.userCard.findByUser_Card_ExtId(uid) }
    "GetUserCharge".unpaged { db.userCharge.findByUser_Card_ExtId(uid) }
    // The cabinet only uploads points; the rank (which decides the rank rewards) is computed here.
    "GetUserFriendSeasonRanking".unpaged {
        db.userFriendSeasonRanking.findByUser_Card_ExtId(uid).map { row ->
            Mai2FriendSeason.withRank(row) { db.userFriendSeasonRanking.countAhead(it.seasonId, it.point, it.recordDate, it.id) }
        }
    }
    "GetUserCourse".unpaged { db.userCourse.findByUser_Card_ExtId(uid) }

    "GetUserMusic".unpaged {
        ls(mapOf("userMusicDetailList" to db.userMusicDetail.findByUser_Card_ExtId(uid)))
    }

    "GetUserFavorite" { mapOf(
        "userId" to uid,
        "userFavorite" to db.userFavorite.findByUser_Card_ExtIdAndItemKind(uid, data["itemKind"] as Int)
    ) }

    "GetUserActivity" {
        db.userAct.findByUser_Card_ExtId(uid).let { act -> mapOf(
            "userActivity" to mapOf(
                "playList" to Mai2Activity.recent(act, Mai2Activity.KIND_PLAY),
                "musicList" to Mai2Activity.recent(act, Mai2Activity.KIND_MUSIC)
            )
        ) }
    }

    // Maimai only request for event type 1
    "GetGameEvent" {
        eventCache.get(Mai2EventCache.Key(eventManagement.revision.get(), festa.revision.get(), festa.enabled())) {
            mapOf("type" to 1, "gameEventList" to festa.adjustEvents(eventManagement.events())).toJson()
        }
    }
    "GetGameCharge" static {
        db.gameCharge.findAll().let {
            mapOf(
                "length" to it.size,
                "gameChargeList" to it,
                "gamePassChargeList" to db.gameData.mai2PassCharges
            )
        }
    }

    "GetGameSellingPassPack" static {
        val gameSellingPassPackList = listOf(
            mapOf(
                "id" to 1,
                "passPackId" to 7001,
                "startDate" to "2026-09-16 07:00:00.0",
                "endDate" to "2099-01-01 00:00:00.0",
                "noticeStartDate" to "2026-09-16 07:00:00.0",
                "noticeEndDate" to "2099-01-01 00:00:00.0"
            ),
            mapOf(
                "id" to 2,
                "passPackId" to 7002,
                "startDate" to "2026-09-16 07:00:00.0",
                "endDate" to "2099-01-01 00:00:00.0",
                "noticeStartDate" to "2026-09-16 07:00:00.0",
                "noticeEndDate" to "2099-01-01 00:00:00.0"
            ),
            mapOf(
                "id" to 3,
                "passPackId" to 7003,
                "startDate" to "2026-09-16 07:00:00.0",
                "endDate" to "2099-01-01 00:00:00.0",
                "noticeStartDate" to "2026-09-16 07:00:00.0",
                "noticeEndDate" to "2099-01-01 00:00:00.0"
            ),
            mapOf(
                "id" to 4,
                "passPackId" to 2000001,
                "startDate" to "2026-09-19 07:00:00.0",
                "endDate" to "2099-01-01 00:00:00.0",
                "noticeStartDate" to "2026-09-19 07:00:00.0",
                "noticeEndDate" to "2099-01-01 00:00:00.0"
            )
        )
        mapOf("length" to gameSellingPassPackList.size, "gameSellingPassPackList" to gameSellingPassPackList)
    }

    "GetUserOption" { mapOf(
        "userId" to uid,
        "userOption" to (db.userOption.findSingleByUser_Card_ExtId(uid) ?: (404 - "User not found"))
    ) }

    "CreateToken" static { """{"Bearer":"meow"}""" }

    "CMUpsertUserPrintlog" static { """{"returnCode":1,"orderId":"0","serialId":"FAKECARDIMAG12345678"}""" }

    "CMGetSellingCard" static { db.gameSellingCard.findAll().let {
        mapOf("length" to it.size, "sellingCardList" to it)
    } }

    "CMGetUserCharacter" { db.userCharacter.findByUser_Card_ExtId(uid).let {
        mapOf(
            "returnCode" to 1,
            "length" to it.size,
            "userCharacterList" to it
        )
    } }

    "CMGetUserPreview" { db.userData.findByCardExtId(uid)?.let {
        mapOf(
            "userId" to uid,
            "userName" to it.userName,
            "rating" to it.playerRating,
            "lastDataVersion" to it.lastDataVersion,
            "isLogin" to false,
            "isExistSellingCard" to false
        )
    } ?: (404 - "User not found") }

    "GetUserPreview" {
        val d = db.userData.findByCardExtId(uid) ?: (404 - "User not found")
        val option = db.userOption.findSingleByUser_Card_ExtId(uid)

        val res = mutableMapOf(
            "userId" to uid,
            "userName" to d.userName,
            "isLogin" to false,
            "lastGameId" to d.lastGameId,
            "lastDataVersion" to d.lastDataVersion,
            "lastRomVersion" to d.lastRomVersion,
            "lastLoginDate" to d.lastPlayDate,
            "lastPlayDate" to d.lastPlayDate,
            "playerRating" to d.playerRating,
            "nameplateId" to d.plateId,
            "iconId" to d.iconId,
            "trophyId" to d.titleId,
            "partnerId" to d.partnerId,
            "frameId" to d.frameId,
            "totalAwake" to d.totalAwake,
            "isNetMember" to d.isNetMember,
            "dailyBonusDate" to d.dailyBonusDate,
            "headPhoneVolume" to (option?.headPhoneVolume ?: 0),
            "dispRate" to (option?.dispRate ?: 0),
            "isInherit" to false,
            "banState" to d.banState
        )

        if (d.card?.status == CardStatus.MIGRATED_TO_MINATO) {
            res["userName"] = "${res["userName"]}＠ＡｑｕａＤＸ"
        }

        res
    }

    "UserLogin" {
        val d = db.userData.findByCardExtId(uid)

        val res = mutableMapOf(
            "returnCode" to 1, "loginCount" to 1,
            "lastLoginDate" to "2020-01-01 00:00:00.0",
            "consecutiveLoginCount" to 0, "loginId" to 1,
            "Bearer" to "meow", "bearer" to "meow"
        )

        // Get regionId from request
        val region = data["regionId"] as? Int

        // Only save if it is a valid region and the user has played at least a song
        if (region != null && region > 0 && d != null) {
            val region = db.userRegions.findByUserAndRegionId(d, region)?.apply {
                playCount += 1
            } ?: UserRegions().apply {
                user = d
                regionId = region
            }
            db.userRegions.save(region)
            // d.card?.let { cardService.updateCardTimestamp(it, "mai2") } // TODO: why save regions on login?
        }

        res
    }

    "GetUserShopStock" {
        val shopItemIdList = data["shopItemIdList"] as List<*>

        mapOf(
            "userId" to uid,
            "userShopStockList" to shopItemIdList.map { mapOf(
                "shopItemId" to it,
                "tradeCount" to 0
            ) }
        )
    }

    "GetUserRivalData" {
        val rivalId = parsing { data["rivalId"]!!.long }
        socialService.gameRivalData(uid, rivalId)
    }

    "GetUserRivalMusic" {
        socialService.gameRivalMusic(uid, data)
    }

    "GetUserRegion" {
        logger().info("Getting user regions for user $uid")
        db.userRegions.findByUser_Card_ExtId(uid)
            .map { mapOf("regionId" to it.regionId, "playCount" to it.playCount) }
        .let { mapOf("userId" to uid, "length" to it.size, "userRegionList" to it) }
    }

    "GetUserIntimate".unpaged {
        val u = db.userData.findByCardExtId(uid) ?: (404 - "User not found")
        db.userIntimate.findByUser(u)
    }

    "GetUserPass" {
        val user = db.userData.findByCardExtId(uid)
        val passList = user?.let {
            db.userGeneralData.findByUserAndPropertyKey(it, magicalPassStoreKey)
                ?.propertyValue?.jsonArray()
        } ?: emptyList()
        mapOf("length" to passList.size, "userId" to uid, "userPassList" to passList)
    }

    "GetUserTicketLimitDate" {
        val user = db.userData.findByCardExtId(uid)
        val ticketLimitDateList = user?.let {
            db.userGeneralData.findByUserAndPropertyKey(it, magicalPassTicketStoreKey)
                ?.propertyValue?.jsonArray()
        } ?: emptyList()
        mapOf("length" to ticketLimitDateList.size, "userTicketLimitDateList" to ticketLimitDateList)
    }

    "UserPassModeEnter" static { mapOf("returnCode" to 1) }

    "UpsertUserPassMode" {
        val requestedPasses = ((data["userPassList"] as? List<*>)
            ?.mapNotNull { it as? Map<*, *> }
            ?: emptyList()).ifEmpty {
            listOf(mapOf("passTypeId" to 2, "passPackId" to 7001, "passCharaId" to 700107, "mapId" to 0))
        }

        val period = Mai2MagicalPass.newPeriod()
        // Pass type (gold/rainbow) and pack are chosen independently in game, so keep what the client sent.
        val userPassList = requestedPasses.map { pass ->
            fun number(key: String, fallback: Int) = (pass[key] as? Number)?.toInt() ?: fallback
            mapOf(
                "passTypeId" to number("passTypeId", 2),
                "passPackId" to number("passPackId", 7001),
                "passCharaId" to number("passCharaId", 700107),
                "mapId" to number("mapId", 0),
                "startDate" to period.startDate,
                "endDate" to period.endDate
            )
        }

        val ticketLimitDateList = listOf(
            mapOf(
                "itemId" to Mai2MagicalPass.TICKET_ITEM_ID,
                "limitDate" to period.endDate,
                "lastUsedDate" to ""
            )
        )

        var awardedTicketStock = 0
        db.userData.findByCardExtId(uid)?.let { user ->
            val passData = db.userGeneralData.findByUserAndPropertyKey(user, magicalPassStoreKey)
                ?: Mai2UserGeneralData().apply {
                    this.user = user
                    propertyKey = magicalPassStoreKey
                }
            passData.propertyValue = userPassList.toJson()
            db.userGeneralData.save(passData)

            val ticket = db.userItem.findByUserAndItemKindAndItemId(user, Mai2ItemKind.ticket.id, Mai2MagicalPass.TICKET_ITEM_ID)
                ?: Mai2UserItem().apply {
                    this.user = user
                    itemKind = Mai2ItemKind.ticket.id
                    itemId = Mai2MagicalPass.TICKET_ITEM_ID
                }
            ticket.stock += Mai2MagicalPass.TICKETS_PER_PASS
            ticket.isValid = true
            awardedTicketStock = ticket.stock
            db.userItem.save(ticket)

            val ticketData = db.userGeneralData.findByUserAndPropertyKey(user, magicalPassTicketStoreKey)
                ?: Mai2UserGeneralData().apply {
                    this.user = user
                    propertyKey = magicalPassTicketStoreKey
                }
            ticketData.propertyValue = ticketLimitDateList.toJson()
            db.userGeneralData.save(ticketData)
        }

        mapOf(
            "returnCode" to 1,
            "userPassList" to userPassList,
            "userItemList" to listOf(mapOf("itemKind" to Mai2ItemKind.ticket.id, "itemId" to Mai2MagicalPass.TICKET_ITEM_ID, "stock" to awardedTicketStock, "isValid" to true)),
            "userTicketLimitDateList" to ticketLimitDateList
        )
    }

    // Empty List Handlers
    // Real players' ghosts for friend battle; the client fills the rest with NPCs.
    "GetUserGhost".unpaged {
        val me = db.userData.findByCardExtId(uid)
        if (me == null) empty else {
            // Choose first and load only the chosen ones: the recordings are far too large to read 300 of them.
            val recent = db.userGhost.findRecentRefsOfOthers(me.id, PageRequest.of(0, 300))
            // 2P: the other player of this cabinet must not get the same opponents.
            val cabinet = req.getHeader("CF-Connecting-IP") ?: req.remoteAddr ?: ""
            val picked = Mai2VsGhost.select(recent, me.playerRating, ghostServed.avoid(cabinet, uid))
            ghostServed.record(cabinet, uid, picked.mapTo(HashSet()) { it.id })
            val ghosts = db.userGhost.findAllById(picked.map { it.id }).associateBy { it.id }
            picked.mapNotNull { ghosts[it.id] }.map(Mai2VsGhost::toResponse)
        }
    }
    "GetUserFriendBonus" { mapOf("userId" to uid, "returnCode" to 0, "getMiles" to 0) }
    "GetTransferFriend" { socialService.gameTransferFriends(uid) }
    "GetUserNewItem" { mapOf("userId" to uid, "itemKind" to 0, "itemId" to 0) }

    "GetUserCardPrintError" static { mapOf("length" to 0, "userPrintDetailList" to empty) }
    "GetUserFriendCheck" {
        val userId1 = parsing { data["userId1"]!!.long }
        val userId2 = parsing { data["userId2"]!!.long }
        socialService.gameFriendCheck(userId1, userId1, userId2)
    }
    "UserFriendRegist" {
        val userId1 = parsing { data["userId1"]!!.long }
        val userId2 = parsing { data["userId2"]!!.long }
        socialService.gameFriendRegist(userId1, userId1, userId2)
    }
    "GetGameNgMusicId" static { mapOf("length" to 0, "musicIdList" to empty, "ngMusicDataList" to empty) }
    "GetGameNationalData" {
        val requestedLevels = (data["levelList"] as? List<*>)
            ?.mapNotNull { (it as? Number)?.toInt() }
            // Levels that do not exist would only fill the cache
            ?.filter { it in Mai2NationalStats.ALL_LEVELS }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
            ?: Mai2NationalStats.DEFAULT_LEVELS

        // Rates come only from the best scores of the local players, counted by the database at most every five
        // minutes. The bundled data just says which charts exist; those it lacks (new songs) are added from the
        // music metadata.
        nationalCache.get(requestedLevels) {
            mapOf("nextIndex" to 0, "nationalDataList" to Mai2NationalStats.build(
                db.gameData.mai2NationalData,
                net.musicMapping.mapValues { it.value.notes.size },
                db.userMusicDetail.chartStats(requestedLevels),
                requestedLevels
            )).toJson()
        }
    }
    "GetGameTournamentInfo" {
        tournament.gameTournamentInfo().let { mapOf("length" to it.size, "gameTournamentInfoList" to it) }
    }

    // Kaleidoscope, added on 1.50
    // [{gateId, phaseId}]
    "GetGameKaleidxScope" { mapOf("gameKaleidxScopeList" to ls(
        mapOf("gateId" to 1, "phaseId" to 6),
        mapOf("gateId" to 2, "phaseId" to 6),
        mapOf("gateId" to 3, "phaseId" to 6),
        mapOf("gateId" to 4, "phaseId" to 6),
        mapOf("gateId" to 5, "phaseId" to 6),
        mapOf("gateId" to 6, "phaseId" to 6),
        mapOf("gateId" to 7, "phaseId" to 6),
        mapOf("gateId" to 8, "phaseId" to 6),
        mapOf("gateId" to 9, "phaseId" to 6),
        mapOf("gateId" to 10, "phaseId" to 13),
    )) }
    // Request: {userId}
    // Response: {userId, userKaleidxScopeList}
    "GetUserKaleidxScope".unpaged {
        val u = db.userData.findByCardExtId(uid) ?: (404 - "User not found")
        val gates = db.userKaleidx.findByUser(u)
            .associateBy { it.gateId }.toMutableMap()

        fun unlockGate(gateId: Int) {
            gates.getOrPut(gateId) { Mai2UserKaleidx().apply { user = u; this.gateId = gateId } }
                .apply {
                    isGateFound = true
                    isKeyFound = true
                }
        }

        (1..6).forEach(::unlockGate)
        if (gates[6]?.isClear == true) unlockGate(7)
        if (gates[7]?.isClear == true) unlockGate(8)
        if (gates[8]?.isClear == true) unlockGate(9)
        if (gates[9]?.isClear == true) unlockGate(10)

        gates.values.sortedBy { it.gateId }
    }
    // Request: {userId, version, userData: [UserDetail], userPlaylogList: [UserPlaylog]}
    // Response: {userId, userItemList: [UserItem]}
    // Added on 1.50
    "GetUserNewItemList" { mapOf("userId" to uid, "userItemList" to empty) }

    // Added on 1.50 (export only)
    "UploadUserPlaylogList" {
        val lst = parsing { data["userPlaylogList"] as List<JDict> }
        if (lst.size > 40) (400 - "Too many playlogs")
        lst.forEach {
            uploadUserPlaylog.handle(mapOf("userId" to uid, "userPlaylog" to it))
        }
        """{"returnCode":1,"apiName":"com.sega.maimai2servlet.api.UploadUserPlaylogListApi"}"""
    }

    "GetGameSetting" static {
        // The client-side implementation for reboot time is extremely cursed.
        // Only hour and minute are used, date is discarded and second is set to 0.
        // The time is adjusted to the next day if it's 12 hours or more from now.
        // And it's using local timezone instead of treating it as UTC.
        // The official maimai cabs will reboot every day, but we don't want that
        // So, we need to return the hour and minute 5 hours ago
        // val rebootStart = Instant.now().atZone(ZoneId.of("Asia/Tokyo")).minusHours(5)
        // val rebootEnd = rebootStart.plusSeconds(60)
        // Nope that didn't work

        mapOf(
            "isAouAccession" to true,
            "gameSetting" to mapOf(
//                "rebootStartTime" to GAME_SETTING_DATE_FMT.format(rebootStart),
//                "rebootEndTime" to GAME_SETTING_DATE_FMT.format(rebootEnd),
                "rebootStartTime" to "2020-01-01 23:59:00.0",
                "rebootEndTime" to "2020-01-01 23:59:00.0",
                "rebootInterval" to 0,

                // Fields below doesn't seem to be used by the client at all
                "isMaintenance" to false,
                "requestInterval" to 10,
                "movieUploadLimit" to 0,
                "movieStatus" to 0,
                "movieServerUri" to "",
                "deliverServerUri" to "",
                "oldServerUri" to "",
                "usbDlServerUri" to "",

                // Fields below are SDGB-specific settings (not present in SDEZ)
                "pingDisable" to true,
                "packetTimeout" to 20_000,
                "packetTimeoutLong" to 60_000,
                "packetRetryCount" to 5,
                "userDataDlErrTimeout" to 300_000,
                "userDataDlErrRetryCount" to 5,
                "userDataDlErrSamePacketRetryCount" to 5,
                "userDataUpSkipTimeout" to 0,
                "userDataUpSkipRetryCount" to 0,
                "iconPhotoDisable" to true,
                "uploadPhotoDisable" to false,
                "maxCountMusic" to 0,
                "maxCountItem" to 0
            )
        )
    }

    // Not static: the week changes while the server is running.
    "GetGameWeeklyData" { mapOf("gameWeeklyData" to Mai2WeeklyMission.gameData()) }

    "GetUserMissionData" {
        val user = db.userData.findByCardExtId(uid)
        val weekly = user?.let {
            db.userGeneralData.findByUserAndPropertyKey(it, Mai2WeeklyMission.PROGRESS_STORE_KEY)
                ?.propertyValue?.jsonMap()
        } ?: mapOf("lastLoginWeek" to "", "beforeLoginWeek" to "", "friendBonusFlag" to false)
        val missions = user?.let {
            db.userGeneralData.findByUserAndPropertyKey(it, Mai2WeeklyMission.MISSION_STORE_KEY)
                ?.propertyValue?.jsonArray()
        } ?: emptyList()
        mapOf("userId" to uid, "userWeeklyData" to weekly, "userMissionDataList" to missions)
    }

    // Added on 1.50
    // This unfortunately cannot be used for custom charts, because sound data is not present.
    "GetGameMusicScore" { mapOf(
        "gameMusicScore" to mapOf(
            "musicId" to data["musicId"],
            "level" to data["level"],
            "type" to data["type"],
            "scoreData" to ""
        )
    ) }

    // Recommendation
    "GetUserRecommendRateMusic" { mapOf(
        "userId" to uid,
        "userRecommendRateMusicIdList" to empty // TODO
    ) }

    "GetUserRecommendSelectMusic" {
        val user = db.userData.findByCard_ExtId(uid) ?: (404 - "User not found")
        mapOf(
            "userId" to uid,
            "userRecommendSelectionMusicIdList" to (net.recommendedMusic[user.id] ?: empty)
        )
    }

    "GetGameFesta" { festa.gameFesta((data["placeId"] as? Number)?.toInt() ?: 0) }

    "GetPlaceCircleData" { circleService.gamePlaceCircleData((data["placeId"] as? Number)?.toInt() ?: 0) }

    "GetUserCircleData" { circleService.gameUserCircleData(uid) }

    "GetUserCircleChallenge" { circleService.gameUserCircleChallenge(uid) }

    "GetUserCirclePointData" { circleService.gameUserCirclePointData(uid) }

    "GetUserCirclePointRanking" { circleService.gameUserCirclePointRanking(uid) }

    "GetUserFesta" { festa.userFesta(uid) }

    // NOTE: no-op APIs moved to respect encryption
    "UpsertUserPlaceCircleRegist" static { mapOf( "returnCode" to 0, "apiName" to "com.sega.maimai2servlet.api.UpsertUserPlaceCircleRegistApi") }
    // Request: {userId, competitionId}
    // Response: {userId, userScoreRanking: {tournamentId, totalScore, ranking, rankingDate}}
    "GetUserScoreRanking" {
        val competitionId = parsing { data["competitionId"]!!.int }
        mapOf("userId" to uid, "userScoreRanking" to tournament.userScoreRanking(uid, competitionId))
    }
    "UpsertClientBookkeeping" static { """{"returnCode":1, "apiName":"com.sega.maimai2servlet.api.UpsertClientBookkeepingApi"}""" }
    "UpsertClientSetting" static { """{"returnCode":1, "apiName":"com.sega.maimai2servlet.api.UpsertClientSettingApi"}""" }
    "UpsertClientTestmode" static { """{"returnCode":1, "apiName":"com.sega.maimai2servlet.api.UpsertClientTestmodeApi"}""" }
    "UpsertClientUpload" static { """{"returnCode":1, "apiName":"com.sega.maimai2servlet.api.UpsertClientUploadApi"}""" }
    "Ping" static { """{"returnCode":1, "apiName":"com.sega.maimai2servlet.api.Ping"}""" }
    "RemoveToken" static { """{"returnCode":1, "apiName":"com.sega.maimai2servlet.api.RemoveTokenApi"}""" }
    "CMLogin" static { """{"returnCode":1, "apiName":"com.sega.maimai2servlet.api.CMLoginApi"}""" }
    "CMLogout" static { """{"returnCode":1, "apiName":"com.sega.maimai2servlet.api.CMLogoutApi"}""" }
    "CMUpsertBuyCard" static { """{"returnCode":1, "apiName":"com.sega.maimai2servlet.api.CMUpsertBuyCardApi"}""" }
    "UserLogout" static { """{"returnCode":1, "apiName":"com.sega.maimai2servlet.api.UserLogoutApi"}""" }
    "GetGameMapAreaCondition" static { """{"returnCode":1, "apiName":"com.sega.maimai2servlet.api.GetGameMapAreaConditionApi"}""" }
    // A ticket bought with credits: {userId, userChargelog, userCharge: {chargeId, stock, purchaseDate, validDate}}
    // The stock counts the ticket as unused; the save at the end of the credit (UpsertUserAll) takes it off again.
    // If the credit never gets that far, the player still has the ticket at the next login.
    "UpsertUserChargelog" {
        val charge = data["userCharge"] as? Map<*, *>
        val ticketId = (charge?.get("chargeId") as? Number)?.toInt() ?: 0
        if (charge != null && ticketId > 0) db.userData.findByCardExtId(uid)?.let { user ->
            val row = db.userCharge.findByUserAndChargeId(user, ticketId)
                ?: Mai2UserCharge().apply { this.user = user; chargeId = ticketId }
            db.userCharge.save(row.apply {
                stock = (charge["stock"] as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
                purchaseDate = charge["purchaseDate"]?.toString() ?: ""
                validDate = charge["validDate"]?.toString() ?: ""
            })
        }
        """{"returnCode":1, "apiName":"com.sega.maimai2servlet.api.UpsertUserChargelogApi"}"""
    }
    "UpsertClientPlayTime" static { """{"returnCode":1, "apiName":"com.sega.maimai2servlet.api.UpsertClientPlayTimeApi"}""" }
}
