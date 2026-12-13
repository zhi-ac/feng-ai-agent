package com.feng.fengaiagent.autofix.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 一次日志签发的记录：提取码对应哪张单子、哪个日志文件、什么时候过期
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LogEntry {
    private String code;
    private String ticketId;
    private String scenarioId;
    private String entry;
    private String logFile;
    private long issuedAt;
    private long expiresAt;
    /** 签发序号，同一时间签发多条时按此排序 */
    private long seq;
}
