package com.feng.fengaiagent.shared.quota;

import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Date;
import java.time.LocalDate;

/**
 * PostgreSQL 配额存储。INSERT ... ON CONFLICT DO UPDATE 一条语句完成原子自增，
 * 并发/多实例下计数不丢。表结构见 schema.sql。
 */
public class JdbcQuotaStore implements QuotaStore {

    private final JdbcTemplate jdbc;

    public JdbcQuotaStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public int incrementAndGet(long userId, LocalDate date, Kind kind) {
        return jdbc.queryForObject("""
                INSERT INTO quota_usage (user_id, usage_date, kind, used)
                VALUES (?, ?, ?, 1)
                ON CONFLICT (user_id, usage_date, kind)
                DO UPDATE SET used = quota_usage.used + 1
                RETURNING used
                """, Integer.class, userId, Date.valueOf(date), kind.name().toLowerCase());
    }

    @Override
    public int used(long userId, LocalDate date, Kind kind) {
        // COALESCE 子查询保证恒返回一行：新用户当天还没有用量记录时按 0 计，
        // 否则 queryForObject 查不到行会抛 EmptyResultDataAccessException（首次登录即触发）
        Integer used = jdbc.queryForObject("""
                SELECT COALESCE(
                    (SELECT used FROM quota_usage WHERE user_id = ? AND usage_date = ? AND kind = ?),
                    0)
                """, Integer.class, userId, Date.valueOf(date), kind.name().toLowerCase());
        return used == null ? 0 : used;
    }
}