package com.feng.fengaiagent.autofix.scenario;

import java.util.Map;

/**
 * 一次场景运行的结果
 *
 * @param ticketId       单号
 * @param entry          入口：web 或 api
 * @param compiled       是否编译成功
 * @param exitCode       进程退出码（0 表示校验通过，1 表示校验失败）
 * @param passed         校验是否通过
 * @param logContent     运行日志（不含最后一行结果数据）
 * @param result         结果数据：total、discount、pay、expectedPay、passed 等
 * @param screenshotPath 截图路径（未要求截图时为 null）
 * @param error          编译失败或运行异常时的错误信息
 */
public record ScenarioRunResult(
        String ticketId,
        String entry,
        boolean compiled,
        int exitCode,
        boolean passed,
        String logContent,
        Map<String, Object> result,
        String screenshotPath,
        String error
) {
}
