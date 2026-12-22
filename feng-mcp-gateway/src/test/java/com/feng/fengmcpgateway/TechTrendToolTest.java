package com.feng.fengmcpgateway;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.feng.fengmcpgateway.tools.TechTrendTool;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 技术动向三工具的离线单测：HTTP 层注入桩，覆盖 200/204/404/异常状态/日期非法/未配置。
 */
class TechTrendToolTest {

    /** 记录请求 URL 的桩 */
    private static class StubGet implements TechTrendTool.HttpGet {
        final List<String> urls = new ArrayList<>();
        TechTrendTool.Reply reply = new TechTrendTool.Reply(200, "{\"items\":[]}");

        @Override
        public TechTrendTool.Reply get(String url) {
            urls.add(url);
            return reply;
        }
    }

    @Test
    void todayReturnsBodyOn200() {
        StubGet stub = new StubGet();
        stub.reply = new TechTrendTool.Reply(200, "{\"date\":\"2026-12-20\",\"items\":[{\"title\":\"x\"}]}");
        TechTrendTool tool = new TechTrendTool("http://localhost:8123/api", stub);
        String out = tool.techDigestToday();
        assertEquals(stub.reply.body(), out);
        assertEquals("http://localhost:8123/api/ai/tech-trend/today", stub.urls.get(0));
    }

    @Test
    void today204ReturnsStructuredHint() {
        StubGet stub = new StubGet();
        stub.reply = new TechTrendTool.Reply(204, "");
        TechTrendTool tool = new TechTrendTool("http://localhost:8123/api", stub);
        JSONObject out = JSONUtil.parseObj(tool.techDigestToday());
        assertFalse(out.getBool("available"));
        assertTrue(out.getStr("message").contains("尚未生成"));
    }

    @Test
    void byDate404ReturnsHintAndValidatesDate() {
        StubGet stub = new StubGet();
        stub.reply = new TechTrendTool.Reply(404, "");
        TechTrendTool tool = new TechTrendTool("http://localhost:8123/api/", stub); // 尾斜杠容忍
        JSONObject out = JSONUtil.parseObj(tool.techDigestByDate("2026-12-19"));
        assertFalse(out.getBool("available"));
        assertTrue(out.getStr("message").contains("无归档"));
        assertEquals("http://localhost:8123/api/ai/tech-trend/archive/2026-12-19", stub.urls.get(0));
        assertThrows(IllegalArgumentException.class, () -> tool.techDigestByDate("2026/12/19"));
        assertThrows(IllegalArgumentException.class, () -> tool.techDigestByDate("not-a-date"));
    }

    @Test
    void weekly204ReturnsHint() {
        StubGet stub = new StubGet();
        stub.reply = new TechTrendTool.Reply(204, "");
        TechTrendTool tool = new TechTrendTool("http://localhost:8123/api", stub);
        JSONObject out = JSONUtil.parseObj(tool.techDigestWeekly());
        assertFalse(out.getBool("available"));
        assertTrue(out.getStr("message").contains("本周"));
    }

    @Test
    void topicsReturnsBodyAndBuildsUrl() {
        StubGet stub = new StubGet();
        stub.reply = new TechTrendTool.Reply(200, "{\"topics\":[],\"presets\":[]}");
        TechTrendTool tool = new TechTrendTool("http://localhost:8123/api", stub);
        assertEquals(stub.reply.body(), tool.techTrendTopics());
        assertEquals("http://localhost:8123/api/ai/tech-trend/topics", stub.urls.get(0));
    }

    @Test
    void unexpectedStatusAndUnreachableThrow() {
        StubGet stub = new StubGet();
        stub.reply = new TechTrendTool.Reply(500, "boom");
        TechTrendTool tool = new TechTrendTool("http://localhost:8123/api", stub);
        assertThrows(IllegalStateException.class, tool::techDigestToday);

        TechTrendTool broken = new TechTrendTool("http://localhost:8123/api",
                url -> { throw new RuntimeException("connect refused"); });
        IllegalStateException e = assertThrows(IllegalStateException.class, broken::techDigestToday);
        assertTrue(e.getMessage().contains("不可达"));
    }

    @Test
    void blankBaseUrlThrowsConfigHint() {
        TechTrendTool tool = new TechTrendTool("", new StubGet());
        IllegalStateException e = assertThrows(IllegalStateException.class, tool::techDigestToday);
        assertTrue(e.getMessage().contains("techtrend-base-url"));
    }
}