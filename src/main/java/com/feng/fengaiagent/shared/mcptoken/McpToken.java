package com.feng.fengaiagent.shared.mcptoken;

import java.time.Instant;

/**
 * MCP 接入令牌记录（docs/mcp-gateway/token-auth-design.md）。
 * 只存 SHA-256 哈希，明文仅生成时返回一次；吊销/过期均为软状态。
 */
public record McpToken(long id, long userId, String name, String tokenHash,
                       Instant createdAt, Instant expiresAt, Instant revokedAt) {

    public boolean active() {
        return revokedAt == null && (expiresAt == null || expiresAt.isAfter(Instant.now()));
    }

    /** 列表展示用掩码：哈希前 8 位（不是明文前缀，明文已不可恢复） */
    public String maskedHash() {
        return tokenHash.substring(0, 8) + "…";
    }
}