package com.feng.fengmcpgateway.registry;

import org.springframework.ai.tool.ToolCallback;

/**
 * 注册表里的一个真实工具条目。
 * schema 直接取 Spring AI 的 ToolDefinition.inputSchema()，零手写零漂移；
 * schemaHash 是 schema 字符串的 SHA-256 前 8 位，供客户端判断缓存是否失效。
 */
public record ToolEntry(ToolCallback callback,
                        String summary,
                        String category,
                        String outputHint,
                        String exampleArguments,
                        String schemaHash) {

    public String name() {
        return callback.getToolDefinition().name();
    }

    public String description() {
        return callback.getToolDefinition().description();
    }

    public String inputSchema() {
        return callback.getToolDefinition().inputSchema();
    }
}