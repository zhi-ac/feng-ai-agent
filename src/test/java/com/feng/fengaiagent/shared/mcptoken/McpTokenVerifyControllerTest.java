package com.feng.fengaiagent.shared.mcptoken;

import com.feng.fengaiagent.shared.quota.IpRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 内省接口离线测试：X-Internal-Key fail-closed、限流、valid/invalid 语义。
 */
class McpTokenVerifyControllerTest {

    private McpTokenVerifyController controller;
    private McpTokenService service;
    private final MockHttpServletRequest request = new MockHttpServletRequest();

    @BeforeEach
    void setUp() {
        service = new McpTokenService(new InMemoryMcpTokenStore(), "http://localhost:8128/sse");
        controller = new McpTokenVerifyController();
        ReflectionTestUtils.setField(controller, "mcpTokenService", service);
        ReflectionTestUtils.setField(controller, "mcpVerifyRateLimiter", new IpRateLimiter(60, 60_000L));
        ReflectionTestUtils.setField(controller, "internalKey", "test-internal-key");
        request.setRemoteAddr("10.0.0.8");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> body(ResponseEntity<?> resp) {
        return (Map<String, Object>) resp.getBody();
    }

    @Test
    void 密钥缺失或错误一律401() {
        String token = service.create(1L, null).plainToken();
        assertEquals(401, controller.verify(null, new McpTokenVerifyController.VerifyRequest(token), request)
                .getStatusCode().value());
        assertEquals(401, controller.verify("wrong-key", new McpTokenVerifyController.VerifyRequest(token), request)
                .getStatusCode().value());
    }

    @Test
    void 服务端未配密钥时failClosed() {
        ReflectionTestUtils.setField(controller, "internalKey", "");
        String token = service.create(1L, null).plainToken();
        assertEquals(401, controller.verify("", new McpTokenVerifyController.VerifyRequest(token), request)
                .getStatusCode().value());
    }

    @Test
    void 正确密钥下valid与invalid() {
        String token = service.create(42L, null).plainToken();
        ResponseEntity<?> ok = controller.verify("test-internal-key",
                new McpTokenVerifyController.VerifyRequest(token), request);
        assertEquals(200, ok.getStatusCode().value());
        assertTrue((Boolean) body(ok).get("valid"));
        assertEquals(42L, ((Number) body(ok).get("userId")).longValue());

        ResponseEntity<?> bad = controller.verify("test-internal-key",
                new McpTokenVerifyController.VerifyRequest("未知token"), request);
        assertEquals(200, bad.getStatusCode().value());
        assertFalse((Boolean) body(bad).get("valid"));
    }

    @Test
    void 超频返回429() {
        ReflectionTestUtils.setField(controller, "mcpVerifyRateLimiter", new IpRateLimiter(2, 60_000L));
        String token = service.create(1L, null).plainToken();
        var req = new McpTokenVerifyController.VerifyRequest(token);
        assertEquals(200, controller.verify("test-internal-key", req, request).getStatusCode().value());
        assertEquals(200, controller.verify("test-internal-key", req, request).getStatusCode().value());
        assertEquals(429, controller.verify("test-internal-key", req, request).getStatusCode().value());
    }
}