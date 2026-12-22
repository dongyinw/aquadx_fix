package icu.samnyan.aqua.sega.general

import jakarta.persistence.EntityManager
import jakarta.persistence.FlushModeType
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate

/**
 * Runs changes to one player's save in one transaction, one after another.
 *
 * A cabinet that got no answer in time sends a request again while the first one may still be running. Both change
 * the same rows, which newer MariaDB versions refuse ("Record has changed since last read"), so they wait for each
 * other. The lock is taken before the transaction starts, so that the second one sees what the first one stored.
 */
@Component
class PlayerTx(txManager: PlatformTransactionManager, private val em: EntityManager) {
    private val tx = TransactionTemplate(txManager)

    // Players share locks to keep their number fixed.
    private val locks = Array(256) { Any() }

    /** Everything [block] changes is stored completely or, if it throws, not at all. */
    fun <T> run(userId: Long, block: () -> T): T = synchronized(locks[userId.mod(locks.size)]) {
        @Suppress("UNCHECKED_CAST")
        tx.execute { block() } as T
    }

    /**
     * The same for saves that look up their rows one by one. Before each of those queries Hibernate would compare all
     * rows loaded so far with their stored state; here it does so once, at the end. [block] must not query for a
     * value it changed itself. New rows are always found.
     */
    fun <T> runManyLookups(userId: Long, block: () -> T): T = run(userId) {
        val before = em.flushMode
        em.flushMode = FlushModeType.COMMIT
        try { block() } finally { em.flushMode = before }
    }
}
