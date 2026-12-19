package com.feng.fengaiagent.manus.agent.context;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 滑动窗口驱逐的离线测试：不调用模型。
 * 对话记录的形状与 ToolCallAgent 线上一致：一条用户原始任务，之后每步三条（下一步提示、助手、工具结果）。
 */
class MemoryCompressorTest {

    private static final String ORIGINAL_TASK = "帮我生成一个 PDF";

    @Test
    void 保留原始任务且不从一步的中间切开() {
        List<Message> messages = conversation(3, true);

        List<Message> result = MemoryCompressor.evictOldMessages(messages, 5);

        // 11 条 -> 原始任务 + 第 2、3 步的完整三条 + 第 4 步的提示，共 8 条
        assertEquals(List.of("U", "U", "A", "T", "U", "A", "T", "U"), shape(result));
        assertEquals(ORIGINAL_TASK, result.get(0).getText());
        assertPairsComplete(result);
    }

    @Test
    void 保留数量设为一时仍保留完整的最后一步() {
        List<Message> result = MemoryCompressor.evictOldMessages(conversation(5, false), 1);

        // 不带下一步提示时，最后一条是工具结果，起点要往前挪到这一步的提示
        assertEquals(List.of("U", "U", "A", "T"), shape(result));
        assertPairsComplete(result);
    }

    @Test
    void 消息不足时不做任何改动() {
        List<Message> messages = conversation(1, false);

        assertSame(messages, MemoryCompressor.evictOldMessages(messages, 5));
    }

    @Test
    void 系统消息保持在最前面() {
        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage("系统提示"));
        messages.addAll(conversation(4, true));

        List<Message> result = MemoryCompressor.evictOldMessages(messages, 5);

        assertEquals(SystemMessage.class, result.get(0).getClass());
        assertEquals("系统提示", result.get(0).getText());
        assertEquals(ORIGINAL_TASK, result.get(1).getText());
        assertPairsComplete(result);
    }

    @Test
    void 消息条数多但占用低时不再触发裁剪() {
        // 三层压缩不再按条数做滑动窗口：低水位保持历史只追加，保住 KV-cache
        List<Message> messages = conversation(3, true);
        ContextManager manager = new ContextManager();
        ContextSnapshot snapshot = new ContextSnapshot(messages, 0, messages.size(), null);

        assertSame(messages, manager.checkAndCompress(snapshot));
    }

    @Test
    void 兜底裁剪保留原始任务且配对完整() {
        List<Message> messages = conversation(4, true);
        ContextManager manager = new ContextManager();

        List<Message> result = manager.emergencyTrim(messages);

        assertTrue(result.size() < messages.size(), "兜底裁剪应当删掉较早的步骤");
        assertEquals(ORIGINAL_TASK, result.get(0).getText());
        assertPairsComplete(result);
    }

    @Test
    void 多次连续驱逐后始终保持完整() {
        List<Message> messages = conversation(1, false);
        for (int step = 2; step <= 12; step++) {
            messages = MemoryCompressor.evictOldMessages(new ArrayList<>(messages), 5);
            assertEquals(ORIGINAL_TASK, messages.get(0).getText());
            assertPairsComplete(messages);
            messages.add(new UserMessage("下一步提示"));
            messages.add(toolCall("call_" + step));
            messages.add(toolResult("call_" + step));
        }
    }

    /**
     * 构造对话记录：一条用户原始任务 + steps 步；withNextPrompt 为 true 时末尾再加一条下一步提示（调用模型之前的状态）
     */
    private static List<Message> conversation(int steps, boolean withNextPrompt) {
        List<Message> messages = new ArrayList<>();
        messages.add(new UserMessage(ORIGINAL_TASK));
        for (int i = 1; i <= steps; i++) {
            messages.add(new UserMessage("下一步提示"));
            messages.add(toolCall("call_" + i));
            messages.add(toolResult("call_" + i));
        }
        if (withNextPrompt) {
            messages.add(new UserMessage("下一步提示"));
        }
        return messages;
    }

    private static AssistantMessage toolCall(String id) {
        return new AssistantMessage("", Map.of(),
                List.of(new AssistantMessage.ToolCall(id, "function", "nextStep", "{}")));
    }

    private static ToolResponseMessage toolResult(String id) {
        return new ToolResponseMessage(List.of(new ToolResponseMessage.ToolResponse(id, "nextStep", "continue")));
    }

    /**
     * 每条工具结果紧跟在带工具调用的助手消息之后，每条带工具调用的助手消息后面都跟着工具结果
     */
    private static void assertPairsComplete(List<Message> messages) {
        for (int i = 0; i < messages.size(); i++) {
            Message message = messages.get(i);
            if (message instanceof ToolResponseMessage) {
                assertTrue(i > 0 && messages.get(i - 1) instanceof AssistantMessage previous && previous.hasToolCalls(),
                        "第 " + i + " 条是工具结果，但前一条不是带工具调用的助手消息：" + shape(messages));
            }
            if (message instanceof AssistantMessage assistantMessage && assistantMessage.hasToolCalls()) {
                assertTrue(i + 1 < messages.size() && messages.get(i + 1) instanceof ToolResponseMessage,
                        "第 " + i + " 条助手消息带工具调用，但后面没有工具结果：" + shape(messages));
            }
        }
    }

    private static List<String> shape(List<Message> messages) {
        return messages.stream().map(m -> m.getMessageType().getValue().substring(0, 1).toUpperCase()).toList();
    }
}
