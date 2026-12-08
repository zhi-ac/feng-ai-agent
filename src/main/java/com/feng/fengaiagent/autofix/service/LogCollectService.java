package com.feng.fengaiagent.autofix.service;

import com.feng.fengaiagent.autofix.model.FixStage;
import com.feng.fengaiagent.autofix.model.FixTicket;
import com.feng.fengaiagent.autofix.model.LogDownloadResult;
import com.feng.fengaiagent.autofix.mock.MockLogService;
import com.feng.fengaiagent.autofix.mock.TicketQueue;
import com.feng.fengaiagent.autofix.scenario.ScenarioRunResult;
import com.feng.fengaiagent.autofix.scenario.ScenarioRunner;
import lombok.extern.slf4j.Slf4j;

/**
 * 拿日志服务（流程第二步）
 * <p>
 * 用单子上的日志提取码下载日志；提取码过期时，模拟"重新操作一遍问题场景"，拿到新的日志和新的提取码。
 */
@Slf4j
public class LogCollectService {

    private final TicketQueue queue;
    private final MockLogService logService;
    private final ScenarioRunner scenarioRunner;

    public LogCollectService(TicketQueue queue, MockLogService logService, ScenarioRunner scenarioRunner) {
        this.queue = queue;
        this.logService = logService;
        this.scenarioRunner = scenarioRunner;
    }

    /**
     * 拿日志结果
     *
     * @param logContent 日志内容
     * @param logFile    日志文件名
     * @param reproduced 是否通过重新操作拿到的新日志
     * @param message    说明
     */
    public record LogCollectResult(String logContent, String logFile, boolean reproduced, String message) {
    }

    /**
     * 获取单子的日志
     *
     * @param runId  本次运行编号
     * @param ticket 已领到的单子
     */
    public LogCollectResult collect(String runId, FixTicket ticket) {
        LogDownloadResult download = logService.download(ticket.getLogCode());
        if (download.success()) {
            TicketClaimService.moveToStage(ticket, FixStage.COLLECT_LOG, runId, "提取码有效，直接下载日志");
            queue.update(ticket);
            return new LogCollectResult(download.content(), download.logFile(), false, "下载成功");
        }

        // 提取码过期或不存在：重新操作一遍问题场景
        String entry = ticket.getEntry() == null ? "web" : ticket.getEntry();
        ScenarioRunResult run = scenarioRunner.run(ticket.getId(),
                ScenarioRunner.withEntry(ticket.getReproInput(), entry), false);
        if (!run.compiled() || run.result() == null || run.result().isEmpty()) {
            String message = "重新操作失败：" + run.error();
            ticket.addHistory(runId, "重新操作", message);
            queue.update(ticket);
            return new LogCollectResult(null, null, false, message);
        }
        String newCode = logService.issue(ticket.getId(), ticket.getScenarioId(), entry,
                run.logContent(), MockLogService.DEFAULT_TTL);
        ticket.setLogCode(newCode);
        TicketClaimService.moveToStage(ticket, FixStage.COLLECT_LOG, runId,
                "提取码" + (download.expired() ? "已过期" : "不存在") + "，重新操作问题场景后获得新日志和新提取码 " + newCode);
        queue.update(ticket);
        LogDownloadResult fresh = logService.download(newCode);
        return new LogCollectResult(fresh.content(), fresh.logFile(), true,
                "提取码已过期，已重新操作一遍问题场景并获取新日志");
    }
}
