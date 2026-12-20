package com.feng.fengaiagent.shared.mcptoken;

import com.feng.fengaiagent.shared.quota.IpRateLimiter;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.Optional;

/**
 * 网关内省接口（Token Introspection 简化版，docs/mcp-gateway/token-auth-design.md §2.4）。
 * 三道防线：X-Internal-Key 服务间密钥（空配置 fail-closed）+ 部署侧 nginx 不暴露 /api/internal/
 * + 按 IP 限流防爆破。SecurityConfig 对本路径 permitAll（真正的门在这里）。
 */
@RestController
@RequestMapping("/internal/mcp-token")
public class McpTokenVerifyController {

    @Resource
    private McpTokenService mcpTokenService;

    @Resource
    private IpRateLimiter mcpVerifyRateLimiter;

    @Value("${app.mcp.internal-key:}")
    private String internalKey;

    public record VerifyRequest(String token) {
    }

    @PostMapping("/verify")
    public ResponseEntity<?> verify(@RequestHeader(value = "X-Internal-Key", required = false) String key,
                                    @RequestBody VerifyRequest body,
                                    HttpServletRequest request) {
        // fail-closed：没配密钥时接口整体拒绝，宁可不服务也不裸奔
        if (internalKey == null || internalKey.isBlank()
                || key == null || !MessageDigest.isEqual(
                        key.getBytes(StandardCharsets.UTF_8), internalKey.getBytes(StandardCharsets.UTF_8))) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("valid", false));
        }
        mcpVerifyRateLimiter.evictExpired();
        if (!mcpVerifyRateLimiter.tryAcquire(request.getRemoteAddr())) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("valid", false));
        }
        Optional<Long> userId = mcpTokenService.verify(body == null ? null : body.token());
        return userId.<ResponseEntity<?>>map(id -> ResponseEntity.ok(Map.of("valid", true, "userId", id)))
                .orElseGet(() -> ResponseEntity.ok(Map.of("valid", false)));
    }
}