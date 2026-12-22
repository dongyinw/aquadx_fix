package test

import icu.samnyan.aqua.net.games.GenericMusicMeta
import icu.samnyan.aqua.net.games.GenericNoteMeta
import icu.samnyan.aqua.sega.maimai2.Mai2RateRecommend
import icu.samnyan.aqua.sega.maimai2.Mai2RateRecommend.Score
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

private fun song(ver: String, vararg lv: Double) = GenericMusicMeta("S", ver, lv.map { GenericNoteMeta(it) })

class Mai2RateRecommendTest : StringSpec({
    "ratings are those of the game" {
        Mai2RateRecommend.rating(14.0, 1005000) shouldBe 315
        Mai2RateRecommend.rating(14.0, 1010000) shouldBe 315
        Mai2RateRecommend.rating(13.7, 1000000) shouldBe 295
        Mai2RateRecommend.rating(13.7, 0) shouldBe 0
    }

    "the stored lists are read, broken entries skipped" {
        Mai2RateRecommend.parseList("8:3:26500:1001234,x,9:3") shouldBe listOf(Score(8, 3, 1001234))
        Mai2RateRecommend.parseList(null) shouldBe emptyList()
        Mai2RateRecommend.parseList("") shouldBe emptyList()
    }

    "recommended is what raises the rating and is within reach" {
        val old = "Ver1.65.00"; val new = "Ver1.70.00"
        val music = mapOf(
            1 to song(old, 5.0, 13.0), 2 to song(old, 5.0, 13.0), 3 to song(old, 5.0, 13.0), // played, 100.5%
            4 to song(old, 13.0, 12.9),  // two charts of one song
            5 to song(old, 14.5),        // too hard
            6 to song(old, 14.5),        // too hard, but almost there
            7 to song(new, 12.0),
            8 to song("Ver1.75.00", 12.0), // not on this cabinet yet
            9 to song(old, 0.0),         // no level known
            100001 to song(old, 13.0),   // utage
            10 to song(new, 1.0),
        )
        val scores = listOf(Score(1, 1, 1005000), Score(2, 1, 1006000), Score(3, 1, 1005000), Score(6, 0, 967000), Score(10, 0, 1005000))
        val picks = Mai2RateRecommend.pick(music, scores, scores.filter { it.musicId < 7 }, scores.filter { it.musicId == 10 })
        picks.none { it.musicId in setOf(5, 8, 9, 100001) } shouldBe true
        picks.map { it.musicId }.let { it.distinct() shouldBe it }
        picks.single { it.musicId == 6 }.averageAchievement shouldBe 970000
        picks.single { it.musicId == 4 }.level shouldBe 0
        picks.any { it.musicId == 7 } shouldBe true
        picks.all { p -> (scores.find { it.musicId == p.musicId && it.level == p.level }?.achievement ?: 0) < p.averageAchievement } shouldBe true
    }

    "with full lists only better results count, and never more than 30" {
        val music = (1..200).associateWith { song("Ver1.65.00", if (it <= 35) 13.0 else if (it <= 100) 12.0 else 13.0) } + (300 to song("Ver1.70.00", 1.0))
        val best = (1..35).map { Score(it, 0, 1005000) }
        // 13.0 gives 292 at 100.5%, no more than what is there already.
        Mai2RateRecommend.pick(music, best, best, listOf(Score(300, 0, 1005000))) shouldBe emptyList()
        val weaker = best.map { it.copy(achievement = if (it.musicId > 30) 970000 else 1005000) }
        Mai2RateRecommend.pick(music, weaker, weaker, listOf(Score(300, 0, 1005000))).size shouldBe 30
    }

    "songs of the current version leave room for older ones" {
        val music = (1..100).associateWith { song("Ver1.65.00", 12.0) } + (201..300).associateWith { song("Ver1.70.00", 13.0) }
        val scores = (201..203).map { Score(it, 0, 1005000) }
        Mai2RateRecommend.pick(music, scores, emptyList(), scores).count { it.musicId > 200 } shouldBe 15
    }

    "somebody who has played nothing gets nothing" {
        Mai2RateRecommend.pick(mapOf(1 to song("Ver1.65.00", 5.0)), emptyList(), emptyList(), emptyList()) shouldBe emptyList()
        Mai2RateRecommend.pick(emptyMap(), emptyList(), emptyList(), emptyList()) shouldBe emptyList()
    }
})
