package com.feng.fengaiagent.manus.agent.context;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;

import java.util.List;

/**
 * 上下文管理器，负责检测压缩时机并触发对应的压缩层
 * <p>
 * 三层压缩策略（按手段成本递进，参考 Claude Code / Manus 的公开实践）：
 * - 微压缩（50% token 占用）: 零 LLM 成本，把旧的大块工具结果换成可恢复的占位符
 * - 摘要压缩（85% token 占用）: 一次便宜模型调用，历史折叠为结构化摘要，保留原始任务和尾部完整步骤；
 *   摘要失败降级为硬裁剪，连续失败达到上限后熔断
 * - 兜底裁剪（API 报输入过长时被动触发）: 零 LLM 成本，滑动窗口按完整步骤硬裁剪
 * <p>
 * 不再按消息条数做滑动窗口：高频小裁剪会让占用率永远到不了压缩阈值，
 * 且每步改写历史中段会打断 KV-cache 前缀缓存（历史应尽量只追加）。
 */
@Data
@Slf4j
public class ContextManager {

    /**
     * 微压缩阈值 (token 占用率)，默认 0.5。
     * 低水位不动历史，保住 KV-cache 前缀缓存
     */
    private double microCompactThreshold = 0.5;

    /**
     * 微压缩保留最近多少步的工具结果原文（一步 = 提示 + 助手 + 工具结果）
     */
    private int keepRecentToolSteps = 3;

    /**
     * 工具结果超过多少字符才值得折叠，短结果折叠反而更长
     */
    private int foldableMinChars = 400;

    /**
     * 摘要压缩阈值 (token 占用率)，默认 0.85
     */
    private double compactThreshold = 0.85;

    /**
     * 摘要压缩保留尾部消息数量（实际保留时会向前对齐到完整步骤的开头）
     */
    private int compactKeepTailCount = 6;

    /**
     * 兜底裁剪保留的最近消息数量
     */
    private int emergencyKeepRecentCount = 3;

    /**
     * 摘要连续失败达到此次数后熔断，本次运行后续只走硬裁剪
     */
    private int summaryFailureLimit = 3;

    /**
     * 摘要连续失败计数，成功一次即清零
     */
    private int summaryFailures = 0;

    /**
     * 模型上下文窗口的 token 上限
     */
    private long modelContextLimit = 128000;

    /**
     * 是否启用压缩（可通过配置关闭）
     */
    private boolean enabled = true;

    /**
     * 压缩专用的 ChatClient，用于调用更便宜的模型生成摘要
     * 如果未设置，则回退使用主 ChatClient
     */
    private ChatClient compressorChatClient;

    /**
     * 检查并执行压缩
     *
     * @param snapshot 当前上下文快照
     * @return 压缩后的消息列表（如果没有触发压缩则返回原始列表）
     */
    public List<Message> checkAndCompress(ContextSnapshot snapshot) {
        if (!enabled) {
            return snapshot.getMessages();
        }

        List<Message> messages = snapshot.getMessages();
        long estimatedTokens = ContextSnapshot.estimateTokens(messages);
        snapshot.setEstimatedTokens(estimatedTokens);
        snapshot.setMessageCount(messages.size());

        double tokenOccupancy = (double) estimatedTokens / modelContextLimit;

        log.debug("上下文状态：消息数={}, 估算token={}, 占用率={}%",
                messages.size(), estimatedTokens, String.format("%.1f", tokenOccupancy * 100));

        // 摘要压缩：一次 LLM 调用，只在高水位触发
        if (tokenOccupancy >= compactThreshold) {
            log.info("[摘要压缩] token 占用率 {}% 超过阈值 {}%",
                    String.format("%.1f", tokenOccupancy * 100), String.format("%.1f", compactThreshold * 100));
            boolean circuitOpen = summaryFailures >= summaryFailureLimit;
            MemoryCompressor.CompactResult result = MemoryCompressor.compact(snapshot, compactKeepTailCount, circuitOpen);
            if (result.messages() != messages) {
                if (result.usedSummary()) {
                    summaryFailures = 0;
                } else {
                    summaryFailures++;
                    if (summaryFailures >= summaryFailureLimit) {
                        log.warn("[摘要压缩] 连续失败 {} 次，熔断：本次运行后续只走硬裁剪", summaryFailures);
                    }
                }
                return result.messages();
            }
            return messages;
        }

        // 微压缩：零 LLM 成本，把旧工具结果换成占位符
        if (tokenOccupancy >= microCompactThreshold) {
            List<Message> microCompacted = MemoryCompressor.microCompact(messages, keepRecentToolSteps, foldableMinChars);
            if (microCompacted != messages) {
                long after = ContextSnapshot.estimateTokens(microCompacted);
                log.info("[微压缩] token 占用率 {}%，折叠旧工具结果：估算token {} -> {}",
                        String.format("%.1f", tokenOccupancy * 100), estimatedTokens, after);
                return microCompacted;
            }
        }

        // 无需压缩
        return messages;
    }

    /**
     * 兜底裁剪：模型接口报"输入过长"时被动触发（reactive），
     * 不依赖 token 估算，按完整步骤硬裁剪后由调用方重试。
     *
     * @param messages 当前消息列表
     * @return 裁剪后的消息列表
     */
    public List<Message> emergencyTrim(List<Message> messages) {
        log.warn("[兜底裁剪] 接口报输入过长，滑动窗口硬裁剪，保留最近 {} 条以上消息", emergencyKeepRecentCount);
        return MemoryCompressor.evictOldMessages(messages, emergencyKeepRecentCount);
    }
}
