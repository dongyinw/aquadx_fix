package test

import icu.samnyan.aqua.net.BotProps
import icu.samnyan.aqua.net.components.JWT
import icu.samnyan.aqua.net.components.JWTProperties
import icu.samnyan.aqua.net.db.AquaNetUserRepo
import icu.samnyan.aqua.net.db.SessionTokenRepo
import icu.samnyan.aqua.net.db.getTokenExpiry
import icu.samnyan.aqua.net.utils.ApiException
import icu.samnyan.aqua.net.utils.pictureExtension
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import java.time.Duration
import java.time.Instant

class WebSecurityTest : StringSpec({
    "only real pictures can be uploaded, and no SVG" {
        pictureExtension(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)) shouldBe ".png"
        pictureExtension(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())) shouldBe ".jpg"
        for (bad in listOf("<svg xmlns=\"http://www.w3.org/2000/svg\" onload=\"alert(1)\"></svg>", "<html></html>", ""))
            shouldThrow<ApiException> { pictureExtension(bad.toByteArray()) }.code shouldBe 400
    }

    "the bot API stays closed without a secret of its own" {
        fun props(on: Boolean, s: String) = BotProps().apply { enabled = on; secret = s }
        props(true, "hunter2").accepts("hunter2") shouldBe false
        props(true, "").accepts("") shouldBe false
        props(false, "own").accepts("own") shouldBe false
        props(true, "own").accepts("other") shouldBe false
        props(true, "own").accepts("own") shouldBe true
    }

    "a login is renewed at most once a day and ends when it expires" {
        TestDatabase().use { db ->
            db.player(1)
            val sessions = db.repo<SessionTokenRepo>()
            val users = db.repo<AquaNetUserRepo>()
            val jwt = JWT(JWTProperties(), users, sessions).apply { onLoad() }
            val token = db.tx { jwt.gen(users.findByUsernameIgnoreCase("u1")!!) }
            fun expiry() = sessions.findAll().single().expiry
            fun expire(at: Instant) = db.tx { sessions.save(sessions.findAll().single().apply { expiry = at }) }.expiry

            val fresh = expire(getTokenExpiry().minus(Duration.ofHours(2)))
            db.tx { jwt.parse(token) }!!.username shouldBe "u1"
            expiry().toEpochMilli() shouldBe fresh.toEpochMilli()

            val old = expire(getTokenExpiry().minus(Duration.ofDays(2)))
            db.tx { jwt.parse(token) }!!.username shouldBe "u1"
            (Duration.between(old, expiry()).toHours() >= 47) shouldBe true

            expire(Instant.now().minusSeconds(1))
            db.tx { jwt.parse(token) } shouldBe null
        }
    }
})
