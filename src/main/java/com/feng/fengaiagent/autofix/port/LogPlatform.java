package com.feng.fengaiagent.autofix.port;

import com.feng.fengaiagent.autofix.model.LogDownloadResult;
import com.feng.fengaiagent.autofix.model.LogEntry;

import java.time.Duration;

/**
 * 日志平台接口（端口）：自动排障的业务代码需要日志平台提供的能力。
 * <p>
 * 业务代码只依赖这个接口。当前的实现是 mock 包里的 MockLogService（用会过期的提取码下载日志）；
 * 换成真实的日志平台时，再写一个实现类替换它，业务代码不用改。
 */
public interface LogPlatform {

    /** 提取码的默认有效期：30 分钟 */
    Duration DEFAULT_TTL = Duration.ofMinutes(30);

    /**
     * 签发日志：保存日志内容并生成一个新的提取码
     *
     * @param ticketId   单号
     * @param scenarioId 场景编号
     * @param entry      入口：web 或 api
     * @param content    日志内容
     * @param ttl        提取码有效期
     * @return 提取码
     */
    String issue(String ticketId, String scenarioId, String entry, String content, Duration ttl);

    /**
     * 用提取码下载日志
     *
     * @return 下载结果；提取码过期时 expired 为 true，调用方应重新操作问题场景获取新日志
     */
    LogDownloadResult download(String code);

    /**
     * 查询某张单子最近一次签发的日志信息
     */
    LogEntry latestEntryOf(String ticketId);
}
