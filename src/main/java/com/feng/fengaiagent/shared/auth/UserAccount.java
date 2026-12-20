package com.feng.fengaiagent.shared.auth;

/**
 * 用户账号。tier 是服务端事实（free / paid），治理层的准入优先级和配额额度都以它为准，
 * 不再接受前端传入。
 *
 * @param id           用户 id
 * @param username     用户名（唯一）
 * @param passwordHash BCrypt 哈希，绝不出接口
 * @param tier         free / paid
 */
public record UserAccount(long id, String username, String passwordHash, String tier) {

    public static final String TIER_FREE = "free";
    public static final String TIER_PAID = "paid";
}