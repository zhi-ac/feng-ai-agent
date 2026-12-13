package com.feng.fengaiagent.manus.tool;

import com.feng.fengaiagent.manus.agent.event.AgentEvent;
import com.feng.fengaiagent.constant.FileConstant;
import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ToolResultFormatterTest {

    private static final String TMP_DIR = FileConstant.FILE_SAVE_DIR;

    /**
     * 用全部七个工具创建格式化器，和模块配置里的创建方式一致
     */
    private static ToolResultFormatter formatter() {
        return new ToolResultFormatter(List.of(
                new FileOperationTool(TMP_DIR),
                new WebSearchTool("test-key"),
                new WebScrapingTool(),
                new ResourceDownloadTool(TMP_DIR),
                new TerminalOperationTool(),
                new PDFGenerationTool(TMP_DIR),
                new TerminateTool()
        ));
    }

    private static String filePath(String dir, String name) {
        return Paths.get(TMP_DIR, dir, name).toString();
    }

    @Test
    void savedFileProducesDownloadableArtifact() {
        String path = filePath("pdf", "报告.pdf");
        ToolResultFormatter.ToolResult result = formatter().format("generatePDF",
                "{\"fileName\":\"报告.pdf\",\"content\":\"x\"}", "PDF generated successfully to: " + path);
        assertTrue(result.success());
        assertEquals("生成 PDF", result.label());
        assertEquals("已生成 PDF「报告.pdf」", result.summary());
        assertNull(result.detail());
        assertEquals(List.of(new AgentEvent.Artifact("报告.pdf", "pdf/报告.pdf")), result.artifacts());
    }

    @Test
    void jsonWrappedResponseIsUnwrappedBeforeFormatting() {
        // 工具返回给模型时被转成 JSON：两头带引号，反斜杠和引号被转义
        String path = filePath("pdf", "报告.pdf").replace("\\", "\\\\");
        String wrapped = "\"PDF generated successfully to: " + path + "\"";
        ToolResultFormatter.ToolResult result = formatter().format("generatePDF", "{}", wrapped);
        assertTrue(result.success(), "带引号的返回应被识别为成功");
        assertEquals(List.of(new AgentEvent.Artifact("报告.pdf", "pdf/报告.pdf")), result.artifacts());
        assertNull(result.detail());

        String search = ToolResultFormatter.unwrapJsonString(
                "\"{\\\"title\\\":\\\"a\\\"},{\\\"title\\\":\\\"b\\\"}\"");
        assertEquals("{\"title\":\"a\"},{\"title\":\"b\"}", search);
        assertEquals("换行\n缩进\t结束", ToolResultFormatter.unwrapJsonString("\"换行\\n缩进\\t结束\""));
        assertEquals("plain text", ToolResultFormatter.unwrapJsonString("plain text"));
    }

    @Test
    void writtenFileAndDownloadedFileAreArtifacts() {
        ToolResultFormatter.ToolResult written = formatter().format("writeFile", "{}",
                "File written successfully to: " + filePath("file", "笔记.txt"));
        assertEquals("file/笔记.txt", written.artifacts().get(0).path());
        ToolResultFormatter.ToolResult downloaded = formatter().format("downloadResource", "{}",
                "Resource downloaded successfully to: " + filePath("download", "图片.png"));
        assertEquals("download/图片.png", downloaded.artifacts().get(0).path());
    }

    @Test
    void failedToolCallIsMarkedAsFailed() {
        ToolResultFormatter.ToolResult result = formatter().format("generatePDF", "{}",
                "Error generating PDF: font not found");
        assertFalse(result.success());
        assertTrue(result.summary().contains("失败"));
        assertTrue(result.artifacts().isEmpty());
        assertTrue(result.detail().contains("font not found"));
    }

    @Test
    void longDetailIsTruncated() {
        String content = "a".repeat(1000);
        ToolResultFormatter.ToolResult result = formatter().format("readFile", "{\"fileName\":\"a.txt\"}", content);
        assertTrue(result.success());
        assertTrue(result.summary().contains("1000"));
        assertTrue(result.detail().length() < 700);
    }

    @Test
    void searchResultCountIsParsed() {
        String response = "{\"title\":\"a\",\"link\":\"u1\"},{\"title\":\"b\",\"link\":\"u2\"}";
        ToolResultFormatter.ToolResult result = formatter().format("searchWeb", "{\"query\":\"AI\"}", response);
        assertEquals("已搜索「AI」，找到 2 条结果", result.summary());
    }

    @Test
    void terminalFailureIsDetected() {
        ToolResultFormatter.ToolResult failed = formatter().format("executeTerminalCommand",
                "{\"command\":\"dir\"}", "out\nCommand execution failed with exit code: 1");
        assertFalse(failed.success());
        ToolResultFormatter.ToolResult ok = formatter().format("executeTerminalCommand",
                "{\"command\":\"dir\"}", "out");
        assertTrue(ok.success());
    }

    @Test
    void unknownToolAndBrokenArgumentsDoNotThrow() {
        assertTrue(formatter().format("someNewTool", "not json", "ok").success());
        assertEquals("", formatter().format("readFile", "not json", "content").summary().replaceAll(".*「|」.*", ""));
    }

    @Test
    void terminateHasNoArtifact() {
        ToolResultFormatter.ToolResult result = formatter().format("doTerminate", "{}", "任务结束");
        assertEquals("结束任务", result.label());
        assertTrue(result.artifacts().isEmpty());
    }
}
