package com.feng.fengaiagent.manus.agent.context;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 测试 E（离线版）：只量化"摘要压缩一次"的收益。
 * 口径：估算 Token（字符数 × 0.75），摘要用固定文字替身，不调用真实模型。
 * <p>
 * 三个可量化指标：
 * 1. 单次节省率：压缩那一刻，上下文 Token 减少的百分比；
 * 2. 后续累计节省：压缩后每跑一步，主模型输入比不压缩少喂多少 Token，N 步累计；
 * 3. 回本步数：摘要调用本身要把旧历史喂给便宜模型一次，之后跑几步能把这次成本抵回来
 *    （按"便宜模型输入价 = 主模型 1/10"的保守假设折算）。
 */
class SummarySavingOfflineTest {

    private static final String SUMMARY_TEXT = "1. 原始任务：整理资料。2. 已完成步骤：读取 12 个文件。3. 关键数据：无。4. 报错与解决：无。5. 当前进展：资料收集完毕。6. 下一步：撰写总结。";

    @Test
    void E_摘要压缩一次的量化收益() {
        // 高水位历史：12 步、每步 6000 字符工具结果，共 37 条
        List<Message> history = history(12, 6000);
        long before = ContextSnapshot.estimateTokens(history);

        AtomicInteger calls = new AtomicInteger();
        ContextManager manager = new ContextManager();
        manager.setModelContextLimit(Math.round(before / 0.90));
        manager.setCompressorChatClient(summaryClient(calls));

        List<Message> compacted = manager.checkAndCompress(new ContextSnapshot(history, 0, history.size(), manager.getCompressorChatClient()));
        long after = ContextSnapshot.estimateTokens(compacted);
        assertEquals(1, calls.get(), "恰好一次摘要调用");

        double savedRatio = 1 - (double) after / before;
        long savedPerCall = before - after;

        // 后续 N 步的累计输入节省：每步主模型调用都少喂 savedPerCall（两侧同步追加相同新消息，差值不变）
        int[] horizons = {5, 10, 20};
        StringBuilder out = new StringBuilder("\n==== 测试 E：摘要压缩一次的量化收益（离线，估算 Token）====\n");
        out.append(String.format("压缩前 %d Token / %d 条 -> 压缩后 %d Token / %d 条%n",
                before, history.size(), after, compacted.size()));
        out.append(String.format("指标 1 单次节省率：%.1f%%（每次主模型调用少喂 %d Token）%n", savedRatio * 100, savedPerCall));

        for (int n : horizons) {
            long cumulative = savedPerCall * n;
            out.append(String.format("指标 2 后续 %d 步累计节省输入：%d Token（不压缩 %d vs 压缩后 %d，节省 %.1f%%）%n",
                    n, cumulative, before * n, after * n, savedRatio * 100));
        }

        // 回本步数：摘要调用成本 ≈ 旧历史 Token × 便宜模型折扣(1/10)，收益 ≈ 每步 savedPerCall × 主模型价
        // 回本步数 = (摘要输入 Token / 10) / savedPerCall
        long summaryInputTokens = before; // 摘要模型要读整段旧历史（保守：按全部历史计）
        double paybackSteps = (summaryInputTokens / 10.0) / savedPerCall;
        out.append(String.format("指标 3 回本步数：约 %.1f 步（假设摘要模型输入价为主模型 1/10；摘要输入 %d Token，每步省 %d Token）%n",
                paybackSteps, summaryInputTokens, savedPerCall));

        assertTrue(savedRatio > 0.7, "单次节省率应超过 70%");
        assertTrue(paybackSteps < 2, "两步内应回本");

        // 多轮口径：摘要存回会话后，下一轮任务的每次调用同样受益
        out.append(String.format("多轮口径：摘要随历史持久化，下一轮任务每步同样少喂 %d Token，收益跨轮持续%n", savedPerCall));
        System.out.println(out);
    }

    private static ChatClient summaryClient(AtomicInteger calls) {
        ChatClient client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(client.prompt().user(anyString()).call().content()).thenAnswer(invocation -> {
            calls.incrementAndGet();
            return SUMMARY_TEXT;
        });
        return client;
    }

    private static List<Message> history(int steps, int chars) {
        String filler = filler(chars);
        List<Message> messages = new ArrayList<>();
        messages.add(new UserMessage("原始任务"));
        for (int i = 1; i <= steps; i++) {
            messages.add(new UserMessage("下一步提示"));
            messages.add(new AssistantMessage("", Map.of(),
                    List.of(new AssistantMessage.ToolCall("call_" + i, "function", "readFile", "{}"))));
            messages.add(new ToolResponseMessage(List.of(
                    new ToolResponseMessage.ToolResponse("call_" + i, "readFile", filler))));
        }
        return messages;
    }

    private static String filler(int chars) {
        String unit = "The quick brown fox jumps over the lazy dog while reading the file. ";
        return unit.repeat(chars / unit.length() + 1).substring(0, chars);
    }
}
