package com.feng.fengaiagent.shared.auth;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 内存用户存储：数据库不可用时的兜底，重启丢账号，只适合开发/单机演示。
 */
public class InMemoryUserStore implements UserStore {

    private final Map<String, UserAccount> byName = new ConcurrentHashMap<>();
    private final Map<Long, UserAccount> byId = new ConcurrentHashMap<>();
    private final AtomicLong idSeq = new AtomicLong();

    @Override
    public Optional<UserAccount> findByUsername(String username) {
        return Optional.ofNullable(byName.get(username));
    }

    @Override
    public Optional<UserAccount> findById(long id) {
        return Optional.ofNullable(byId.get(id));
    }

    @Override
    public UserAccount create(String username, String passwordHash) {
        long id = idSeq.incrementAndGet();
        UserAccount account = new UserAccount(id, username, passwordHash, UserAccount.TIER_FREE);
        // putIfAbsent 保证并发注册同名只有一个成功
        if (byName.putIfAbsent(username, account) != null) {
            throw new UsernameTakenException(username);
        }
        byId.put(id, account);
        return account;
    }
}