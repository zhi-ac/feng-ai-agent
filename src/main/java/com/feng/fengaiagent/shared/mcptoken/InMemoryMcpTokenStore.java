package com.feng.fengaiagent.shared.mcptoken;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 内存令牌存储：app.auth.store=memory 时兜底（重启丢失，仅开发演示），与 InMemoryUserStore 同口径。
 */
public class InMemoryMcpTokenStore implements McpTokenStore {

    private final Map<Long, McpToken> byId = new ConcurrentHashMap<>();
    private final AtomicLong seq = new AtomicLong();

    @Override
    public McpToken insert(long userId, String name, String tokenHash) {
        long id = seq.incrementAndGet();
        McpToken token = new McpToken(id, userId, name, tokenHash, Instant.now(), null, null);
        byId.put(id, token);
        return token;
    }

    @Override
    public List<McpToken> listByUser(long userId) {
        return byId.values().stream()
                .filter(t -> t.userId() == userId)
                .sorted(Comparator.comparingLong(McpToken::id).reversed())
                .toList();
    }

    @Override
    public long countActiveByUser(long userId) {
        return byId.values().stream()
                .filter(t -> t.userId() == userId && t.active())
                .count();
    }

    @Override
    public Optional<McpToken> findByHash(String tokenHash) {
        return byId.values().stream().filter(t -> t.tokenHash().equals(tokenHash)).findFirst();
    }

    @Override
    public boolean revoke(long id, long userId) {
        McpToken t = byId.get(id);
        if (t == null || t.userId() != userId || t.revokedAt() != null) {
            return false;
        }
        byId.put(id, new McpToken(t.id(), t.userId(), t.name(), t.tokenHash(),
                t.createdAt(), t.expiresAt(), Instant.now()));
        return true;
    }
}