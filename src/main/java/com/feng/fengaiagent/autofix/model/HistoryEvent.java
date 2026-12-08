package com.feng.fengaiagent.autofix.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 单子的操作历史（审计记录）
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class HistoryEvent {

    /** 发生时间（毫秒时间戳） */
    private long time;

    /** 执行本次操作的运行编号 */
    private String runId;

    /** 动作，例如"领单"、"人工确认" */
    private String action;

    /** 详情 */
    private String detail;
}
