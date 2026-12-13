package icu.samnyan.aqua.net.games.mai2

import ext.API
import ext.RB
import ext.RP
import ext.logger
import ext.minus
import icu.samnyan.aqua.net.db.AquaNetUser
import icu.samnyan.aqua.net.db.AquaUserServices
import icu.samnyan.aqua.net.utils.SUCCESS
import icu.samnyan.aqua.sega.general.service.CardService
import icu.samnyan.aqua.sega.maimai2.Mai2Claim
import icu.samnyan.aqua.sega.maimai2.Mai2ClaimService
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserDetail
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserMusicDetail
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@API("api/v2/game/mai2")
class Mai2MusicDetailImport(
    val us: AquaUserServices,
    val repos: Mai2Repos,
    val cardService: CardService,
    val maimai2: Maimai2,
    val claims: Mai2ClaimService,
    txManager: PlatformTransactionManager,
) {
    private val tx = TransactionTemplate(txManager)

    companion object {
        private val log = logger()
        /** Far more charts than the game has */
        const val MAX_ROWS = 20_000
        const val MAX_PLAY_COUNT = 99_999
    }

    /** Merges best scores into the player's own. Only ever raises them, and leaves out rows the game could not have made. */
    @PostMapping("import-music-detail")
    fun importMusicDetail(@RP token: String, @RB data: List<Mai2UserMusicDetail>) = us.jwt.auth(token) { u ->
        if (data.size > MAX_ROWS) 400 - "Too many scores"
        tx.execute { import(u, data) }
        SUCCESS
    }

    private fun import(u: AquaNetUser, data: List<Mai2UserMusicDetail>) {
        val card = u.ghostCard
        val user = repos.userData.findByCardExtId(card.extId) ?: (404 - "User not found")
        if (user.banState != 0) 403 - "账号已被限制，无法使用该功能"
        if (maimai2.musicMapping.isEmpty()) 503 - "Music metadata is not available, please try again later"

        val (valid, invalid) = data.partition(::isPossible)
        if (data.isNotEmpty() && valid.isEmpty()) 400 - "No valid scores found"

        val changed = merge(user, valid)
        if (changed.isNotEmpty()) {
            repos.userMusicDetail.saveAll(changed)
            claims.logImport(user, changed.size, invalid.size)
            cardService.updateCardTimestamp(card, "mai2")
        }
        log.info("User ${u.auId} imported ${changed.size} of ${data.size} scores, ${invalid.size} were invalid")
    }

    private fun isPossible(m: Mai2UserMusicDetail): Boolean {
        val meta = maimai2.musicMapping[m.musicId] ?: return false
        return m.playCount in 0..MAX_PLAY_COUNT && meta.notes.getOrNull(m.level) != null &&
            Mai2Claim.validateResult(Mai2Claim.ScoreInput(m.musicId, m.level, m.achievement, m.deluxscoreMax, m.comboStatus, m.syncStatus)) == null
    }

    /**
     * The rows to save: new ones, and stored ones that got better. The uploaded objects are never saved themselves,
     * so nobody can choose a row id, and a chart that is in the file twice ends up in one row.
     */
    private fun merge(user: Mai2UserDetail, uploaded: List<Mai2UserMusicDetail>): Collection<Mai2UserMusicDetail> {
        val rows = uploaded.map { it.musicId }.distinct().chunked(500)
            .flatMap { repos.userMusicDetail.findByUserAndMusicIdIn(user, it) }
            .associateByTo(HashMap()) { it.musicId to it.level }

        val changed = LinkedHashSet<Mai2UserMusicDetail>()
        for (new in uploaded) {
            val key = new.musicId to new.level
            val row = rows[key] ?: Mai2UserMusicDetail().also {
                it.user = user; it.musicId = new.musicId; it.level = new.level
                rows[key] = it
                changed += it
            }
            fun values() = listOf(row.achievement, row.comboStatus, row.syncStatus, row.deluxscoreMax, row.playCount)
            val before = values()
            row.achievement = maxOf(row.achievement, new.achievement)
            row.scoreRank = maxOf(row.scoreRank, Mai2Claim.scoreRank(row.achievement))
            row.comboStatus = maxOf(row.comboStatus, new.comboStatus)
            row.syncStatus = maxOf(row.syncStatus, new.syncStatus)
            row.deluxscoreMax = maxOf(row.deluxscoreMax, new.deluxscoreMax)
            row.playCount = maxOf(row.playCount, new.playCount)
            if (values() != before) changed += row
        }
        return changed
    }
}
