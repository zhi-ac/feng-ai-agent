package com.feng.fengmcpgateway.guard;

import cn.hutool.cache.impl.TimedCache;
import cn.hutool.crypto.digest.DigestUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * MCP 传输层鉴权（docs/mcp-gateway/token-auth-design.md §3）。
 * 只挂 /sse 与 /mcp/*，验"连接资格"，不碰 MCP 协议内容；MetaTools/四道闸零改动。
 * <p>
 * 三模式：none（默认，本地开发直通）/ static（静态串常量时间比对）/
 * introspect（转发主应用内省接口，本地缓存 60s，主应用不可达 503 fail-closed）。
 * 缓存 key 是 token 的 SHA-256，缓存与日志都不出现明文。
 */
public class TokenAuthFilter implements Filter {

    private static final Logger log = LoggerFactory.getLogger(TokenAuthFilter.class);
    private static final long CACHE_TTL_MS = 60_000L;
    private static final int VERIFY_TIMEOUT_MS = 5_000;

    /** 内省抽象：返回 userId（有效）/ null（无效）；网络异常抛 Unreachable */
    @FunctionalInterface
    public interface Verifier {
        Long verify(String plainToken);
    }

    /** 主应用不可达（与"token 无效"严格区分：前者 503 可重试，后者 401） */
    public static class UnreachableException extends RuntimeException {
        public UnreachableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final String mode;
    private final String staticToken;
    private final Verifier verifier;
    /** value: userId(≥0) 有效；-1 无效。只缓存确定性结果；读时惰性过期，写时顺带清理 */
    private final TimedCache<String, Long> cache = new TimedCache<>(CACHE_TTL_MS);

    public TokenAuthFilter(String mode, String staticToken, Verifier verifier) {
        this.mode = mode == null ? "none" : mode.trim().toLowerCase();
        this.staticToken = staticToken == null ? "" : staticToken;
        this.verifier = verifier;
        if ("static".equals(this.mode) && this.staticToken.isBlank()) {
            throw new IllegalStateException("gateway.auth.mode=static 但未配置 gateway.auth.token");
        }
        if ("introspect".equals(this.mode) && verifier == null) {
            throw new IllegalStateException("gateway.auth.mode=introspect 但未装配 verifier");
        }
    }

    /** 生产默认 Verifier：HTTP 调主应用内省接口 */
    public static Verifier httpVerifier(String verifyUrl, String internalKey) {
        return token -> {
            try (HttpResponse resp = HttpRequest.post(verifyUrl)
                    .header("X-Internal-Key", internalKey)
                    .body(JSONUtil.toJsonStr(new JSONObject().set("token", token)))
                    .timeout(VERIFY_TIMEOUT_MS)
                    .execute()) {
                if (resp.getStatus() != 200) {
                    // 401（服务间密钥错）/429（限流）等视为服务不可用，fail-closed 可重试
                    throw new UnreachableException("内省接口返回 " + resp.getStatus(), null);
                }
                JSONObject json = JSONUtil.parseObj(resp.body());
                return json.getBool("valid", false) ? json.getLong("userId", -1L) : null;
            } catch (UnreachableException e) {
                throw e;
            } catch (Exception e) {
                throw new UnreachableException("内省接口不可达: " + e.getMessage(), e);
            }
        };
    }

    @Override
    public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain)
            throws IOException, ServletException {
        if ("none".equals(mode)) {
            chain.doFilter(req, res);
            return;
        }
        HttpServletRequest request = (HttpServletRequest) req;
        HttpServletResponse response = (HttpServletResponse) res;

        String token = bearerToken(request);
        if (token == null) {
            deny(response, 401, "missing token: add header Authorization: Bearer <token>");
            return;
        }

        if ("static".equals(mode)) {
            if (MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8),
                    staticToken.getBytes(StandardCharsets.UTF_8))) {
                chain.doFilter(req, res);
            } else {
                deny(response, 401, "invalid token");
            }
            return;
        }

        // introspect：缓存 key 用哈希，明文不落缓存
        String hash = DigestUtil.sha256Hex(token);
        Long cached = cache.get(hash, false);
        if (cached != null) {
            if (cached >= 0) {
                audit(request, hash, cached);
                chain.doFilter(req, res);
            } else {
                deny(response, 401, "invalid token");
            }
            return;
        }
        Long userId;
        try {
            userId = verifier.verify(token);
        } catch (UnreachableException e) {
            log.warn("MCP 鉴权：主应用内省不可达，fail-closed 拒绝本次请求: {}", e.getMessage());
            deny(response, 503, "auth backend unavailable, retry later");
            return;
        }
        cache.prune();
        cache.put(hash, userId == null ? -1L : userId);
        if (userId == null) {
            deny(response, 401, "invalid token");
        } else {
            audit(request, hash, userId);
            chain.doFilter(req, res);
        }
    }

    private static String bearerToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            return null;
        }
        String token = header.substring(7).trim();
        return token.isEmpty() ? null : token;
    }

    /** 审计：token 哈希前 8 位 + userId + 路径，为后续按用户限流留数据 */
    private static void audit(HttpServletRequest request, String hash, long userId) {
        log.info("MCP 放行 token={} userId={} {} {}", hash.substring(0, 8), userId,
                request.getMethod(), request.getRequestURI());
    }

    private static void deny(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(JSONUtil.toJsonStr(new JSONObject().set("message", message)));
    }
}