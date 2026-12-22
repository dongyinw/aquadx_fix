package icu.samnyan.aqua.sega.maimai2

import ext.*
import icu.samnyan.aqua.net.Fedy
import icu.samnyan.aqua.net.games.mai2.Maimai2
import icu.samnyan.aqua.net.games.mai2.circle.Mai2CircleService
import icu.samnyan.aqua.net.games.mai2.festa.Mai2FestaService
import icu.samnyan.aqua.net.games.mai2.Mai2SocialService
import icu.samnyan.aqua.net.utils.ApiException
import icu.samnyan.aqua.net.utils.simpleDescribe
import icu.samnyan.aqua.sega.allnet.TokenChecker
import icu.samnyan.aqua.sega.general.*
import icu.samnyan.aqua.sega.maimai2.handler.*
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.spring.Metrics
import jakarta.servlet.http.HttpServletRequest
import kotlinx.io.bytestring.hexToByteString
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Lazy
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.security.MessageDigest
import java.time.format.DateTimeFormatter

/**
 * @author samnyan (privateamusement@protonmail.com)
 */
@Suppress("unused")
@RestController
@RequestMapping(path = [
    "/g/SDGA/{version}/Maimai2Servlet/", "/g/SDGA/{version}",
    "/g/SDEZ/{version}/Maimai2Servlet/", "/g/SDEZ/{version}",
    //"/g/SDGB/{version}/Maimai2Servlet/", "/g/SDGB/{version}",
])
class Maimai2ServletController(
    val upsertUserAll: UpsertUserAllHandler,
    val getUserItem: GetUserItemHandler,
    val getUserRating: GetUserRatingHandler,
    val uploadUserPhoto: UploadUserPhotoHandler,
    val uploadUserPlaylog: UploadUserPlaylogHandler,
    val getUserPortrait: GetUserPortraitHandler,
    val uploadUserPortrait: UploadUserPortraitHandler,
    val upsertUserPrint: UpsertUserPrintHandler,
    val getUserFavoriteItem: GetUserFavoriteItemHandler,
    val getUserCharacter: GetUserCharacterHandler,
    val getGameRanking: GetGameRankingHandler,
    val db: Mai2Repos,
    val net: Maimai2,
    val circleService: Mai2CircleService,
    val socialService: Mai2SocialService,
    val tournament: Mai2TournamentService,
    val eventManagement: Mai2EventManagement,
    val festa: Mai2FestaService,
    val players: PlayerTx,
    val passMode: Mai2PassMode,
    val logins: Mai2LoginService,
): MeowApi(
    serialize = { _, resp -> if (resp is String) resp else resp.toJson() },
    @kotlin.ExperimentalStdlibApi
    { endpoint: String ->
        db.gameData.mai2GameEncryption.map{
            val suffix = when (it.code) { "SDGA" -> "MaimaiExp" "SDGB" -> "MaimaiChn" else -> "" }
            MessageDigest.getInstance("MD5")
                .digest((endpoint + suffix).toByteArray() + it.salt!!.hexToByteArray())
                .toHexString()
        }
    }
) {
    companion object {
        private val log = logger()
        private val empty = listOf<Any>()
        private val LARGE_REQUESTS = setOf("UpsertUserAllApi", "UploadUserPhotoApi", "UploadUserPortraitApi")
        private val GAME_SETTING_DATE_FMT = DateTimeFormatter.ofPattern("2010-01-01 HH:mm:00.0")
        private val GAME_SETTING_TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:00")
    }

    init { initApis() }

    val handlers: Map<String, SpecialHandler> = initH

    /** Hashed endpoint name -> real name */
    private val hashNames = hashes.flatMap { (name, values) -> values.map { it to name } }.toMap()

    @API("/{api}")
    fun handle(@PathVariable api: String, @RequestBody data: Map<String, Any>, req: HttpServletRequest): Any {
        val token = TokenChecker.tokenShort()

        val plainName = hashNames[api] ?: api
        val apiFriendlyName = if (plainName != api) "$plainName (encrypt)" else api
        // Saves and pictures are huge, so only their start is logged.
        log.info("$token : $apiFriendlyName < ${data.toJson().let { if (plainName in LARGE_REQUESTS) it.truncate(500) else it }}")

        val noop = """{"returnCode":1,"apiName":"com.sega.maimai2servlet.api.$api"}"""
        if (!handlers.containsKey(api)) {
            log.warn("$token : $apiFriendlyName > not found")
            return noop
        }

        // Only record the counter metrics if the API is known.
        Metrics.counter("aquadx_maimai2_api_call", "api" to plainName).increment()

        return try {
            Metrics.timer("aquadx_maimai2_api_latency", "api" to plainName).recordCallable {
                val ctx = RequestContext(req, data.mut)
                serialize(api, handlers[api]!!(ctx) ?: noop).also {
                    log.info("$token : $apiFriendlyName > ${it.truncate(500)}")
                }
            }
        } catch (e: Exception) {
            Metrics.counter(
                "aquadx_maimai2_api_error",
                "api" to plainName, "error" to e.simpleDescribe()
            ).increment()

            if (e is ApiException) {
                // It's a bad practice to return 200 ok on error, but this is what maimai does so we have to follow
                return mapOf("returnCode" to 0, "apiName" to "com.sega.maimai2servlet.api.$api", "message" to "${e.message} - ${e.code}").toJson()
            } else throw e
        }
    }
}
