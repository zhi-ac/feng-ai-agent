package com.feng.fengaiagent.manus.agent.context;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;

import java.util.List;

/**
 * 上下文管理器，负责检测压缩时机并触发对应的压缩级别
 * <p>
 * 三级压缩策略：
 * - Level 1 (消息数量阈值): 滑动窗口驱逐，删除最旧的非系统消息
 * - Level 3 (85% token 占用): 对话摘要压缩，中间对话折叠为摘要
 * - Level 4 (95% token 占用): 全量压缩，所有历史压缩为摘要
 * - Level 5 (98% token 占用): 应急压缩，极简保留
 */
@Data
@Slf4j
public class ContextManager {

    /**
     * 最大消息数量，超过此值触发 Level 1 滑动窗口驱逐
     */
    private int maxMessageCount = 10;

    /**
     * Level 1 保留最近的消息数量
     */
    private int keepRecentCount = 5;

    /**
     * Level 3 摘要压缩阈值 (token 占用率)，默认 0.85
     */
    private double summaryThreshold = 0.85;

    /**
     * Level 3 保留头部消息数量（不含系统消息）
     */
    private int summaryKeepHeadCount = 2;

    /**
     * Level 3 保留尾部消息数量
     */
    private int summaryKeepTailCount = 4;

    /**
     * Level 4 全量压缩阈值，默认 0.95
     */
    private double fullCompressThreshold = 0.95;

    /**
     * Level 4 保留尾部消息数量
     */
    private int fullCompressKeepTailCount = 6;

    /**
     * Level 5 应急压缩阈值，默认 0.98
     */
    private double emergencyThreshold = 0.98;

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

        // Level 5: 应急压缩（98%）
        if (tokenOccupancy >= emergencyThreshold) {
            log.warn("[应急压缩] token 占用率 {}% 超过阈值 {}%，执行 Level 5 应急压缩",
                    String.format("%.1f", tokenOccupancy * 100), String.format("%.1f", emergencyThreshold * 100));
            return MemoryCompressor.emergencyCompress(snapshot);
        }

        // Level 4: 全量压缩（95%）
        if (tokenOccupancy >= fullCompressThreshold) {
            log.warn("[全量压缩] token 占用率 {}% 超过阈值 {}%，执行 Level 4 全量压缩",
                    String.format("%.1f", tokenOccupancy * 100), String.format("%.1f", fullCompressThreshold * 100));
            return MemoryCompressor.fullCompress(snapshot, fullCompressKeepTailCount);
        }

        // Level 3: 摘要压缩（85%）
        if (tokenOccupancy >= summaryThreshold) {
            log.info("[摘要压缩] token 占用率 {}% 超过阈值 {}%，执行 Level 3 摘要压缩",
                    String.format("%.1f", tokenOccupancy * 100), String.format("%.1f", summaryThreshold * 100));
            return MemoryCompressor.summarizeMiddle(snapshot, summaryKeepHeadCount, summaryKeepTailCount);
        }

        // Level 1: 滑动窗口驱逐（消息数量超限）
        if (messages.size() > maxMessageCount) {
            log.info("[滑动窗口] 消息数 {} 超过阈值 {}，执行 Level 1 滑动窗口驱逐",
                    messages.size(), maxMessageCount);
            return MemoryCompressor.evictOldMessages(messages, keepRecentCount);
        }

        // 无需压缩
        return messages;
    }
}
