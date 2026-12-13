package com.feng.fengaiagent.autofix.store;

import com.feng.fengaiagent.autofix.model.FixStage;
import com.feng.fengaiagent.autofix.model.FixTicket;
import com.feng.fengaiagent.autofix.model.TicketStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TicketQueueTest {

    @TempDir
    Path base;

    private TicketQueue queue;

    @BeforeEach
    void setUp() {
        queue = new TicketQueue(base);
    }

    @Test
    void appendThenReadBack() {
        queue.append(List.of(ticket("BUG-001"), ticket("BUG-002")));

        List<FixTicket> all = queue.all();
        assertEquals(2, all.size());
        assertEquals("BUG-001", all.get(0).getId());
        assertEquals(TicketStatus.PENDING, all.get(0).getStatus());
    }

    @Test
    void dataSurvivesNewInstance() {
        queue.append(List.of(ticket("BUG-001")));

        TicketQueue anotherInstance = new TicketQueue(base);
        FixTicket ticket = anotherInstance.get("BUG-001");
        assertNotNull(ticket);
        assertEquals(TicketStatus.PENDING, ticket.getStatus());
    }

    @Test
    void claimMarksInProgressWithRunId() {
        queue.append(List.of(ticket("BUG-001")));

        FixTicket claimed = queue.claimNextTicket("run-A");

        assertNotNull(claimed);
        assertEquals("BUG-001", claimed.getId());
        assertEquals(TicketStatus.IN_PROGRESS, claimed.getStatus());
        assertEquals("run-A", claimed.getOwnerRunId());
        assertEquals(FixStage.CLAIM, claimed.getStage());
        assertEquals(1, claimed.getHistory().size());
        assertEquals("领单", claimed.getHistory().get(0).getAction());
        assertTrue(queue.isOwnedBy("BUG-001", "run-A"));
        assertFalse(queue.isOwnedBy("BUG-001", "run-B"));
    }

    @Test
    void claimReturnsNullWhenNothingPending() {
        queue.append(List.of(ticket("BUG-001")));
        queue.claimNextTicket("run-A");

        assertNull(queue.claimNextTicket("run-B"));
    }

    @Test
    void claimMovesOnWhenTicketTakenByAnotherInstanceBetweenPickAndWrite() {
        queue.append(List.of(ticket("BUG-001"), ticket("BUG-002")));
        AtomicInteger hookCalls = new AtomicInteger();
        TicketQueue slowQueue = new TicketQueue(base) {
            @Override
            protected void onAfterPick() {
                // A 挑中了 BUG-001，还没来得及写入时，B 抢先把 BUG-001 领走
                if (hookCalls.incrementAndGet() == 1) {
                    FixTicket takenByOther = new TicketQueue(base).claimNextTicket("run-B");
                    assertNotNull(takenByOther);
                    assertEquals("BUG-001", takenByOther.getId());
                }
            }
        };

        FixTicket claimed = slowQueue.claimNextTicket("run-A");

        assertNotNull(claimed);
        assertEquals("BUG-002", claimed.getId());
        assertEquals("run-A", claimed.getOwnerRunId());
        assertEquals("run-B", queue.get("BUG-001").getOwnerRunId());
    }

    @Test
    void recheckDetectsOverwrittenOwner() {
        queue.append(List.of(ticket("BUG-001")));
        FixTicket claimed = queue.claimNextTicket("run-A");
        assertTrue(queue.isOwnedBy("BUG-001", "run-A"));

        // 模拟另一个实例覆盖了领单记录
        claimed.setOwnerRunId("run-B");
        queue.update(claimed);

        assertFalse(queue.isOwnedBy("BUG-001", "run-A"));
        assertTrue(queue.isOwnedBy("BUG-001", "run-B"));
    }

    @Test
    void twoInstancesClaimingConcurrentlyNeverShareATicket() throws InterruptedException {
        for (int i = 1; i <= 6; i++) {
            queue.append(List.of(ticket(String.format("BUG-%03d", i))));
        }
        int threads = 3;
        CountDownLatch start = new CountDownLatch(1);
        List<String> claimedIds = new CopyOnWriteArrayList<>();
        List<Thread> workers = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            final String runId = "run-" + t;
            Thread worker = new Thread(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                TicketQueue instance = new TicketQueue(base);
                while (true) {
                    FixTicket ticket = instance.claimNextTicket(runId);
                    if (ticket == null) {
                        break;
                    }
                    claimedIds.add(ticket.getId());
                }
            });
            workers.add(worker);
            worker.start();
        }
        start.countDown();
        for (Thread worker : workers) {
            worker.join();
        }

        assertEquals(6, claimedIds.size());
        assertEquals(6, claimedIds.stream().distinct().count());
        for (FixTicket ticket : queue.all()) {
            assertEquals(TicketStatus.IN_PROGRESS, ticket.getStatus());
            assertNotNull(ticket.getOwnerRunId());
        }
    }

    @Test
    void appendIgnoresDuplicates() {
        queue.append(List.of(ticket("BUG-001")));
        queue.append(List.of(ticket("BUG-001")));
        assertEquals(1, queue.all().size());
    }

    @Test
    void findByStatusAndClear() {
        FixTicket pending = ticket("BUG-001");
        FixTicket skipped = ticket("BUG-002");
        skipped.setStatus(TicketStatus.SKIPPED);
        queue.append(List.of(pending, skipped));

        assertEquals(1, queue.findByStatus(TicketStatus.PENDING).size());
        assertEquals(1, queue.findByStatus(TicketStatus.SKIPPED).size());
        assertEquals(Collections.emptyList(), queue.findByStatus(TicketStatus.FIXED));

        queue.clear();
        assertEquals(0, queue.all().size());
    }

    private FixTicket ticket(String id) {
        FixTicket ticket = new FixTicket();
        ticket.setId(id);
        ticket.setTitle("测试单子 " + id);
        ticket.setScenarioId("coupon");
        ticket.setEntry("web");
        return ticket;
    }
}
