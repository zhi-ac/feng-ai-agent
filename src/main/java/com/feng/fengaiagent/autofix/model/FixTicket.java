package com.feng.fengaiagent.autofix.model;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 一张待修复的 bug 单子（队列表里的一条记录）
 */
@Data
public class FixTicket {

    /** 单号，例如 BUG-001 */
    private String id;

    /** 标题 */
    private String title;

    /** 问题描述：现象、操作步骤、期望结果 */
    private String description;

    /** 问题场景编号，例如 coupon（优惠券金额计算） */
    private String scenarioId;

    /** 单子上报的入口：web（页面端）或 api（接口端） */
    private String entry;

    /** 复现输入，格式：unitPrice=60;quantity=2;coupon=FULL_100_MINUS_20 */
    private String reproInput;

    /** 状态 */
    private TicketStatus status = TicketStatus.PENDING;

    /** 领走这张单子的运行编号 */
    private String ownerRunId;

    /** 日志提取码 */
    private String logCode;

    /** 当前所处的阶段 */
    private FixStage stage;

    /** 尝试次数 */
    private int attempts;

    /** 根因分析结论 */
    private String rootCause;

    /** 依据列表 */
    private List<Evidence> evidence = new ArrayList<>();

    /** 验证截图路径 */
    private String screenshotPath;

    /** 被跳过的原因，例如"只在页面端出现" */
    private String skippedReason;

    /** 操作历史 */
    private List<HistoryEvent> history = new ArrayList<>();

    /** 人工确认的备注 */
    private String reviewComment;

    /** 人是否已确认修好（只有人工确认接口可以把它置为 true） */
    private boolean reviewApproved;

    /** 记录一条操作历史 */
    public void addHistory(String runId, String action, String detail) {
        history.add(new HistoryEvent(System.currentTimeMillis(), runId, action, detail));
    }
}
