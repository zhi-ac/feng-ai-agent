-- 认证与配额的地基表（docs/production/design.md §6）。
-- spring.sql.init.mode=always 每次启动执行，IF NOT EXISTS 幂等。
CREATE TABLE IF NOT EXISTS user_account (
    id            BIGSERIAL PRIMARY KEY,
    username      VARCHAR(32) UNIQUE NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    tier          VARCHAR(10) NOT NULL DEFAULT 'free',
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 公开演示账号（登录页"一键体验"入口）：demo / 88888888，tier=paid。
-- 供面试官/访客免注册体验，额度走 paid 档；账号本身就是公开的，哈希入库不算泄密。
-- ON CONFLICT DO NOTHING 幂等：已存在则不动，避免每次启动重置密码/等级。
INSERT INTO user_account (username, password_hash, tier)
VALUES ('demo', '$2a$10$YXTmWlFMnEsl8LZ/xuS1GO2JHR3M8zBGfzxle5YmNoTIfSydCQ8l.', 'paid')
ON CONFLICT (username) DO NOTHING;

CREATE TABLE IF NOT EXISTS quota_usage (
    user_id    BIGINT NOT NULL,
    usage_date DATE   NOT NULL,
    kind       VARCHAR(16) NOT NULL,
    used       INT    NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, usage_date, kind)
);

-- MCP 接入令牌（docs/mcp-gateway/token-auth-design.md §2.1）。
-- 只存 SHA-256 哈希不存明文；吊销/过期为软状态，保留审计。
CREATE TABLE IF NOT EXISTS mcp_token (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT NOT NULL,
    name        VARCHAR(32) NOT NULL DEFAULT 'default',
    token_hash  CHAR(64) UNIQUE NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at  TIMESTAMPTZ,
    revoked_at  TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_mcp_token_user ON mcp_token(user_id);

-- 技术动向的简报/周报文档（docs/techtrend/design.md §16）。
-- 整份 JSON 存 JSONB：生成一次整份读取，无按字段查询需求，时间字符串原样保留。
-- kind: digest（日报，doc_key=日期）/ weekly（周报，doc_key=ISO 周号）。
CREATE TABLE IF NOT EXISTS tech_trend_document (
    kind       VARCHAR(16) NOT NULL,
    doc_key    VARCHAR(16) NOT NULL,
    content    JSONB       NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (kind, doc_key)
);