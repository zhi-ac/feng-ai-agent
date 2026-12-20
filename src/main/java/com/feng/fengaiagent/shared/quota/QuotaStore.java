package com.feng.fengaiagent.shared.quota;

import java.time.LocalDate;

/**
 * 配额用量存储。两个实现：JdbcQuotaStore（PostgreSQL，原子自增，多实例安全）与
 * InMemoryQuotaStore（内存兜底）。与 UserStore 同一个开关（app.auth.store）切换。
 */
public interface QuotaStore {

    /**
     * 用量分类：chat（单轮对话类）/ task（智能体任务类，成本高额度低）
     */
    enum Kind { CHAT, TASK }

    /**
     * 原子地"用量 +1 并返回加完后的值"。判定超额由调用方拿返回值和上限比较，
     * 存储层只保证计数不丢（并发安全）。
     */
    int incrementAndGet(long userId, LocalDate date, Kind kind);

    /**
     * 当前用量（查询剩余次数用，不加计数）
     */
    int used(long userId, LocalDate date, Kind kind);
}