-- Indexes for the maimai DX queries that read many players' rows at once.

-- National clear rates: every best score of a level, grouped by song, answered from the index alone.
CREATE INDEX idx_maimai2_user_music_detail_stats
    ON maimai2_user_music_detail (level, music_id, play_count, achievement, combo_status);

-- Paging through a rival's scores in song order.
CREATE INDEX idx_maimai2_user_music_detail_rival
    ON maimai2_user_music_detail (user_id, level, music_id);

-- Friend season rank. Replaces the shorter index on (season_id, point).
CREATE INDEX idx_maimai2_user_friend_season_ranking_rank
    ON maimai2_user_friend_season_ranking (season_id, point, record_date, id);
DROP INDEX idx_maimai2_user_friend_season_ranking_season ON maimai2_user_friend_season_ranking;

-- The newest ghosts for friend battle.
CREATE INDEX idx_maimai2_user_ghost_newest
    ON maimai2_user_ghost (play_datetime, id, user_id);
