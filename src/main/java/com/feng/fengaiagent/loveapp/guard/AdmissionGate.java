package com.feng.fengaiagent.loveapp.guard;

import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * 准入层：FIFO 排队 + 数值准入线 + 并发闸 + 过载丢弃。
 * <p>
 * 平时全员公平排队（先来先服务），信号量管并发（同时最多 maxConcurrent 个模型调用在跑）。
 * 过载时（CPU / 排队延迟任一超阈）准入线从 0 抬到 1，级别低于线的请求入口直接拒，
 * 级别达标的请求照常排队——丢低级别保付费链路，而不是整体打挂（Load Shedding + Bulkhead）。
 * <p>
 * 未做 aging：持续过载下低级别请求被拒是预期行为（设计意图），不是饿死 bug。
 * <p>
 * 实现说明：等待者入 FIFO 队列后各自阻塞在自己的许可上；派发线程在有空位时
 * 唤醒队首。被拒/超时的等待者由派发线程顺手清出队列，防止队列膨胀。
 */
@Slf4j
public class AdmissionGate {

    /** 排队最长等待，超过按繁忙拒绝（防止无限堆积） */
    private static final long MAX_WAIT_MILLIS = 30_000;

    public enum Tier {
        FREE(0), PAID(1);

        private final int level;

        Tier(int level) {
            this.level = level;
        }

        /** 数值越大优先级越高；准入线以下被拒 */
        public int level() {
            return level;
        }

        public static Tier of(String value) {
            return "paid".equalsIgnoreCase(value) ? PAID : FREE;
        }
    }

    /** 准入结果：拿到许可（用完必须 release）或被拒 */
    public sealed interface Admission {
        record Granted(Permit permit) implements Admission {
        }

        record Rejected(String reason) implements Admission {
        }
    }

    /** 许可：close 即归还，重复 close 幂等 */
    public static final class Permit implements AutoCloseable {
        private final AtomicBoolean released = new AtomicBoolean(false);
        private final Semaphore semaphore;

        private Permit(Semaphore semaphore) {
            this.semaphore = semaphore;
        }

        @Override
        public void close() {
            if (released.compareAndSet(false, true)) {
                semaphore.release();
            }
        }
    }

    private static final class Waiter {
        final Tier tier;
        final long enqueuedAt = System.currentTimeMillis();
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final Semaphore granted = new Semaphore(0);
        volatile boolean abandoned;

        Waiter(Tier tier) {
            this.tier = tier;
        }
    }

    private final GuardProperties properties;
    private final OverloadMonitor monitor;
    private final Semaphore slots;
    private final LinkedBlockingQueue<Waiter> queue = new LinkedBlockingQueue<>();
    private final AtomicLong rejectedCount = new AtomicLong();
    private Thread dispatcher;
    private volatile boolean running;

    public AdmissionGate(GuardProperties properties, OverloadMonitor monitor) {
        this.properties = properties;
        this.monitor = monitor;
        this.slots = new Semaphore(properties.getMaxConcurrent());
    }

    public void start() {
        running = true;
        dispatcher = new Thread(this::dispatchLoop, "loveapp-admission-dispatcher");
        dispatcher.setDaemon(true);
        dispatcher.start();
    }

    public void stop() {
        running = false;
        if (dispatcher != null) {
            dispatcher.interrupt();
        }
    }

    /** 当前准入线：正常 0（全员可排），过载抬到 1（仅 level>=1 可入） */
    public int admissionLevel() {
        return monitor.isOverloaded() ? 1 : 0;
    }

    /**
     * 请求准入：先判准入线（级别不足直接拒），再入队等许可。
     * 返回 Granted 时调用方必须在流终止/异常/取消的所有路径上 close 许可。
     */
    public Admission admit(Tier tier) {
        if (!properties.isEnabled()) {
            return new Admission.Granted(new Permit(slots));
        }
        if (tier.level() < admissionLevel()) {
            rejectedCount.incrementAndGet();
            log.info("准入线拒绝低级别请求：admissionLevel={}, tier={}, cpu={}, queueP90={}ms",
                    admissionLevel(), tier, String.format("%.2f", monitor.cpuLoad()), monitor.queueDelayP90());
            return new Admission.Rejected("系统繁忙，请稍后再试");
        }
        Waiter waiter = new Waiter(tier);
        queue.add(waiter);
        try {
            if (!waiter.granted.tryAcquire(MAX_WAIT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                waiter.abandoned = true;
                queue.remove(waiter);
                rejectedCount.incrementAndGet();
                return new Admission.Rejected("排队超时，请稍后再试");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            waiter.abandoned = true;
            queue.remove(waiter);
            return new Admission.Rejected("请求被中断");
        }
        if (waiter.cancelled.get()) {
            // 出队瞬间准入线已抬高且级别不足：拒掉并归还刚拿到的空位
            slots.release();
            rejectedCount.incrementAndGet();
            return new Admission.Rejected("系统繁忙，请稍后再试");
        }
        monitor.recordQueueDelay(System.currentTimeMillis() - waiter.enqueuedAt);
        return new Admission.Granted(new Permit(slots));
    }

    private void dispatchLoop() {
        while (running) {
            try {
                // 队首无人就等；有人则先占一个空位再派发，没空位阻塞等归还
                Waiter head = queue.peek();
                if (head == null) {
                    Thread.sleep(20);
                    continue;
                }
                slots.acquire();
                Waiter waiter = queue.poll();
                if (waiter == null) {
                    slots.release();
                    continue;
                }
                if (waiter.abandoned) {
                    // 已超时/中断的等待者：归还空位，继续挑下一个
                    slots.release();
                    continue;
                }
                if (waiter.tier.level() < admissionLevel()) {
                    waiter.cancelled.set(true);
                }
                waiter.granted.release();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /** 供监控/测试观察 */
    public long rejectedCount() {
        return rejectedCount.get();
    }

    public int queueSize() {
        return queue.size();
    }

    public int availableSlots() {
        return slots.availablePermits();
    }

    /** 治理关闭时的直通包装 */
    public <T> T withAdmission(Tier tier, Supplier<T> action, Supplier<T> onRejected) {
        Admission admission = admit(tier);
        if (admission instanceof Admission.Rejected) {
            return onRejected.get();
        }
        try (Permit ignored = ((Admission.Granted) admission).permit()) {
            return action.get();
        }
    }
}