package com.feng.fengaiagent.shared.auth;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Optional;

/**
 * PostgreSQL 用户存储。表结构见 schema.sql，启动时幂等建表。
 */
public class JdbcUserStore implements UserStore {

    private static final RowMapper<UserAccount> MAPPER = (rs, i) -> new UserAccount(
            rs.getLong("id"), rs.getString("username"),
            rs.getString("password_hash"), rs.getString("tier"));

    private final JdbcTemplate jdbc;

    public JdbcUserStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UserAccount> findByUsername(String username) {
        List<UserAccount> list = jdbc.query(
                "SELECT id, username, password_hash, tier FROM user_account WHERE username = ?",
                MAPPER, username);
        return list.stream().findFirst();
    }

    @Override
    public Optional<UserAccount> findById(long id) {
        List<UserAccount> list = jdbc.query(
                "SELECT id, username, password_hash, tier FROM user_account WHERE id = ?",
                MAPPER, id);
        return list.stream().findFirst();
    }

    @Override
    public UserAccount create(String username, String passwordHash) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        try {
            jdbc.update(connection -> {
                PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO user_account (username, password_hash) VALUES (?, ?)",
                        Statement.RETURN_GENERATED_KEYS);
                ps.setString(1, username);
                ps.setString(2, passwordHash);
                return ps;
            }, keyHolder);
        } catch (DuplicateKeyException e) {
            // 并发注册撞唯一约束，与先查后插的判定走同一出口
            throw new UsernameTakenException(username);
        }
        long id = ((Number) keyHolder.getKeys().get("id")).longValue();
        return new UserAccount(id, username, passwordHash, UserAccount.TIER_FREE);
    }
}