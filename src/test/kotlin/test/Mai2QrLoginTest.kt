package test

import icu.samnyan.aqua.net.games.mai2.Mai2ChimeController
import icu.samnyan.aqua.net.games.mai2.Mai2QrLoginService
import icu.samnyan.aqua.net.games.mai2.Mai2QrRules
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId

private fun beijing(local: String) =
    Clock.fixed(LocalDateTime.parse(local).atZone(ZoneId.of("Asia/Shanghai")).toInstant(), ZoneId.of("Asia/Shanghai"))

class Mai2QrLoginTest : StringSpec({
    "a code looks like the official one" {
        val s = Mai2QrLoginService("Asia/Shanghai").also { it.clock = beijing("2026-12-11T09:05:07") }
        val code = s.create(1447171865)
        code.content shouldStartWith "SGWCMAID261211090507"
        code.content.length shouldBe 8 + 12 + 64
        Mai2QrRules.svg(code.content) shouldStartWith "<svg"
    }

    "a code resolves to its player, also from its last 64 characters, until it expires" {
        val s = Mai2QrLoginService("Asia/Shanghai").also { it.clock = beijing("2026-12-11T09:00:00") }
        val code = s.create(42)
        s.resolve(code.content) shouldBe 42L
        s.resolve(code.content.takeLast(64).lowercase()) shouldBe 42L
        s.clock = beijing("2026-12-11T09:09:59")
        s.resolve(code.content) shouldBe 42L
        s.clock = beijing("2026-12-11T09:10:00")
        s.resolve(code.content) shouldBe null
    }

    "a new code replaces the player's old one, and unknown or malformed codes resolve to nothing" {
        val s = Mai2QrLoginService("Asia/Shanghai").also { it.clock = beijing("2026-12-11T09:00:00") }
        val old = s.create(7)
        val other = s.create(8)
        val new = s.create(7)
        s.resolve(old.content) shouldBe null
        s.resolve(new.content) shouldBe 7L
        s.resolve(other.content) shouldBe 8L
        s.resolve("SGWCMAID261211090000" + "0".repeat(64)) shouldBe null
        s.resolve("hello") shouldBe null
        s.resolve("XXXXXXXX261211090000" + new.secret) shouldBe null
    }

    "chime get_data answers with the player's id" {
        val s = Mai2QrLoginService("Asia/Shanghai")
        val chime = Mai2ChimeController(s)
        val code = s.create(1447171865)
        val ok = chime.getData("""{"chipID":"A63E-01E11910000","openGameID":"MAID","key":"x","qrCode":"${code.content}","timestamp":"261211090000"}""")
        ok["userID"] shouldBe 1447171865L
        ok["errorID"] shouldBe 0
        // What chimelib_dll checks: key = SHA-256(userID + timestamp + salt) in upper case, and a token.
        ok["key"] shouldBe Mai2ChimeController.key(1447171865L, ok["timestamp"]!!)
        (ok["key"] as String).uppercase() shouldBe ok["key"]
        Mai2ChimeController.key(1447171865L, "261211090000") shouldBe "1E742C62810C8446E9B4035DE420BB18F3AF771BC24404889D4F248D4F52DA33"
        (ok["token"] as String).isNotEmpty() shouldBe true
        // The library only sends the code without its first 20 characters.
        chime.getData("""{"qrCode":"${code.content.drop(20)}"}""")["userID"] shouldBe 1447171865L
        val bad = chime.getData("""{"qrCode":"nope"}""")
        bad["errorID"] shouldBe Mai2ChimeController.ERROR_INVALID_CODE
        bad["userID"] shouldBe 0
        chime.getData("not json")["errorID"] shouldBe Mai2ChimeController.ERROR_INVALID_CODE
        chime.aliveCheck() shouldBe "alive"
    }
})
