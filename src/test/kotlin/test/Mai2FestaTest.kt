package test

import icu.samnyan.aqua.net.FeatureSwitches
import icu.samnyan.aqua.net.games.mai2.circle.*
import icu.samnyan.aqua.net.games.mai2.festa.*
import icu.samnyan.aqua.sega.general.dao.PropertyEntryRepository
import icu.samnyan.aqua.sega.general.model.PropertyEntry
import icu.samnyan.aqua.sega.maimai2.model.Mai2GameEvent
import icu.samnyan.aqua.sega.maimai2.model.request.Mai2FestaUpdateUpload
import icu.samnyan.aqua.sega.maimai2.model.request.Mai2ResultFestaUpdateUpload
import icu.samnyan.aqua.net.utils.ApiException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.Mockito.*
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Optional

/** Festa and circle repositories as plain lists, so the festa logic runs without a database. */
private class FestaWorld(festaOn: Boolean = true) {
    val festaList = mutableListOf<Mai2FestaEntity>()
    val circleRows = mutableListOf<Mai2FestaCircleEntity>()
    val userRows = mutableListOf<Mai2FestaUserEntity>()
    val placeRows = mutableListOf<Mai2FestaPlaceEntity>()
    val circles = mutableListOf<Mai2CircleEntity>()
    val members = mutableListOf<Mai2CircleMemberEntity>()
    private var nextId = 1L

    private fun <T> saving(list: MutableList<T>, setId: (T) -> Unit): (T) -> T = { row -> setId(row); if (row !in list) list.add(row); row }

    val festaRepo = mock(Mai2FestaRepo::class.java).also { r ->
        `when`(r.findAll()).thenAnswer { festaList.toList() }
        `when`(r.findById(anyLong())).thenAnswer { Optional.ofNullable(festaList.firstOrNull { f -> f.id == it.getArgument<Long>(0) }) }
        `when`(r.findByOpenEventId(anyInt())).thenAnswer { festaList.firstOrNull { f -> f.openEventId == it.getArgument<Int>(0) } }
        `when`(r.findByResultEventId(anyInt())).thenAnswer { festaList.firstOrNull { f -> f.resultEventId == it.getArgument<Int>(0) } }
        val save = saving(festaList) { if (it.id == 0L) it.id = nextId++ }
        `when`(r.save(any(Mai2FestaEntity::class.java))).thenAnswer { save(it.getArgument(0)) }
    }
    val circleRepo = mock(Mai2FestaCircleRepo::class.java).also { r ->
        `when`(r.findByFestaId(anyLong())).thenAnswer { circleRows.filter { c -> c.festaId == it.getArgument<Long>(0) } }
        `when`(r.findByFestaIdAndCircleId(anyLong(), anyLong())).thenAnswer {
            circleRows.firstOrNull { c -> c.festaId == it.getArgument<Long>(0) && c.circleId == it.getArgument<Long>(1) }
        }
        val save = saving(circleRows) { if (it.id == 0L) it.id = nextId++ }
        `when`(r.save(any(Mai2FestaCircleEntity::class.java))).thenAnswer { save(it.getArgument(0)) }
    }
    val userRepo = mock(Mai2FestaUserRepo::class.java).also { r ->
        `when`(r.findByFestaIdAndAimeExtId(anyLong(), anyLong())).thenAnswer {
            userRows.firstOrNull { u -> u.festaId == it.getArgument<Long>(0) && u.aimeExtId == it.getArgument<Long>(1) }
        }
        `when`(r.countByFestaId(anyLong())).thenAnswer { userRows.count { u -> u.festaId == it.getArgument<Long>(0) }.toLong() }
        val save = saving(userRows) { if (it.id == 0L) it.id = nextId++ }
        `when`(r.save(any(Mai2FestaUserEntity::class.java))).thenAnswer { save(it.getArgument(0)) }
    }
    val placeRepo = mock(Mai2FestaPlaceRepo::class.java).also { r ->
        `when`(r.findByFestaIdAndPlaceId(anyLong(), anyInt())).thenAnswer {
            placeRows.filter { p -> p.festaId == it.getArgument<Long>(0) && p.placeId == it.getArgument<Int>(1) }
        }
        val save = saving(placeRows) { if (it.id == 0L) it.id = nextId++ }
        `when`(r.save(any(Mai2FestaPlaceEntity::class.java))).thenAnswer { save(it.getArgument(0)) }
    }
    val mai2Circles = mock(Mai2CircleRepo::class.java).also { r ->
        `when`(r.findById(anyLong())).thenAnswer { Optional.ofNullable(circles.firstOrNull { c -> c.id == it.getArgument<Long>(0) }) }
    }
    val mai2Members = mock(Mai2CircleMemberRepo::class.java).also { r ->
        `when`(r.findByAimeExtId(anyLong())).thenAnswer { members.firstOrNull { m -> m.aimeExtId == it.getArgument<Long>(0) } }
    }
    val switchStore = mock(PropertyEntryRepository::class.java).also {
        if (festaOn) `when`(it.findByPropertyKey("feature_switches_on")).thenReturn(PropertyEntry("feature_switches_on", "mai2Festa"))
    }
    val service = Mai2FestaService(festaRepo, circleRepo, userRepo, placeRepo, mai2Circles, mai2Members, FeatureSwitches(switchStore), testTransactions())
        .also { it.clock = clockAt("2026-12-10T12:00:00") }

    fun at(local: String) { service.clock = clockAt(local) }

    fun festa() = service.save(FestaInput(
        name = "Test", openEventId = 1001, resultEventId = 1002, sideIds = listOf(11, 12, 13),
        startDate = "2026-12-01 00:00:00", endDate = "2026-12-20 00:00:00", resultEndDate = "2026-12-27 00:00:00",
        rallyPeriod = true,
    )).let { festaList.single() }

    fun circle(name: String, vararg ext: Long) = Mai2CircleEntity(id = nextId++, circleName = name, circleCode = name, ownerExtId = ext.first()).also { c ->
        circles.add(c)
        ext.forEach { members.add(Mai2CircleMemberEntity(id = nextId++, circleId = c.id, aimeExtId = it)) }
    }

    fun play(ext: Long, point: Int, playCount: Int, place: Int = 0, daily: Int = 0) =
        service.applyUpload(ext, Mai2FestaUpdateUpload().apply { eventId = 1001; festaPoint = point; dailyBonusPoint = daily }, null, playCount, place)

    @Suppress("UNCHECKED_CAST")
    fun user(ext: Long) = service.userFesta(ext)["userFestaData"] as Map<String, Any>
    @Suppress("UNCHECKED_CAST")
    fun result(ext: Long) = service.userFesta(ext)["userResultFestaData"] as Map<String, Any>
    @Suppress("UNCHECKED_CAST")
    fun game(place: Int = 0) = service.gameFesta(place)
}

private fun clockAt(local: String) =
    Clock.fixed(LocalDateTime.parse(local).atZone(ZoneId.of("Asia/Shanghai")).toInstant(), ZoneId.of("Asia/Shanghai"))

@Suppress("UNCHECKED_CAST")
class Mai2FestaTest : StringSpec({
    "percents add up to 100 and are all zero before anyone scores" {
        Mai2FestaRules.percents(mapOf(1 to 1L, 2 to 1L, 3 to 1L)).values.sum() shouldBe 100
        Mai2FestaRules.percents(mapOf(1 to 500L, 2 to 300L, 3 to 200L)) shouldBe mapOf(1 to 50, 2 to 30, 3 to 20)
        Mai2FestaRules.percents(mapOf(1 to 0L, 2 to 0L, 3 to 0L)) shouldBe mapOf(1 to 0, 2 to 0, 3 to 0)
        Mai2FestaRules.rank(5, listOf(9, 5, 5, 1)) shouldBe 2
    }

    "with the switch off the festa is invisible and its events are not sent" {
        val w = FestaWorld(festaOn = false)
        w.festa()
        w.circle("A", 1)
        w.user(1)["eventId"] shouldBe 0
        (w.game()["gameFestaData"] as Map<String, Any>)["eventId"] shouldBe 0
        val shipped = listOf(Mai2GameEvent().apply { id = 1001 }, Mai2GameEvent().apply { id = 5 })
        w.service.adjustEvents(shipped).map { it.id } shouldBe listOf(5L)
        w.play(1, 100, 1)
        w.userRows.size shouldBe 0
    }

    "with the switch on the festa events are sent with the festa's dates" {
        val w = FestaWorld()
        w.festa()
        val events = w.service.adjustEvents(listOf(Mai2GameEvent().apply { id = 1001 }, Mai2GameEvent().apply { id = 5 }))
        events.map { it.id } shouldBe listOf(5L, 1001L, 1002L)
        events.single { it.id == 1001L }.let { it.startDate shouldBe "2026-12-01 00:00:00"; it.endDate shouldBe "2026-12-20 00:00:00" }
        events.single { it.id == 1002L }.let { it.startDate shouldBe "2026-12-20 00:00:00"; it.endDate shouldBe "2026-12-27 00:00:00" }
    }

    "a player without a circle sees the festa but cannot take part" {
        val w = FestaWorld()
        w.festa()
        w.user(9).let { it["eventId"] shouldBe 1001; it["circleId"] shouldBe -1; it["festaSideId"] shouldBe -1 }
        w.play(9, 100, 1)
        w.userRows.size shouldBe 0
    }

    "circles are spread over the sides and points add up per player, circle and side" {
        val w = FestaWorld()
        w.festa()
        val a = w.circle("A", 1, 2)
        w.circle("B", 3)
        w.circle("C", 4)
        listOf(1L, 3L, 4L).map { w.user(it)["festaSideId"] } shouldBe listOf(11, 12, 13)

        w.play(1, 300, playCount = 10, place = 77)
        w.play(2, 200, playCount = 5, place = 77)
        w.play(3, 100, playCount = 1, place = 77)

        w.user(1).let {
            it["circleId"] shouldBe a.id
            it["currentTotalFestaPoint"] shouldBe 300
            it["circleTotalFestaPoint"] shouldBe 500
            it["circleRankInFestaSide"] shouldBe 1
        }
        w.user(3)["circleTotalFestaPoint"] shouldBe 100
        w.user(4)["circleTotalFestaPoint"] shouldBe 0

        val game = w.game(77)["gameFestaData"] as Map<String, Any>
        game["eventId"] shouldBe 1001
        game["isRallyPeriod"] shouldBe true
        game["jackingFestaSideId"] shouldBe 11
        val sides = game["festaSideDataList"] as List<Map<String, Any>>
        sides.map { it["festaSideId"] } shouldBe listOf(11, 12, 13)
        sides.map { it["advantagePercent"] } shouldBe listOf(83, 17, 0)
        sides.map { it["rankInPlace"] } shouldBe listOf(1, 2, 3)
        // Another place has no points yet, so all sides share the first place there.
        ((w.game(78)["gameFestaData"] as Map<String, Any>)["festaSideDataList"] as List<Map<String, Any>>).map { it["rankInPlace"] } shouldBe listOf(1, 1, 1)
    }

    "a resent save of the same credit is not counted twice" {
        val w = FestaWorld()
        w.festa()
        w.circle("A", 1)
        w.play(1, 300, playCount = 10)
        w.play(1, 300, playCount = 10)
        w.user(1)["currentTotalFestaPoint"] shouldBe 300
        w.play(1, 50, playCount = 11)
        w.user(1)["currentTotalFestaPoint"] shouldBe 350
    }

    "the daily bonus is used once per day" {
        val w = FestaWorld()
        w.festa()
        w.circle("A", 1)
        w.user(1)["isDailyBonus"] shouldBe false
        w.play(1, 100, playCount = 1, daily = 30)
        w.user(1)["isDailyBonus"] shouldBe true
        w.at("2026-12-11T00:30:00")
        w.user(1)["isDailyBonus"] shouldBe false
    }

    "points after the festa ended are dropped, and the result is shown to those who took part" {
        val w = FestaWorld()
        w.festa()
        val a = w.circle("A", 1)
        w.circle("B", 2)
        w.circle("C", 3)
        w.play(1, 500, playCount = 1)
        w.play(2, 200, playCount = 1)

        w.at("2026-12-21T12:00:00")
        w.user(1)["eventId"] shouldBe 0
        w.play(1, 999, playCount = 2)
        w.userRows.single { it.aimeExtId == 1L }.point shouldBe 500

        w.result(1).let {
            it["eventId"] shouldBe 1002
            it["circleId"] shouldBe a.id
            it["circleName"] shouldBe "A"
            it["festaSideId"] shouldBe 11
            it["circleTotalFestaPoint"] shouldBe 500
            it["resultRewardGet"] shouldBe false
        }
        w.result(3)["eventId"] shouldBe 0
        val result = w.game()["gameResultFestaData"] as Map<String, Any>
        result["eventId"] shouldBe 1002
        (result["resultFestaSideDataList"] as List<Map<String, Any>>).map { it["rank"] } shouldBe listOf(1, 2, 3)

        w.service.applyUpload(1, null, Mai2ResultFestaUpdateUpload().apply { eventId = 1002; resultRewardGet = true; receivedRewardBorder = 1000 }, 3, 0)
        w.result(1)["resultRewardGet"] shouldBe true
        w.result(1)["receivedRewardBorder"] shouldBe 1000
    }

    "admin input is checked" {
        val w = FestaWorld()
        w.festa()
        shouldThrow<ApiException> { w.service.save(FestaInput(name = "x", openEventId = 1, resultEventId = 2, sideIds = listOf(1, 2), startDate = "2027-01-01 00:00:00", endDate = "2027-01-02 00:00:00", resultEndDate = "2027-01-03 00:00:00")) }
        // Overlaps the first festa's result period.
        shouldThrow<ApiException> { w.service.save(FestaInput(name = "x", openEventId = 3, resultEventId = 4, sideIds = listOf(1, 2, 3), startDate = "2026-12-25 00:00:00", endDate = "2027-01-02 00:00:00", resultEndDate = "2027-01-03 00:00:00")) }
        shouldThrow<ApiException> { w.service.save(FestaInput(name = "x", openEventId = 1001, resultEventId = 4, sideIds = listOf(1, 2, 3), startDate = "2027-01-01 00:00:00", endDate = "2027-01-02 00:00:00", resultEndDate = "2027-01-03 00:00:00")) }
        w.service.save(FestaInput(name = "Next", openEventId = 3, resultEventId = 4, sideIds = listOf(1, 2, 3), startDate = "2027-01-01 00:00:00", endDate = "2027-01-02 00:00:00", resultEndDate = "2027-01-03 00:00:00"))
        w.festaList.size shouldBe 2
    }

    "an admin can move a circle to another side" {
        val w = FestaWorld()
        val festa = w.festa()
        val a = w.circle("A", 1)
        w.user(1)["festaSideId"] shouldBe 11
        w.service.setCircleSide(festa.id, a.id, 13)
        w.user(1)["festaSideId"] shouldBe 13
        shouldThrow<ApiException> { w.service.setCircleSide(festa.id, a.id, 99) }
    }
})
