package com.feng.fengaiagent.autofix.service;

import com.feng.fengaiagent.autofix.model.FixStage;
import com.feng.fengaiagent.autofix.model.FixTicket;
import com.feng.fengaiagent.autofix.model.TicketStatus;
import com.feng.fengaiagent.autofix.store.TicketQueue;
import com.feng.fengaiagent.autofix.scenario.ScenarioRunResult;
import com.feng.fengaiagent.autofix.scenario.ScenarioRunner;
import lombok.extern.slf4j.Slf4j;

/**
 * 验证与人工确认（流程第五、六、七步）
 * <p>
 * 验证：把出问题的操作再走一遍，生成验证截图。
 * 人工判断：流程在这里暂停，由人查看截图判断是否修好，工具不能自己下结论。
 * 流转：只有人确认修好后，单子状态才会推进到"已修复"。
 */
@Slf4j
public class VerifyService {

    private final TicketQueue queue;
    private final ScenarioRunner scenarioRunner;

    public VerifyService(TicketQueue queue, ScenarioRunner scenarioRunner) {
        this.queue = queue;
        this.scenarioRunner = scenarioRunner;
    }

    /**
     * 验证并截图（流程第五步）
     * <p>
     * 校验通过后，单子进入"待人工确认"，流程暂停，等待人查看截图。
     *
     * @return 更新后的单子
     */
    public FixTicket verify(String runId, FixTicket ticket) {
        String entry = ticket.getEntry() == null ? "web" : ticket.getEntry();
        ScenarioRunResult result = scenarioRunner.run(ticket.getId(),
                ScenarioRunner.withEntry(ticket.getReproInput(), entry), true);
        ticket.setScreenshotPath(result.screenshotPath());
        if (result.screenshotPath() != null) {
            ticket.addHistory(runId, "验证截图", "已生成验证截图：" + result.screenshotPath());
        }
        if (result.passed()) {
            TicketClaimService.moveToStage(ticket, FixStage.WAITING_HUMAN, runId,
                    "重新操作后校验通过，实付 " + result.result().get("pay") + " 元，等待人工确认");
            ticket.setStatus(TicketStatus.WAITING_HUMAN);
            ticket.setReviewApproved(false);
        } else {
            TicketClaimService.moveToStage(ticket, FixStage.VERIFY, runId,
                    "重新操作后校验未通过：" + (result.error() != null ? result.error() : "实付 " + result.result().get("pay") + " 元"));
        }
        queue.update(ticket);
        return ticket;
    }

    /**
     * 人工判断（流程第六步）：由人查看截图后给出结论
     *
     * @param ticketId 单号
     * @param approved 人是否认为已经修好
     * @param comment  人的备注
     * @return 更新后的单子
     */
    public FixTicket review(String ticketId, boolean approved, String comment) {
        FixTicket ticket = requireTicket(ticketId);
        if (ticket.getStatus() != TicketStatus.WAITING_HUMAN) {
            throw new IllegalStateException("单子 " + ticketId + " 当前状态是" + ticket.getStatus().getLabel()
                    + "，还没有走到人工确认这一步");
        }
        ticket.setReviewApproved(approved);
        ticket.setReviewComment(comment);
        ticket.addHistory("human", approved ? "人工确认通过" : "人工打回", comment);
        if (approved) {
            advance(ticket);
        } else {
            ticket.setStatus(TicketStatus.REJECTED);
            TicketClaimService.moveToStage(ticket, FixStage.ROOT_CAUSE, "human", "人工打回，需要重新排查");
        }
        queue.update(ticket);
        return ticket;
    }

    /**
     * 流转单子（流程第七步）：把"待人工确认"的单子推进到"已修复"
     * <p>
     * 必须持有人的确认，否则拒绝流转。
     */
    public FixTicket advance(String ticketId) {
        FixTicket ticket = requireTicket(ticketId);
        if (ticket.getStatus() != TicketStatus.WAITING_HUMAN) {
            throw new IllegalStateException("单子 " + ticketId + " 当前状态是" + ticket.getStatus().getLabel() + "，不能流转");
        }
        advance(ticket);
        queue.update(ticket);
        return ticket;
    }

    private void advance(FixTicket ticket) {
        if (!ticket.isReviewApproved()) {
            throw new IllegalStateException("单子 " + ticket.getId() + " 尚未经过人工确认，不能流转");
        }
        TicketClaimService.moveToStage(ticket, FixStage.ADVANCE, "human", "人工确认已修好，状态推进到已修复");
        ticket.setStatus(TicketStatus.FIXED);
    }

    /**
     * 待人工确认的单子
     */
    public java.util.List<FixTicket> pendingReview() {
        return queue.findByStatus(TicketStatus.WAITING_HUMAN);
    }

    private FixTicket requireTicket(String ticketId) {
        FixTicket ticket = queue.get(ticketId);
        if (ticket == null) {
            throw new IllegalArgumentException("单子不存在：" + ticketId);
        }
        return ticket;
    }
}
