package com.feng.fengaiagent.techtrend.store;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.StatementCreatorUtils;

import java.util.List;

/**
 * PostgreSQL 版文档存储：tech_trend_document 表，(kind, doc_key) 联合主键，content 为 JSONB。
 * 表结构见 schema.sql。与 shared 包的 JdbcQuotaStore 等同一套路（JdbcTemplate，无 ORM）。
 * <p>
 * kind 区分日报（digest）和周报（weekly），两类文档共用一张表；
 * doc_key 存日期（2026-12-20）或 ISO 周号（2026-W51）字符串，与文件时代的文件名同形。
 */
public class JdbcDocumentStore implements DocumentStore {

    private final JdbcTemplate jdbc;

    private final String kind;

    public JdbcDocumentStore(JdbcTemplate jdbc, String kind) {
        this.jdbc = jdbc;
        this.kind = kind;
    }

    @Override
    public String load(String key) {
        List<String> rows = jdbc.queryForList(
                "SELECT content::text FROM tech_trend_document WHERE kind = ? AND doc_key = ?",
                String.class, kind, key);
        return rows.isEmpty() ? null : rows.get(0);
    }

    @Override
    public void save(String key, String json) {
        // 单条 UPSERT 天然原子：失败（JSON 非法、连接断）不会动旧行，对应"失败不写缓存"。
        // 用 SQL 侧 ::jsonb 转换而不是驱动的 PGobject，避免把 runtime 依赖提上编译类路径
        jdbc.update(con -> {
            var ps = con.prepareStatement("""
                    INSERT INTO tech_trend_document (kind, doc_key, content)
                    VALUES (?, ?, ?::jsonb)
                    ON CONFLICT (kind, doc_key)
                    DO UPDATE SET content = EXCLUDED.content, updated_at = now()
                    """);
            StatementCreatorUtils.setParameterValue(ps, 1, java.sql.Types.VARCHAR, kind);
            StatementCreatorUtils.setParameterValue(ps, 2, java.sql.Types.VARCHAR, key);
            StatementCreatorUtils.setParameterValue(ps, 3, java.sql.Types.OTHER, json);
            return ps;
        });
    }

    @Override
    public List<String> keys() {
        return jdbc.queryForList(
                "SELECT doc_key FROM tech_trend_document WHERE kind = ? ORDER BY doc_key DESC",
                String.class, kind);
    }
}
