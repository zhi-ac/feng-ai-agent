package com.feng.fengmcpgateway.guard;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 鉴权 Filter 装配：只挂 MCP 的两个 HTTP 入口（/sse 建连、/mcp/* 消息），
 * 其余路径不拦。默认 mode=none，本地开发零感知；生产 env 切 introspect。
 */
@Configuration
public class AuthFilterConfig {

    @Bean
    public TokenAuthFilter tokenAuthFilter(
            @Value("${gateway.auth.mode:none}") String mode,
            @Value("${gateway.auth.token:}") String staticToken,
            @Value("${gateway.auth.verify-url:http://localhost:8123/api/internal/mcp-token/verify}") String verifyUrl,
            @Value("${gateway.auth.internal-key:}") String internalKey) {
        TokenAuthFilter.Verifier verifier = "introspect".equalsIgnoreCase(mode)
                ? TokenAuthFilter.httpVerifier(verifyUrl, internalKey)
                : null;
        return new TokenAuthFilter(mode, staticToken, verifier);
    }

    @Bean
    public FilterRegistrationBean<TokenAuthFilter> tokenAuthFilterRegistration(TokenAuthFilter filter) {
        FilterRegistrationBean<TokenAuthFilter> registration = new FilterRegistrationBean<>(filter);
        registration.addUrlPatterns("/sse", "/mcp/*");
        registration.setName("tokenAuthFilter");
        registration.setOrder(1);
        return registration;
    }
}