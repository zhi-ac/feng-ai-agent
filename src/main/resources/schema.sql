-- 认证与配额的地基表（docs/production/design.md §6）。
-- spring.sql.init.mode=always 每次启动执行，IF NOT EXISTS 幂等。
CREATE TABLE IF NOT EXISTS user_account (
    id            BIGSERIAL PRIMARY KEY,
    username      VARCHAR(32) UNIQUE NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    tier          VARCHAR(10) NOT NULL DEFAULT 'free',
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS quota_usage (
    user_id    BIGINT NOT NULL,
    usage_date DATE   NOT NULL,
    kind       VARCHAR(16) NOT NULL,
    used       INT    NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, usage_date, kind)
);