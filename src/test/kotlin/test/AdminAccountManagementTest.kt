package test

import ext.JACKSON
import icu.samnyan.aqua.net.AccountDeletionService
import icu.samnyan.aqua.net.AdminApi
import icu.samnyan.aqua.net.AdminPasswordResetRequest
import icu.samnyan.aqua.net.components.JWT
import icu.samnyan.aqua.net.db.*
import icu.samnyan.aqua.net.utils.ApiException
import icu.samnyan.aqua.net.utils.GlobalExceptionHandler
import icu.samnyan.aqua.sega.allnet.AllNetProps
import icu.samnyan.aqua.sega.allnet.KeychipSessionRepo
import icu.samnyan.aqua.sega.allnet.UserKeychipRepo
import icu.samnyan.aqua.sega.chusan.model.Chu3Repos
import icu.samnyan.aqua.sega.chusan.model.Chu3UserDataRepo
import icu.samnyan.aqua.sega.general.GameMusicPopularity
import icu.samnyan.aqua.sega.general.dao.CardRepository
import icu.samnyan.aqua.sega.general.model.Card
import icu.samnyan.aqua.sega.general.model.CardStatus
import icu.samnyan.aqua.sega.general.service.CardService
import icu.samnyan.aqua.sega.maimai2.Mai2Collectables
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.sega.ongeki.OgkUserDataRepo
import icu.samnyan.aqua.sega.ongeki.OngekiRepos
import icu.samnyan.aqua.sega.ongeki.OngekiUserRepos
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import jakarta.persistence.EntityManager
import org.mockito.Mockito.*
import org.springframework.http.MediaType
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.time.LocalDate
import java.time.ZoneId

private class AdminFixture(
    val users: AquaNetUserRepo = mock(AquaNetUserRepo::class.java),
    val cards: CardRepository = mock(CardRepository::class.java),
    mai2: Mai2Repos = mock(Mai2Repos::class.java),
) {
    // Nobody has a profile in these games.
    val chu3 = mock(Chu3Repos::class.java).also { val none = mock(Chu3UserDataRepo::class.java); `when`(it.userData).thenReturn(none) }
    val ongeki = mock(OngekiRepos::class.java).also {
        val repos = mock(OngekiUserRepos::class.java)
        val none = mock(OgkUserDataRepo::class.java)
        `when`(it.u).thenReturn(repos)
        `when`(repos.data).thenReturn(none)
    }
    val jwt = mock(JWT::class.java)
    val sessions = mock(SessionTokenRepo::class.java)
    val resets = mock(ResetPasswordRepo::class.java)
    val hasher = BCryptPasswordEncoder(4)
    val actor = AquaNetUser(auId = 1, username = "admin", isAdmin = true)
    val target = AquaNetUser(auId = 2, username = "dongyin", pwHash = "previous-hash")
    val userServices = AquaUserServices(
        users, mock(CardRepository::class.java), hasher, mock(UserKeychipRepo::class.java),
        mock(AllNetProps::class.java), jwt, mock(EntityManager::class.java),
        mock(GameMusicPopularity::class.java), mock(CardService::class.java), sessions,
    )
    val accountDeletion = mock(AccountDeletionService::class.java)
    val api = AdminApi(
        jwt, users, cards, mock(UserKeychipRepo::class.java),
        mock(KeychipSessionRepo::class.java), mai2, chu3,
        ongeki, accountDeletion, userServices, resets, mock(Mai2Collectables::class.java),
    )

    init {
        `when`(jwt.auth("admin-token")).thenReturn(actor)
        if (mockingDetails(users).isMock) `when`(users.findByAuId(target.auId)).thenReturn(target)
    }

    fun mvc() = MockMvcBuilders.standaloneSetup(api)
        .setControllerAdvice(GlobalExceptionHandler())
        .setMessageConverters(JacksonJsonHttpMessageConverter(JACKSON))
        .build()
}

private fun registeredOn(date: String) = LocalDate.parse(date)
    .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

class AdminAccountManagementTest : StringSpec({
    "non-admins cannot reset another account or search accounts" {
        val f = AdminFixture()
        f.actor.isAdmin = false
        shouldThrow<ApiException> {
            f.api.resetUserPassword("admin-token", 2, AdminPasswordResetRequest("new-password"))
        }.code shouldBe 403
        shouldThrow<ApiException> { f.api.users("admin-token", "dong") }.code shouldBe 403
        f.target.pwHash shouldBe "previous-hash"
        verifyNoInteractions(f.users, f.sessions, f.resets)
    }

    "resetting a game name needs an admin, an existing account and a supported game" {
        val f = AdminFixture()
        shouldThrow<ApiException> { f.api.gameResetName("admin-token", 2, "wacca") }.code shouldBe 400
        shouldThrow<ApiException> { f.api.gameResetName("admin-token", 999, "mai2") }.code shouldBe 404
        f.actor.isAdmin = false
        shouldThrow<ApiException> { f.api.gameResetName("admin-token", 2, "mai2") }.code shouldBe 403
    }

    "a missing account or invalid password leaves credentials and sessions unchanged" {
        val f = AdminFixture()
        shouldThrow<ApiException> {
            f.api.resetUserPassword("admin-token", 999, AdminPasswordResetRequest("new-password"))
        }.code shouldBe 404
        shouldThrow<ApiException> {
            f.api.resetUserPassword("admin-token", 2, AdminPasswordResetRequest("short"))
        }.code shouldBe 400
        f.target.pwHash shouldBe "previous-hash"
        verify(f.users, never()).save(f.target)
        verifyNoInteractions(f.sessions, f.resets)
    }

    "reset stores a login-compatible hash and revokes all target sessions and reset links" {
        val f = AdminFixture()
        val sessions = listOf(SessionToken(aquaNetUser = f.target), SessionToken(aquaNetUser = f.target))
        val links = listOf(ResetPassword(aquaNetUser = f.target))
        `when`(f.sessions.findByAquaNetUserAuId(2)).thenReturn(sessions)
        `when`(f.resets.findByAquaNetUserAuId(2)).thenReturn(links)

        f.api.resetUserPassword("admin-token", 2, AdminPasswordResetRequest("new-password")) shouldBe mapOf("success" to true)

        f.hasher.matches("new-password", f.target.pwHash) shouldBe true
        f.hasher.matches("old-password", f.target.pwHash) shouldBe false
        verify(f.users).save(f.target)
        verify(f.sessions).deleteAll(sessions)
        verify(f.resets).deleteAll(links)
        verify(f.sessions, never()).findByAquaNetUserAuId(1)
        verify(f.resets, never()).findByAquaNetUserAuId(1)
    }

    "password reset requires a POST JSON body and returns no credentials" {
        val f = AdminFixture()
        val mvc = f.mvc()
        val response = mvc.perform(post("/api/v2/admin/user/password-reset")
            .param("token", "admin-token").param("auId", "2")
            .contentType(MediaType.APPLICATION_JSON).content("""{"password":"new-password"}"""))
            .andExpect(status().isOk).andReturn().response.contentAsString
        JACKSON.readTree(response) shouldBe JACKSON.readTree("""{"success":true}""")
        f.hasher.matches("new-password", f.target.pwHash) shouldBe true
        mvc.perform(get("/api/v2/admin/user/password-reset").param("token", "admin-token").param("auId", "2"))
            .andExpect(status().isMethodNotAllowed)
        mvc.perform(post("/api/v2/admin/user/password-reset").param("token", "admin-token")
            .param("auId", "2").param("password", "query-password"))
            .andExpect(status().isBadRequest)
        f.hasher.matches("new-password", f.target.pwHash) shouldBe true
    }

    "account search matches substrings of names, cards and keychips, newest first" {
        TestDatabase().use { db ->
            fun add(id: Long, name: String, date: String) = db.player(id) { _, card, u ->
                u.username = name; u.regTime = registeredOn(date); card.luid = "0310$id"
            }
            add(11, "DongYin", "2019-01-01"); add(12, "other_1", "2026-10-07"); add(13, "otherX1", "2026-10-08")
            val f = AdminFixture(db.repo<AquaNetUserRepo>(), db.repo<CardRepository>())
            fun names(query: String? = null, from: String? = null, to: String? = null) =
                db.tx { f.api.users("admin-token", query, from, to).map { it["username"] } }
            names("  ONGyi  ") shouldBe listOf("DongYin")
            names() shouldBe listOf("otherX1", "other_1", "DongYin")
            names("", " ", "") shouldBe listOf("otherX1", "other_1", "DongYin")
            names("r_1") shouldBe listOf("other_1") // not a wildcard
            names("%") shouldBe emptyList()
            names("031011") shouldBe listOf("DongYin")
            names(from = "2026-10-07", to = "2026-10-07") shouldBe listOf("other_1")
            names(to = "2026-10-07") shouldBe listOf("other_1", "DongYin")
            names(from = "2026-10-07") shouldBe listOf("otherX1", "other_1")
        }
    }

    "card search hides placeholder cards until they are searched for" {
        TestDatabase().use { db ->
            db.player(21)
            db.tx {
                db.em.persist(Card(extId = 22, luid = "03100022", registerTime = LocalDate.parse("2026-10-07").atTime(23, 59), status = CardStatus.DELETED))
                db.em.persist(Card(extId = 23, luid = "Unmigrated data of card 03100022"))
            }
            val f = AdminFixture(db.repo<AquaNetUserRepo>(), db.repo<CardRepository>(), db.mai2)
            fun cards(query: String? = null, from: String? = null, to: String? = null) =
                db.tx { f.api.cards("admin-token", query, from, to).map { it["extId"] }.toSet() }
            cards() shouldBe setOf(21L, 22L)
            cards("03100022") shouldBe setOf(22L, 23L)
            cards("deleted") shouldBe setOf(22L)
            cards("U21") shouldBe setOf(21L)
            cards(from = "2026-10-07", to = "2026-10-07") shouldBe setOf(22L)
        }
    }

    "invalid and reversed dates report a client error instead of searching an unintended range" {
        val f = AdminFixture()
        shouldThrow<ApiException> { f.api.users("admin-token", regFrom = "bad-date") }.code shouldBe 400
        shouldThrow<ApiException> {
            f.api.users("admin-token", regFrom = "2026-10-08", regTo = "2026-10-07")
        }.code shouldBe 400
        shouldThrow<ApiException> { f.api.cards("admin-token", regTo = "2026-02-30") }.code shouldBe 400
        verifyNoInteractions(f.users, f.cards)
    }

    "only the super admin can grant or revoke admin permissions" {
        val f = AdminFixture()
        val other = AquaNetUser(auId = 3, username = "other", isAdmin = true)
        `when`(f.users.findByAuId(3)).thenReturn(other)
        shouldThrow<ApiException> { f.api.profileSet("admin-token", 2, "isAdmin", "true") }.code shouldBe 403
        shouldThrow<ApiException> { f.api.profileSet("admin-token", 3, "isAdmin", "false") }.code shouldBe 403
        f.target.isAdmin shouldBe false
        other.isAdmin shouldBe true

        f.actor.isSuperAdmin = true
        f.api.profileSet("admin-token", 2, "isAdmin", "true")
        f.target.isAdmin shouldBe true
        f.api.profileSet("admin-token", 3, "isAdmin", "false")
        other.isAdmin shouldBe false
    }

    "the super admin can never be demoted or edited by other admins" {
        val f = AdminFixture()
        val boss = AquaNetUser(auId = 9, username = "boss", isAdmin = true, isSuperAdmin = true, pwHash = "boss-hash")
        `when`(f.users.findByAuId(9)).thenReturn(boss)
        // an ordinary admin cannot touch the super admin at all
        shouldThrow<ApiException> { f.api.profileSet("admin-token", 9, "displayName", "x") }.code shouldBe 403
        shouldThrow<ApiException> { f.api.profileSet("admin-token", 9, "isAdmin", "false") }.code shouldBe 403
        shouldThrow<ApiException> { f.api.resetUserPassword("admin-token", 9, AdminPasswordResetRequest("new-password")) }.code shouldBe 403
        shouldThrow<ApiException> { f.api.userDelete("admin-token", 9) }.code shouldBe 400
        boss.pwHash shouldBe "boss-hash"

        // not even the super admin can demote themselves, and there is no way to make anyone else a super admin
        f.actor.isSuperAdmin = true
        `when`(f.users.findByAuId(1)).thenReturn(f.actor)
        shouldThrow<ApiException> { f.api.profileSet("admin-token", 1, "isAdmin", "false") }.code shouldBe 400
        shouldThrow<ApiException> { f.api.profileSet("admin-token", 9, "isAdmin", "false") }.code shouldBe 400
        shouldThrow<ApiException> { f.api.profileSet("admin-token", 2, "isSuperAdmin", "true") }.code shouldBe 400
        boss.isAdmin shouldBe true
        f.target.isSuperAdmin shouldBe false
    }

    "only the super admin can delete another admin" {
        val f = AdminFixture()
        f.target.isAdmin = true
        shouldThrow<ApiException> { f.api.userDelete("admin-token", 2) }.code shouldBe 403
        verifyNoInteractions(f.accountDeletion)
        f.actor.isSuperAdmin = true
        f.api.userDelete("admin-token", 2)
        verify(f.accountDeletion).deleteDatabaseData(2)
    }
})
