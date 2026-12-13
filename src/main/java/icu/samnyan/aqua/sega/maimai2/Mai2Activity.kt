package icu.samnyan.aqua.sega.maimai2

import icu.samnyan.aqua.sega.maimai2.model.userdata.Mai2UserAct

/** The activity lists of a player, with the same limits the cabinet uses (UserActivity in the client). */
object Mai2Activity {
    const val KIND_PLAY = 1
    const val KIND_MUSIC = 2
    private const val PLAY_MAX = 15
    private const val MUSIC_MAX = 10
    /** DxRate, RankUp and ClassUp: the cabinet keeps only the newest entry of each. */
    private val SINGLE_ENTRY = setOf(60, 130, 140)

    /**
     * The newest entries of one [kind], oldest first. Older server versions stored the whole list again after
     * every credit, so copies have to be dropped here.
     */
    fun recent(rows: List<Mai2UserAct>, kind: Int): List<Mai2UserAct> {
        val newestFirst = rows.filter { it.kind == kind }.sortedByDescending { it.sortNumber }
        val unique = if (kind == KIND_MUSIC) newestFirst.distinctBy { it.activityId } else newestFirst.distinctBy {
            if (it.activityId in SINGLE_ENTRY) it.activityId
            else listOf(it.activityId, it.sortNumber, it.param1, it.param2, it.param3, it.param4)
        }
        return unique.take(if (kind == KIND_MUSIC) MUSIC_MAX else PLAY_MAX).reversed()
    }
}
