package com.feng.fengaiagent.manus.agent.context;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 记忆压缩器，执行实际的消息压缩操作
 * <p>
 * 三个操作，成本从零到一次 LLM 调用：
 * - microCompact: 微压缩，旧的大块工具结果换成可恢复的占位符（零 LLM 成本）
 * - compact: 摘要压缩，历史折叠为结构化摘要（一次便宜模型调用；失败降级为硬裁剪）
 * - evictOldMessages: 滑动窗口硬裁剪，作为摘要失败的降级和接口报输入过长时的兜底
 */
@Slf4j
public class MemoryCompressor {

    /**
     * 可折叠的工具白名单：这些工具的输出可能很大，且旧结果大多已无用。
     * 生成 PDF / 写文件 / 下载 / 终止的返回只有一句话，不折叠。
     */
    private static final Set<String> FOLDABLE_TOOLS = Set.of(
            "readFile", "searchWeb", "scrapeWebPage", "executeTerminalCommand");

    /**
     * 占位符前缀，也用来识别已折叠的消息（幂等，不重复改写）
     */
    private static final String FOLDED_MARK = "[已折叠]";

    /**
     * 摘要压缩的结果：压缩后的消息列表 + 是否真的用上了 LLM 摘要。
     * usedSummary 为 false 表示摘要失败或熔断，走了硬裁剪降级，供管理器统计熔断计数。
     */
    public record CompactResult(List<Message> messages, boolean usedSummary) {
    }

    /**
     * 微压缩：把较早的大块工具结果换成占位符，零 LLM 成本。
     * <p>
     * 三条规则：
     * - 只折叠白名单工具、内容超过 minChars 的结果；最近 keepSteps 步的工具结果保留原文；
     * - 只替换 responseData，消息结构、id、name 都不动，工具调用与结果的配对关系天然完整；
     * - 占位符可恢复：保留工具名、原始参数（路径/URL）和开头片段，模型需要时可重新调用取回。
     *
     * @param messages 原始消息列表
     * @param keepSteps 保留最近多少步的工具结果原文
     * @param minChars 超过多少字符才折叠
     * @return 折叠后的新列表；没有任何可折叠内容时返回原列表
     */
    public static List<Message> microCompact(List<Message> messages, int keepSteps, int minChars) {
        // 从后往前数工具结果消息，最近 keepSteps 条保留原文
        int toolResultCount = 0;
        int protectedFrom = messages.size();
        for (int i = messages.size() - 1; i >= 0; i--) {
            if (messages.get(i) instanceof ToolResponseMessage) {
                toolResultCount++;
                if (toolResultCount == keepSteps) {
                    protectedFrom = i;
                    break;
                }
            }
        }
        if (toolResultCount < keepSteps) {
            // 不足 keepSteps 条工具结果，全部保留
            return messages;
        }

        // 工具调用 id -> 参数，用于在占位符里保留路径/URL 等可恢复信息
        Map<String, String> argumentsById = new HashMap<>();
        for (Message msg : messages) {
            if (msg instanceof AssistantMessage assistant && assistant.hasToolCalls()) {
                for (AssistantMessage.ToolCall call : assistant.getToolCalls()) {
                    argumentsById.put(call.id(), call.arguments());
                }
            }
        }

        List<Message> result = new ArrayList<>(messages.size());
        int folded = 0;
        for (int i = 0; i < messages.size(); i++) {
            Message msg = messages.get(i);
            if (i < protectedFrom && msg instanceof ToolResponseMessage trm) {
                List<ToolResponseMessage.ToolResponse> replaced = new ArrayList<>();
                boolean changed = false;
                for (ToolResponseMessage.ToolResponse response : trm.getResponses()) {
                    String data = response.responseData();
                    if (FOLDABLE_TOOLS.contains(response.name())
                            && data != null && data.length() > minChars
                            && !data.startsWith(FOLDED_MARK)) {
                        String arguments = argumentsById.getOrDefault(response.id(), "");
                        replaced.add(new ToolResponseMessage.ToolResponse(response.id(), response.name(),
                                placeholder(response.name(), data, arguments)));
                        changed = true;
                        folded++;
                    } else {
                        replaced.add(response);
                    }
                }
                result.add(changed ? new ToolResponseMessage(replaced, trm.getMetadata()) : msg);
            } else {
                result.add(msg);
            }
        }

        if (folded == 0) {
            return messages;
        }
        log.info("[微压缩] 折叠了 {} 个旧工具结果，最近 {} 步保留原文", folded, keepSteps);
        return result;
    }

    /**
     * 可恢复的占位符：说明内容被折叠、给出规模、开头片段和原始参数，模型可按参数重新调用取回
     */
    private static String placeholder(String toolName, String data, String arguments) {
        String head = data.substring(0, Math.min(120, data.length())).replaceAll("\\s+", " ");
        return "%s %s 的结果（约 %d 字）已折叠以节省上下文。开头：%s… 原始参数：%s 。如后续需要完整内容，可用相同参数重新调用该工具。"
                .formatted(FOLDED_MARK, toolName, data.length(), head, arguments.isEmpty() ? "（未记录）" : arguments);
    }

    /**
     * 摘要压缩：保留系统消息、用户原始任务和尾部完整步骤，其余历史折叠为一条结构化摘要。
     * <p>
     * 与原三档摘要的差异：
     * - 尾部起点向前对齐到用户消息（一步的开头），不会拆开工具调用/结果配对；
     * - 摘要失败不再静默丢弃历史，降级为滑动窗口硬裁剪；
     * - circuitOpen 为 true（连续失败已熔断）时不再调用摘要模型，直接硬裁剪。
     *
     * @param snapshot 上下文快照
     * @param keepTailCount 至少保留尾部消息数量（对齐后实际为 N 到 N+2 条）
     * @param circuitOpen 摘要熔断是否已打开
     * @return 压缩结果；历史太短无需压缩时返回原列表
     */
    public static CompactResult compact(ContextSnapshot snapshot, int keepTailCount, boolean circuitOpen) {
        List<Message> messages = snapshot.getMessages();

        List<Message> systemMessages = new ArrayList<>();
        List<Message> nonSystemMessages = new ArrayList<>();
        for (Message msg : messages) {
            if (msg instanceof SystemMessage) {
                systemMessages.add(msg);
            } else {
                nonSystemMessages.add(msg);
            }
        }

        // 用户原始任务永远保留
        int historyStart = 0;
        List<Message> head = new ArrayList<>();
        if (!nonSystemMessages.isEmpty() && nonSystemMessages.get(0) instanceof UserMessage) {
            head.add(nonSystemMessages.get(0));
            historyStart = 1;
        }

        List<Message> history = nonSystemMessages.subList(historyStart, nonSystemMessages.size());
        // 尾部起点向前对齐到一步的开头（用户消息）
        int tailStart = Math.max(0, history.size() - keepTailCount);
        while (tailStart > 0 && !(history.get(tailStart) instanceof UserMessage)) {
            tailStart--;
        }
        List<Message> oldMessages = history.subList(0, tailStart);
        List<Message> tail = history.subList(tailStart, history.size());

        if (oldMessages.isEmpty()) {
            return new CompactResult(messages, false);
        }

        String summary = circuitOpen ? null : generateSummary(snapshot.getChatClient(), oldMessages);
        if (summary != null && !summary.isEmpty()) {
            List<Message> result = new ArrayList<>(systemMessages);
            result.addAll(head);
            result.add(new UserMessage("[对话摘要] 以下是之前执行过程的总结：\n" + summary));
            result.add(new AssistantMessage("收到，我已了解之前的执行摘要，继续执行任务。"));
            result.addAll(tail);
            log.info("[摘要压缩] {} 条历史折叠为摘要，保留原始任务 + 尾部 {} 条", oldMessages.size(), tail.size());
            return new CompactResult(result, true);
        }

        // 摘要失败或熔断：降级为滑动窗口硬裁剪，绝不静默丢弃历史而不留任何替代
        log.warn("[摘要压缩] 摘要不可用（{}），降级为滑动窗口硬裁剪", circuitOpen ? "熔断中" : "生成失败");
        List<Message> fallback = evictOldMessages(messages, keepTailCount);
        return new CompactResult(fallback, false);
    }

    /**
     * 滑动窗口硬裁剪（兜底）
     * 保留 system 消息、用户的原始任务和最近 N 条消息，删除更早的消息。
     * <p>
     * 两条规则，缺一不可：
     * - 用户的原始任务（第一条非 system 消息，如果是用户消息）永远保留，否则模型会忘记自己要做什么；
     * - 保留部分的起点必须是一条用户消息（一步的开头）。如果从工具结果或助手消息处切开，
     *   工具结果会和它对应的工具调用分离，模型接口会拒绝整段请求。
     * 因此实际保留的条数是 N 到 N+2 条。
     *
     * @param messages       原始消息列表
     * @param keepRecentCount 至少保留最近的消息数量
     * @return 压缩后的消息列表；不需要驱逐时返回原列表
     */
    public static List<Message> evictOldMessages(List<Message> messages, int keepRecentCount) {
        List<Message> systemMessages = new ArrayList<>();
        List<Message> nonSystemMessages = new ArrayList<>();

        // 分离系统消息和非系统消息
        for (Message msg : messages) {
            if (msg instanceof SystemMessage) {
                systemMessages.add(msg);
            } else {
                nonSystemMessages.add(msg);
            }
        }

        if (nonSystemMessages.size() <= keepRecentCount) {
            return messages;
        }

        List<Message> result = new ArrayList<>(systemMessages);

        // 用户的原始任务永远保留
        int historyStart = 0;
        if (nonSystemMessages.get(0) instanceof UserMessage) {
            result.add(nonSystemMessages.get(0));
            historyStart = 1;
        }

        // 从最近的 N 条开始，往前挪到一步的开头
        List<Message> history = nonSystemMessages.subList(historyStart, nonSystemMessages.size());
        int windowStart = Math.max(0, history.size() - keepRecentCount);
        while (windowStart > 0 && !(history.get(windowStart) instanceof UserMessage)) {
            windowStart--;
        }
        result.addAll(history.subList(windowStart, history.size()));

        log.info("[滑动窗口] 驱逐了 {} 条最旧消息，保留了原始任务 + 最近 {} 条消息 + 系统消息",
                windowStart, history.size() - windowStart);
        return result;
    }

    /**
     * 调用便宜模型生成结构化摘要。分节要求参考业界压缩提示词实践：
     * 任务目标、已完成步骤、关键数据、报错与解决、当前进展、下一步，路径/URL 逐字保留。
     */
    private static String generateSummary(ChatClient chatClient, List<Message> messages) {
        if (chatClient == null) {
            log.warn("ChatClient 为空，无法生成摘要");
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
            // 工具调用参数（含路径/URL，摘要需要逐字保留）
            if (msg instanceof AssistantMessage assistant && assistant.hasToolCalls()) {
                for (AssistantMessage.ToolCall call : assistant.getToolCalls()) {
                    conversation.append(String.format("[调用工具 %s]: %s\n", call.name(), call.arguments()));
                }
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
                请把以下智能体执行记录压缩为结构化摘要，供 AI 助手无障碍地继续执行任务。按以下六节输出：
                1. 原始任务：用户最初要求做什么；
                2. 已完成步骤：调用了哪些工具、得到了什么结果；
                3. 关键数据与发现：对后续步骤有用的事实、数字、结论；
                4. 报错与解决：遇到过什么错误、如何解决的（未解决的也要写明）；
                5. 当前进展：任务完成到什么程度；
                6. 下一步：接下来应该做什么。
                文件路径、URL、文件名必须逐字保留，不得改写或省略。没有内容的节写"无"。
                只输出摘要本身，不要添加额外说明。

                执行记录：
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
