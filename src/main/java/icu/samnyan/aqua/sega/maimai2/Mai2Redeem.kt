package icu.samnyan.aqua.sega.maimai2

import ext.minus
import icu.samnyan.aqua.net.Feature
import icu.samnyan.aqua.net.FeatureSwitches
import icu.samnyan.aqua.net.db.AquaNetUser
import icu.samnyan.aqua.sega.general.PlayerTx
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserDetail
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.LockModeType
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.SecureRandom

/** A code players can exchange for collectables, once per account. */
@Entity
@Table(name = "maimai2_redeem_code", uniqueConstraints = [UniqueConstraint(columnNames = ["code"])])
class Mai2RedeemCode(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    /** Without the dashes it is shown with. */
    @Column(length = 32)
    var code: String = "",
    /** See [Mai2Grant.encode]. */
    @Column(length = 2000)
    var items: String = "",
    @Column(length = 100)
    var note: String = "",
    /** How many accounts may use it; 0 is no limit. */
    var maxUses: Int = 1,
    var usedCount: Int = 0,
    /** Epoch milliseconds, or null if it never expires. */
    var expiresAt: Long? = null,
    var enabled: Boolean = true,
    var createdAt: Long = 0,
    var createdByAuId: Long? = null,
)

/** One redeemed code, or one grant by an admin (then [adminAuId] is set and there is no code). */
@Entity
@Table(name = "maimai2_redeem_log", uniqueConstraints = [UniqueConstraint(columnNames = ["code_id", "au_id"])])
class Mai2RedeemLog(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @Column(name = "au_id")
    var auId: Long = 0,
    /** Emptied by the database when the code is deleted; [code] stays. */
    @Column(name = "code_id")
    var codeId: Long? = null,
    @Column(length = 32)
    var code: String? = null,
    var adminAuId: Long? = null,
    @Column(length = 2000)
    var items: String = "",
    @Column(length = 100)
    var note: String = "",
    var createdAt: Long = 0,
)

interface Mai2RedeemCodeRepo : JpaRepository<Mai2RedeemCode, Long> {
    /** Others who use the same code wait until this transaction is over. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Mai2RedeemCode c where c.code = :code")
    fun lockByCode(code: String): Mai2RedeemCode?

    @Query("select c from Mai2RedeemCode c where :query = '' or c.note like concat('%', :query, '%') or (:code <> '' and c.code like concat('%', :code, '%')) order by c.id desc")
    fun search(query: String, code: String, page: Pageable): Page<Mai2RedeemCode>

    // Written directly, so that a use counted at the same moment is not overwritten.
    @Transactional
    @Modifying
    @Query("update Mai2RedeemCode c set c.enabled = :enabled where c.id in :ids")
    fun setEnabled(ids: Collection<Long>, enabled: Boolean): Int

    @Transactional
    @Modifying
    @Query("delete from Mai2RedeemCode c where c.id in :ids")
    fun deleteByIds(ids: Collection<Long>): Int
}

interface Mai2RedeemLogRepo : JpaRepository<Mai2RedeemLog, Long> {
    fun existsByCodeIdAndAuId(codeId: Long, auId: Long): Boolean
    fun findTop50ByAuIdOrderByIdDesc(auId: Long): List<Mai2RedeemLog>
    fun findByAuIdOrderByIdDesc(auId: Long, page: Pageable): Page<Mai2RedeemLog>
    fun findByCodeIdOrderByIdDesc(codeId: Long, page: Pageable): Page<Mai2RedeemLog>
    fun findAllByOrderByIdDesc(page: Pageable): Page<Mai2RedeemLog>
}

@Service
class Mai2RedeemService(
    private val codes: Mai2RedeemCodeRepo,
    private val logs: Mai2RedeemLogRepo,
    private val repos: Mai2Repos,
    private val collectables: Mai2Collectables,
    private val players: PlayerTx,
    private val features: FeatureSwitches,
) {
    companion object {
        /** No characters that are easily mistaken for each other: 0 O 1 I L. */
        private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        private const val LENGTH = 16
        const val MAX_COUNT = 500
        const val MAX_NOTE = 100
        const val MAX_USES = 1_000_000
        private val random = SecureRandom()

        fun newCode() = String(CharArray(LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })

        /** What a player typed or pasted, without dashes, spaces and lower case. */
        fun normalize(input: String) = Mai2CollectableList.fold(input).uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }
        fun format(code: String) = code.chunked(4).joinToString("-")
    }

    /** The save the game server uses for this account; linked cards share it. */
    private fun profile(user: AquaNetUser): Mai2UserDetail? = repos.userData.findByCard(user.ghostCard)

    fun create(admin: AquaNetUser, items: List<Mai2Grant>, count: Int, maxUses: Int, expiresAt: Long?, note: String): List<Mai2RedeemCode> {
        val stored = Mai2Grant.encode(Mai2Grant.clean(items))
        if (count !in 1..MAX_COUNT) 400 - "一次可以生成 1 到 $MAX_COUNT 个兑换码"
        if (maxUses !in 0..MAX_USES) 400 - "可用次数必须在 0 到 $MAX_USES 之间"
        val now = System.currentTimeMillis()
        if (expiresAt != null && expiresAt <= now) 400 - "过期时间必须晚于现在"
        return codes.saveAll(List(count) {
            Mai2RedeemCode(code = newCode(), items = stored, note = note.trim().take(MAX_NOTE), maxUses = maxUses,
                expiresAt = expiresAt, createdAt = now, createdByAuId = admin.auId)
        })
    }

    /** Uses a code for the player's own account. Either everything is given and counted, or nothing. */
    fun redeem(user: AquaNetUser, input: String): List<Mai2GrantResult> {
        features.require(Feature.REDEEM)
        val text = normalize(input)
        if (text.isEmpty()) 400 - "请输入兑换码"
        if (text.length > 32) 404 - "兑换码不存在，请检查是否输入正确"
        val profile = profile(user) ?: (400 - "还没有舞萌 DX 的游戏数据，请先游玩一次再来兑换")
        if (profile.banState != 0) 403 - "账号已被限制，无法使用该功能"
        return players.run(user.ghostCard.extId) {
            // The lock has to be the first thing read: after any other read, MariaDB refuses a row that was changed while waiting.
            val code = codes.lockByCode(text) ?: (404 - "兑换码不存在，请检查是否输入正确")
            val now = System.currentTimeMillis()
            if (logs.existsByCodeIdAndAuId(code.id, user.auId)) 400 - "你已经使用过这个兑换码了"
            if (!code.enabled) 400 - "这个兑换码已停用"
            if (code.expiresAt?.let { it <= now } == true) 400 - "这个兑换码已过期"
            if (code.maxUses != 0 && code.usedCount >= code.maxUses) 400 - "这个兑换码已被用完"

            val result = collectables.grant(profile, Mai2Grant.decode(code.items))
            if (result.all { it.alreadyOwned }) 400 - "你已经拥有这个兑换码里的全部收藏品，兑换码没有被消耗"
            code.usedCount++
            codes.save(code)
            logs.save(Mai2RedeemLog(auId = user.auId, codeId = code.id, code = code.code, items = code.items, createdAt = now))
            result
        }
    }

    /** Gives [items] to an account without a code. */
    fun grant(admin: AquaNetUser, user: AquaNetUser, items: List<Mai2Grant>, note: String): List<Mai2GrantResult> {
        val clean = Mai2Grant.clean(items)
        val profile = profile(user) ?: (400 - "该账号还没有舞萌 DX 的游戏数据")
        return players.run(user.ghostCard.extId) {
            val result = collectables.grant(profile, clean)
            logs.save(Mai2RedeemLog(auId = user.auId, adminAuId = admin.auId, items = Mai2Grant.encode(clean),
                note = note.trim().take(MAX_NOTE), createdAt = System.currentTimeMillis()))
            result
        }
    }
}
