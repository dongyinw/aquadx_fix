package icu.samnyan.aqua.net.games.mai2

import ext.*
import icu.samnyan.aqua.net.components.JWT
import icu.samnyan.aqua.net.db.AquaNetUser
import icu.samnyan.aqua.net.db.AquaNetUserRepo
import icu.samnyan.aqua.net.utils.ApiException
import icu.samnyan.aqua.sega.maimai2.Mai2Collectables
import icu.samnyan.aqua.sega.maimai2.Mai2Grant
import icu.samnyan.aqua.sega.maimai2.Mai2GrantResult
import icu.samnyan.aqua.sega.maimai2.Mai2RedeemCode
import icu.samnyan.aqua.sega.maimai2.Mai2RedeemCodeRepo
import icu.samnyan.aqua.sega.maimai2.Mai2RedeemLog
import icu.samnyan.aqua.sega.maimai2.Mai2RedeemLogRepo
import icu.samnyan.aqua.sega.maimai2.Mai2RedeemService
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.RestController

private fun Mai2Collectables.view(items: List<Mai2Grant>) =
    items.map { mapOf("kind" to it.kind, "id" to it.id, "amount" to it.amount, "name" to name(it.kind, it.id)) }

private fun Mai2Collectables.viewResult(items: List<Mai2GrantResult>) =
    view(items.map { it.grant }).zip(items) { item, result -> item + ("alreadyOwned" to result.alreadyOwned) }

@RestController
@API("/api/v2/user/redeem")
class Mai2RedeemApi(
    private val jwt: JWT,
    private val redeem: Mai2RedeemService,
    private val logs: Mai2RedeemLogRepo,
    private val collectables: Mai2Collectables,
) {
    private val log = LoggerFactory.getLogger(Mai2RedeemApi::class.java)

    @API("/use")
    @Doc("Exchange a code for the collectables it stands for.", "The items, and which of them the player already had")
    fun use(@RP token: Str, @RP code: Str) = jwt.auth(token) { u ->
        val result = redeem.redeem(u, code)
        log.info("Redeem: user={} code={}", u.username, Mai2RedeemService.normalize(code))
        mapOf("items" to collectables.viewResult(result))
    }

    @API("/history")
    @Doc("The latest 50 redeemed codes and grants of the current user.", "List of entries")
    fun history(@RP token: Str) = jwt.auth(token) { u ->
        logs.findTop50ByAuIdOrderByIdDesc(u.auId).map {
            mapOf("id" to it.id, "code" to it.code?.let(Mai2RedeemService::format), "createdAt" to it.createdAt,
                "items" to collectables.view(Mai2Grant.decode(it.items)))
        }
    }
}

data class RedeemCreateRequest(val items: List<Mai2Grant> = emptyList(), val count: Int = 1, val maxUses: Int = 1, val expiresAt: Long? = null, val note: String = "")
data class RedeemGrantRequest(val items: List<Mai2Grant> = emptyList(), val usernames: List<String> = emptyList(), val note: String = "")

@RestController
@API("/api/v2/admin/redeem")
class Mai2RedeemAdminApi(
    private val jwt: JWT,
    private val redeem: Mai2RedeemService,
    private val codes: Mai2RedeemCodeRepo,
    private val logs: Mai2RedeemLogRepo,
    private val collectables: Mai2Collectables,
    private val users: AquaNetUserRepo,
) {
    companion object {
        private val log = LoggerFactory.getLogger(Mai2RedeemAdminApi::class.java)
        private const val PAGE = 50
        private const val MAX_USERS = 100
    }

    private fun admin(token: Str) = jwt.auth(token).also { if (!it.isAdmin) 403 - "Admin permission required" }

    private fun ids(text: Str) = text.split(',').mapNotNull { it.trim().toLongOrNull() }.also { if (it.isEmpty()) 400 - "请选择兑换码" }

    private fun names(auIds: List<Long?>) = users.findAllById(auIds.filterNotNull().toSet()).associate { it.auId to it.username }

    private fun codeView(list: List<Mai2RedeemCode>): List<Map<String, Any?>> {
        val names = names(list.map { it.createdByAuId })
        return list.map {
            mapOf(
                "id" to it.id, "code" to Mai2RedeemService.format(it.code), "note" to it.note, "maxUses" to it.maxUses, "usedCount" to it.usedCount,
                "expiresAt" to it.expiresAt, "enabled" to it.enabled, "createdAt" to it.createdAt, "createdBy" to names[it.createdByAuId],
                "items" to collectables.view(Mai2Grant.decode(it.items)),
            )
        }
    }

    private fun logView(list: List<Mai2RedeemLog>): List<Map<String, Any?>> {
        val names = names(list.flatMap { listOf(it.auId, it.adminAuId) })
        return list.map {
            mapOf(
                "id" to it.id, "auId" to it.auId, "username" to names[it.auId], "code" to it.code?.let(Mai2RedeemService::format),
                "admin" to it.adminAuId?.let { id -> names[id] ?: "用户 $id" }, "note" to it.note, "createdAt" to it.createdAt,
                "items" to collectables.view(Mai2Grant.decode(it.items)),
            )
        }
    }

    private fun <T : Any> paged(page: Page<T>, view: (List<T>) -> List<Map<String, Any?>>) =
        mapOf("rows" to view(page.content), "total" to page.totalElements, "pages" to page.totalPages)

    @API("/collectables")
    @Doc("Search the collectables of one kind by name, condition or id.", "The best matches and how many there are")
    fun search(@RP token: Str, @RP kind: Int, @RP query: Str?): Map<String, Any> {
        admin(token)
        val found = collectables.search(kind, query.orEmpty())
        return mapOf("total" to found.size, "items" to found.take(PAGE).map {
            mapOf("kind" to it.kind, "id" to it.id, "name" to it.name, "genre" to it.genre, "version" to it.version, "condition" to it.condition)
        })
    }

    @API("/create")
    @Doc("Generate redeem codes that all give the same items.", "The new codes")
    fun create(@RP token: Str, @RB request: RedeemCreateRequest): List<Map<String, Any?>> {
        val actor = admin(token)
        val created = redeem.create(actor, request.items, request.count, request.maxUses, request.expiresAt, request.note)
        log.info("Admin {} created {} redeem codes for {}", actor.auId, created.size, created.first().items)
        return codeView(created)
    }

    @API("/grant")
    @Doc("Give items directly to accounts. One account's failure does not stop the others.", "The outcome per account")
    fun grant(@RP token: Str, @RB request: RedeemGrantRequest): List<Map<String, Any?>> {
        val actor = admin(token)
        val names = request.usernames.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        if (names.isEmpty()) 400 - "请填写用户名"
        if (names.size > MAX_USERS) 400 - "一次最多发放给 $MAX_USERS 个账号"
        Mai2Grant.clean(request.items)
        return names.map { name ->
            try {
                val user: AquaNetUser = users.findByUsernameIgnoreCase(name) ?: (404 - "找不到这个用户")
                val result = redeem.grant(actor, user, request.items, request.note)
                log.info("Admin {} granted {} to {}", actor.auId, Mai2Grant.encode(result.map { it.grant }), user.auId)
                mapOf("username" to user.username, "success" to true, "items" to collectables.viewResult(result))
            } catch (e: ApiException) {
                mapOf("username" to name, "success" to false, "message" to e.message)
            } catch (e: Exception) {
                log.error("Granting items to {} failed", name, e)
                mapOf("username" to name, "success" to false, "message" to "发放失败，请重试")
            }
        }
    }

    @API("/list")
    @Doc("Redeem codes, newest first, optionally searched by code or note.", "One page of codes")
    fun list(@RP token: Str, @RP query: Str?, @RP page: Int?): Map<String, Any> {
        admin(token)
        val text = query.orEmpty().trim()
        return paged(codes.search(text, Mai2RedeemService.normalize(text), PageRequest.of((page ?: 0).coerceAtLeast(0), PAGE)), ::codeView)
    }

    @API("/set-enabled")
    @Doc("Stop or allow the use of codes.", "Success message")
    fun setEnabled(@RP token: Str, @RP ids: Str, @RP enabled: Boolean): Map<String, Any> {
        val actor = admin(token)
        val changed = codes.setEnabled(ids(ids), enabled)
        log.info("Admin {} set redeem codes {} enabled={}", actor.auId, ids, enabled)
        return mapOf("changed" to changed)
    }

    @API("/delete")
    @Doc("Delete codes. What was already redeemed stays with the players and in the log.", "Success message")
    fun delete(@RP token: Str, @RP ids: Str): Map<String, Any> {
        val actor = admin(token)
        val deleted = codes.deleteByIds(ids(ids))
        log.info("Admin {} deleted redeem codes {}", actor.auId, ids)
        return mapOf("changed" to deleted)
    }

    @API("/logs")
    @Doc("Redeemed codes and direct grants, newest first, for one code or one user if given.", "One page of entries")
    fun logs(@RP token: Str, @RP codeId: Long?, @RP username: Str?, @RP page: Int?): Map<String, Any> {
        admin(token)
        val at = PageRequest.of((page ?: 0).coerceAtLeast(0), PAGE)
        return paged(when {
            codeId != null -> logs.findByCodeIdOrderByIdDesc(codeId, at)
            !username.isNullOrBlank() -> logs.findByAuIdOrderByIdDesc((users.findByUsernameIgnoreCase(username.trim()) ?: (404 - "找不到这个用户")).auId, at)
            else -> logs.findAllByOrderByIdDesc(at)
        }, ::logView)
    }
}
