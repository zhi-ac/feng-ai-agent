package com.feng.fengaiagent.shared.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * 接口鉴权规则（docs/production/design.md §3.3，2026-12-20 用户确认）：
 * <ul>
 *   <li>匿名放行：注册/登录/健康检查；只读 GET（技术动向浏览、AutoFix 工单/流程图/截图/日志）</li>
 *   <li>其余全部要求登录：所有触发模型调用的动作、topics 保存、manus 文件下载</li>
 *   <li>未登录返回 401 JSON，不重定向（前端 axios/EventSource 好处理）</li>
 *   <li>CSRF 关闭：前后端同站 Cookie，且接口全部经 Nginx 同域反代；CORS 收紧由部署侧处理</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper objectMapper) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                // Security 过滤器链在 MVC 之前，预检 OPTIONS 也会先被它拦；
                // 必须在这一层放行 CORS，否则开发环境跨端口带 Cookie 的请求全部失败
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                // Session 由登录接口显式创建（AuthService），这里保持默认按需策略
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/auth/register", "/auth/login", "/health").permitAll()
                        // 网关内省接口：Security 层放行，真正的门是 X-Internal-Key + nginx 不暴露 + IP 限流
                        // （McpTokenVerifyController，docs/mcp-gateway/token-auth-design.md §2.4）
                        .requestMatchers("/internal/mcp-token/verify").permitAll()
                        // 只读内容游客可看（浏览不花钱）
                        .requestMatchers(HttpMethod.GET,
                                "/ai/tech-trend/today", "/ai/tech-trend/archive", "/ai/tech-trend/archive/*",
                                "/ai/tech-trend/weekly", "/ai/tech-trend/topics",
                                "/ai/autofix/tickets", "/ai/autofix/tickets/*", "/ai/autofix/graph",
                                "/ai/autofix/screenshot", "/ai/autofix/log/*").permitAll()
                        // 其余一律登录
                        .anyRequest().authenticated())
                .exceptionHandling(ex -> ex.authenticationEntryPoint((request, response, e) -> {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                    response.getWriter().write(objectMapper.writeValueAsString(
                            Map.of("message", "请先登录")));
                }))
                // 不用默认登录页/HTTP Basic/logout 端点，登录退出走 AuthController
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .logout(logout -> logout.disable());
        return http.build();
    }

    /**
     * 与既有 CorsConfig（MVC 层）同一口径：patterns 通配 + 允许 Cookie。
     * 收紧允许来源属部署侧事项（docs/production/design.md §9），这里保持现状不改行为。
     */
    private CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOriginPatterns(List.of("*"));
        config.setAllowCredentials(true);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}