package com.feng.fengaiagent.shared.quota;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 按 IP 的滑动窗口限流：登录/注册防爆破、防批量注册。
 * 内存实现（单机阶段够用），窗口 60 秒。
 */
public class IpRateLimiter {

    private final int maxPerWindow;
    private final long windowMillis;
    private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();

    public IpRateLimiter(int maxPerWindow, long windowMillis) {
        this.maxPerWindow = maxPerWindow;
        this.windowMillis = windowMillis;
    }

    /**
     * 尝试放行一次。超过窗口内上限返回 false。
     */
    public boolean tryAcquire(String ip) {
        long now = System.currentTimeMillis();
        Deque<Long> window = hits.computeIfAbsent(ip, k -> new ArrayDeque<>());
        synchronized (window) {
            while (!window.isEmpty() && now - window.peekFirst() > windowMillis) {
                window.pollFirst();
            }
            if (window.size() >= maxPerWindow) {
                return false;
            }
            window.addLast(now);
            return true;
        }
    }

    /**
     * 清掉过期 IP 的窗口，防内存缓慢增长（登录接口每次调用顺带清理）
     */
    public void evictExpired() {
        long now = System.currentTimeMillis();
        hits.entrySet().removeIf(e -> {
            Deque<Long> window = e.getValue();
            synchronized (window) {
                return window.isEmpty() || now - window.peekLast() > windowMillis;
            }
        });
    }
}