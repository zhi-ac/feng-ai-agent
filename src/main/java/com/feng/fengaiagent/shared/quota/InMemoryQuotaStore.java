package com.feng.fengaiagent.shared.quota;

import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 内存配额存储：单机兜底，重启清零。
 */
public class InMemoryQuotaStore implements QuotaStore {

    private record Key(long userId, LocalDate date, Kind kind) {
    }

    private final Map<Key, AtomicInteger> counters = new ConcurrentHashMap<>();

    @Override
    public int incrementAndGet(long userId, LocalDate date, Kind kind) {
        return counters.computeIfAbsent(new Key(userId, date, kind), k -> new AtomicInteger())
                .incrementAndGet();
    }

    @Override
    public int used(long userId, LocalDate date, Kind kind) {
        AtomicInteger counter = counters.get(new Key(userId, date, kind));
        return counter == null ? 0 : counter.get();
    }
}