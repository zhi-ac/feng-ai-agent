package com.feng.fengaiagent.shared.mcptoken;

import java.util.List;
import java.util.Optional;

/**
 * MCP 令牌存储。jdbc（默认）/ memory（开发兜底），与 UserStore 同口径。
 */
public interface McpTokenStore {

    McpToken insert(long userId, String name, String tokenHash);

    /** 某用户全部令牌（含已吊销，前端展示历史）；新的在前 */
    List<McpToken> listByUser(long userId);

    /** 某用户未吊销且未过期的令牌数（上限校验用） */
    long countActiveByUser(long userId);

    Optional<McpToken> findByHash(String tokenHash);

    /**
     * 吊销：仅当令牌属于该用户且未吊销时置 revoked_at，返回是否生效。
     */
    boolean revoke(long id, long userId);
}