package icu.samnyan.aqua.sega.general.dao

import icu.samnyan.aqua.sega.general.model.Card
import icu.samnyan.aqua.sega.general.model.CardStatus
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Repository
import java.time.LocalDateTime

/**
 * @author samnyan (privateamusement@protonmail.com)
 */
@Repository("SegaCardRepository")
interface CardRepository : JpaRepository<Card, Long> {
    fun findByExtId(extId: Long): Card?
    fun findByLuid(luid: String): Card?
    fun findAllByAquaUserAuId(auId: Long): List<Card>

    /**
     * Newest cards first. [query] is a lowercase LIKE pattern with ! as the escape character, [statuses] are the
     * statuses whose name matches it. Without a query, placeholder cards that only hold old profiles are left out.
     */
    @Query("""select c from SegaCard c left join fetch c.aquaUser u where c.registerTime >= :from and c.registerTime < :to
        and ((:query = '%%' and (c.isGhost = true or (c.luid not like 'Migrated data of %' and c.luid not like 'Unmigrated data of %')))
        or (:query <> '%%' and (cast(c.id as string) like :query escape '!' or cast(c.extId as string) like :query escape '!'
        or lower(c.luid) like :query escape '!' or c.status in :statuses or cast(u.auId as string) like :query escape '!'
        or lower(u.username) like :query escape '!' or lower(u.email) like :query escape '!')))
        order by c.registerTime desc, c.id desc""")
    fun search(query: String, statuses: Collection<CardStatus>, from: LocalDateTime, to: LocalDateTime, page: Pageable): List<Card>
}
