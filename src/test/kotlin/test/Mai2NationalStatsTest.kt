package test

import icu.samnyan.aqua.sega.maimai2.Mai2NationalStats
import icu.samnyan.aqua.sega.maimai2.Mai2NationalCache
import icu.samnyan.aqua.sega.maimai2.model.Mai2ChartStat
import icu.samnyan.aqua.sega.maimai2.model.Mai2NationalData
import icu.samnyan.aqua.sega.maimai2.model.Mai2NationalDataDetail
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

private fun detail(lv: Int) = Mai2NationalDataDetail().apply {
    level = lv; clearRateAp = 500_000; clearRateS = 800_000; clearRateSs = 800_000; clearRateSss = 800_000; clearRateSssPlus = 800_000
}

private fun snap(id: Long, vararg d: Mai2NationalDataDetail) =
    Mai2NationalData().apply { musicId = id; nationalDataDetailList = d.toList() }

@Suppress("UNCHECKED_CAST")
private fun Map<String, Any>.details() = this["nationalDataDetailList"] as List<Map<String, Any>>

class Mai2NationalStatsTest : StringSpec({
    val snapshot = listOf(snap(8, detail(2), detail(3)))
    val levels = Mai2NationalStats.DEFAULT_LEVELS

    "a chart nobody played is 0% on every rate, whatever the snapshot says" {
        val d = Mai2NationalStats.build(snapshot, emptyMap(), emptyList(), levels).single().details().first { it["level"] == 3 }
        listOf("clearRateAp", "clearRateS", "clearRateSs", "clearRateSss", "clearRateSssPlus").map { d[it] } shouldBe List(5) { 0 }
    }

    "one player who reached a rank makes it 100%, one who did not makes it 0%" {
        val bests = listOf(
            Mai2ChartStat(8, 3, total = 1, ap = 1, s = 1, ss = 1, sss = 1, sssPlus = 1),
            Mai2ChartStat(8, 2, total = 1, ap = 0, s = 0, ss = 0, sss = 0, sssPlus = 0)
        )
        val out = Mai2NationalStats.build(snapshot, emptyMap(), bests, levels).single().details()
        val master = out.first { it["level"] == 3 }
        master["clearRateSssPlus"] shouldBe 1_000_000
        master["clearRateAp"] shouldBe 1_000_000
        val expert = out.first { it["level"] == 2 }
        expert["clearRateS"] shouldBe 0
        expert["clearRateAp"] shouldBe 0
    }

    "rates are the share of players, thresholds are cumulative" {
        val bests = listOf(Mai2ChartStat(8, 3, total = 4, ap = 1, s = 2, ss = 2, sss = 1, sssPlus = 1))
        val d = Mai2NationalStats.build(snapshot, emptyMap(), bests, levels).single().details().first { it["level"] == 3 }
        d["clearRateAp"] shouldBe 250_000
        d["clearRateS"] shouldBe 500_000
        d["clearRateSs"] shouldBe 500_000
        d["clearRateSss"] shouldBe 250_000
        d["clearRateSssPlus"] shouldBe 250_000
    }

    "new songs from the metadata get entries" {
        val out = Mai2NationalStats.build(snapshot, mapOf(8 to 4, 12058 to 4), emptyList(), levels)
        out.first { it["musicId"] == 12058L }.details().map { it["level"] } shouldBe listOf(2, 3)
    }

    "charts missing from the snapshot are filled in for known songs" {
        val out = Mai2NationalStats.build(listOf(snap(8, detail(3))), mapOf(8 to 4), emptyList(), levels)
        out.single().details().map { it["level"] } shouldBe listOf(2, 3)
    }

    "utage charts and unrequested levels are not returned" {
        val out = Mai2NationalStats.build(snapshot, mapOf(100018 to 1, 8 to 5), emptyList(), setOf(3))
        out.map { it["musicId"] } shouldBe listOf(8L)
        out.single().details().map { it["level"] } shouldBe listOf(3)
    }

    "the answer is kept for five minutes per set of levels" {
        var time = 0L
        var built = 0
        val cache = Mai2NationalCache(now = { time })
        fun get(vararg levels: Int) = cache.get(levels.toSet()) { "${++built}" }
        get(2, 3) shouldBe "1"
        time = 299_999
        get(3, 2) shouldBe "1"
        get(4) shouldBe "2"
        time = 300_000
        get(2, 3) shouldBe "3"
        get(4) shouldBe "2"
    }
})
