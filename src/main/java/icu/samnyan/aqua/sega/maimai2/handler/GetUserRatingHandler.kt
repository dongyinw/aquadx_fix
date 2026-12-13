package icu.samnyan.aqua.sega.maimai2.handler

import ext.invoke
import icu.samnyan.aqua.sega.general.BaseHandler
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.sega.maimai2.model.UserRating
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserRate
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserUdemae
import icu.samnyan.aqua.sega.util.BasicMapper
import org.springframework.stereotype.Component

/**
 * @author samnyan (privateamusement@protonmail.com)
 */
@Component("Maimai2GetUserRatingHandler")
class GetUserRatingHandler(
    val mapper: BasicMapper,
    val repos: Mai2Repos
) : BaseHandler {
    override fun handle(request: Map<String, Any>): Any {
        val userId = (request["userId"] as Number?)!!.toLong()

        val ur = UserRating()

        repos.userData.findByCardExtId(userId)?.let {
            ur.rating = it.playerRating
        }

        val stored = repos.userGeneralData.findByUser_Card_ExtIdAndPropertyKeyIn(userId, RATING_KEYS).associate { it.propertyKey to it.propertyValue }
        fun rates(key: String) = stored[key]?.let(::loadRateData) ?: emptyList()

        // Old charts (standard) = 25
        ur.ratingList = rates("recent_rating")

        // New charts (DX) = 15
        ur.newRatingList = rates("recent_rating_new")

        ur.nextRatingList = rates("recent_rating_next")

        ur.nextNewRatingList = rates("recent_rating_next_new")

        ur.udemae = repos.userUdemae.findSingleByUser_Card_ExtId(userId) ?: Mai2UserUdemae()

        return mapOf(
            "userId" to userId,
            "userRating" to ur
        )
    }

    companion object {
        val RATING_KEYS = listOf("recent_rating", "recent_rating_new", "recent_rating_next", "recent_rating_next_new")
    }

    fun loadRateData(value: String) = value.split(",").filter { it.isNotBlank() }.map {
        val (musicId, level, beforeRating, afterRating) = it.split(":")
        Mai2UserRate(musicId.toInt(), level.toInt(), beforeRating.toInt(), afterRating.toInt())
    }
}
