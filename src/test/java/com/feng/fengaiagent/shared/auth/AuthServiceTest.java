package com.feng.fengaiagent.shared.auth;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 认证服务离线测试（内存 UserStore + Mock Servlet）：
 * 注册参数校验、重名拒绝、密码校验、登录态写入 Session、防账号枚举。
 */
class AuthServiceTest {

    private final AuthService service = new AuthService(new InMemoryUserStore(), new BCryptPasswordEncoder());
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 注册成功即登录并写入Session() {
        AuthUser user = service.register("feng_01", "password123", request, response);
        assertEquals("feng_01", user.getUsername());
        assertEquals(UserAccount.TIER_FREE, user.tier());
        assertNotNull(request.getSession(false), "登录后应创建 Session");
        assertNotNull(request.getSession().getAttribute("SPRING_SECURITY_CONTEXT"),
                "SecurityContext 应显式写入 Session（Security 6 不自动保存）");
    }

    @Test
    void 注册参数校验() {
        assertThrows(IllegalArgumentException.class, () -> AuthService.validate("ab", "password123"));
        assertThrows(IllegalArgumentException.class, () -> AuthService.validate("有中文", "password123"));
        assertThrows(IllegalArgumentException.class, () -> AuthService.validate("feng01", "short"));
        assertThrows(IllegalArgumentException.class, () -> AuthService.validate("feng01", "x".repeat(65)));
        AuthService.validate("feng_01", "password123"); // 合法不抛
    }

    @Test
    void 重名注册被拒绝() {
        service.register("feng_01", "password123", request, response);
        assertThrows(UserStore.UsernameTakenException.class,
                () -> service.register("feng_01", "another123", request, response));
    }

    @Test
    void 登录校验密码且不区分用户不存在() {
        service.register("feng_01", "password123", request, response);
        AuthUser user = service.login("feng_01", "password123", request, response);
        assertEquals("feng_01", user.getUsername());
        // 密码错误与用户不存在抛同一种异常（防账号枚举）
        assertThrows(BadCredentialsException.class,
                () -> service.login("feng_01", "wrong-password", request, response));
        assertThrows(BadCredentialsException.class,
                () -> service.login("no_such_user", "password123", request, response));
    }

    @Test
    void 存储的是BCrypt哈希不是明文() {
        InMemoryUserStore store = new InMemoryUserStore();
        AuthService svc = new AuthService(store, new BCryptPasswordEncoder());
        svc.register("feng_01", "password123", request, response);
        UserAccount account = store.findByUsername("feng_01").orElseThrow();
        assertFalse(account.passwordHash().contains("password123"));
        assertTrue(account.passwordHash().startsWith("$2"), "应为 BCrypt 哈希");
    }
}
