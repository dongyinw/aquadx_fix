package icu.samnyan.aqua.sega.maimai2

import ext.jsonMap
import ext.jstNow
import ext.logger
import ext.toJson
import icu.samnyan.aqua.sega.general.PlayerTx
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserDetail
import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserGeneralData
import icu.samnyan.aqua.sega.maimai2.model.userdata.UserRegions
import org.springframework.stereotype.Component
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * On how many days, and on how many days in a row, a player logged in. The game unlocks titles with both numbers. A
 * day starts at 07:00 JST like everywhere in the game.
 *
 * @property logins number of the latest login, the game sends it back with the plays as playlogId
 */
data class Mai2LoginDays(val days: Int, val streak: Int, val lastDay: LocalDate, val lastLogin: String, val logins: Long) {
    fun next(now: LocalDateTime): Mai2LoginDays {
        val today = Mai2MagicalPass.gameDayStart(now).toLocalDate()
        val stamp = now.format(DATE_FORMAT)
        // Not after the last day also covers a clock that was set back.
        if (!today.isAfter(lastDay)) return copy(lastLogin = stamp, logins = logins + 1)
        return Mai2LoginDays(days + 1, if (today == lastDay.plusDays(1)) streak + 1 else 1, today, stamp, logins + 1)
    }

    fun toStored() = mapOf(
        "days" to days, "streak" to streak, "lastDay" to lastDay.toString(), "lastLogin" to lastLogin, "logins" to logins
    ).toJson()

    companion object {
        const val STORE_KEY = "aquadx.login"
        const val NEVER = "2020-01-01 00:00:00.0"
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.0")
        private val PLAY_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        fun first(now: LocalDateTime) =
            Mai2LoginDays(1, 1, Mai2MagicalPass.gameDayStart(now).toLocalDate(), now.format(DATE_FORMAT), 1)

        fun parse(stored: String): Mai2LoginDays? = runCatching {
            val m = stored.jsonMap()
            Mai2LoginDays((m["days"] as Number).toInt(), (m["streak"] as Number).toInt(), LocalDate.parse(m["lastDay"] as String),
                m["lastLogin"] as String, (m["logins"] as Number).toLong())
        }.getOrNull()

        /** For players from before the logins were counted: the days they have plays on. */
        fun fromPlays(playDates: Collection<String>, credits: Long, now: LocalDateTime): Mai2LoginDays? {
            val times = playDates.mapNotNull { runCatching { LocalDateTime.parse(it.take(19), PLAY_DATE) }.getOrNull() }.filter { it <= now }
            val days = times.map { Mai2MagicalPass.gameDayStart(it).toLocalDate() }.distinct().sortedDescending()
            if (days.isEmpty()) return null
            val streak = days.withIndex().takeWhile { (i, day) -> day == days[0].minusDays(i.toLong()) }.size
            return Mai2LoginDays(days.size, streak, days[0], times.max().format(DATE_FORMAT), credits)
        }
    }
}

@Component
class Mai2LoginService(private val db: Mai2Repos, private val players: PlayerTx) {
    private val log = logger()

    fun login(uid: Long, regionId: Int?, now: LocalDateTime = jstNow()): Map<String, Any> {
        val (days, before) = players.run(uid) {
            // Guests and new players have no save to count in.
            val user = db.userData.findByCardExtId(uid) ?: return@run Mai2LoginDays.first(now) to null
            // Only a valid region is worth saving.
            if (regionId != null && regionId > 0) db.userRegions.save(
                db.userRegions.findByUserAndRegionId(user, regionId)?.apply { playCount += 1 }
                    ?: UserRegions().apply { this.user = user; this.regionId = regionId }
            )
            count(user, now)
        }
        return mapOf(
            "returnCode" to 1, "loginCount" to days.days,
            "lastLoginDate" to (before?.lastLogin ?: Mai2LoginDays.NEVER),
            "consecutiveLoginCount" to days.streak, "loginId" to days.logins,
            "Bearer" to "meow", "bearer" to "meow"
        )
    }

    private fun count(user: Mai2UserDetail, now: LocalDateTime): Pair<Mai2LoginDays, Mai2LoginDays?> {
        val row = db.userGeneralData.findByUserAndPropertyKey(user, Mai2LoginDays.STORE_KEY)
        val stored = row?.propertyValue?.let { value ->
            Mai2LoginDays.parse(value).also { if (it == null) log.warn("Counting the logins of ${user.id} again, cannot read $value") }
        }
        val before = stored ?: Mai2LoginDays.fromPlays(db.userPlaylog.findPlayDates(user), user.playCount.toLong(), now)
        val days = before?.next(now) ?: Mai2LoginDays.first(now)
        db.userGeneralData.save((row ?: Mai2UserGeneralData().apply { this.user = user; propertyKey = Mai2LoginDays.STORE_KEY })
            .apply { propertyValue = days.toStored() })
        return days to before
    }
}
