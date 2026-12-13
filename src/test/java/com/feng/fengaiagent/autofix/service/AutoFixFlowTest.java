package com.feng.fengaiagent.autofix.service;

import com.feng.fengaiagent.autofix.model.Evidence;
import com.feng.fengaiagent.autofix.model.FixStage;
import com.feng.fengaiagent.autofix.model.FixTicket;
import com.feng.fengaiagent.autofix.model.TicketStatus;
import com.feng.fengaiagent.autofix.mock.MockDataInitializer;
import com.feng.fengaiagent.autofix.mock.MockLogService;
import com.feng.fengaiagent.autofix.mock.MockTicketSystem;
import com.feng.fengaiagent.autofix.store.TicketQueue;
import com.feng.fengaiagent.autofix.scenario.ScenarioRunner;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 不依赖 AI 模型的全流程测试：验证领单兜底、拿日志、证据校验、最小变更、提交、验证、人工确认和流转的规矩
 */
class AutoFixFlowTest {

    @TempDir
    Path base;

    private TicketQueue queue;
    private MockTicketSystem ticketSystem;
    private MockLogService logService;
    private TicketClaimService claimService;
    private LogCollectService logCollectService;
    private EvidenceValidator validator;
    private CodeFixService codeFixService;
    private VerifyService verifyService;

    @BeforeEach
    void setUp() {
        queue = new TicketQueue(base);
        ticketSystem = new MockTicketSystem();
        logService = new MockLogService(base);
        ScenarioRunner runner = new ScenarioRunner(base);
        new MockDataInitializer(queue, ticketSystem, logService, runner).reset();
        claimService = new TicketClaimService(queue, ticketSystem, runner);
        logCollectService = new LogCollectService(queue, logService, runner);
        validator = new EvidenceValidator();
        codeFixService = new CodeFixService(runner);
        verifyService = new VerifyService(queue, runner);
    }

    @Test
    void claimFallsBackFromQueueToTicketSystemToSkippedTickets() {
        TicketClaimService.ClaimResult first = claimService.claim("run-1");
        TicketClaimService.ClaimResult second = claimService.claim("run-2");
        assertEquals("BUG-001", first.ticket().getId());
        assertEquals(TicketClaimService.SOURCE_QUEUE, first.source());
        assertEquals("BUG-002", second.ticket().getId());

        TicketClaimService.ClaimResult third = claimService.claim("run-3");
        assertEquals(TicketClaimService.SOURCE_TICKET_SYSTEM, third.source());
        assertEquals(0, ticketSystem.remaining());
        assertEquals(6, queue.all().size());
        assertTrue(third.ticket().getHistory().stream().anyMatch(h -> "拉取新单".equals(h.getAction())));

        TicketClaimService.ClaimResult fourth = claimService.claim("run-4");
        // 第 3 次运行已把工单系统的单子追加进队列表，所以这一张来自队列表
        assertEquals(TicketClaimService.SOURCE_QUEUE, fourth.source());
        assertEquals("BUG-004", fourth.ticket().getId());

        TicketClaimService.ClaimResult fifth = claimService.claim("run-5");
        assertEquals("BUG-005", fifth.ticket().getId());
        assertEquals(TicketClaimService.SOURCE_SKIPPED, fifth.source());
        assertTrue(fifth.ticket().getHistory().stream()
                .anyMatch(h -> "复现确认".equals(h.getAction()) && h.getDetail().contains("接口端")));

        TicketClaimService.ClaimResult sixth = claimService.claim("run-6");
        assertEquals("BUG-006", sixth.ticket().getId());
        assertEquals(TicketStatus.IN_PROGRESS, sixth.ticket().getStatus());

        TicketClaimService.ClaimResult seventh = claimService.claim("run-7");
        assertNull(seventh.ticket());
        assertFalse(seventh.hasTicket());
    }

    @Test
    void expiredLogCodeTriggersReproduce() {
        FixTicket ticket = claimService.claim("run-1").ticket();
        assertEquals("BUG-001", ticket.getId());
        assertTrue(logService.download(ticket.getLogCode()).expired());
        String oldCode = ticket.getLogCode();

        LogCollectService.LogCollectResult result = logCollectService.collect("run-1", ticket);

        assertTrue(result.reproduced());
        assertTrue(result.logContent().contains("校验失败"));
        assertTrue(result.logContent().contains("[web]"));
        FixTicket updated = queue.get("BUG-001");
        assertTrue(!oldCode.equals(updated.getLogCode()));
        assertTrue(logService.download(updated.getLogCode()).success());
        assertEquals(FixStage.COLLECT_LOG, updated.getStage());
    }

    @Test
    void validLogCodeIsDownloadedDirectly() {
        claimService.claim("run-1");
        FixTicket ticket = claimService.claim("run-2").ticket();
        assertEquals("BUG-002", ticket.getId());

        LogCollectService.LogCollectResult result = logCollectService.collect("run-2", ticket);

        assertFalse(result.reproduced());
        assertTrue(result.logContent().contains("实际实付 160"));
        assertTrue(result.logContent().contains("[api]"));
    }

    @Test
    void evidenceValidatorRejectsUnsupportedClaims() {
        String log = "INFO [web] 优惠金额：40\nERROR [web] 校验失败：期望实付 100，实际实付 80";
        Map<String, String> sources = Map.of("src/OrderService.java",
                "int discount = coupon[1] * quantity;\n        ScenarioLogger.info(entry, \"优惠金额：\" + discount);");

        assertFalse(validator.validate("", List.of(), log, sources).passed());
        assertFalse(validator.validate("原因", List.of(), log, sources).passed());
        assertFalse(validator.validate("原因",
                List.of(Evidence.ofLog("x.log", "优惠金额：41"), Evidence.ofCode("src/OrderService.java", "coupon[1]")),
                log, sources).passed(), "日志原话不存在，应被打回");
        assertFalse(validator.validate("原因",
                List.of(Evidence.ofLog("x.log", "优惠金额：40"), Evidence.ofCode("src/OrderService.java", "discount = coupon.getAmount()")),
                log, sources).passed(), "代码原话不存在，应被打回");
        assertFalse(validator.validate("原因",
                List.of(Evidence.ofLog("x.log", "优惠金额：40")),
                log, sources).passed(), "只有日志依据，应被打回");
        assertFalse(validator.validate("原因",
                List.of(Evidence.ofCode("src/OrderService.java", "coupon[1] * quantity")),
                log, sources).passed(), "只有代码依据，应被打回");
        assertFalse(validator.validate("原因",
                List.of(Evidence.ofCode("src/NotFound.java", "coupon")),
                log, sources).passed(), "文件不存在，应被打回");

        EvidenceValidator.ValidationResult ok = validator.validate("优惠金额被乘以了商品数量",
                List.of(Evidence.ofLog("x.log", "优惠金额：40"),
                        Evidence.ofCode("src/OrderService.java", "int discount = coupon[1] * quantity;")),
                log, sources);
        assertTrue(ok.passed(), ok.reason());
    }

    @Test
    void patchCommitVerifyReviewFlow() throws Exception {
        FixTicket ticket = claimService.claim("run-1").ticket();
        String id = ticket.getId();
        LogCollectService.LogCollectResult logs = logCollectService.collect("run-1", ticket);

        // 不允许修改校验程序
        assertTrue(codeFixService.applyPatch(id, "test/Main.java", "class Main", "class MainX").startsWith("错误"));
        // 原文必须能在文件中找到
        assertTrue(codeFixService.applyPatch(id, "src/OrderService.java", "不存在的原文", "x").startsWith("错误"));

        // 改动过大：不允许提交
        StringBuilder bigChange = new StringBuilder("int discount = coupon[1];\n");
        for (int i = 0; i < 40; i++) {
            bigChange.append("// 多余的注释 ").append(i).append('\n');
        }
        assertEquals("已修改 src/OrderService.java",
                codeFixService.applyPatch(id, "src/OrderService.java", "int discount = coupon[1] * quantity;", bigChange.toString()));
        CodeFixService.ChangeCheck tooBig = codeFixService.checkChanges(id);
        assertFalse(tooBig.allowed());
        assertTrue(tooBig.detail().contains("超过上限"));
        codeFixService.discardChanges(id);
        assertTrue(codeFixService.checkChanges(id).detail().contains("没有任何改动"));

        // 最小改动：允许提交
        assertEquals("已修改 src/OrderService.java",
                codeFixService.applyPatch(id, "src/OrderService.java", "int discount = coupon[1] * quantity;", "int discount = coupon[1];"));
        CodeFixService.ChangeCheck check = codeFixService.checkChanges(id);
        assertTrue(check.allowed(), check.detail());
        assertEquals(1, check.files());
        assertEquals(2, check.lines());
        String commitResult = codeFixService.commit(id, "修复优惠金额按商品数量翻倍的问题");
        assertTrue(commitResult.contains("fix/" + id), commitResult);
        assertTrue(commitResult.contains("未推送"), commitResult);

        // 没走到人工确认这一步，不能确认
        assertThrows(IllegalStateException.class, () -> verifyService.review(id, true, "太早了"));

        // 验证并截图
        FixTicket verified = verifyService.verify("run-1", queue.get(id));
        assertEquals(TicketStatus.WAITING_HUMAN, verified.getStatus());
        assertEquals(FixStage.WAITING_HUMAN, verified.getStage());
        assertNotNull(verified.getScreenshotPath());
        assertTrue(Files.exists(Path.of(verified.getScreenshotPath())));

        // 没有人的确认，不能流转
        assertThrows(IllegalStateException.class, () -> verifyService.advance(id));

        // 人工确认通过后才流转
        FixTicket fixed = verifyService.review(id, true, "截图显示实付 100 元，修好了");
        assertEquals(TicketStatus.FIXED, fixed.getStatus());
        assertEquals(FixStage.ADVANCE, fixed.getStage());
        assertEquals("截图显示实付 100 元，修好了", fixed.getReviewComment());
        assertTrue(fixed.isReviewApproved());

        EvidenceValidator.ValidationResult evidence = validator.validate("优惠金额被乘以商品数量",
                List.of(Evidence.ofLog(logs.logFile(), "优惠金额：40"),
                        Evidence.ofCode("src/OrderService.java", "int discount = coupon[1] * quantity;")),
                logs.logContent(), Map.of("src/OrderService.java", "int discount = coupon[1] * quantity;"));
        assertTrue(evidence.passed());
    }

    @Test
    void humanCanRejectTheFix() {
        FixTicket ticket = claimService.claim("run-1").ticket();
        String id = ticket.getId();
        logCollectService.collect("run-1", ticket);
        codeFixService.applyPatch(id, "src/OrderService.java", "int discount = coupon[1] * quantity;", "int discount = coupon[1];");
        codeFixService.commit(id, "修复");
        verifyService.verify("run-1", queue.get(id));

        FixTicket rejected = verifyService.review(id, false, "还有问题");

        assertEquals(TicketStatus.REJECTED, rejected.getStatus());
        assertFalse(rejected.isReviewApproved());
        assertThrows(IllegalStateException.class, () -> verifyService.advance(id), "被打回后不能流转到已修复");
    }

    @Test
    void verificationWithoutAFixDoesNotReachHumanReview() {
        FixTicket ticket = claimService.claim("run-2").ticket();

        logCollectService.collect("run-2", ticket);
        FixTicket verified = verifyService.verify("run-2", queue.get(ticket.getId()));

        assertEquals(TicketStatus.IN_PROGRESS, verified.getStatus());
        assertEquals(FixStage.VERIFY, verified.getStage());
        assertThrows(IllegalStateException.class, () -> verifyService.review(ticket.getId(), true, null));
    }

    @Test
    void secondCommitStaysOnTheFixBranch() {
        FixTicket ticket = claimService.claim("run-2").ticket();
        String id = ticket.getId();
        logCollectService.collect("run-2", ticket);
        codeFixService.applyPatch(id, "src/OrderService.java", "int discount = coupon[1] * quantity;", "int discount = coupon[1];");
        codeFixService.commit(id, "第一次提交");
        codeFixService.applyPatch(id, "src/OrderService.java", "优惠券可用\");", "优惠券可用（整单只减一次）\");");
        String second = codeFixService.commit(id, "第二次提交");

        assertTrue(second.contains("fix/" + id), second);
    }
}
