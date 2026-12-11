package icu.samnyan.aqua.net.games.mai2

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import ext.*
import icu.samnyan.aqua.net.components.JWT
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import icu.samnyan.aqua.sega.util.BasicMapper
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

/**
 * QR login for maimai DX China (SDGB). The cabinet has no card reader; players show a QR code to its camera and the
 * cabinet's chime library asks the chime server which player it belongs to.
 *
 * A code looks like the official one: "SGWCMAID" + yyMMddHHmmss (Beijing time) + 64 hex characters. The hex part is
 * the secret that identifies the player; it is random, valid for [TTL_MINUTES] minutes and only known to this server,
 * so a code only works on cabinets connected to this server.
 */
object Mai2QrRules {
    const val PREFIX = "SGWCMAID"
    const val TTL_MINUTES = 10L
    private const val SECRET_LENGTH = 64
    private val stamp = DateTimeFormatter.ofPattern("yyMMddHHmmss")
    private val hex = Regex("^[0-9A-Fa-f]{64}$")

    fun content(created: LocalDateTime, secret: String) = PREFIX + created.format(stamp) + secret

    /** The secret part of a scanned code. Accepts the whole code or only its last 64 characters. */
    fun secretOf(scanned: String): String? {
        val s = scanned.trim()
        val tail = if (s.length >= SECRET_LENGTH) s.takeLast(SECRET_LENGTH) else return null
        if (s.length != SECRET_LENGTH && !(s.startsWith(PREFIX) && s.length == PREFIX.length + 12 + SECRET_LENGTH)) return null
        return tail.takeIf { hex.matches(it) }?.uppercase()
    }

    /** The code as an SVG image, black modules on white with a quiet zone. */
    fun svg(content: String): String {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 4,
        ))
        val path = StringBuilder()
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) if (matrix.get(x, y)) path.append("M${x},${y}h1v1h-1z")
        return """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${matrix.width} ${matrix.height}" shape-rendering="crispEdges">""" +
            """<rect width="100%" height="100%" fill="#fff"/><path fill="#000" d="$path"/></svg>"""
    }
}

@Service
class Mai2QrLoginService(@Value("\${game.circle.zone:Asia/Shanghai}") zone: String) {
    data class Code(val extId: Long, val expiresAt: Instant)
    data class Created(val content: String, val secret: String, val expiresAt: Instant)

    private val codes = ConcurrentHashMap<String, Code>()
    private val random = SecureRandom()

    /** Replaceable for tests. */
    internal var clock: Clock = Clock.system(ZoneId.of(zone))

    /** A new code for the player with card [extId]. Their older codes stop working. */
    fun create(extId: Long): Created {
        val now = clock.instant()
        codes.entries.removeIf { it.value.extId == extId || !it.value.expiresAt.isAfter(now) }
        val secret = ByteArray(32).also(random::nextBytes).joinToString("") { "%02X".format(it) }
        val expires = now.plusSeconds(Mai2QrRules.TTL_MINUTES * 60)
        codes[secret] = Code(extId, expires)
        return Created(Mai2QrRules.content(LocalDateTime.now(clock), secret), secret, expires)
    }

    /** The card ext id a scanned code belongs to, or null when it is unknown or expired. */
    fun resolve(scanned: String): Long? {
        val secret = Mai2QrRules.secretOf(scanned) ?: return null
        val code = codes[secret] ?: return null
        if (!code.expiresAt.isAfter(clock.instant())) { codes.remove(secret); return null }
        return code.extId
    }
}

/** Players get their QR code on the website. */
@RestController
@API("/api/v2/game/mai2/qr-login")
class Mai2QrLoginApi(private val jwt: JWT, private val service: Mai2QrLoginService) {
    @API("/create")
    @Doc("Create a QR code that logs the player in on a maimai DX (SDGB) cabinet connected to this server. Valid for 10 minutes.", "maimai2")
    fun create(@RP token: Str): Map<String, Any> = jwt.auth(token) { u ->
        val code = service.create(u.ghostCard.extId)
        mapOf(
            "content" to code.content,
            "svg" to Mai2QrRules.svg(code.content),
            "expiresAt" to code.expiresAt.toEpochMilli(),
            "ttlSeconds" to Mai2QrRules.TTL_MINUTES * 60,
        )
    }
}

/**
 * The chime server of the SDGB cabinet's chime library (chimelib_dll.dll). The library has its URLs built in:
 * https://ai.sys-allnet.cn/ and https://ai.sys-all.cn/, so cabinets reach this controller through a hosts entry and an
 * HTTPS proxy whose certificate they trust.
 *
 * - alive_check (qrcode/api/ and wc_aime/api/): HTTP 200 with the body exactly "alive".
 * - get_data: request {chipID, openGameID, key, qrCode, timestamp, titlekey}, where qrCode is the scanned code without
 *   its first 20 characters. Response {errorID, userID, token, key, timestamp}. With errorID 0 the library checks
 *   key == SHA-256(userID + timestamp + salt) in upper case hex and needs a non-empty token. errorID 2 shows
 *   "扫描无效的ID" on the cabinet, 1 "not a maimai DX code", anything above 10 a server access error.
 */
@RestController
class Mai2ChimeController(private val service: Mai2QrLoginService) {
    companion object {
        private const val KEY_SALT = "XcW5FW4cPArBXEk4vzKz3CIrMuA5EVVW"
        const val ERROR_INVALID_CODE = 2
        private val stamp = DateTimeFormatter.ofPattern("yyMMddHHmmss")
        private val mapper = BasicMapper()

        fun key(vararg parts: Any) = MessageDigest.getInstance("SHA-256")
            .digest((parts.joinToString("") + KEY_SALT).toByteArray()).joinToString("") { "%02X".format(it) }
    }

    private val log = LoggerFactory.getLogger(javaClass)

    @PostMapping("/wc_aime/api/get_data")
    fun getData(@RequestBody(required = false) body: String?): Map<String, Any> {
        val req = try { mapper.read<Map<String, Any?>>(body ?: "{}") } catch (_: Exception) { emptyMap() }
        val scanned = req["qrCode"]?.toString() ?: ""
        val userId = service.resolve(scanned)
        val timestamp = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).format(stamp)
        log.info("Chime get_data from ${req["chipID"]} (${req["openGameID"]}/${req["titlekey"]}): " +
            (userId?.let { "user $it" } ?: "unknown or expired code"))

        if (userId == null) return mapOf(
            "errorID" to ERROR_INVALID_CODE, "userID" to 0, "token" to "", "key" to key(0, timestamp), "timestamp" to timestamp,
        )
        return mapOf(
            "errorID" to 0,
            "userID" to userId,
            "token" to Mai2QrRules.secretOf(scanned)!!.lowercase(),
            "key" to key(userId, timestamp),
            "timestamp" to timestamp,
        )
    }

    @RequestMapping("/wc_aime/api/alive_check", "/qrcode/api/alive_check")
    fun aliveCheck() = "alive"
}
