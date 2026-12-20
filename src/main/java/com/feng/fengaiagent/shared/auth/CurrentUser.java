package com.feng.fengaiagent.shared.auth;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * 从 Spring Security 上下文取当前登录用户。
 * 只在已要求登录的接口里使用；匿名可访问的接口调用会抛 IllegalStateException。
 */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static AuthUser require() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthUser user) {
            return user;
        }
        throw new IllegalStateException("接口要求登录，但当前没有登录用户");
    }

    /**
     * 当前用户 id；未登录返回 null（只读接口偶尔需要区分游客）
     */
    public static Long idOrNull() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthUser user) {
            return user.id();
        }
        return null;
    }
}