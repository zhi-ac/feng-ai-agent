package com.feng.fengaiagent.shared.auth;

import com.feng.fengaiagent.shared.mcptoken.InMemoryMcpTokenStore;
import com.feng.fengaiagent.shared.mcptoken.JdbcMcpTokenStore;
import com.feng.fengaiagent.shared.mcptoken.McpTokenService;
import com.feng.fengaiagent.shared.mcptoken.McpTokenStore;
import com.feng.fengaiagent.shared.quota.InMemoryQuotaStore;
import com.feng.fengaiagent.shared.quota.IpRateLimiter;
import com.feng.fengaiagent.shared.quota.JdbcQuotaStore;
import com.feng.fengaiagent.shared.quota.QuotaProperties;
import com.feng.fengaiagent.shared.quota.QuotaService;
import com.feng.fengaiagent.shared.quota.QuotaStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;

/**
 * 认证与配额的装配。存储实现按 app.auth.store 切换：
 * jdbc（默认，PostgreSQL）/ memory（兜底，重启丢账号与用量，仅开发演示）。
 */
@Configuration
@EnableConfigurationProperties(QuotaProperties.class)
public class AuthConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * 空的 UserDetailsService：只为关掉 Boot 的默认用户自动配置
     * （否则会生成随机密码并打"生产环境须修改"警告）。登录校验走 AuthService，不用它。
     */
    @Bean
    public UserDetailsService userDetailsService() {
        return new InMemoryUserDetailsManager();
    }

    @Bean
    public UserStore userStore(@Value("${app.auth.store:jdbc}") String store, JdbcTemplate jdbcTemplate) {
        return "memory".equalsIgnoreCase(store) ? new InMemoryUserStore() : new JdbcUserStore(jdbcTemplate);
    }

    @Bean
    public QuotaStore quotaStore(@Value("${app.auth.store:jdbc}") String store, JdbcTemplate jdbcTemplate) {
        return "memory".equalsIgnoreCase(store) ? new InMemoryQuotaStore() : new JdbcQuotaStore(jdbcTemplate);
    }

    @Bean
    public AuthService authService(UserStore userStore, PasswordEncoder passwordEncoder) {
        return new AuthService(userStore, passwordEncoder);
    }

    @Bean
    public QuotaService quotaService(QuotaStore quotaStore, QuotaProperties quotaProperties) {
        return new QuotaService(quotaStore, quotaProperties);
    }

    /**
     * 登录/注册按 IP 限流：每分钟 5 次
     */
    @Bean
    public IpRateLimiter authIpRateLimiter() {
        return new IpRateLimiter(5, 60_000L);
    }

    /**
     * MCP 令牌存储：与 userStore/quotaStore 同口径按 app.auth.store 切换
     */
    @Bean
    public McpTokenStore mcpTokenStore(@Value("${app.auth.store:jdbc}") String store, JdbcTemplate jdbcTemplate) {
        return "memory".equalsIgnoreCase(store) ? new InMemoryMcpTokenStore() : new JdbcMcpTokenStore(jdbcTemplate);
    }

    @Bean
    public McpTokenService mcpTokenService(McpTokenStore mcpTokenStore,
                                           @Value("${app.mcp.public-url:http://localhost:8128/sse}") String publicUrl) {
        return new McpTokenService(mcpTokenStore, publicUrl);
    }

    /**
     * 网关内省接口按 IP 限流：每分钟 60 次（网关有 60s 缓存，正常流量远低于此）
     */
    @Bean
    public IpRateLimiter mcpVerifyRateLimiter() {
        return new IpRateLimiter(60, 60_000L);
    }
}