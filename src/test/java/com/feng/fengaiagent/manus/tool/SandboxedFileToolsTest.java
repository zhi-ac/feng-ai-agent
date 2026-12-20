package com.feng.fengaiagent.manus.tool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.model.ToolContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 沙箱开启时文件类工具的行为：按用户分目录、拒绝路径穿越与内网下载。
 * 全部离线：被拒绝的调用不会真正落盘 / 发起网络请求。
 */
class SandboxedFileToolsTest {

    @TempDir
    Path tempDir;

    private static ToolContext ctx(long userId) {
        return new ToolContext(Map.of(ToolSandbox.USER_ID_KEY, userId));
    }

    @Test
    void 写入落在当前用户目录读回一致() {
        FileOperationTool tool = new FileOperationTool(tempDir.toString(), true);
        String result = tool.writeFile("笔记.txt", "内容", ctx(7L));
        assertTrue(result.startsWith("File written successfully to: "), result);
        assertTrue(Files.exists(tempDir.resolve("users/7/file/笔记.txt")));
        assertTrue(tool.readFile("笔记.txt", ctx(7L)).equals("内容"));
        // 另一个用户读不到（分目录隔离）
        assertTrue(tool.readFile("笔记.txt", ctx(8L)).startsWith("Error reading file"));
    }

    @Test
    void 路径穿越文件名被拒绝且不落盘() {
        FileOperationTool tool = new FileOperationTool(tempDir.toString(), true);
        String evil = "../逃逸.txt";
        assertTrue(tool.writeFile(evil, "x", ctx(7L)).startsWith("Error: invalid file name"));
        assertTrue(tool.readFile(evil, ctx(7L)).startsWith("Error: invalid file name"));
        assertFalse(Files.exists(tempDir.resolve("逃逸.txt")));
        assertFalse(Files.exists(tempDir.resolve("users/逃逸.txt")));
    }

    @Test
    void pdf工具同样拒绝穿越文件名() {
        PDFGenerationTool tool = new PDFGenerationTool(tempDir.toString(), true);
        String result = tool.generatePDF("../x.pdf", "内容", ctx(7L));
        assertTrue(result.startsWith("Error generating PDF: invalid file name"), result);
        assertFalse(Files.exists(tempDir.resolve("x.pdf")));
    }

    @Test
    void 下载工具拒绝内网地址与穿越文件名() {
        ResourceDownloadTool tool = new ResourceDownloadTool(tempDir.toString(), true);
        // SSRF：内网地址在发起请求前就被拒
        assertTrue(tool.downloadResource("http://169.254.169.254/latest/meta-data/", "a.txt", ctx(7L))
                .startsWith("Error downloading resource:"));
        assertTrue(tool.downloadResource("http://127.0.0.1:8123/api/health", "a.txt", ctx(7L))
                .startsWith("Error downloading resource:"));
        // 公网地址 + 非法文件名：文件名校验在发起请求前拒绝
        assertTrue(tool.downloadResource("https://93.184.216.34/a.png", "../a.png", ctx(7L))
                .contains("invalid file name"));
    }
}
