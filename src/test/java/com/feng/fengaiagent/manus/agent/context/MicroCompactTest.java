package com.feng.fengaiagent.manus.agent.context;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 微压缩的离线测试：不调用模型。
 * 验证占位符折叠的白名单、保留窗口、可恢复信息、幂等和配对完整性。
 */
class MicroCompactTest {

    private static final String LONG_TEXT = "网页正文内容。".repeat(200);

    @Test
    void 旧的大块工具结果被折叠且最近三步保留原文() {
        List<Message> messages = conversation(5, "scrapeWebPage", LONG_TEXT);

        List<Message> result = MemoryCompressor.microCompact(messages, 3, 400);

        // 5 步里前 2 步被折叠，最近 3 步原文
        assertEquals(2, foldedCount(result));
        for (int i = result.size() - 1, seen = 0; i >= 0 && seen < 3; i--) {
            if (result.get(i) instanceof ToolResponseMessage trm) {
                assertEquals(LONG_TEXT, trm.getResponses().get(0).responseData());
                seen++;
            }
        }
        assertPairsComplete(result);
    }

    @Test
    void 占位符保留工具名和原始参数可恢复() {
        List<Message> messages = conversation(4, "readFile", LONG_TEXT);

        List<Message> result = MemoryCompressor.microCompact(messages, 3, 400);

        ToolResponseMessage first = (ToolResponseMessage) result.get(3);
        String data = first.getResponses().get(0).responseData();
        assertTrue(data.startsWith("[已折叠]"), "应带折叠标记");
        assertTrue(data.contains("readFile"), "应保留工具名");
        assertTrue(data.contains("tmp/file_1.txt"), "应保留原始参数里的路径，模型可重新读取");
        assertTrue(data.length() < LONG_TEXT.length(), "占位符应明显短于原文");
    }

    @Test
    void 白名单外的工具不折叠() {
        List<Message> messages = conversation(5, "generatePDF", LONG_TEXT);

        assertSame(messages, MemoryCompressor.microCompact(messages, 3, 400));
    }

    @Test
    void 短结果不折叠() {
        List<Message> messages = conversation(5, "searchWeb", "找到 3 条结果");

        assertSame(messages, MemoryCompressor.microCompact(messages, 3, 400));
    }

    @Test
    void 重复执行幂等不重复改写() {
        List<Message> messages = conversation(5, "scrapeWebPage", LONG_TEXT);

        List<Message> once = MemoryCompressor.microCompact(messages, 3, 400);
        List<Message> twice = MemoryCompressor.microCompact(once, 3, 400);

        assertSame(once, twice, "已折叠的结果不应再次改写");
    }

    @Test
    void 工具结果不足保留步数时不动() {
        List<Message> messages = conversation(2, "scrapeWebPage", LONG_TEXT);

        assertSame(messages, MemoryCompressor.microCompact(messages, 3, 400));
    }

    @Test
    void 折叠不改变消息条数和类型顺序() {
        List<Message> messages = conversation(5, "scrapeWebPage", LONG_TEXT);

        List<Message> result = MemoryCompressor.microCompact(messages, 3, 400);

        assertEquals(messages.size(), result.size());
        for (int i = 0; i < messages.size(); i++) {
            assertEquals(messages.get(i).getMessageType(), result.get(i).getMessageType());
        }
        assertFalse(result.isEmpty());
        assertPairsComplete(result);
    }

    /**
     * 一条原始任务 + steps 步（提示、带参数的工具调用、工具结果）
     */
    private static List<Message> conversation(int steps, String toolName, String resultText) {
        List<Message> messages = new ArrayList<>();
        messages.add(new UserMessage("原始任务"));
        for (int i = 1; i <= steps; i++) {
            messages.add(new UserMessage("下一步提示"));
            messages.add(new AssistantMessage("", Map.of(), List.of(new AssistantMessage.ToolCall(
                    "call_" + i, "function", toolName, "{\"path\":\"tmp/file_" + i + ".txt\"}"))));
            messages.add(new ToolResponseMessage(List.of(
                    new ToolResponseMessage.ToolResponse("call_" + i, toolName, resultText))));
        }
        return messages;
    }

    private static int foldedCount(List<Message> messages) {
        int count = 0;
        for (Message msg : messages) {
            if (msg instanceof ToolResponseMessage trm) {
                for (var response : trm.getResponses()) {
                    if (response.responseData() != null && response.responseData().startsWith("[已折叠]")) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    private static void assertPairsComplete(List<Message> messages) {
        for (int i = 0; i < messages.size(); i++) {
            Message message = messages.get(i);
            if (message instanceof ToolResponseMessage) {
                assertTrue(i > 0 && messages.get(i - 1) instanceof AssistantMessage previous && previous.hasToolCalls(),
                        "第 " + i + " 条工具结果的前一条不是带工具调用的助手消息");
            }
            if (message instanceof AssistantMessage assistantMessage && assistantMessage.hasToolCalls()) {
                assertTrue(i + 1 < messages.size() && messages.get(i + 1) instanceof ToolResponseMessage,
                        "第 " + i + " 条助手消息带工具调用，但后面没有工具结果");
            }
        }
    }
}
