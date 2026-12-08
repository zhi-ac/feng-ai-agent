package com.feng.fengaiagent.autofix.service;

import com.feng.fengaiagent.autofix.model.FixTicket;
import com.feng.fengaiagent.autofix.model.FixStage;
import com.feng.fengaiagent.autofix.model.TicketStatus;
import com.feng.fengaiagent.autofix.mock.MockTicketSystem;
import com.feng.fengaiagent.autofix.mock.TicketQueue;
import com.feng.fengaiagent.autofix.scenario.ScenarioRunResult;
import com.feng.fengaiagent.autofix.scenario.ScenarioRunner;
import lombok.extern.slf4j.Slf4j;

import java.util.List;

/**
 * 领单服务（流程第一步）
 * <p>
 * 领单顺序是一套兜底策略：
 * 1. 从队列表领一张"待处理"的单子（带防抢）；
 * 2. 没有就到工单系统拉取新单子并追加到队列表，再领一次；
 * 3. 还没有就翻之前因为"只在页面端出现"而跳过的旧单子，先确认接口端是否有同样的问题。
 */
@Slf4j
public class TicketClaimService {

    /** 单子来源 */
    public static final String SOURCE_QUEUE = "QUEUE";
    public static final String SOURCE_TICKET_SYSTEM = "TICKET_SYSTEM";
    public static final String SOURCE_SKIPPED = "SKIPPED";

    private final TicketQueue queue;
    private final MockTicketSystem ticketSystem;
    private final ScenarioRunner scenarioRunner;

    public TicketClaimService(TicketQueue queue, MockTicketSystem ticketSystem, ScenarioRunner scenarioRunner) {
        this.queue = queue;
        this.ticketSystem = ticketSystem;
        this.scenarioRunner = scenarioRunner;
    }

    /**
     * 领单结果
     *
     * @param ticket 领到的单子（没有可领的单子时为 null）
     * @param source 单子来源
     * @param reason 没领到单子时的说明
     */
    public record ClaimResult(FixTicket ticket, String source, String reason) {
        public boolean hasTicket() {
            return ticket != null;
        }
    }

    /**
     * 领取一张单子
     *
     * @param runId 本次运行编号
     */
    public ClaimResult claim(String runId) {
        // 1. 队列表
        FixTicket ticket = queue.claimNextTicket(runId);
        if (ticket != null) {
            return new ClaimResult(ticket, SOURCE_QUEUE, "从队列表领到单子");
        }

        // 2. 工单系统
        List<FixTicket> pulled = ticketSystem.pullTickets();
        if (!pulled.isEmpty()) {
            queue.append(pulled);
            log.info("[{}] 从工单系统拉取到 {} 张新单子", runId, pulled.size());
            ticket = queue.claimNextTicket(runId);
            if (ticket != null) {
                ticket.addHistory(runId, "拉取新单", "从工单系统拉取到 " + pulled.size() + " 张新单子并领取其中一张");
                queue.update(ticket);
                return new ClaimResult(ticket, SOURCE_TICKET_SYSTEM, "从工单系统拉取到 " + pulled.size() + " 张新单子");
            }
        }

        // 3. 翻旧单：确认接口端是否有同样的问题
        for (FixTicket skipped : queue.findByStatus(TicketStatus.SKIPPED)) {
            FixTicket current = queue.get(skipped.getId());
            if (current == null || current.getStatus() != TicketStatus.SKIPPED) {
                continue;
            }
            String otherEntry = "web".equals(current.getEntry()) ? "api" : "web";
            scenarioRunner.prepareWorkspace(current.getId(), current.getScenarioId());
            ScenarioRunResult result = scenarioRunner.run(current.getId(),
                    ScenarioRunner.withEntry(current.getReproInput(), otherEntry), false);
            boolean reproduced = result.compiled() && !result.passed();
            if (reproduced) {
                current.setStatus(TicketStatus.PENDING);
                current.addHistory(runId, "复现确认",
                        "在" + ("api".equals(otherEntry) ? "接口端" : "页面端") + "重新操作后同样出现问题，重新进入队列");
                queue.update(current);
                FixTicket claimed = queue.claimNextTicket(runId);
                if (claimed != null) {
                    return new ClaimResult(claimed, SOURCE_SKIPPED, "翻到旧单 " + current.getId() + "，确认另一个入口也有同样的问题");
                }
            } else {
                current.addHistory(runId, "复现确认",
                        "在" + ("api".equals(otherEntry) ? "接口端" : "页面端") + "重新操作后未复现，继续跳过");
                queue.update(current);
            }
        }
        return new ClaimResult(null, null, "没有可领的单子");
    }

    /**
     * 进入下一阶段
     */
    public static void moveToStage(FixTicket ticket, FixStage stage, String runId, String detail) {
        ticket.setStage(stage);
        ticket.addHistory(runId, "进入阶段：" + stage.getLabel(), detail);
    }
}
