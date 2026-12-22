package icu.samnyan.aqua.sega.maimai2.model.request

import icu.samnyan.aqua.sega.maimai2.model.UserRating
import icu.samnyan.aqua.sega.maimai2.model.userdata.*

class Mai2UpsertUserAll(
    var userId: Long,
    var upsertUserAll: Mai2UserAll,

    var userPlaylogList: List<Mai2UserPlaylog>? = null, // SDGA 1.65 / SDGB 1.53
)

class Mai2UserAll {
    var userData: List<Mai2UserDetail> = emptyList()
    var userOption: List<Mai2UserOption>? = null
    var userExtend: List<Mai2UserExtend>? = null
    var userCharacterList: List<Mai2UserCharacter>? = null
    var userGhost: List<Mai2UserGhost>? = null
    var userMapList: List<Mai2UserMap>? = null
    var userLoginBonusList: List<Mai2UserLoginBonus>? = null
    var userRatingList: List<UserRating>? = null
    var userItemList: List<Mai2UserItem>? = null
    var userMusicDetailList: List<Mai2UserMusicDetail>? = null
    var userCourseList: List<Mai2UserCourse>? = null
    var userFriendSeasonRankingList: List<Mai2UserFriendSeasonRanking>? = null
    var userCirclePointDataList: List<Mai2CirclePointUpload>? = null
    var userCircleData: Mai2CircleDataUpload? = null
    var userCircleChallengeList: List<Mai2CircleChallengeUpload>? = null
    var userFestaUpdateData: Mai2FestaUpdateUpload? = null
    var userResultFestaUpdateData: Mai2ResultFestaUpdateUpload? = null
    var userChargeList: List<Mai2UserCharge>? = null
    var userFavoriteList: List<Mai2UserFavorite>? = null
    var userActivityList: List<Mai2UserActivity>? = null
    var userGamePlaylogList: List<Map<String, Any>>? = null
    var userFavoritemusicList: List<Mai2UserFavoriteItem>? = null
    var userKaleidxScopeList: List<Mai2UserKaleidx>? = null
    var userIntimateList: List<Mai2UserIntimate>? = null
    var userWeeklyData: Mai2WeeklyDataUpload? = null
    var userMissionDataList: List<Mai2MissionUpload>? = null
    var userTicketLimitDateList: List<Mai2TicketLimitUpload>? = null
    var isNewCharacterList: String? = null
    var isNewMapList: String? = null
    var isNewLoginBonusList: String? = null
    var isNewItemList: String? = null
    var isNewMusicDetailList: String? = null
    var isNewCourseList: String? = null
    var isNewFavoriteList: String? = null
    var isNewFriendSeasonRankingList: String? = null
    var isNewFavoritemusicList: String? = null
    var isNewKaleidxScopeList: String? = null
}

/** What the cabinet uploads in UpsertUserAll after a festa credit. [festaPoint] is what this credit earned. */
class Mai2FestaUpdateUpload {
    var eventId: Int = 0
    var festaPoint: Int = 0
    var clearPoint: Int = 0
    var clearLongMusicCount: Int = 0
    var rallyPoint: Int = 0
    var bonusPoint2p: Int = 0
    var ticketBonusPoint: Int = 0
    var dailyBonusPoint: Int = 0
    var participationRewardGet: Boolean = false
    var receivedRewardBorder: Int = 0
}

class Mai2ResultFestaUpdateUpload {
    var eventId: Int = 0
    var receivedRewardBorder: Int = 0
    var resultRewardGet: Boolean = false
}

class Mai2CirclePointUpload {
    var circleId: Long = 0
    var point: Int? = null
    var aggrDate: String? = null
    var rewardGet: Boolean? = null
}

class Mai2CircleDataUpload {
    var lastLoginDate: String? = null
    var lastMapBonusDate: String? = null
}

class Mai2CircleChallengeUpload {
    var circleId: Long = 0
    var updateDate: String? = null
    var achievement: Int? = null
    var musicId: Int? = null
    var rewardGet: Boolean? = null
}

class Mai2WeeklyDataUpload {
    var lastLoginWeek: String = ""
    var beforeLoginWeek: String = ""
    var friendBonusFlag: Boolean = false
}

class Mai2MissionUpload {
    var type: Int = 0
    var difficulty: Int = 0
    var targetGenreId: Int = 0
    var targetGenreTableId: Int = 0
    var conditionGenreId: Int = 0
    var conditionGenreTableId: Int = 0
    var clearFlag: Boolean = false
}

/** The tickets of the Magical Pass. The cabinet sends this list with every save. */
class Mai2TicketLimitUpload {
    var itemId: Int = 0
    var limitDate: String? = null
    var lastUsedDate: String? = null
}

class Mai2UserFavoriteItem {
    var orderId = 0
    var id = 0
}

class Mai2UserActivity {
    var playList: List<Mai2UserAct> = emptyList()
    var musicList: List<Mai2UserAct> = emptyList()
}


