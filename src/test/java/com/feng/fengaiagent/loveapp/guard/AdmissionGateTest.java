package com.feng.fengaiagent.loveapp.guard;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 准入层核心行为测试（纯单测）：并发闸、过载丢免费保付费、许可归还。
 */
class AdmissionGateTest {

    private GuardProperties properties;
    private OverloadMonitor monitor;
    private AdmissionGate gate;

    @BeforeEach
    void setUp() {
        properties = new GuardProperties();
        properties.setMaxConcurrent(2);
        monitor = new OverloadMonitor(properties);
        gate = new AdmissionGate(properties, monitor);
        gate.start();
    }

    @AfterEach
    void tearDown() {
        gate.stop();
        monitor.stop();
    }

    private AdmissionGate.Permit admitGranted(AdmissionGate.Tier tier) throws InterruptedException {
        AdmissionGate.Admission admission = gate.admit(tier);
        Assertions.assertInstanceOf(AdmissionGate.Admission.Granted.class, admission);
        return ((AdmissionGate.Admission.Granted) admission).permit();
    }

    @Test
    void 并发闸_占满后新请求排队_归还后放行() throws Exception {
        AdmissionGate.Permit p1 = admitGranted(AdmissionGate.Tier.FREE);
        AdmissionGate.Permit p2 = admitGranted(AdmissionGate.Tier.FREE);
        Assertions.assertEquals(0, gate.availableSlots());

        CountDownLatch done = new CountDownLatch(1);
        Thread waiter = new Thread(() -> {
            try {
                AdmissionGate.Permit p3 = admitGranted(AdmissionGate.Tier.FREE);
                p3.close();
                done.countDown();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        waiter.start();
        Assertions.assertFalse(done.await(300, TimeUnit.MILLISECONDS), "占满时不应立即放行");
        p1.close();
        Assertions.assertTrue(done.await(3, TimeUnit.SECONDS), "归还许可后排队请求应放行");
        p2.close();
        waiter.join(3000);
    }

    @Test
    void 过载时_免费被拒_付费放行() throws Exception {
        // 用排队延迟信号制造过载：上报一条超阈样本
        monitor.recordQueueDelay(properties.getQueueDelayThresholdMillis() + 1000);
        Assertions.assertTrue(monitor.isOverloaded());

        AdmissionGate.Admission free = gate.admit(AdmissionGate.Tier.FREE);
        Assertions.assertInstanceOf(AdmissionGate.Admission.Rejected.class, free);
        Assertions.assertEquals(1, gate.rejectedCount());

        AdmissionGate.Permit paid = admitGranted(AdmissionGate.Tier.PAID);
        paid.close();
    }

    @Test
    void 许可重复close幂等_不放大并发() throws Exception {
        AdmissionGate.Permit p1 = admitGranted(AdmissionGate.Tier.FREE);
        AdmissionGate.Permit p2 = admitGranted(AdmissionGate.Tier.FREE);
        p1.close();
        p1.close(); // 重复归还不应多出空位
        Assertions.assertEquals(1, gate.availableSlots());
        p2.close();
        Assertions.assertEquals(2, gate.availableSlots());
    }

    @Test
    void 治理关闭_直通不排队() throws Exception {
        properties.setEnabled(false);
        List<AdmissionGate.Permit> permits = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            permits.add(admitGranted(AdmissionGate.Tier.FREE));
        }
        permits.forEach(AdmissionGate.Permit::close);
    }

    @Test
    void 全员FIFO_入队顺序即出队顺序() throws Exception {
        // 占满并发，让后续请求都进队列
        AdmissionGate.Permit p1 = admitGranted(AdmissionGate.Tier.FREE);
        AdmissionGate.Permit p2 = admitGranted(AdmissionGate.Tier.FREE);

        ExecutorService pool = Executors.newFixedThreadPool(3);
        List<String> order = java.util.Collections.synchronizedList(new ArrayList<>());
        CountDownLatch allDone = new CountDownLatch(3);
        // 先排两个免费，再排一个付费；释放后应按入队顺序出队
        pool.submit(() -> {
            try {
                AdmissionGate.Permit p = admitGranted(AdmissionGate.Tier.FREE);
                order.add("free1");
                p.close();
            } catch (InterruptedException ignored) {
            } finally {
                allDone.countDown();
            }
        });
        Thread.sleep(100);
        pool.submit(() -> {
            try {
                AdmissionGate.Permit p = admitGranted(AdmissionGate.Tier.FREE);
                order.add("free2");
                p.close();
            } catch (InterruptedException ignored) {
            } finally {
                allDone.countDown();
            }
        });
        Thread.sleep(100);
        pool.submit(() -> {
            try {
                AdmissionGate.Permit p = admitGranted(AdmissionGate.Tier.PAID);
                order.add("paid");
                p.close();
            } catch (InterruptedException ignored) {
            } finally {
                allDone.countDown();
            }
        });
        Thread.sleep(150);
        p1.close();
        p2.close();
        Assertions.assertTrue(allDone.await(5, TimeUnit.SECONDS));
        Assertions.assertEquals(List.of("free1", "free2", "paid"), order, "FIFO：按入队顺序出队");
        pool.shutdownNow();
    }

    @Test
    void 准入线_正常为0_过载抬到1() {
        Assertions.assertEquals(0, gate.admissionLevel());
        monitor.recordQueueDelay(properties.getQueueDelayThresholdMillis() + 1000);
        Assertions.assertEquals(1, gate.admissionLevel());
    }
}