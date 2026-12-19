package com.feng.fengaiagent.manus.agent.context;

import lombok.AllArgsConstructor;
import lombok.Data;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;

import java.util.List;

/**
 * 上下文快照，用于传递给压缩器的数据载体
 */
@Data
@AllArgsConstructor
public class ContextSnapshot {

    /**
     * 当前消息列表
     */
    private List<Message> messages;

    /**
     * 估算的 token 数
     */
    private long estimatedTokens;

    /**
     * 消息数量
     */
    private int messageCount;

    /**
     * ChatClient，用于调用 LLM 生成摘要
     */
    private ChatClient chatClient;

    /**
     * 粗略估算 token 数：中文约 1.5 字符/token，英文约 0.75 word/token
     * 简化方案：按字符数 × 0.5 估算（兼顾中英文），再乘 1.5 安全系数
     */
    public static long estimateTokens(List<Message> messages) {
        long totalChars = 0;
        for (Message message : messages) {
            String text = message.getText();
            if (text != null) {
                totalChars += text.length();
            }
            // 助手消息里的工具调用参数可能很长（如写文件的内容），不能漏计
            if (message instanceof org.springframework.ai.chat.messages.AssistantMessage assistant
                    && assistant.hasToolCalls()) {
                for (var call : assistant.getToolCalls()) {
                    if (call.arguments() != null) {
                        totalChars += call.arguments().length();
                    }
                }
            }
            // ToolResponseMessage 的工具调用结果可能较长
            if (message instanceof org.springframework.ai.chat.messages.ToolResponseMessage trm) {
                for (var response : trm.getResponses()) {
                    if (response.responseData() != null) {
                        totalChars += response.responseData().toString().length();
                    }
                }
            }
        }
        // 粗略估算：字符数 × 0.5 × 1.5 安全系数
        return (long) (totalChars * 0.75);
    }
}
