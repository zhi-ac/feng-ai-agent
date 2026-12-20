package com.feng.fengaiagent.shared.quota;

import java.time.LocalDate;
import java.util.Map;

/**
 * 配额判定：进模型之前扣减。超额时调用方负责拒绝（SSE 发 quota_exceeded 事件，同步接口 429）。
 * <p>
 * 先加后判：并发下可能多放进 limit 个请求中的最后一个（计数已到 limit+1 才拒绝），
 * 换来的是无锁、多实例安全；对"防刷爆"目标足够精确。
 */
public class QuotaService {

    private final QuotaStore store;
    private final QuotaProperties properties;

    public QuotaService(QuotaStore store, QuotaProperties properties) {
        this.store = store;
        this.properties = properties;
    }

    /**
     * 扣一次额度。返回 true 放行；false 超额（本次已计入用量，防止探测刷）。
     */
    public boolean tryAcquire(long userId, String tier, QuotaStore.Kind kind) {
        int used = store.incrementAndGet(userId, LocalDate.now(), kind);
        return used <= properties.limit(tier, kind);
    }

    /**
     * 今日剩余次数（/auth/me 展示用），不扣减
     */
    public Map<String, Object> remainingView(long userId, String tier) {
        LocalDate today = LocalDate.now();
        int chatUsed = store.used(userId, today, QuotaStore.Kind.CHAT);
        int taskUsed = store.used(userId, today, QuotaStore.Kind.TASK);
        int chatLimit = properties.limit(tier, QuotaStore.Kind.CHAT);
        int taskLimit = properties.limit(tier, QuotaStore.Kind.TASK);
        return Map.of(
                "chatRemaining", Math.max(0, chatLimit - chatUsed),
                "chatLimit", chatLimit,
                "taskRemaining", Math.max(0, taskLimit - taskUsed),
                "taskLimit", taskLimit);
    }

    /**
     * 超额提示文案（SSE 事件与 429 响应共用）
     */
    public static String exceededMessage(QuotaStore.Kind kind) {
        return kind == QuotaStore.Kind.CHAT
                ? "今日对话额度已用完，明天再来吧"
                : "今日智能体任务额度已用完，明天再来吧";
    }
}