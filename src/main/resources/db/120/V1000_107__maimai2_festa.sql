-- maimai DX Festa: circles join one of three sides and earn festa points by playing.
-- A festa is managed by admins; its event ids and side ids come from the cabinet's festa data.
CREATE TABLE mai2_festa (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(64) NOT NULL DEFAULT '',
    open_event_id INT NOT NULL,
    result_event_id INT NOT NULL,
    side_ids VARCHAR(64) NOT NULL,
    start_date DATETIME NOT NULL,
    end_date DATETIME NOT NULL,
    result_end_date DATETIME NOT NULL,
    rally_period BOOLEAN NOT NULL DEFAULT FALSE,
    circle_join_not_allowed BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (id),
    UNIQUE KEY uk_mai2_festa_open_event (open_event_id),
    UNIQUE KEY uk_mai2_festa_result_event (result_event_id)
);

-- The side each circle fights for in a festa, and the points the circle earned there.
CREATE TABLE mai2_festa_circle (
    id BIGINT NOT NULL AUTO_INCREMENT,
    festa_id BIGINT NOT NULL,
    circle_id BIGINT NOT NULL,
    festa_side_id INT NOT NULL,
    circle_name VARCHAR(32) NOT NULL DEFAULT '',
    point BIGINT NOT NULL DEFAULT 0,
    record_date VARCHAR(19) NOT NULL DEFAULT '',
    PRIMARY KEY (id),
    UNIQUE KEY uk_mai2_festa_circle (festa_id, circle_id),
    CONSTRAINT fk_mai2_festa_circle_festa FOREIGN KEY (festa_id) REFERENCES mai2_festa (id) ON DELETE CASCADE
);

-- A player's points and reward flags in a festa.
CREATE TABLE mai2_festa_user (
    id BIGINT NOT NULL AUTO_INCREMENT,
    festa_id BIGINT NOT NULL,
    aime_ext_id BIGINT NOT NULL,
    circle_id BIGINT NOT NULL,
    festa_side_id INT NOT NULL,
    point BIGINT NOT NULL DEFAULT 0,
    daily_bonus_date VARCHAR(10) NOT NULL DEFAULT '',
    participation_reward_get BOOLEAN NOT NULL DEFAULT FALSE,
    received_reward_border INT NOT NULL DEFAULT 0,
    result_received_reward_border INT NOT NULL DEFAULT 0,
    result_reward_get BOOLEAN NOT NULL DEFAULT FALSE,
    last_play_count INT NOT NULL DEFAULT 0,
    updated_at DATETIME NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_mai2_festa_user (festa_id, aime_ext_id),
    CONSTRAINT fk_mai2_festa_user_festa FOREIGN KEY (festa_id) REFERENCES mai2_festa (id) ON DELETE CASCADE
);

-- Points each side earned at each place (arcade), for the side ranking a cabinet shows.
CREATE TABLE mai2_festa_place (
    id BIGINT NOT NULL AUTO_INCREMENT,
    festa_id BIGINT NOT NULL,
    place_id INT NOT NULL,
    festa_side_id INT NOT NULL,
    point BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_mai2_festa_place (festa_id, place_id, festa_side_id),
    CONSTRAINT fk_mai2_festa_place_festa FOREIGN KEY (festa_id) REFERENCES mai2_festa (id) ON DELETE CASCADE
);
