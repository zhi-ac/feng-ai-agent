package com.feng.fengmcpgateway;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.feng.fengmcpgateway.tools.AppBridgeTool;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AutoFix/健康桥接工具的离线单测：HTTP 层注入桩，覆盖 200/404/异常状态/工单号非法/未配置。
 */
class AppBridgeToolTest {

    /** 记录请求 URL 的桩 */
    private static class StubGet implements AppBridgeTool.HttpGet {
        final List<String> urls = new ArrayList<>();
        AppBridgeTool.Reply reply = new AppBridgeTool.Reply(200, "[]");

        @Override
        public AppBridgeTool.Reply get(String url) {
            urls.add(url);
            return reply;
        }
    }

    @Test
    void ticketsReturnsBodyOn200() {
        StubGet stub = new StubGet();
        stub.reply = new AppBridgeTool.Reply(200, "[{\"id\":\"BUG-001\",\"status\":\"PENDING\"}]");
        AppBridgeTool tool = new AppBridgeTool("http://localhost:8123/api", stub);
        assertEquals(stub.reply.body(), tool.autofixTickets());
        assertEquals("http://localhost:8123/api/ai/autofix/tickets", stub.urls.get(0));
    }

    @Test
    void ticketDetailBuildsUrlAndPassesBodyThrough() {
        StubGet stub = new StubGet();
        stub.reply = new AppBridgeTool.Reply(200, "{\"id\":\"BUG-001\",\"rootCause\":\"x\"}");
        AppBridgeTool tool = new AppBridgeTool("http://localhost:8123/api/", stub); // 尾斜杠容忍
        assertTrue(tool.autofixTicketDetail("BUG-001").contains("BUG-001"));
        assertEquals("http://localhost:8123/api/ai/autofix/tickets/BUG-001", stub.urls.get(0));
    }

    @Test
    void ticketDetail404ReturnsHint() {
        StubGet stub = new StubGet();
        stub.reply = new AppBridgeTool.Reply(404, "");
        AppBridgeTool tool = new AppBridgeTool("http://localhost:8123/api", stub);
        JSONObject out = JSONUtil.parseObj(tool.autofixTicketDetail("BUG-999"));
        assertFalse(out.getBool("available"));
        assertTrue(out.getStr("message").contains("工单不存在"));
        assertTrue(out.getStr("message").contains("autofixTickets"));
    }

    @Test
    void ticketDetailRejectsIllegalIds() {
        AppBridgeTool tool = new AppBridgeTool("http://localhost:8123/api", new StubGet());
        // 路径拼接注入与非法字符一律挡在 HTTP 之前
        assertThrows(IllegalArgumentException.class, () -> tool.autofixTicketDetail("../secret"));
        assertThrows(IllegalArgumentException.class, () -> tool.autofixTicketDetail("BUG 001"));
        assertThrows(IllegalArgumentException.class, () -> tool.autofixTicketDetail(""));
        assertThrows(IllegalArgumentException.class, () -> tool.autofixTicketDetail(null));
    }

    @Test
    void flowGraphReturnsMermaidText() {
        StubGet stub = new StubGet();
        stub.reply = new AppBridgeTool.Reply(200, "graph TD\n A-->B");
        AppBridgeTool tool = new AppBridgeTool("http://localhost:8123/api", stub);
        assertTrue(tool.autofixFlowGraph().startsWith("graph"));
        assertEquals("http://localhost:8123/api/ai/autofix/graph", stub.urls.get(0));
    }

    @Test
    void healthWrapsUpAndLatency() {
        StubGet stub = new StubGet();
        stub.reply = new AppBridgeTool.Reply(200, "ok");
        AppBridgeTool tool = new AppBridgeTool("http://localhost:8123/api", stub);
        JSONObject out = JSONUtil.parseObj(tool.platformHealth());
        assertTrue(out.getBool("up"));
        assertEquals("ok", out.getStr("response"));
        assertNotNull(out.get("latencyMs"));
        assertEquals("http://localhost:8123/api/health", stub.urls.get(0));
    }

    @Test
    void unexpectedStatusAndUnreachableThrow() {
        StubGet stub = new StubGet();
        stub.reply = new AppBridgeTool.Reply(500, "boom");
        AppBridgeTool tool = new AppBridgeTool("http://localhost:8123/api", stub);
        assertThrows(IllegalStateException.class, tool::autofixTickets);

        AppBridgeTool broken = new AppBridgeTool("http://localhost:8123/api",
                url -> { throw new RuntimeException("connect refused"); });
        IllegalStateException e = assertThrows(IllegalStateException.class, broken::autofixTickets);
        assertTrue(e.getMessage().contains("不可达"));
    }

    @Test
    void blankBaseUrlThrowsConfigHint() {
        AppBridgeTool tool = new AppBridgeTool("", new StubGet());
        IllegalStateException e = assertThrows(IllegalStateException.class, tool::autofixTickets);
        assertTrue(e.getMessage().contains("app-base-url"));
    }
}
