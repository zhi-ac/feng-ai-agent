package com.feng.fengaiagent.shared.quota;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 配额判定离线测试：额度边界、tier 区分、对话/任务独立计数、剩余次数展示。
 */
class QuotaServiceTest {

    private static QuotaService service(int freeChat, int freeTask) {
        QuotaProperties props = new QuotaProperties();
        props.setFreeChatPerDay(freeChat);
        props.setFreeTaskPerDay(freeTask);
        return new QuotaService(new InMemoryQuotaStore(), props);
    }

    @Test
    void 额度内放行超过后拒绝() {
        QuotaService quota = service(2, 1);
        assertTrue(quota.tryAcquire(1L, "free", QuotaStore.Kind.CHAT));
        assertTrue(quota.tryAcquire(1L, "free", QuotaStore.Kind.CHAT));
        assertFalse(quota.tryAcquire(1L, "free", QuotaStore.Kind.CHAT), "第 3 次超额");
        assertFalse(quota.tryAcquire(1L, "free", QuotaStore.Kind.CHAT), "超额后持续拒绝");
    }

    @Test
    void 对话与任务独立计数用户之间互不影响() {
        QuotaService quota = service(1, 1);
        assertTrue(quota.tryAcquire(1L, "free", QuotaStore.Kind.CHAT));
        assertFalse(quota.tryAcquire(1L, "free", QuotaStore.Kind.CHAT));
        // 对话用完不影响任务；别的用户不受影响
        assertTrue(quota.tryAcquire(1L, "free", QuotaStore.Kind.TASK));
        assertTrue(quota.tryAcquire(2L, "free", QuotaStore.Kind.CHAT));
    }

    @Test
    void paid用户额度更高() {
        QuotaService quota = service(1, 1);
        assertFalse(quota.tryAcquire(1L, "free", QuotaStore.Kind.CHAT)
                && quota.tryAcquire(1L, "free", QuotaStore.Kind.CHAT));
        // paid 默认 500 次/天：连扣 10 次仍放行
        for (int i = 0; i < 10; i++) {
            assertTrue(quota.tryAcquire(2L, "paid", QuotaStore.Kind.CHAT));
        }
    }

    @Test
    void 剩余次数视图不扣减() {
        QuotaService quota = service(5, 3);
        quota.tryAcquire(1L, "free", QuotaStore.Kind.CHAT);
        Map<String, Object> view = quota.remainingView(1L, "free");
        assertEquals(4, view.get("chatRemaining"));
        assertEquals(5, view.get("chatLimit"));
        assertEquals(3, view.get("taskRemaining"));
        // 再查一次不变（只读）
        assertEquals(4, quota.remainingView(1L, "free").get("chatRemaining"));
    }

    @Test
    void 内存存储按天独立计数() {
        InMemoryQuotaStore store = new InMemoryQuotaStore();
        LocalDate today = LocalDate.now();
        assertEquals(1, store.incrementAndGet(1L, today, QuotaStore.Kind.CHAT));
        assertEquals(2, store.incrementAndGet(1L, today, QuotaStore.Kind.CHAT));
        // 换一天重新从 1 计
        assertEquals(1, store.incrementAndGet(1L, today.plusDays(1), QuotaStore.Kind.CHAT));
        assertEquals(2, store.used(1L, today, QuotaStore.Kind.CHAT));
        assertEquals(0, store.used(9L, today, QuotaStore.Kind.CHAT));
    }
}
