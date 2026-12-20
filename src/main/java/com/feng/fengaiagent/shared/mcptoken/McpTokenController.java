package com.feng.fengaiagent.shared.mcptoken;

import com.feng.fengaiagent.shared.auth.CurrentUser;
import jakarta.annotation.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 用户端 MCP 令牌接口（登录态，走已有 Session 体系；SecurityConfig 的
 * anyRequest().authenticated() 已覆盖，无需新增规则）。
 * 明文 token 只在生成响应里出现一次；列表只给哈希掩码。
 */
@RestController
@RequestMapping("/mcp-token")
public class McpTokenController {

    @Resource
    private McpTokenService mcpTokenService;

    public record CreateRequest(String name) {
    }

    @PostMapping
    public ResponseEntity<?> create(@RequestBody(required = false) CreateRequest body) {
        long userId = CurrentUser.require().id();
        McpTokenService.Created created = mcpTokenService.create(userId, body == null ? null : body.name());
        return ResponseEntity.ok(Map.of(
                "id", created.record().id(),
                "name", created.record().name(),
                "token", created.plainToken(),
                "clientConfig", created.clientConfig(),
                "notice", "明文仅本次展示，请立刻复制保存；丢失请吊销后重新生成"));
    }

    @GetMapping
    public List<Map<String, Object>> list() {
        long userId = CurrentUser.require().id();
        return mcpTokenService.list(userId).stream().map(t -> Map.<String, Object>of(
                "id", t.id(),
                "name", t.name(),
                "masked", t.maskedHash(),
                "createdAt", t.createdAt().toString(),
                "active", t.active())).toList();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> revoke(@PathVariable long id) {
        long userId = CurrentUser.require().id();
        if (!mcpTokenService.revoke(id, userId)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "令牌不存在或已吊销"));
        }
        return ResponseEntity.ok(Map.of("revoked", true));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("message", String.valueOf(e.getMessage())));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> limitReached(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", String.valueOf(e.getMessage())));
    }
}