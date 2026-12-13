package icu.samnyan.aqua.sega.maimai2.handler

import ext.int
import ext.logger
import ext.mapApply
import icu.samnyan.aqua.net.games.mai2.Maimai2
import icu.samnyan.aqua.sega.general.BaseHandler
import icu.samnyan.aqua.sega.general.dao.CardRepository
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2ItemKind
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserCharacter
import org.springframework.stereotype.Component

@Component("Maimai2GetUserCharacterHandler")
class GetUserCharacterHandler(
    val repos: Mai2Repos,
    val maimai2: Maimai2,
    val cardRepo: CardRepository,
) : BaseHandler {
    val charaIds = maimai2.itemMapping[Mai2ItemKind.chara.name]?.map { it.key.int() } ?: emptyList()

    // Creating thousands of entities for every login is slow, so these are shared and must never be modified.
    private val defaults = template(1)
    private val defaultsMaxLevel = template(MAX_LEVEL)

    private fun template(lv: Int) = charaIds.associateWith { Mai2UserCharacter().apply { characterId = it; level = lv } }

    init {
        if (charaIds.isEmpty()) logger.warn("Mai2 item info is empty")
    }

    override fun handle(request: Map<String, Any>): Any {
        val userId = (request["userId"] as Number).toLong()
        val gameOptions = cardRepo.findByExtId(userId)?.aquaUser?.gameOptions
        val maxLevel = gameOptions?.mai2UnlockCharaMaxLevel == true
        val owned = repos.userCharacter.findByUser_Card_ExtId(userId)
            .let { if (maxLevel) it.mapApply { level = MAX_LEVEL } else it }
        val userCharacterList = if (gameOptions?.mai2UnlockChara != true) owned else
            ((if (maxLevel) defaultsMaxLevel else defaults) + owned.associateBy { it.characterId }).values

        return mapOf(
            "userId" to userId,
            "userCharacterList" to userCharacterList
        )
    }

    companion object {
        val logger = logger()
        const val MAX_LEVEL = 9999
    }
}
