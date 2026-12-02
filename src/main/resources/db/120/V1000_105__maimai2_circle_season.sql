-- Monthly circle points, circle class (rank), circle challenge and circle map bonus.
-- Month keys look like '2026-12-01 00:00:00' (the cabinet parses them as a date and compares them as text).

ALTER TABLE mai2_circle_member
    ADD COLUMN point_month VARCHAR(19) NOT NULL DEFAULT '',
    ADD COLUMN last_point INT NOT NULL DEFAULT 0,
    ADD COLUMN last_point_month VARCHAR(19) NOT NULL DEFAULT '',
    ADD COLUMN reward_month VARCHAR(19) NOT NULL DEFAULT '',
    ADD COLUMN last_map_bonus_date VARCHAR(19) NOT NULL DEFAULT '',
    ADD COLUMN challenge_date VARCHAR(19) NOT NULL DEFAULT '',
    ADD COLUMN challenge_achievement INT NOT NULL DEFAULT 0,
    ADD COLUMN challenge_reward_get BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN challenge_candidate INT NOT NULL DEFAULT 0;

-- What every circle scored in a finished month: its total, its rank among the circles and the class it earned.
CREATE TABLE mai2_circle_result (
    id BIGINT NOT NULL AUTO_INCREMENT,
    circle_id BIGINT NOT NULL,
    aggr_date VARCHAR(19) NOT NULL,
    total_point INT NOT NULL,
    circle_rank INT NOT NULL,
    circle_class INT NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_mai2_circle_result (circle_id, aggr_date),
    KEY idx_mai2_circle_result_month (aggr_date, circle_rank),
    CONSTRAINT fk_mai2_circle_result_circle
        FOREIGN KEY (circle_id) REFERENCES mai2_circle (id) ON DELETE CASCADE
);

-- The song a circle is currently challenged to play together.
CREATE TABLE mai2_circle_challenge (
    id BIGINT NOT NULL AUTO_INCREMENT,
    circle_id BIGINT NOT NULL,
    update_date VARCHAR(19) NOT NULL,
    music_id INT NOT NULL,
    reward_status BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (id),
    UNIQUE KEY uk_mai2_circle_challenge_circle (circle_id),
    CONSTRAINT fk_mai2_circle_challenge_circle
        FOREIGN KEY (circle_id) REFERENCES mai2_circle (id) ON DELETE CASCADE
);
