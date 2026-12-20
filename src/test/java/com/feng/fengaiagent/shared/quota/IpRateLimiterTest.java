package com.feng.fengaiagent.shared.quota;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 登录/注册 IP 限流离线测试：窗口内上限、按 IP 隔离、过期恢复。
 */
class IpRateLimiterTest {

    @Test
    void 窗口内超过上限拒绝() {
        IpRateLimiter limiter = new IpRateLimiter(3, 60_000);
        assertTrue(limiter.tryAcquire("1.1.1.1"));
        assertTrue(limiter.tryAcquire("1.1.1.1"));
        assertTrue(limiter.tryAcquire("1.1.1.1"));
        assertFalse(limiter.tryAcquire("1.1.1.1"));
        // 别的 IP 不受影响
        assertTrue(limiter.tryAcquire("2.2.2.2"));
    }

    @Test
    void 窗口过期后恢复放行() throws InterruptedException {
        IpRateLimiter limiter = new IpRateLimiter(1, 30);
        assertTrue(limiter.tryAcquire("1.1.1.1"));
        assertFalse(limiter.tryAcquire("1.1.1.1"));
        Thread.sleep(50);
        assertTrue(limiter.tryAcquire("1.1.1.1"), "窗口滑过后应恢复");
        limiter.evictExpired();
    }
}
