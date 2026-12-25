-- Redeem codes for maimai collectables, and the record of everything that was redeemed or granted by an admin.
-- items is a list of kind:id:amount, separated by commas. Times are epoch milliseconds.
CREATE TABLE maimai2_redeem_code
(
    id               BIGINT        NOT NULL AUTO_INCREMENT,
    code             VARCHAR(32)   NOT NULL,
    items            VARCHAR(2000) NOT NULL,
    note             VARCHAR(100)  NOT NULL DEFAULT '',
    max_uses         INT           NOT NULL DEFAULT 1,
    used_count       INT           NOT NULL DEFAULT 0,
    expires_at       BIGINT        NULL,
    enabled          BIT(1)        NOT NULL DEFAULT 1,
    created_at       BIGINT        NOT NULL,
    created_by_au_id BIGINT        NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_maimai2_redeem_code (code)
);

CREATE TABLE maimai2_redeem_log
(
    id          BIGINT        NOT NULL AUTO_INCREMENT,
    au_id       BIGINT        NOT NULL,
    code_id     BIGINT        NULL,
    code        VARCHAR(32)   NULL,
    admin_au_id BIGINT        NULL,
    items       VARCHAR(2000) NOT NULL,
    note        VARCHAR(100)  NOT NULL DEFAULT '',
    created_at  BIGINT        NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_maimai2_redeem_once (code_id, au_id),
    KEY idx_maimai2_redeem_user (au_id, id),
    CONSTRAINT fk_maimai2_redeem_user FOREIGN KEY (au_id)
        REFERENCES aqua_net_user (au_id) ON DELETE CASCADE ON UPDATE CASCADE,
    CONSTRAINT fk_maimai2_redeem_code FOREIGN KEY (code_id)
        REFERENCES maimai2_redeem_code (id) ON DELETE SET NULL
);
