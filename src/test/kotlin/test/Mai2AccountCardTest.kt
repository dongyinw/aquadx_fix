package test

import icu.samnyan.aqua.net.components.JWT
import icu.samnyan.aqua.net.db.AquaNetUser
import icu.samnyan.aqua.net.db.AquaUserServices
import icu.samnyan.aqua.net.games.mai2.Mai2ClaimApi
import icu.samnyan.aqua.net.games.mai2.circle.*
import icu.samnyan.aqua.net.games.mai2.festa.Mai2FestaService
import icu.samnyan.aqua.net.utils.ApiException
import icu.samnyan.aqua.sega.general.dao.CardRepository
import icu.samnyan.aqua.sega.general.model.Card
import icu.samnyan.aqua.sega.general.service.CardService
import icu.samnyan.aqua.sega.maimai2.Mai2ClaimService
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserDetail
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

/** Circles with a real database: player 201 has an account card and a linked physical card. */
private class CircleDb : AutoCloseable {
    val db = TestDatabase()
    val jwt = mock(JWT::class.java)
    val us = mock(AquaUserServices::class.java)
    val festa = mock(Mai2FestaService::class.java)
    val circles = db.repo<Mai2CircleRepo>()
    val members = db.repo<Mai2CircleMemberRepo>()
    val requests = db.repo<Mai2CircleJoinRequestRepo>()
    private val season = Mai2CircleSeasonService(db.mai2, circles, members, db.repo(), db.repo(), db.transactions, "Asia/Shanghai")
    val service = Mai2CircleService(us, db.mai2, circles, members, requests, db.repo(), db.repo(), season, festa, db.transactions)
    val owner = login(201)
    val other = login(202)
    val player = login(203)

    init {
        `when`(us.jwt).thenReturn(jwt)
        `when`(us.cardRepo).thenReturn(db.repo<CardRepository>())
        db.tx { db.em.persist(Card(extId = 901, luid = "physical-203", aquaUser = db.em.merge(player))) }
    }

    private fun login(extId: Long): AquaNetUser = db.player(extId).card!!.aquaUser!!.also { `when`(jwt.auth("token-$extId")).thenReturn(it) }

    fun create(account: AquaNetUser, name: String, open: Boolean = false): Mai2CircleEntity {
        val ext = account.ghostCard.extId
        db.tx { service.createCircle("token-$ext", "card-$ext", CircleInput(circleName = name, isAllowAnyoneJoin = open)) }
        return circles.findAll().single { it.circleName == name }
    }

    /** The service joins this transaction, like it would be started by its own annotation in the application. */
    fun join(circle: Mai2CircleEntity, card: String = "card-203") = db.tx { service.requestJoin("token-203", card, circle.id) }

    override fun close() = db.close()
}

class Mai2AccountCardTest : StringSpec({
    "a linked physical card joins a circle as the account's profile" {
        CircleDb().use { w ->
            val circle = w.create(w.owner, "A", open = true)
            w.join(circle, card = "physical-203") shouldBe true
            w.members.findByAimeExtId(203)?.circleId shouldBe circle.id
            w.members.findByAimeExtId(901) shouldBe null
        }
    }

    "changing the mind about a circle moves the join request" {
        CircleDb().use { w ->
            val a = w.create(w.owner, "A"); val b = w.create(w.other, "B")
            w.join(a); w.join(b)
            w.requests.findAll().single().circleId shouldBe b.id
            shouldThrow<ApiException> { w.join(b) }.code shouldBe 409
            w.join(a)
            w.requests.findAll().single().circleId shouldBe a.id
        }
    }

    "nobody joins a circle while the festa forbids it" {
        CircleDb().use { w ->
            val closed = w.create(w.owner, "A"); val open = w.create(w.other, "B", open = true)
            w.join(closed)
            `when`(w.festa.circleJoinBlocked()).thenReturn(true)
            shouldThrow<ApiException> { w.join(open) }.code shouldBe 403
            shouldThrow<ApiException> { w.db.tx { w.service.approve("token-201", "card-201", "203") } }.code shouldBe 403
            w.members.findByAimeExtId(203) shouldBe null
        }
    }

    "a circle whose owner deletes the account goes to the next member, the last one closes it" {
        CircleDb().use { w ->
            val circle = w.create(w.owner, "A", open = true)
            w.join(circle)
            w.db.tx { w.service.forgetPlayer(201) }
            w.circles.findById(circle.id).get().ownerExtId shouldBe 203L
            w.members.findByAimeExtId(201) shouldBe null
            w.db.tx { w.service.forgetPlayer(203) }
            w.circles.count() shouldBe 0L
            w.members.count() shouldBe 0L
        }
    }

    "claims of a linked physical card change the account's profile" {
        val account = AquaNetUser(auId = 1, username = "u")
        val ghost = Card(extId = 1, luid = "ghost", isGhost = true, aquaUser = account)
        account.ghostCard = ghost
        val physical = Card(extId = 2, luid = "physical", aquaUser = account)
        val profile = Mai2UserDetail(card = ghost).apply { id = 7 }
        val jwt = mock(JWT::class.java); val cards = mock(CardService::class.java); val claims = mock(Mai2ClaimService::class.java)
        val users = mock(icu.samnyan.aqua.sega.maimai2.model.Mai2UserDataRepo::class.java)
        val repos = mock(icu.samnyan.aqua.sega.maimai2.model.Mai2Repos::class.java)
        `when`(repos.userData).thenReturn(users)
        `when`(users.findByCard(ghost)).thenReturn(profile)
        `when`(jwt.auth("token")).thenReturn(account)
        `when`(cards.tryLookup("physical")).thenReturn(physical)
        `when`(cards.tryLookup("foreign")).thenReturn(Card(extId = 3, aquaUser = AquaNetUser(auId = 2)))
        `when`(claims.claimMile(profile, 600)).thenReturn(mapOf("point" to 600))
        val api = Mai2ClaimApi(jwt, cards, repos, claims)

        api.mile("token", "physical", 600) shouldBe mapOf("point" to 600)
        verify(claims).claimMile(profile, 600)
        shouldThrow<ApiException> { api.mile("token", "foreign", 600) }.code shouldBe 403
    }
})
