package com.feng.fengmcpgateway.tools;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 只读 tmp 目录下的文本文件。路径穿越防护与主工程 manus 的做法一致：
 * 先 normalize 消掉 ..，再判断是否仍在 tmp 内。
 */
public class ReadTextFileTool {

    private static final int MAX_CHARS = 20000;

    private final Path tmpDir;

    public ReadTextFileTool(Path tmpDir) {
        this.tmpDir = tmpDir.toAbsolutePath().normalize();
    }

    @Tool(description = "Read a UTF-8 text file under the gateway tmp directory (relative path only, no path traversal)")
    public String readTextFile(
            @ToolParam(description = "relative file path under tmp dir, e.g. notes/a.txt") String path) {
        Path target = tmpDir.resolve(path).normalize();
        if (!target.startsWith(tmpDir)) {
            throw new IllegalArgumentException("路径越界：只允许读取 tmp 目录内的文件");
        }
        if (!Files.isRegularFile(target)) {
            throw new IllegalArgumentException("文件不存在: " + path);
        }
        try {
            String content = Files.readString(target, StandardCharsets.UTF_8);
            if (content.length() > MAX_CHARS) {
                return content.substring(0, MAX_CHARS) + "\n…(超过 " + MAX_CHARS + " 字，已截断)";
            }
            return content;
        } catch (IOException e) {
            throw new IllegalStateException("读取失败: " + e.getMessage(), e);
        }
    }
}