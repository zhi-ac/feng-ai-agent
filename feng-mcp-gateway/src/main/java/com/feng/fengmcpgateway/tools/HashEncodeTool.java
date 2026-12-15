package com.feng.fengmcpgateway.tools;

import cn.hutool.core.codec.Base64;
import cn.hutool.crypto.digest.DigestUtil;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 摘要与编码：MD5 / SHA-256 / Base64 编解码（hutool）。
 */
public class HashEncodeTool {

    @Tool(description = "Hash text with MD5 or SHA-256, or Base64 encode/decode text (UTF-8)")
    public String hashAndEncode(
            @ToolParam(description = "the input text") String text,
            @ToolParam(description = "operation: md5 | sha256 | base64encode | base64decode") String operation) {
        String t = text == null ? "" : text;
        return switch (operation.trim().toLowerCase(Locale.ROOT)) {
            case "md5" -> DigestUtil.md5Hex(t);
            case "sha256" -> DigestUtil.sha256Hex(t);
            case "base64encode" -> Base64.encode(t.getBytes(StandardCharsets.UTF_8));
            case "base64decode" -> new String(Base64.decode(t), StandardCharsets.UTF_8);
            default -> throw new IllegalArgumentException(
                    "operation 只支持 md5/sha256/base64encode/base64decode，收到: " + operation);
        };
    }
}