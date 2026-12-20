package com.feng.fengaiagent.shared.auth;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

/**
 * 登录态里的当前用户。控制器经 {@link CurrentUser} 取 id 和 tier，不再信前端参数。
 */
public class AuthUser implements UserDetails {

    private final long id;
    private final String username;
    private final String passwordHash;
    private final String tier;

    public AuthUser(UserAccount account) {
        this.id = account.id();
        this.username = account.username();
        this.passwordHash = account.passwordHash();
        this.tier = account.tier();
    }

    public long id() {
        return id;
    }

    public String tier() {
        return tier;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + tier.toUpperCase()));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return username;
    }
}