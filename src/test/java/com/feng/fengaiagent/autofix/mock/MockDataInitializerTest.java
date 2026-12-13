package com.feng.fengaiagent.autofix.mock;

import com.feng.fengaiagent.autofix.AutofixPaths;
import com.feng.fengaiagent.autofix.model.FixTicket;
import com.feng.fengaiagent.autofix.model.LogDownloadResult;
import com.feng.fengaiagent.autofix.model.TicketStatus;
import com.feng.fengaiagent.autofix.scenario.ScenarioRunner;
import com.feng.fengaiagent.autofix.store.TicketQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MockDataInitializerTest {

    @TempDir
    Path base;

    private TicketQueue queue;
    private MockTicketSystem ticketSystem;
    private MockLogService logService;
    private MockDataInitializer initializer;

    @BeforeEach
    void setUp() {
        queue = new TicketQueue(base);
        ticketSystem = new MockTicketSystem();
        logService = new MockLogService(base);
        initializer = new MockDataInitializer(queue, ticketSystem, logService, new ScenarioRunner(base));
    }

    @Test
    void resetSeedsQueueAndTicketSystem() {
        initializer.reset();

        List<FixTicket> all = queue.all();
        assertEquals(4, all.size());
        assertEquals(2, queue.findByStatus(TicketStatus.PENDING).size());
        assertEquals(2, queue.findByStatus(TicketStatus.SKIPPED).size());
        assertEquals(2, ticketSystem.remaining());
    }

    @Test
    void firstPendingTicketHasExpiredLogCode() {
        initializer.reset();
        FixTicket bug001 = queue.get("BUG-001");

        assertEquals(TicketStatus.PENDING, bug001.getStatus());
        assertTrue(logService.download(bug001.getLogCode()).expired());
    }

    @Test
    void secondPendingTicketHasValidLogCode() {
        initializer.reset();
        FixTicket bug002 = queue.get("BUG-002");

        LogDownloadResult result = logService.download(bug002.getLogCode());
        assertTrue(result.success());
        assertTrue(result.content().contains("api"));
    }

    @Test
    void skippedTicketsRecordReasonAndReproInput() {
        initializer.reset();
        for (String id : List.of("BUG-005", "BUG-006")) {
            FixTicket ticket = queue.get(id);
            assertEquals(TicketStatus.SKIPPED, ticket.getStatus());
            assertEquals("只在页面端出现", ticket.getSkippedReason());
            assertNotNull(ticket.getReproInput());
            assertEquals(1, ticket.getHistory().size());
        }
    }

    @Test
    void ticketSystemTicketsBecomePendingAfterPull() {
        initializer.reset();
        List<FixTicket> pulled = ticketSystem.pullTickets();

        assertEquals(2, pulled.size());
        queue.append(pulled);
        assertEquals(4, queue.findByStatus(TicketStatus.PENDING).size());
        assertEquals(0, ticketSystem.remaining());
        assertFalse(pulled.get(0).getLogCode().isEmpty());
    }

    @Test
    void resetTwiceRestoresSameState() {
        initializer.reset();
        queue.claimNextTicket("run-A");
        ticketSystem.pullTickets();

        initializer.reset();

        assertEquals(4, queue.all().size());
        assertEquals(2, queue.findByStatus(TicketStatus.PENDING).size());
        assertEquals(2, ticketSystem.remaining());
    }

    @Test
    void seededLogsShowTheReportedSymptoms() throws IOException {
        initializer.reset();
        Map<String, String> expectedActualPay = new LinkedHashMap<>();
        expectedActualPay.put("BUG-001", "实际实付 80");
        expectedActualPay.put("BUG-002", "实际实付 160");
        expectedActualPay.put("BUG-005", "实际实付 0");
        expectedActualPay.put("BUG-006", "实际实付 90");
        for (FixTicket ticket : queue.all()) {
            LogDownloadResult download = logService.download(ticket.getLogCode());
            String log;
            if (download.expired()) {
                // BUG-001 和两张已跳过的旧单子，提取码是故意过期的；直接读日志文件核对内容
                String logFile = logService.latestEntryOf(ticket.getId()).getLogFile();
                log = Files.readString(AutofixPaths.logDir(base).resolve(logFile));
            } else {
                log = download.content();
            }
            assertTrue(log.contains(expectedActualPay.get(ticket.getId())),
                    ticket.getId() + " 的日志应包含 " + expectedActualPay.get(ticket.getId()) + "，实际日志：\n" + log);
            assertTrue(log.contains("校验失败"));
            assertTrue(log.contains("[" + ticket.getEntry() + "]"));
        }
        for (FixTicket ticket : queue.all()) {
            assertEquals(ticket.getId().equals("BUG-002"), !logService.download(ticket.getLogCode()).expired(),
                    ticket.getId() + " 只有 BUG-002 的提取码应该是有效的");
        }
        for (FixTicket ticket : ticketSystem.pullTickets()) {
            String log = logService.download(ticket.getLogCode()).content();
            assertTrue(log.contains(ticket.getId().equals("BUG-003") ? "实际实付 20" : "实际实付 -150"));
        }
    }
}
