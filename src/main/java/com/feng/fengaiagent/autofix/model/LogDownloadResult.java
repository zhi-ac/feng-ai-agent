package com.feng.fengaiagent.autofix.model;

/**
 * 日志下载结果
 *
 * @param code      提取码
 * @param success   是否下载成功
 * @param expired   提取码是否已过期
 * @param logFile   日志文件名（成功时返回）
 * @param content   日志内容（成功时返回）
 * @param message   说明信息
 */
public record LogDownloadResult(
        String code,
        boolean success,
        boolean expired,
        String logFile,
        String content,
        String message
) {
}
