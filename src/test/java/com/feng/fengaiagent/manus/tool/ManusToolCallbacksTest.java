package com.feng.fengaiagent.manus.tool;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工具注册出口的离线回归测试（spring-ai 1.0.0-M6 两个坑）：
 * 1）ToolContext 非空时，方法签名没声明 ToolContext 的工具会抛
 *    "ToolContext is not supported by the method as an argument"——所有工具必须声明该参数；
 * 2）M6 的 schema 生成器会把 ToolContext 参数当必填参数写进 inputSchema 暴露给模型——
 *    ManusToolCallbacks 必须在出口把它剔掉。
 * 不调模型、不联网、不落盘。
 */
class ManusToolCallbacksTest {

    @Test
    void 全部工具的schema不含toolContext参数() {
        ToolCallback[] callbacks = ManusToolCallbacks.from(
                new WebScrapingTool(), new WebSearchTool("dummy-key"),
                new TerminalOperationTool(), new TerminateTool(),
                new FileOperationTool("tmp", true),
                new PDFGenerationTool("tmp", true),
                new ResourceDownloadTool("tmp", true));

        assertEquals(8, callbacks.length, "7 个工具类共 8 个工具方法");
        for (ToolCallback callback : callbacks) {
            String schema = callback.getToolDefinition().inputSchema();
            assertFalse(schema.contains("toolContext"),
                    callback.getToolDefinition().name() + " 的 schema 不应把 ToolContext 暴露给模型");
        }
    }

    @Test
    void 业务参数与required在清理后原样保留() {
        ToolCallback readFile = ManusToolCallbacks.from(new FileOperationTool("tmp", true))[0];
        String schema = readFile.getToolDefinition().inputSchema();
        assertTrue(schema.contains("fileName"), "业务参数应保留");
        assertTrue(schema.contains("\"required\""), "required 数组应保留");
        assertTrue(schema.contains("Name of a file to read"), "参数描述应保留");
    }

    @Test
    void 带非空上下文执行零参数工具不再抛校验异常() {
        ToolCallback terminate = ManusToolCallbacks.from(new TerminateTool())[0];
        // 登录用户跑任务时框架给所有工具传非空上下文；doTerminate 没有业务参数，最易触发校验
        String result = terminate.call("{}", new ToolContext(Map.of("userId", 42L)));
        assertTrue(result.contains("任务结束"));
    }

    @Test
    void 带非空上下文执行业务工具userId正常透传() {
        ToolCallback readFile = ManusToolCallbacks.from(new FileOperationTool("tmp", true))[0];
        // 读不存在的文件：应返回错误文案（含按用户分目录的路径），而不是抛 ToolContext 校验异常
        String result = readFile.call("{\"fileName\":\"不存在的文件.txt\"}",
                new ToolContext(Map.of("userId", 42L)));
        assertTrue(result.contains("users"), "沙箱路径应按用户分目录（userId 已透传）");
        assertTrue(result.contains("42"), "路径里应包含 userId");
    }
}
