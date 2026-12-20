package com.feng.fengaiagent.shared.mcptoken;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * PostgreSQL 令牌存储。表结构见 schema.sql（mcp_token），启动时幂等建表。
 */
public class JdbcMcpTokenStore implements McpTokenStore {

    private static final RowMapper<McpToken> MAPPER = (rs, i) -> new McpToken(
            rs.getLong("id"), rs.getLong("user_id"), rs.getString("name"),
            rs.getString("token_hash"),
            rs.getTimestamp("created_at").toInstant(),
            rs.getTimestamp("expires_at") == null ? null : rs.getTimestamp("expires_at").toInstant(),
            rs.getTimestamp("revoked_at") == null ? null : rs.getTimestamp("revoked_at").toInstant());

    private static final String COLS = "id, user_id, name, token_hash, created_at, expires_at, revoked_at";

    private final JdbcTemplate jdbc;

    public JdbcMcpTokenStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public McpToken insert(long userId, String name, String tokenHash) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO mcp_token (user_id, name, token_hash) VALUES (?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, userId);
            ps.setString(2, name);
            ps.setString(3, tokenHash);
            return ps;
        }, keyHolder);
        long id = ((Number) keyHolder.getKeys().get("id")).longValue();
        return new McpToken(id, userId, name, tokenHash, Instant.now(), null, null);
    }

    @Override
    public List<McpToken> listByUser(long userId) {
        return jdbc.query("SELECT " + COLS + " FROM mcp_token WHERE user_id = ? ORDER BY id DESC",
                MAPPER, userId);
    }

    @Override
    public long countActiveByUser(long userId) {
        Long n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM mcp_token WHERE user_id = ? AND revoked_at IS NULL "
                        + "AND (expires_at IS NULL OR expires_at > now())",
                Long.class, userId);
        return n == null ? 0 : n;
    }

    @Override
    public Optional<McpToken> findByHash(String tokenHash) {
        return jdbc.query("SELECT " + COLS + " FROM mcp_token WHERE token_hash = ?",
                MAPPER, tokenHash).stream().findFirst();
    }

    @Override
    public boolean revoke(long id, long userId) {
        int rows = jdbc.update(
                "UPDATE mcp_token SET revoked_at = ? WHERE id = ? AND user_id = ? AND revoked_at IS NULL",
                Timestamp.from(Instant.now()), id, userId);
        return rows > 0;
    }
}