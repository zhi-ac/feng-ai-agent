package com.feng.fengmcpgateway;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.feng.fengmcpgateway.guard.SchemaValidator;
import com.feng.fengmcpgateway.meta.MetaTools;
import com.feng.fengmcpgateway.registry.ToolRegistry;
import com.feng.fengmcpgateway.tools.CalculatorTool;
import com.feng.fengmcpgateway.tools.TextTools;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbacks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 元工具三跳流程与四道闸的离线测试：不启动 Spring、不联网。
 */
class MetaToolsTest {

    private MetaTools meta;

    @BeforeEach
    void setUp() {
        ToolRegistry registry = new ToolRegistry();
        for (ToolCallback cb : ToolCallbacks.from(new CalculatorTool(), new TextTools())) {
            String name = cb.getToolDefinition().name();
            if ("calculator".equals(name)) {
                registry.register(cb, "calculator 数学表达式求值", "math", "数值结果", "{\"expression\":\"1+2\"}");
            } else {
                registry.register(cb, "文本工具 " + name, "text", "处理后的文本", "{\"text\":\"a\"}");
            }
        }
        meta = new MetaTools(registry, new SchemaValidator());
    }

    @Test
    void listToolsReturnsCatalogWithoutSchema() {
        JSONObject r = JSONUtil.parseObj(meta.listTools(null, null));
        assertTrue(r.getInt("total") >= 4);
        JSONObject first = r.getJSONArray("tools").getJSONObject(0);
        assertNotNull(first.getStr("name"));
        assertNotNull(first.getStr("summary"));
        assertNull(first.get("inputSchema"));
    }

    @Test
    void listToolsKeywordAndCategoryFilter() {
        JSONObject byKw = JSONUtil.parseObj(meta.listTools("表达式", null));
        assertEquals(1, byKw.getInt("total"));
        assertEquals("calculator", byKw.getJSONArray("tools").getJSONObject(0).getStr("name"));

        JSONObject byCat = JSONUtil.parseObj(meta.listTools(null, "text"));
        assertTrue(byCat.getInt("total") >= 3);
    }

    @Test
    void listToolsNoMatchAttachesHelpDigest() {
        JSONObject r = JSONUtil.parseObj(meta.listTools("不存在的工具xyz", null));
        assertEquals(0, r.getInt("total"));
        assertNotNull(r.getStr("helpDigest"));
    }

    @Test
    void getSchemaReturnsSchemaExampleAndHash() {
        JSONObject r = JSONUtil.parseObj(meta.getToolSchema("calculator"));
        assertNotNull(r.getJSONObject("inputSchema"));
        assertNotNull(r.getJSONObject("invokeExample"));
        assertEquals(8, r.getStr("schemaHash").length());
    }

    @Test
    void getSchemaUnknownToolSuggestsCandidates() {
        JSONObject r = JSONUtil.parseObj(meta.getToolSchema("calculater"));
        assertFalse(r.getBool("success"));
        assertEquals("UNKNOWN_TOOL", r.getStr("code"));
        assertTrue(r.getJSONArray("candidates").contains("calculator"));
        assertTrue(r.getStr("nextStep").contains("list_tools"));
    }

    @Test
    void fullThreeStepFlowSucceeds() {
        meta.listTools("计算", null);
        meta.getToolSchema("calculator");
        JSONObject r = JSONUtil.parseObj(meta.invokeTool("calculator", "{\"expression\":\"(1+2)*3^2\"}"));
        assertTrue(r.getBool("success"));
        assertEquals("27", r.getStr("result"));
        assertNull(r.get("hint")); // 已取过 schema，无软引导
    }

    @Test
    void invokeWithoutSchemaGetsSoftHint() {
        JSONObject r = JSONUtil.parseObj(meta.invokeTool("calculator", "{\"expression\":\"1+2\"}"));
        assertTrue(r.getBool("success"));
        assertEquals("3", r.getStr("result"));
        assertNotNull(r.getStr("hint"));
    }

    @Test
    void invokeUnknownToolBlockedByWhitelist() {
        JSONObject r = JSONUtil.parseObj(meta.invokeTool("execShell", "{}"));
        assertFalse(r.getBool("success"));
        assertEquals("UNKNOWN_TOOL", r.getStr("code"));
    }

    @Test
    void invokeInvalidArgumentsBlockedBySchemaGate() {
        // 缺必填 expression
        JSONObject missing = JSONUtil.parseObj(meta.invokeTool("calculator", "{}"));
        assertFalse(missing.getBool("success"));
        assertEquals("INVALID_ARGUMENTS", missing.getStr("code"));
        assertTrue(missing.getStr("nextStep").contains("get_tool_schema"));
        assertFalse(missing.getJSONArray("violations").isEmpty());

        // 类型错误：expression 应为 string
        JSONObject wrongType = JSONUtil.parseObj(meta.invokeTool("calculator", "{\"expression\":123}"));
        assertEquals("INVALID_ARGUMENTS", wrongType.getStr("code"));

        // 非法 JSON
        JSONObject badJson = JSONUtil.parseObj(meta.invokeTool("calculator", "not-json"));
        assertEquals("INVALID_ARGUMENTS", badJson.getStr("code"));
    }

    @Test
    void executionErrorIsStructuredNotThrown() {
        JSONObject r = JSONUtil.parseObj(meta.invokeTool("calculator", "{\"expression\":\"1/0\"}"));
        assertFalse(r.getBool("success"));
        assertEquals("TOOL_EXECUTION_ERROR", r.getStr("code"));
        assertTrue(r.getStr("message").contains("除数为 0"));
    }

    @Test
    void consecutiveFailuresAttachHelpDigest() {
        JSONObject first = JSONUtil.parseObj(meta.invokeTool("calculator", "{\"expression\":\"1/0\"}"));
        assertNull(first.get("helpDigest"));
        JSONObject second = JSONUtil.parseObj(meta.invokeTool("calculator", "{\"expression\":\"2/0\"}"));
        assertNotNull(second.get("helpDigest")); // 第 2 次失败，服务端兜底附 help
    }

    @Test
    void successResetsFailureCounter() {
        meta.invokeTool("calculator", "{\"expression\":\"1/0\"}");
        meta.invokeTool("calculator", "{\"expression\":\"2+2\"}"); // 成功清零
        JSONObject r = JSONUtil.parseObj(meta.invokeTool("calculator", "{\"expression\":\"3/0\"}"));
        assertNull(r.get("helpDigest")); // 重新从 1 计数
    }

    @Test
    void helpExplainsThreeStepFlow() {
        JSONObject r = JSONUtil.parseObj(meta.help());
        assertTrue(r.getStr("flow").contains("list_tools"));
        assertEquals(4, r.getJSONArray("metaTools").size());
    }
}