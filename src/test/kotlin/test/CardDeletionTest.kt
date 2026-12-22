package test

import icu.samnyan.aqua.net.AccountDeletionService
import icu.samnyan.aqua.net.db.AquaNetUserRepo
import icu.samnyan.aqua.net.games.mai2.circle.Mai2CircleService
import icu.samnyan.aqua.net.games.mai2.festa.Mai2FestaUserRepo
import icu.samnyan.aqua.net.utils.ApiException
import icu.samnyan.aqua.net.utils.PathProps
import icu.samnyan.aqua.sega.chusan.model.Chu3Repos
import icu.samnyan.aqua.sega.diva.DivaRepos
import icu.samnyan.aqua.sega.general.dao.CardRepository
import icu.samnyan.aqua.sega.general.model.Card
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserDetail
import icu.samnyan.aqua.sega.ongeki.OngekiUserRepos
import icu.samnyan.aqua.sega.wacca.model.db.WaccaRepos
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.mockito.Mockito.*

class CardDeletionTest : StringSpec({
    "deleting a card removes its row and its own save, but not the save of the linked account" {
        TestDatabase().use { db ->
            db.player(1000000001)
            val cards = db.repo<CardRepository>()
            val users = db.repo<AquaNetUserRepo>()
            val circles = mock(Mai2CircleService::class.java)
            val service = AccountDeletionService(users, cards, db.mai2, circles, mock(Mai2FestaUserRepo::class.java),
                mock(Chu3Repos::class.java, RETURNS_DEEP_STUBS), mock(OngekiUserRepos::class.java, RETURNS_DEEP_STUBS),
                mock(WaccaRepos::class.java, RETURNS_DEEP_STUBS), mock(DivaRepos::class.java, RETURNS_DEEP_STUBS),
                mock(PathProps::class.java))
            val physical = db.tx {
                val card = Card(extId = 5, luid = "physical", aquaUser = users.findByUsernameIgnoreCase("u1000000001"))
                db.em.persist(card)
                db.em.persist(Mai2UserDetail(userName = "old", card = card))
                card
            }

            db.tx { service.deleteCardData(physical.id) }.gameUserId shouldBe 5
            cards.findByLuid("physical") shouldBe null
            db.mai2.userData.findByCardExtId(5) shouldBe null
            verify(circles).forgetPlayer(5)

            db.mai2.userData.findByCardExtId(1000000001)!!.userName shouldBe "P1000000001"
            val ghost = cards.findByExtId(1000000001)!!
            shouldThrow<ApiException> { db.tx { service.deleteCardData(ghost.id) } }.code shouldBe 400
            shouldThrow<ApiException> { db.tx { service.deleteCardData(999) } }.code shouldBe 404
        }
    }
})
