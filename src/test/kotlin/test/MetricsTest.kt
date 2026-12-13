package test

import icu.samnyan.aqua.spring.Metrics
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs

class MetricsTest : StringSpec({
    "the same metric is created once and kept, other labels get their own" {
        fun cached() = Metrics::class.java.getDeclaredField("cache").let { it.isAccessible = true; (it.get(Metrics) as Map<*, *>).size }
        val before = cached()
        val first = Metrics.counter("metrics_test", "api" to "A")
        repeat(100) { Metrics.counter("metrics_test", "api" to "A") shouldBeSameInstanceAs first }
        repeat(100) { Metrics.timer("metrics_test_time", "api" to "A") }
        Metrics.counter("metrics_test", "api" to "B")
        cached() - before shouldBe 3
    }
})
