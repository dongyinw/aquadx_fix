package test

import icu.samnyan.aqua.net.db.AquaUserServices
import icu.samnyan.aqua.net.games.mai2.circle.*
import icu.samnyan.aqua.sega.maimai2.model.Mai2Repos
import icu.samnyan.aqua.sega.maimai2.model.Mai2UserDataRepo
import icu.samnyan.aqua.sega.maimai2.model.Mai2UserMusicDetailRepo
import icu.samnyan.aqua.sega.maimai2.model.request.Mai2CircleChallengeUpload
import icu.samnyan.aqua.sega.maimai2.model.request.Mai2CircleDataUpload
import icu.samnyan.aqua.sega.maimai2.model.request.Mai2CirclePointUpload
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.*
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Optional

private const val NOV = "2026-11-01 00:00:00"
private const val DEC = "2026-12-01 00:00:00"

/** The circle repositories as plain lists, so the whole season logic runs without a database. */
private class CircleWorld(today: String = "2026-12-02T10:00:00") {
    val circles = mutableListOf<Mai2CircleEntity>()
    val members = mutableListOf<Mai2CircleMemberEntity>()
    val results = mutableListOf<Mai2CircleResultEntity>()
    val challengeRows = mutableListOf<Mai2CircleChallengeEntity>()
    var played: Map<Long, List<Int>> = emptyMap()
    private var nextId = 1L

    val circleRepo = mock(Mai2CircleRepo::class.java).also { r ->
        `when`(r.findAll()).thenAnswer { circles.toList() }
        `when`(r.findById(anyLong())).thenAnswer { Optional.ofNullable(circles.firstOrNull { c -> c.id == it.getArgument<Long>(0) }) }
        `when`(r.save(any(Mai2CircleEntity::class.java))).thenAnswer { it.getArgument<Mai2CircleEntity>(0) }
    }
    val memberRepo = mock(Mai2CircleMemberRepo::class.java).also { r ->
        `when`(r.findByAimeExtId(anyLong())).thenAnswer { members.firstOrNull { m -> m.aimeExtId == it.getArgument<Long>(0) } }
        `when`(r.findAllByCircleId(anyLong())).thenAnswer { members.filter { m -> m.circleId == it.getArgument<Long>(0) } }
        `when`(r.findByCircleIdOrderByPointDescJoinedAtAsc(anyLong())).thenAnswer {
            members.filter { m -> m.circleId == it.getArgument<Long>(0) }.sortedWith(compareByDescending<Mai2CircleMemberEntity> { m -> m.point }.thenBy { m -> m.joinedAt })
        }
        `when`(r.sumPoint(anyLong())).thenAnswer { members.filter { m -> m.circleId == it.getArgument<Long>(0) }.sumOf { m -> m.point.toLong() } }
        `when`(r.findByPointMonth(anyString())).thenAnswer { members.filter { m -> m.pointMonth == it.getArgument<String>(0) } }
        `when`(r.oldestPendingMonth(anyString())).thenAnswer {
            members.map { m -> m.pointMonth }.filter { m -> m.isNotEmpty() && m < it.getArgument<String>(0) }.minOrNull()
        }
        `when`(r.save(any(Mai2CircleMemberEntity::class.java))).thenAnswer { it.getArgument<Mai2CircleMemberEntity>(0) }
    }
    val resultRepo = mock(Mai2CircleResultRepo::class.java).also { r ->
        `when`(r.findByCircleIdAndAggrDate(anyLong(), anyString())).thenAnswer {
            results.firstOrNull { x -> x.circleId == it.getArgument<Long>(0) && x.aggrDate == it.getArgument<String>(1) }
        }
        `when`(r.save(any(Mai2CircleResultEntity::class.java))).thenAnswer { results.add(it.getArgument(0)); it.getArgument<Mai2CircleResultEntity>(0) }
    }
    val challengeRepo = mock(Mai2CircleChallengeRepo::class.java).also { r ->
        `when`(r.findByCircleId(anyLong())).thenAnswer { challengeRows.firstOrNull { x -> x.circleId == it.getArgument<Long>(0) } }
        `when`(r.findUpdateDate(anyLong())).thenAnswer { challengeRows.firstOrNull { x -> x.circleId == it.getArgument<Long>(0) }?.updateDate }
        `when`(r.save(any(Mai2CircleChallengeEntity::class.java))).thenAnswer {
            val row = it.getArgument<Mai2CircleChallengeEntity>(0)
            if (row !in challengeRows) challengeRows.add(row)
            row
        }
    }
    val repos = mock(Mai2Repos::class.java).also { r ->
        val users = mock(Mai2UserDataRepo::class.java)
        val music = mock(Mai2UserMusicDetailRepo::class.java)
        `when`(r.userData).thenReturn(users)
        `when`(r.userMusicDetail).thenReturn(music)
        `when`(music.playedMusicIds(anyCollection())).thenAnswer { call -> call.getArgument<Collection<Long>>(0).flatMap { id -> played[id].orEmpty() } }
    }
    val season = Mai2CircleSeasonService(repos, circleRepo, memberRepo, resultRepo, challengeRepo, testTransactions(), "Asia/Shanghai")
        .also { setToday(it, today) }
    val service = Mai2CircleService(mock(AquaUserServices::class.java), repos, circleRepo, memberRepo, mock(Mai2CircleJoinRequestRepo::class.java), resultRepo, challengeRepo, season,
        mock(icu.samnyan.aqua.net.games.mai2.festa.Mai2FestaService::class.java), testTransactions())

    fun setToday(s: Mai2CircleSeasonService = season, local: String) {
        s.clock = Clock.fixed(LocalDateTime.parse(local).atZone(ZoneId.of("Asia/Shanghai")).toInstant(), ZoneId.of("Asia/Shanghai"))
    }

    fun circle(name: String, owner: Long, created: String = "2026-01-01T00:00:00") =
        Mai2CircleEntity(id = nextId++, circleName = name, circleCode = name, ownerExtId = owner, createdAt = LocalDateTime.parse(created)).also { circles.add(it) }

    fun member(circle: Mai2CircleEntity, ext: Long, point: Int = 0, month: String = NOV) =
        Mai2CircleMemberEntity(id = nextId++, circleId = circle.id, aimeExtId = ext, point = point, pointMonth = month, joinedAt = LocalDateTime.of(2026, 1, 1, 0, 0).plusMinutes(ext)).also { members.add(it) }
}

class Mai2CircleSeasonTest : StringSpec({
    "classes follow the cabinet's table" {
        val r = Mai2CircleRules
        r.classOf(0, 0, 0) shouldBe r.WHITE
        r.classOf(1999, 0, 0) shouldBe r.WHITE
        r.classOf(2000, 0, 0) shouldBe r.GREEN
        r.classOf(4000, 0, 0) shouldBe r.YELLOW
        r.classOf(7000, 0, 0) shouldBe r.RED
        r.classOf(9999, 0, 0) shouldBe r.RED
        // 10 ranked circles: the best two are the top 20% (and top 10, so Rainbow), then Silver up to 4, Bronze up to 7, the rest Violet.
        listOf(1, 2, 3, 4, 5, 7, 8, 10).map { r.classOf(10000, it, 10) } shouldBe
            listOf(r.RAINBOW, r.RAINBOW, r.SILVER, r.SILVER, r.BRONZE, r.BRONZE, r.VIOLET, r.VIOLET)
    }

    "only the ten best circles can be rainbow, however many circles there are" {
        val r = Mai2CircleRules
        (1..100).map { r.classOf(20000, it, 100) }.let { classes ->
            classes.count { it == r.RAINBOW } shouldBe 10
            classes.count { it == r.GOLD } shouldBe 10
            classes.take(10).all { it == r.RAINBOW } shouldBe true
        }
    }

    "settling ranks circles by points and leaves circles without points unranked" {
        val out = Mai2CircleRules.settle(listOf(1L to 500, 2L to 12000, 3L to 0, 4L to 12000, 5L to 3000))
        out.map { it.circleId } shouldBe listOf(2L, 4L, 5L, 1L, 3L)
        out.map { it.rank } shouldBe listOf(1, 2, 3, 4, 0)
        out.map { it.circleClass } shouldBe listOf(Mai2CircleRules.RAINBOW, Mai2CircleRules.BRONZE, Mai2CircleRules.GREEN, Mai2CircleRules.WHITE, Mai2CircleRules.WHITE)
    }

    "map bonus grows with the circle" {
        listOf(1, 2, 3, 4, 6, 7, 9, 10, 30).map(Mai2CircleRules::mapBonusId) shouldBe listOf(0, 1, 1, 2, 2, 3, 3, 4, 4)
    }

    "the turn of the month settles the circles and starts everyone from zero" {
        val w = CircleWorld()
        val strong = w.circle("A", 1).also { w.member(it, 1, 8000); w.member(it, 2, 4500) }
        val weak = w.circle("B", 3, "2026-02-01T00:00:00").also { w.member(it, 3, 2500) }
        val idle = w.circle("C", 4, "2026-03-01T00:00:00").also { w.member(it, 4, 0) }

        w.season.ensureSettled()

        w.results.single { it.circleId == strong.id }.let { it.aggrDate shouldBe NOV; it.totalPoint shouldBe 12500; it.circleRank shouldBe 1; it.circleClass shouldBe Mai2CircleRules.RAINBOW }
        w.results.single { it.circleId == weak.id }.let { it.circleRank shouldBe 2; it.circleClass shouldBe Mai2CircleRules.GREEN }
        w.results.single { it.circleId == idle.id }.let { it.circleRank shouldBe 0; it.circleClass shouldBe Mai2CircleRules.WHITE }
        strong.circleClass shouldBe Mai2CircleRules.RAINBOW
        weak.circleClass shouldBe Mai2CircleRules.GREEN
        w.members.map { it.point } shouldBe listOf(0, 0, 0, 0)
        w.members.map { it.pointMonth }.toSet() shouldBe setOf(DEC)
        w.members.map { it.lastPoint } shouldBe listOf(8000, 4500, 2500, 0)
        // Nothing is settled twice.
        w.season.ensureSettled()
        w.results.size shouldBe 3
    }

    "months a server slept through are settled one after the other" {
        val w = CircleWorld(today = "2027-02-10T10:00:00")
        val c = w.circle("A", 1).also { w.member(it, 1, 5000, "2026-12-01 00:00:00") }
        w.season.ensureSettled()
        w.results.map { it.aggrDate } shouldBe listOf("2026-12-01 00:00:00", "2027-01-01 00:00:00")
        w.results.map { it.circleClass } shouldBe listOf(Mai2CircleRules.YELLOW, Mai2CircleRules.WHITE)
        c.circleClass shouldBe Mai2CircleRules.WHITE
        w.members.single().pointMonth shouldBe "2027-02-01 00:00:00"
    }

    "the cabinet is told last month's result once, with the circle's own rank and total" {
        val w = CircleWorld()
        val c = w.circle("A", 1).also { w.member(it, 1, 8000); w.member(it, 2, 4500) }
        w.circle("B", 3, "2026-02-01T00:00:00").also { w.member(it, 3, 2500) }
        w.season.ensureSettled()
        val newcomer = w.member(c, 9, 0, DEC)

        val ranking = w.service.gameUserCirclePointRanking(1)
        ranking["aggrDate"] shouldBe NOV
        ranking["lastMonthCircleRank"] shouldBe 1
        ranking["lastMonthPoint"] shouldBe 12500
        // Somebody who joined after the month was settled has nothing to look back on.
        w.service.gameUserCirclePointRanking(newcomer.aimeExtId)["aggrDate"] shouldBe ""

        @Suppress("UNCHECKED_CAST")
        fun entries(ext: Long) = (w.service.gameUserCirclePointData(ext)["userCirclePointDataList"] as List<Map<String, Any?>>)
        entries(1).map { it["aggrDate"] } shouldBe listOf(DEC, NOV)
        entries(1).map { it["rewardGet"] } shouldBe listOf(false, false)
        w.service.gameUserCirclePointData(1)["aggrDate"] shouldBe DEC

        w.service.applyUpload(1, listOf(
            Mai2CirclePointUpload().apply { circleId = c.id; aggrDate = DEC; point = 70 },
            Mai2CirclePointUpload().apply { circleId = c.id; aggrDate = NOV; point = 8000; rewardGet = true },
        ), null, null)
        entries(1).map { it["rewardGet"] } shouldBe listOf(false, true)
        entries(1).map { it["point"] } shouldBe listOf(70, 8000)
    }

    "uploaded points count for the running month only" {
        val w = CircleWorld()
        val c = w.circle("A", 1)
        val m = w.member(c, 1, 0, DEC)
        fun upload(date: String?, point: Int?, circle: Long = c.id) =
            w.service.applyUpload(1, listOf(Mai2CirclePointUpload().apply { circleId = circle; aggrDate = date; this.point = point }), null, null)
        upload(DEC, 123); m.point shouldBe 123
        upload(NOV, 999); m.point shouldBe 123
        upload(DEC, 999, circle = 99); m.point shouldBe 123
        upload(DEC, null); m.point shouldBe 123
        upload(DEC, -5); m.point shouldBe 123
        upload(null, 140); m.point shouldBe 140
        // An old save that is sent again cannot take points away.
        upload(DEC, 100); m.point shouldBe 140
    }

    "the map bonus date only moves forward" {
        val w = CircleWorld()
        val c = w.circle("A", 1)
        val m = w.member(c, 1, 0, DEC)
        fun upload(date: String) = w.service.applyUpload(1, null, Mai2CircleDataUpload().apply { lastMapBonusDate = date }, null)
        upload("2026-12-02 10:00:00"); m.lastMapBonusDate shouldBe "2026-12-02 10:00:00"
        upload("2026-12-01 10:00:00"); m.lastMapBonusDate shouldBe "2026-12-02 10:00:00"
        w.service.gameUserCircleData(1)["lastMapBonusDate"] shouldBe "2026-12-02 10:00:00"
    }

    "the cabinet's own date format fits and is kept" {
        val w = CircleWorld()
        val c = w.circle("A", 1)
        val m = w.member(c, 1, 0, DEC)
        fun upload(date: String) = w.service.applyUpload(1, null, Mai2CircleDataUpload().apply { lastMapBonusDate = date }, null)
        upload("2026-12-04 07:00:00.0")
        m.lastMapBonusDate shouldBe "2026-12-04 07:00:00.0"
        m.lastMapBonusDate.length shouldBe 21
        upload("2026-12-05 07:00:00.0")
        m.lastMapBonusDate shouldBe "2026-12-05 07:00:00.0"
        // Anything that is not a date is ignored, however long.
        upload("x".repeat(500)); m.lastMapBonusDate shouldBe "2026-12-05 07:00:00.0"
        upload("2027-01-01 00:00:00" + "9".repeat(100)); m.lastMapBonusDate shouldBe "2026-12-05 07:00:00.0"
        upload("2027-01-01 00:00:00"); m.lastMapBonusDate shouldBe "2027-01-01 00:00:00"
    }

    "a circle without members who played anything gets no challenge" {
        val w = CircleWorld()
        val c = w.circle("A", 1); w.member(c, 1, 0, DEC)
        w.service.gameUserCircleChallenge(1)["circleCircleChallenge"] shouldBe null
        w.challengeRows.size shouldBe 0
    }

    "the circle challenge is a song the members proposed, else one they played" {
        val w = CircleWorld()
        val c = w.circle("A", 1); w.member(c, 1, 0, DEC); w.member(c, 2, 0, DEC)
        w.played = mapOf(1L to listOf(11, 12), 2L to listOf(12, 13))
        val first = w.service.gameUserCircleChallenge(1)
        @Suppress("UNCHECKED_CAST") val circleChallenge = first["circleCircleChallenge"] as Map<String, Any?>
        listOf(11, 12, 13).contains(circleChallenge["musicId"] as Int) shouldBe true
        circleChallenge["updateDate"] shouldBe "2026-12-02 00:00:00"
        circleChallenge["rewardStatus"] shouldBe false
        first["achievement"] shouldBe 0
        // Asking again does not change the song.
        @Suppress("UNCHECKED_CAST") val again = w.service.gameUserCircleChallenge(2)["circleCircleChallenge"] as Map<String, Any?>
        again["musicId"] shouldBe circleChallenge["musicId"]

        // After the challenge ran out, a proposed song wins over the played ones.
        w.members[1].challengeCandidate = 77
        w.setToday(local = "2026-12-16T09:00:00")
        @Suppress("UNCHECKED_CAST") val next = w.service.gameUserCircleChallenge(1)["circleCircleChallenge"] as Map<String, Any?>
        next["musicId"] shouldBe 77
        next["updateDate"] shouldBe "2026-12-16 00:00:00"
    }

    "the challenge is done when the members reach 1000% together, and the reward is theirs once" {
        val w = CircleWorld()
        val c = w.circle("A", 1); val a = w.member(c, 1, 0, DEC); val b = w.member(c, 2, 0, DEC)
        w.played = mapOf(1L to listOf(11))
        w.service.gameUserCircleChallenge(1)
        val date = "2026-12-02 00:00:00"
        fun upload(ext: Long, achievement: Int, rewardGet: Boolean = false) = w.service.applyUpload(ext, null, null, listOf(
            Mai2CircleChallengeUpload().apply { circleId = c.id; updateDate = date; this.achievement = achievement; musicId = 21; this.rewardGet = rewardGet }))

        upload(1, 6_000_000)
        w.challengeRows.single().rewardStatus shouldBe false
        w.service.gameUserCircleChallenge(2)["achievement"] shouldBe 6_000_000
        upload(2, 4_000_000)
        w.challengeRows.single().rewardStatus shouldBe true
        w.service.gameUserCircleChallenge(2)["achievement"] shouldBe 10_000_000
        a.challengeCandidate shouldBe 21

        // The cabinet says player 1 has taken the reward; a stale upload cannot take it back or lower the share.
        upload(1, 6_000_000, rewardGet = true)
        upload(1, 100, rewardGet = false)
        a.challengeRewardGet shouldBe true
        a.challengeAchievement shouldBe 6_000_000
        @Suppress("UNCHECKED_CAST") val mine = w.service.gameUserCircleChallenge(1)["userCircleChallenge"] as Map<String, Any?>
        mine["rewardGet"] shouldBe true
        @Suppress("UNCHECKED_CAST") val theirs = w.service.gameUserCircleChallenge(2)["userCircleChallenge"] as Map<String, Any?>
        theirs["rewardGet"] shouldBe false
        b.challengeAchievement shouldBe 4_000_000

        // An upload for an old challenge is ignored.
        w.service.applyUpload(2, null, null, listOf(Mai2CircleChallengeUpload().apply { circleId = c.id; updateDate = "2026-11-01 00:00:00"; achievement = 9_000_000 }))
        b.challengeAchievement shouldBe 4_000_000
    }

    "members asking at the same moment get one and the same challenge" {
        val w = CircleWorld()
        val c = w.circle("A", 1); (1L..8L).forEach { w.member(c, it, 0, DEC) }
        val music = w.repos.userMusicDetail
        // Slow enough that every request arrives while the first one is still choosing a song.
        doAnswer { Thread.sleep(200); (1..50).toList() }.`when`(music).playedMusicIds(anyCollection())
        w.season.ensureSettled()
        val start = java.util.concurrent.CountDownLatch(1)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(8)
        val songs = (1L..8L).map { id -> pool.submit<Any?> {
            start.await()
            (w.service.gameUserCircleChallenge(id)["circleCircleChallenge"] as Map<*, *>)["musicId"]
        } }
        start.countDown()
        songs.map { it.get() }.toSet().size shouldBe 1
        pool.shutdown()
        w.challengeRows.size shouldBe 1
        verify(music, times(1)).playedMusicIds(anyCollection())
    }

    "a new challenge starts everyone from zero" {
        val w = CircleWorld()
        val c = w.circle("A", 1); val a = w.member(c, 1, 0, DEC)
        w.played = mapOf(1L to listOf(11, 12))
        w.service.gameUserCircleChallenge(1)
        w.service.applyUpload(1, null, null, listOf(Mai2CircleChallengeUpload().apply { circleId = c.id; updateDate = "2026-12-02 00:00:00"; achievement = 5_000_000; rewardGet = true }))
        a.challengeAchievement shouldBe 5_000_000

        w.setToday(local = "2026-12-20T09:00:00")
        val view = w.service.gameUserCircleChallenge(1)
        view["achievement"] shouldBe 0
        @Suppress("UNCHECKED_CAST") val mine = view["userCircleChallenge"] as Map<String, Any?>
        mine["achievement"] shouldBe 0
        mine["rewardGet"] shouldBe false
        @Suppress("UNCHECKED_CAST") (view["circleCircleChallenge"] as Map<String, Any?>)["rewardStatus"] shouldBe false
    }

    "the circle data the cabinet reads carries class, ranking and bonus" {
        val w = CircleWorld()
        val c = w.circle("A", 1).also { it.circleClass = Mai2CircleRules.GOLD }
        w.member(c, 1, 300, DEC); w.member(c, 2, 900, DEC)
        val data = w.service.gameUserCircleData(1)
        data["circleClass"] shouldBe Mai2CircleRules.GOLD
        data["mapBonusId"] shouldBe 1
        @Suppress("UNCHECKED_CAST") val ranking = data["circlePointRankingList"] as List<Map<String, Any?>>
        ranking.map { it["userId"] } shouldBe listOf(2L, 1L)
        ranking.map { it["rank"] } shouldBe listOf(1, 2)
        w.service.gameUserCircleData(404)["circleId"] shouldBe 0
    }
})
