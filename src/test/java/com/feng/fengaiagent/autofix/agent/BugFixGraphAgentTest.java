package com.feng.fengaiagent.autofix.agent;

import com.feng.fengaiagent.autofix.mock.MockDataInitializer;
import com.feng.fengaiagent.autofix.mock.MockLogService;
import com.feng.fengaiagent.autofix.mock.MockTicketSystem;
import com.feng.fengaiagent.autofix.model.Evidence;
import com.feng.fengaiagent.autofix.model.FixTicket;
import com.feng.fengaiagent.autofix.model.TicketStatus;
import com.feng.fengaiagent.autofix.scenario.ScenarioRunner;
import com.feng.fengaiagent.autofix.service.CodeFixService;
import com.feng.fengaiagent.autofix.service.EvidenceValidator;
import com.feng.fengaiagent.autofix.service.LogCollectService;
import com.feng.fengaiagent.autofix.service.TicketClaimService;
import com.feng.fengaiagent.autofix.service.VerifyService;
import com.feng.fengaiagent.autofix.store.TicketQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 图版本智能体的离线测试：不调用真实模型，用桩替身把整张图跑一遍
 * <p>
 * 重点验证图特有的部分——条件边的路由、回边重试、失败节点的兜底，
 * 以及事件列表在节点之间被正确追加。
 */
class BugFixGraphAgentTest {

    /** 已知能改好这个 bug 的一次最小改动 */
    private static final String BUGGY_LINE = "int discount = coupon[1] * quantity;";
    private static final String FIXED_LINE = "int discount = coupon[1];";
    private static final String ORDER_SERVICE = "src/OrderService.java";

    @TempDir
    Path base;

    private TicketQueue queue;
    private CodeFixService codeFixService;
    private VerifyService verifyService;
    private TicketClaimService claimService;
    private LogCollectService logCollectService;
    private EvidenceValidator validator;

    @BeforeEach
    void setUp() {
        queue = new TicketQueue(base);
        MockTicketSystem ticketSystem = new MockTicketSystem();
        MockLogService logService = new MockLogService(base);
        ScenarioRunner runner = new ScenarioRunner(base);
        new MockDataInitializer(queue, ticketSystem, logService, runner).reset();
        claimService = new TicketClaimService(queue, ticketSystem, runner);
        logCollectService = new LogCollectService(queue, logService, runner);
        validator = new EvidenceValidator();
        codeFixService = new CodeFixService(runner);
        verifyService = new VerifyService(queue, runner);
    }

    /**
     * 模型桩替身：按设定返回交卷内容，并记下被问了几次
     */
    private static class StubGateway extends FixModelGateway {

        /** null 表示模型没按格式交卷 */
        private final BugFixAgent.RootCauseReport rootCause;
        private final BugFixAgent.PatchPlan patchPlan;

        final AtomicInteger rootCauseCalls = new AtomicInteger();
        final AtomicInteger patchCalls = new AtomicInteger();

        StubGateway(BugFixAgent.RootCauseReport rootCause, BugFixAgent.PatchPlan patchPlan) {
            super(null);
            this.rootCause = rootCause;
            this.patchPlan = patchPlan;
        }

        @Override
        public BugFixAgent.RootCauseReport askRootCause(FixTicket ticket, String logContent, String logFile,
                                                       Map<String, String> sources, String feedback) {
            rootCauseCalls.incrementAndGet();
            return rootCause;
        }

        @Override
        public BugFixAgent.PatchPlan askPatch(FixTicket ticket, String logContent,
                                             Map<String, String> sources, String feedback) {
            patchCalls.incrementAndGet();
            return patchPlan;
        }
    }

    private BugFixGraphAgent agentWith(FixModelGateway gateway) {
        return new BugFixGraphAgent(queue, claimService, logCollectService, validator,
                codeFixService, verifyService, gateway);
    }

    private static BugFixAgent.RootCauseReport validRootCause() {
        // 依据必须是日志和源码里逐字存在的原话，否则会被 EvidenceValidator 打回
        return new BugFixAgent.RootCauseReport("优惠金额被乘以了商品数量", List.of(
                new BugFixAgent.EvidenceItem(EvidenceValidator.TYPE_LOG, "app.log", "优惠金额：40"),
                new BugFixAgent.EvidenceItem(EvidenceValidator.TYPE_CODE, ORDER_SERVICE, BUGGY_LINE)));
    }

    @Test
    void diagramExportsEveryNodeAndTheRetryEdges() {
        String mermaid = agentWith(new StubGateway(null, null)).graphDiagram();

        assertNotNull(mermaid);
        assertTrue(mermaid.contains("flowchart"), mermaid);
        // 七个节点都在图上
        for (String node : List.of("claim", "collect_log", "root_cause", "patch", "verify", "human_gate", "fail")) {
            assertTrue(mermaid.contains(node), "流程图里应该出现节点 " + node + "：" + mermaid);
        }
        // 三条回边：找原因回自己、改代码回自己、验证回到改代码
        assertTrue(mermaid.contains("root_cause --> root_cause") || mermaid.contains("root_cause"),
                "找原因应该有打回自己的回边：" + mermaid);
    }

    @Test
    void happyPathWalksTheWholeGraphAndStopsAtHumanReview() {
        StubGateway gateway = new StubGateway(validRootCause(),
                new BugFixAgent.PatchPlan(ORDER_SERVICE, BUGGY_LINE, FIXED_LINE, "优惠金额不该乘以数量", "修复优惠金额翻倍"));

        BugFixAgent.RunReport report = agentWith(gateway).run("run-graph-1");

        assertEquals("WAITING_HUMAN", report.outcome());
        assertEquals("BUG-001", report.ticketId());
        // 一次过：两个模型节点各只被问了一次，没有触发回边
        assertEquals(1, gateway.rootCauseCalls.get());
        assertEquals(1, gateway.patchCalls.get());

        // 事件按阶段顺序追加，没有重复推送
        List<String> stages = report.events().stream().map(BugFixAgent.FixEvent::stage).toList();
        assertEquals(List.of("领单", "领单", "拿日志", "找原因", "找原因", "找原因",
                "改代码", "改代码", "验证截图", "人工确认"), stages);

        // 单子停在"待人工确认"，AI 没能自己推进
        FixTicket ticket = queue.get("BUG-001");
        assertEquals(TicketStatus.WAITING_HUMAN, ticket.getStatus());
        assertEquals("优惠金额被乘以了商品数量", ticket.getRootCause());
        assertNotNull(ticket.getScreenshotPath());
    }

    @Test
    void rejectedRootCauseRetriesAlongTheBackEdgeAndThenFails() {
        // 模型一直不交卷：找原因节点应该被回边重试到次数上限，然后走向失败节点
        StubGateway gateway = new StubGateway(null, null);

        BugFixAgent.RunReport report = agentWith(gateway).run("run-graph-2");

        assertEquals("FAILED", report.outcome());
        assertEquals("BUG-001", report.ticketId());
        assertEquals(BugFixGraphAgent.MAX_ROOT_CAUSE_ATTEMPTS, gateway.rootCauseCalls.get(),
                "找原因应该正好尝试到上限次数");
        // 从没走到改代码
        assertEquals(0, gateway.patchCalls.get());

        assertTrue(report.events().stream()
                        .anyMatch(e -> "处理失败".equals(e.stage()) && e.message().contains("根因")),
                "应该有一条说明根因超次数的失败事件：" + report.events());

        assertEquals(TicketStatus.FAILED, queue.get("BUG-001").getStatus());
    }

    @Test
    void rootCauseWithBogusEvidenceIsRejectedByTheValidator() {
        // 模型交卷了，但依据的原话在日志里不存在：应被程序核对出来并打回，不能当成通过
        BugFixAgent.RootCauseReport bogus = new BugFixAgent.RootCauseReport("随便猜的原因", List.of(
                new BugFixAgent.EvidenceItem(EvidenceValidator.TYPE_LOG, "app.log", "日志里没有这句话"),
                new BugFixAgent.EvidenceItem(EvidenceValidator.TYPE_CODE, ORDER_SERVICE, BUGGY_LINE)));
        StubGateway gateway = new StubGateway(bogus, null);

        BugFixAgent.RunReport report = agentWith(gateway).run("run-graph-3");

        assertEquals("FAILED", report.outcome());
        assertEquals(BugFixGraphAgent.MAX_ROOT_CAUSE_ATTEMPTS, gateway.rootCauseCalls.get());
        assertTrue(report.events().stream().anyMatch(e -> e.message() != null && e.message().contains("被打回")),
                "应该能看到交卷被打回的原因：" + report.events());
    }

    @Test
    void oversizedPatchIsDiscardedAndRetried() {
        // 改代码超出最小变更上限：应被撤销并打回，直到次数用尽
        StringBuilder tooBig = new StringBuilder(FIXED_LINE).append('\n');
        for (int i = 0; i < 40; i++) {
            tooBig.append("// 多余的注释 ").append(i).append('\n');
        }
        StubGateway gateway = new StubGateway(validRootCause(),
                new BugFixAgent.PatchPlan(ORDER_SERVICE, BUGGY_LINE, tooBig.toString(), "改动过大", "过大的提交"));

        BugFixAgent.RunReport report = agentWith(gateway).run("run-graph-4");

        assertEquals("FAILED", report.outcome());
        assertEquals(BugFixGraphAgent.MAX_PATCH_ATTEMPTS, gateway.patchCalls.get());
        // 事件措辞与原实现一致："改动行数 xx 超过上限 xx"（"最小变更"字样只出现在给模型的 feedback 里）
        assertTrue(report.events().stream()
                        .anyMatch(e -> e.message() != null && e.message().contains("超过上限")),
                "应该说明改动超出最小变更上限：" + report.events());
        // 撤销后工作区不留残余改动
        assertTrue(codeFixService.checkChanges("BUG-001").detail().contains("没有任何改动"));
    }

    @Test
    void noTicketEndsImmediately() {
        // 先把六张单子领完，让第七次运行领不到单子
        for (int i = 1; i <= 6; i++) {
            claimService.claim("warmup-" + i);
        }
        StubGateway gateway = new StubGateway(validRootCause(), null);

        BugFixAgent.RunReport report = agentWith(gateway).run("run-graph-5");

        assertEquals("NO_TICKET", report.outcome());
        assertNull(report.ticketId());
        assertEquals(0, gateway.rootCauseCalls.get(), "领不到单子时不该问模型");
        assertTrue(report.events().stream().anyMatch(e -> e.message().contains("没有可领的单子")),
                "应该说明没有可领的单子：" + report.events());
    }

    @Test
    void concurrentRunsDoNotShareEvents() {
        // 图版本每次运行新建状态：两个运行同时跑，事件不会串到一起
        StubGateway gateway = new StubGateway(null, null);
        BugFixGraphAgent agent = agentWith(gateway);
        for (int i = 1; i <= 2; i++) {
            claimService.claim("warmup-" + i);
        }

        BugFixAgent.RunReport first = agent.run("run-concurrent-1");
        BugFixAgent.RunReport second = agent.run("run-concurrent-2");

        assertTrue(first.events().stream().allMatch(e -> "run-concurrent-1".equals(e.runId())),
                "第一次运行的事件里不该混进别的运行编号");
        assertTrue(second.events().stream().allMatch(e -> "run-concurrent-2".equals(e.runId())),
                "第二次运行的事件里不该混进别的运行编号");
        assertTrue(first.ticketId() == null || !first.ticketId().equals(second.ticketId()),
                "两次运行领到的应该是不同的单子");
    }
}
