package com.feng.fengaiagent.shared.auth;

import com.feng.fengaiagent.shared.quota.IpRateLimiter;
import com.feng.fengaiagent.shared.quota.QuotaService;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 认证接口：注册、登录、退出、当前用户。
 * 未登录访问受保护接口时由 SecurityConfig 统一返回 401 JSON，这里不做重定向。
 */
@RestController
@RequestMapping("/auth")
public class AuthController {

    @Resource
    private AuthService authService;

    @Resource
    private QuotaService quotaService;

    @Resource
    private IpRateLimiter authIpRateLimiter;

    public record AuthRequest(String username, String password) {
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody AuthRequest body,
                                      HttpServletRequest request, HttpServletResponse response) {
        if (!rateLimitOk(request)) {
            return tooManyRequests();
        }
        try {
            AuthUser user = authService.register(body.username(), body.password(), request, response);
            return ResponseEntity.ok(meView(user));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (UserStore.UsernameTakenException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "用户名已被注册"));
        }
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody AuthRequest body,
                                   HttpServletRequest request, HttpServletResponse response) {
        if (!rateLimitOk(request)) {
            return tooManyRequests();
        }
        try {
            AuthUser user = authService.login(body.username(), body.password(), request, response);
            return ResponseEntity.ok(meView(user));
        } catch (org.springframework.security.core.AuthenticationException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", "用户名或密码错误"));
        }
    }

    @PostMapping("/logout")
    public Map<String, Object> logout(HttpServletRequest request) {
        // 使 Session 失效并清掉上下文；会话 Cookie 随之作废
        var session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        return Map.of("logout", true);
    }

    /**
     * 当前用户 + 今日剩余配额（前端展示用）
     */
    @GetMapping("/me")
    public Map<String, Object> me() {
        return meView(CurrentUser.require());
    }

    /**
     * 登录/注册按 IP 限流（每分钟 5 次），防爆破与批量注册
     */
    private boolean rateLimitOk(HttpServletRequest request) {
        authIpRateLimiter.evictExpired();
        return authIpRateLimiter.tryAcquire(request.getRemoteAddr());
    }

    private ResponseEntity<Map<String, String>> tooManyRequests() {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(Map.of("message", "尝试太频繁，请一分钟后再试"));
    }

    private Map<String, Object> meView(AuthUser user) {
        return Map.of(
                "id", user.id(),
                "username", user.getUsername(),
                "tier", user.tier(),
                "quota", quotaService.remainingView(user.id(), user.tier()));
    }
}