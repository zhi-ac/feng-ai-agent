package com.feng.fengaiagent.shared.mcptoken;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * MCP 令牌业务：生成（SecureRandom 32 字节）、哈希、上限、吊销归属、内省判定。
 * 库里只存 SHA-256 哈希；明文只在生成返回值里出现一次。
 */
public class McpTokenService {

    /** 每用户有效令牌上限（防滥发） */
    public static final int MAX_ACTIVE_PER_USER = 5;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final McpTokenStore store;
    private final String publicUrl;

    public McpTokenService(McpTokenStore store, String publicUrl) {
        this.store = store;
        this.publicUrl = publicUrl;
    }

    /** 生成结果：明文 token + 可直接粘贴的客户端配置（仅此一次） */
    public record Created(McpToken record, String plainToken, Map<String, Object> clientConfig) {
    }

    public Created create(long userId, String name) {
        if (store.countActiveByUser(userId) >= MAX_ACTIVE_PER_USER) {
            throw new IllegalStateException("有效令牌已达上限 " + MAX_ACTIVE_PER_USER + " 个，请先吊销不用的");
        }
        String label = name == null || name.isBlank() ? "default" : name.trim();
        if (label.length() > 32) {
            throw new IllegalArgumentException("备注最长 32 字符");
        }
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String plain = HexFormat.of().formatHex(bytes);
        McpToken record = store.insert(userId, label, sha256Hex(plain));
        // 用 LinkedHashMap 固定展示顺序：type → url → headers（Map.of 迭代顺序不保证）
        Map<String, Object> serverConfig = new LinkedHashMap<>();
        serverConfig.put("type", "sse");
        serverConfig.put("url", publicUrl);
        serverConfig.put("headers", Map.of("Authorization", "Bearer " + plain));
        Map<String, Object> config = Map.of("mcpServers", Map.of("feng-mcp-gateway", serverConfig));
        return new Created(record, plain, config);
    }

    public List<McpToken> list(long userId) {
        return store.listByUser(userId);
    }

    /** 只能吊销自己的；不存在/非本人/已吊销都返回 false（Controller 统一 404，不泄露他人令牌存在性） */
    public boolean revoke(long id, long userId) {
        return store.revoke(id, userId);
    }

    /** 内省判定：哈希查库 + 软状态；返回 userId 供网关审计 */
    public Optional<Long> verify(String plainToken) {
        if (plainToken == null || plainToken.isBlank()) {
            return Optional.empty();
        }
        return store.findByHash(sha256Hex(plainToken.trim()))
                .filter(McpToken::active)
                .map(McpToken::userId);
    }

    public static String sha256Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM 缺少 SHA-256", e);
        }
    }
}