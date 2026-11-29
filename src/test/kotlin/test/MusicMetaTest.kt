package test

import icu.samnyan.aqua.net.games.GenericMusicMeta
import icu.samnyan.aqua.net.games.GenericNoteMeta
import icu.samnyan.aqua.net.games.MusicMeta
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class MusicMetaTest : StringSpec({
    fun songs(n: Int) = (1..n).associateWith { GenericMusicMeta("s$it", "Ver1.70.00", listOf(GenericNoteMeta(1.0))) }

    "parses the all-music.json format with extra fields" {
        val m = MusicMeta.parse("""{"8":{"name":"True Love Song","ver":"Ver1.00.00","composer":"x","genre":"g","notes":[{"lv":5},{"lv":7.9}]}}""")
        m.keys shouldBe setOf(8)
        m[8]!!.notes.size shouldBe 2
    }

    "an empty or much smaller download is rejected" {
        MusicMeta.acceptable(songs(100), emptyMap()) shouldBe false
        MusicMeta.acceptable(songs(100), songs(40)) shouldBe false
    }

    "a same-sized or bigger download is accepted, and anything when nothing is loaded" {
        MusicMeta.acceptable(songs(100), songs(100)) shouldBe true
        MusicMeta.acceptable(songs(100), songs(101)) shouldBe true
        MusicMeta.acceptable(emptyMap(), songs(1)) shouldBe true
    }
})
