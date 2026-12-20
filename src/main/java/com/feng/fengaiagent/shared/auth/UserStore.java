package com.feng.fengaiagent.shared.auth;

import java.util.Optional;

/**
 * 用户存储接口。两个实现：JdbcUserStore（PostgreSQL，正式）与
 * InMemoryUserStore（内存兜底，重启丢账号，仅开发/演示用）。
 * 通过 app.auth.store 配置切换。
 */
public interface UserStore {

    Optional<UserAccount> findByUsername(String username);

    Optional<UserAccount> findById(long id);

    /**
     * 保存新用户，返回带 id 的账号。用户名已存在时抛 {@link UsernameTakenException}。
     */
    UserAccount create(String username, String passwordHash);

    /**
     * 用户名被占用（并发注册撞唯一约束也走这里）
     */
    class UsernameTakenException extends RuntimeException {
        public UsernameTakenException(String username) {
            super("用户名已被注册：" + username);
        }
    }
}