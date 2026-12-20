package com.feng.fengaiagent.shared.mcptoken;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MCP 令牌服务离线测试（内存 store）：生成/哈希不落明文/上限/吊销归属/内省判定。
 */
class McpTokenServiceTest {

    private final InMemoryMcpTokenStore store = new InMemoryMcpTokenStore();
    private final McpTokenService service = new McpTokenService(store, "http://localhost:8128/sse");

    @Test
    void 生成返回明文与配置且库里只有哈希() {
        McpTokenService.Created created = service.create(1L, "我的Cursor");
        assertEquals(64, created.plainToken().length());
        assertEquals("我的Cursor", created.record().name());
        assertNotEquals(created.plainToken(), created.record().tokenHash());
        assertEquals(McpTokenService.sha256Hex(created.plainToken()), created.record().tokenHash());
        @SuppressWarnings("unchecked")
        Map<String, Object> servers = (Map<String, Object>) created.clientConfig().get("mcpServers");
        assertTrue(servers.containsKey("feng-mcp-gateway"));
        @SuppressWarnings("unchecked")
        Map<String, Object> gateway = (Map<String, Object>) servers.get("feng-mcp-gateway");
        assertEquals("sse", gateway.get("type"));
        assertEquals("http://localhost:8128/sse", gateway.get("url"));
        // 两次生成不重复
        assertNotEquals(created.plainToken(), service.create(1L, null).plainToken());
    }

    @Test
    void 内省判定_有效_吊销_未知() {
        McpTokenService.Created created = service.create(7L, null);
        assertEquals(Optional.of(7L), service.verify(created.plainToken()));
        assertTrue(service.verify("不存在的token").isEmpty());
        assertTrue(service.verify(null).isEmpty());
        assertTrue(service.verify("  ").isEmpty());

        assertTrue(service.revoke(created.record().id(), 7L));
        assertTrue(service.verify(created.plainToken()).isEmpty(), "吊销后内省应失败");
        assertFalse(service.revoke(created.record().id(), 7L), "重复吊销返回 false");
    }

    @Test
    void 吊销只能本人() {
        McpTokenService.Created created = service.create(1L, null);
        assertFalse(service.revoke(created.record().id(), 2L), "他人不可吊销");
        assertEquals(Optional.of(1L), service.verify(created.plainToken()));
        assertTrue(service.revoke(created.record().id(), 1L));
    }

    @Test
    void 每用户上限5个_吊销后可再发() {
        List<McpTokenService.Created> five = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) {
            five.add(service.create(1L, "t" + i));
        }
        assertThrows(IllegalStateException.class, () -> service.create(1L, "第6个"));
        // 别的用户不受影响
        service.create(2L, null);
        // 吊销一个后可再发
        service.revoke(five.get(0).record().id(), 1L);
        service.create(1L, "补位");
    }

    @Test
    void 备注校验() {
        assertThrows(IllegalArgumentException.class, () -> service.create(1L, "x".repeat(33)));
        assertEquals("default", service.create(1L, "  ").record().name());
    }
}