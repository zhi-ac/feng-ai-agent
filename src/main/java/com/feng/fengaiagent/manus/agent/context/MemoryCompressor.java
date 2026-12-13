package com.feng.fengaiagent.manus.agent.context;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.ArrayList;
import java.util.List;

/**
 * 记忆压缩器，执行实际的消息压缩操作
 * <p>
 * Level 1: 滑动窗口驱逐 - 删除最旧的非系统消息
 * Level 3: 对话摘要压缩 - 将中间对话折叠为摘要
 * Level 4/5: 全量压缩 + 应急压缩 - 极端情况下最大程度缩减上下文
 */
@Slf4j
public class MemoryCompressor {

    /**
     * Level 1: 滑动窗口驱逐
     * 保留 system 消息 + 最近 N 条消息，删除中间最旧的消息
     *
     * @param messages       原始消息列表
     * @param keepRecentCount 保留最近的消息数量
     * @return 压缩后的消息列表
     */
    public static List<Message> evictOldMessages(List<Message> messages, int keepRecentCount) {
        if (messages.size() <= keepRecentCount) {
            return messages;
        }

        List<Message> result = new ArrayList<>();
        List<Message> nonSystemMessages = new ArrayList<>();

        // 分离系统消息和非系统消息
        for (Message msg : messages) {
            if (msg instanceof SystemMessage) {
                result.add(msg);
            } else {
                nonSystemMessages.add(msg);
            }
        }

        // 保留最近 N 条非系统消息
        int startIndex = Math.max(0, nonSystemMessages.size() - keepRecentCount);
        int evictedCount = startIndex;
        for (int i = startIndex; i < nonSystemMessages.size(); i++) {
            result.add(nonSystemMessages.get(i));
        }

        log.info("[Level 1 滑动窗口] 驱逐了 {} 条最旧消息，保留了 {} 条最近消息 + 系统消息",
                evictedCount, nonSystemMessages.size() - startIndex);
        return result;
    }

    /**
     * Level 3: 对话摘要压缩
     * 保留首尾消息，将中间的对话折叠为一条摘要消息
     *
     * @param snapshot 上下文快照
     * @param keepHeadCount 保留头部消息数量（不含系统消息）
     * @param keepTailCount 保留尾部消息数量
     * @return 压缩后的消息列表
     */
    public static List<Message> summarizeMiddle(ContextSnapshot snapshot, int keepHeadCount, int keepTailCount) {
        List<Message> messages = snapshot.getMessages();
        ChatClient chatClient = snapshot.getChatClient();

        List<Message> result = new ArrayList<>();
        List<Message> nonSystemMessages = new ArrayList<>();
        List<Message> systemMessages = new ArrayList<>();

        // 分离系统消息和非系统消息
        for (Message msg : messages) {
            if (msg instanceof SystemMessage) {
                systemMessages.add(msg);
            } else {
                nonSystemMessages.add(msg);
            }
        }

        // 如果非系统消息不够多，不需要压缩
        if (nonSystemMessages.size() <= keepHeadCount + keepTailCount) {
            return messages;
        }

        // 添加系统消息
        result.addAll(systemMessages);

        // 保留头部
        for (int i = 0; i < keepHeadCount && i < nonSystemMessages.size(); i++) {
            result.add(nonSystemMessages.get(i));
        }

        // 中间部分 → 生成摘要
        int middleStart = keepHeadCount;
        int middleEnd = nonSystemMessages.size() - keepTailCount;
        List<Message> middleMessages = nonSystemMessages.subList(middleStart, middleEnd);

        String summary = generateSummary(chatClient, middleMessages);
        if (summary != null && !summary.isEmpty()) {
            result.add(new UserMessage("[对话摘要] 以下是之前对话的总结：\n" + summary));
            result.add(new AssistantMessage("收到，我已了解之前对话的内容摘要，继续执行任务。"));
        }

        // 保留尾部
        for (int i = middleEnd; i < nonSystemMessages.size(); i++) {
            result.add(nonSystemMessages.get(i));
        }

        log.info("[Level 3 摘要压缩] 将 {} 条中间消息压缩为摘要，保留头部 {} 条 + 尾部 {} 条",
                middleMessages.size(), keepHeadCount, keepTailCount);
        return result;
    }

    /**
     * Level 4: 全量压缩
     * 将所有对话历史压缩为一条摘要 + 保留最近的几条消息
     *
     * @param snapshot 上下文快照
     * @param keepTailCount 保留尾部消息数量
     * @return 压缩后的消息列表
     */
    public static List<Message> fullCompress(ContextSnapshot snapshot, int keepTailCount) {
        List<Message> messages = snapshot.getMessages();
        ChatClient chatClient = snapshot.getChatClient();

        List<Message> result = new ArrayList<>();
        List<Message> nonSystemMessages = new ArrayList<>();
        List<Message> systemMessages = new ArrayList<>();

        for (Message msg : messages) {
            if (msg instanceof SystemMessage) {
                systemMessages.add(msg);
            } else {
                nonSystemMessages.add(msg);
            }
        }

        // 添加系统消息
        result.addAll(systemMessages);

        // 对所有非系统消息生成摘要
        int tailStart = Math.max(0, nonSystemMessages.size() - keepTailCount);
        List<Message> oldMessages = nonSystemMessages.subList(0, tailStart);

        if (!oldMessages.isEmpty()) {
            String summary = generateSummary(chatClient, oldMessages);
            if (summary != null && !summary.isEmpty()) {
                result.add(new UserMessage("[对话摘要] 以下是之前完整对话的总结：\n" + summary));
                result.add(new AssistantMessage("收到，我已了解之前全部对话的内容摘要，继续执行任务。"));
            }
        }

        // 保留尾部
        for (int i = tailStart; i < nonSystemMessages.size(); i++) {
            result.add(nonSystemMessages.get(i));
        }

        log.info("[Level 4 全量压缩] 将 {} 条历史消息压缩为摘要，保留尾部 {} 条",
                oldMessages.size(), nonSystemMessages.size() - tailStart);
        return result;
    }

    /**
     * Level 5: 应急压缩
     * 极端情况下，仅保留系统消息 + 摘要 + 最近 1 轮对话
     * 如果摘要生成失败，直接截断
     *
     * @param snapshot 上下文快照
     * @return 压缩后的消息列表
     */
    public static List<Message> emergencyCompress(ContextSnapshot snapshot) {
        List<Message> messages = snapshot.getMessages();
        ChatClient chatClient = snapshot.getChatClient();

        List<Message> result = new ArrayList<>();
        List<Message> nonSystemMessages = new ArrayList<>();
        List<Message> systemMessages = new ArrayList<>();

        for (Message msg : messages) {
            if (msg instanceof SystemMessage) {
                systemMessages.add(msg);
            } else {
                nonSystemMessages.add(msg);
            }
        }

        // 添加系统消息
        result.addAll(systemMessages);

        // 保留最后 2 条消息（1 轮对话：用户+助手 或 工具调用+结果）
        int tailStart = Math.max(0, nonSystemMessages.size() - 2);
        List<Message> oldMessages = nonSystemMessages.subList(0, tailStart);

        if (!oldMessages.isEmpty()) {
            // 尝试生成摘要，如果失败就直接截断
            try {
                String summary = generateSummary(chatClient, oldMessages);
                if (summary != null && !summary.isEmpty()) {
                    result.add(new UserMessage("[紧急摘要] 以下是之前对话的紧急总结：\n" + summary));
                    result.add(new AssistantMessage("收到，我已了解之前对话的紧急摘要，继续执行任务。"));
                }
            } catch (Exception e) {
                log.warn("[Level 5 应急压缩] 摘要生成失败，直接截断历史消息：{}", e.getMessage());
            }
        }

        // 保留最后 2 条
        for (int i = tailStart; i < nonSystemMessages.size(); i++) {
            result.add(nonSystemMessages.get(i));
        }

        log.info("[Level 5 应急压缩] 原始 {} 条消息，压缩后保留系统消息 + 紧急摘要 + 最后 2 条",
                messages.size());
        return result;
    }

    /**
     * 调用 LLM 生成对话摘要
     */
    private static String generateSummary(ChatClient chatClient, List<Message> messages) {
        if (chatClient == null) {
            log.warn("ChatClient 为空，无法生成摘要，跳过压缩");
            return null;
        }
        if (messages.isEmpty()) {
            return null;
        }

        // 拼接待摘要的对话内容
        StringBuilder conversation = new StringBuilder();
        for (Message msg : messages) {
            String role = switch (msg) {
                case UserMessage ignored -> "用户";
                case AssistantMessage ignored -> "助手";
                case ToolResponseMessage ignored -> "工具结果";
                default -> msg.getMessageType().getValue();
            };
            String text = msg.getText();
            if (text != null && !text.isEmpty()) {
                conversation.append(String.format("[%s]: %s\n", role, text));
            }
            // 工具结果内容
            if (msg instanceof ToolResponseMessage trm) {
                for (var response : trm.getResponses()) {
                    conversation.append(String.format("[工具结果 %s]: %s\n",
                            response.name(),
                            response.responseData() != null ? response.responseData().toString() : ""));
                }
            }
        }

        String summaryPrompt = """
                请将以下对话历史压缩为一段简洁的摘要，保留关键信息、决策和执行结果。
                摘要应当使 AI 助手能够无障碍地继续执行任务。
                只输出摘要内容，不要添加额外说明。
                
                对话历史：
                %s
                """.formatted(conversation.toString());

        try {
            String summary = chatClient.prompt()
                    .user(summaryPrompt)
                    .call()
                    .content();
            log.debug("生成的对话摘要：{}", summary);
            return summary;
        } catch (Exception e) {
            log.error("生成对话摘要失败：{}", e.getMessage());
            return null;
        }
    }
}
