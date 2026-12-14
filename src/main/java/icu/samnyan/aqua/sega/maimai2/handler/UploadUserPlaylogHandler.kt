package icu.samnyan.aqua.sega.maimai2.handler

import ext.logger
import ext.long
import ext.millis
import ext.parsing
import icu.samnyan.aqua.sega.allnet.TokenChecker
import icu.samnyan.aqua.sega.allnet.UserKeychipRepo
import icu.samnyan.aqua.sega.general.BaseHandler
import icu.samnyan.aqua.sega.general.service.CardService
import icu.samnyan.aqua.sega.maimai2.model.Mai2UserDataRepo
import icu.samnyan.aqua.sega.maimai2.model.Mai2UserPlaylogRepo
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserPlaylog
import icu.samnyan.aqua.sega.util.BasicMapper
import icu.samnyan.aqua.spring.Metrics
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * @author samnyan (privateamusement@protonmail.com)
 */
@Component("Maimai2UploadUserPlaylogHandler")
class UploadUserPlaylogHandler(
    private val userDataRepository: Mai2UserDataRepo,
    private val playlogRepo: Mai2UserPlaylogRepo,
    private val mapper: BasicMapper,
    private val cardService: CardService,
    private val keychipRepo: UserKeychipRepo,
) : BaseHandler {
    data class BacklogEntry(val time: Long, val playlog: Mai2UserPlaylog)
    companion object {
        /** Plays of players without a profile yet. The lists are never changed, only replaced, so any thread may read them. */
        @JvmStatic
        val playBacklog = ConcurrentHashMap<Long, List<BacklogEntry>>()
        const val BACKLOG_MILLIS = 300_000L
        private const val BACKLOG_MAX = 6

        val VALID_GAME_IDS = setOf("SDEZ", "SDGA", "SDGB")
        val log = logger()
    }

    override fun handle(request: Map<String, Any>): String {
        val uid = parsing { request["userId"]!!.long }
        val playlog = parsing { mapper.convert(request["userPlaylog"]!!, Mai2UserPlaylog::class.java) }

        val version = tryParseGameVersion(playlog.version)
        if (version != null) {
            val session = TokenChecker.getCurrentSession()
            val gameId = if (session?.gameId in VALID_GAME_IDS) session!!.gameId else ""
            Metrics.counter(
                "aquadx_maimai2_playlog_game_version",
                "game_id" to gameId, "version" to version
            ).increment()
        }

        // The keychip's shop name wins over what the cabinet sent, which is empty or stale until it restarts.
        TokenChecker.getCurrentSession()?.keychipId
            ?.let { keychipRepo.findByKeychipId(it)?.placeName }
            ?.takeIf { it.isNotBlank() }
            ?.let { playlog.placeName = it }

        // Check duplicate
        val isDup = playlogRepo.findByUser_Card_ExtIdAndMusicIdAndUserPlayDate(
            uid,
            playlog.musicId,
            playlog.userPlayDate
        ).isNotEmpty()
        if (isDup) {
            log.info("Duplicate playlog detected")
            return """{"returnCode":1,"apiName":"com.sega.maimai2servlet.api.UploadUserPlaylogApi"}"""
        }

        // Save if the user is registered
        val u = userDataRepository.findByCardExtId(uid)
        if (u != null) playlogRepo.save(playlog.apply { user = u })

        // If the user hasn't registered (first play), save the playlog to a backlog
        else {
            // Returning null drops the entry: too many plays without a profile is abuse
            playBacklog.compute(uid) { _, old ->
                (old.orEmpty() + BacklogEntry(millis(), playlog)).takeIf { it.size <= BACKLOG_MAX }
            }
        }

        return """{"returnCode":1,"apiName":"com.sega.maimai2servlet.api.UploadUserPlaylogApi"}"""
    }

    @Scheduled(fixedDelay = 60_000)
    fun cleanBacklog() {
        // Drop the plays of everyone who sent nothing for 5 minutes
        val now = millis()
        playBacklog.values.removeIf { v -> now - v.last().time > BACKLOG_MILLIS }
    }

    private fun tryParseGameVersion(version: Int): String? {
        val major = version / 1000000
        val minor = version / 1000 % 1000
        if (major != 1) return null
        if (minor !in 0..99) return null
        // e.g. "1.30", minor should have two digits
        return "$major.${minor.toString().padStart(2, '0')}"
    }
}
