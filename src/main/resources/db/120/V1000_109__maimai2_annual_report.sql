-- MikuNet annual report: one row per account and report year, for view statistics and share links.
CREATE TABLE maimai2_annual_report
(
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    au_id            BIGINT       NOT NULL,
    year             INT          NOT NULL,
    view_count       INT          NOT NULL DEFAULT 0,
    share_view_count INT          NOT NULL DEFAULT 0,
    share_code       VARCHAR(32)  NULL,
    message          VARCHAR(100) NOT NULL DEFAULT '',
    first_viewed_at  DATETIME     NULL,
    last_viewed_at   DATETIME     NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_maimai2_annual_user_year (au_id, year),
    UNIQUE KEY uk_maimai2_annual_share (share_code),
    CONSTRAINT fk_maimai2_annual_user FOREIGN KEY (au_id)
        REFERENCES aqua_net_user (au_id) ON DELETE CASCADE ON UPDATE CASCADE
);
