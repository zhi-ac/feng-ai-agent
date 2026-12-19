package com.feng.fengaiagent.manus.agent.context;

import com.feng.fengaiagent.manus.agent.ReActAgent;
import com.feng.fengaiagent.manus.agent.model.AgentState;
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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 三层上下文压缩的离线测量：不调用模型，摘要用固定文字代替。
 * 测试 A：微压缩 / 摘要压缩是否在正确的占用率触发，压缩比是多少。
 * 测试 B：长任务模拟，上下文的增长和压缩后的峰值。
 * 测试 D：摘要生成失败时降级为硬裁剪，连续失败熔断后不再调用摘要模型。
 */
class ContextCompressionOfflineTest {

    private static final String SUMMARY_TEXT = "【摘要】已完成 3 个文件，剩余 2 个待处理。";

    // ---------------------------------------------------------------- 测试 A

    @Test
    void A_各层触发条件与压缩比() {
        StringBuilder out = new StringBuilder("\n==== 测试 A：三层触发条件与压缩比 ====\n");
        out.append(String.format("%-36s %-8s %-8s %-12s %-18s %-7s%n",
                "场景", "占用率", "层", "消息数", "估算Token", "压缩比"));

        // 不触发：消息少、占用低（也不再按条数触发滑动窗口）
        List<Message> small = history(4, 100);
        ContextManager m1 = manager(128000, summaryClient(new AtomicInteger(), null));
        assertSame(small, m1.checkAndCompress(snapshot(small, m1)));
        row(out, "占用低（13 条也不再按条数裁剪）", small, small, m1);

        // 微压缩：占用 50%~85%，旧工具结果换占位符，消息条数不变
        List<Message> big = history(12, 6000);
        long est = ContextSnapshot.estimateTokens(big);
        ContextManager micro = manager(Math.round(est / 0.60), summaryClient(new AtomicInteger(), null));
        List<Message> microResult = micro.checkAndCompress(snapshot(big, micro));
        assertEquals(Layer.MICRO, layerOf(micro, big));
        assertEquals(big.size(), microResult.size(), "微压缩不改变消息条数");
        assertTrue(microResult.stream().anyMatch(m -> m instanceof ToolResponseMessage trm
                && trm.getResponses().get(0).responseData().startsWith("[已折叠]")), "应包含折叠占位符");
        row(out, "占用 60%（微压缩）", big, microResult, micro);

        // 摘要压缩：占用 ≥85%，一次 LLM 调用，保留原始任务 + 摘要对 + 尾部完整步骤
        AtomicInteger calls = new AtomicInteger();
        ContextManager compact = manager(Math.round(est / 0.90), summaryClient(calls, null));
        List<Message> compactResult = compact.checkAndCompress(snapshot(big, compact));
        assertEquals(Layer.COMPACT, layerOf(compact, big));
        assertEquals(1, calls.get(), "摘要压缩应恰好调用一次摘要模型");
        assertTrue(compactResult.stream().anyMatch(m -> m instanceof UserMessage u
                && u.getText().startsWith("[对话摘要]")), "应包含摘要消息");
        assertEquals("原始任务", compactResult.get(0).getText(), "原始任务永远保留");
        assertPairsComplete(compactResult);
        row(out, "占用 90%（摘要压缩）", big, compactResult, compact);

        System.out.println(out);
    }

    // ---------------------------------------------------------------- 测试 B

    @Test
    void B_长任务模拟() {
        String filler = filler(3000);
        StringBuilder out = new StringBuilder("\n==== 测试 B：100 步长任务模拟（每步新增约 2250 估算Token）====\n");

        // B1 关闭压缩
        Run off = simulate(100, filler, manager(128000, null), false);
        out.append(String.format("关闭压缩：第 100 步 %d Token，占用 %.0f%%，按此增速第 %.0f 步超过 128000%n",
                off.lastTokens, off.lastTokens * 100.0 / 128000, 128000.0 / (off.lastTokens / 100.0)));

        // B0 长跑：200 步（每步一次工具调用，为线上 maxSteps=20 的 10 倍余量）。
        // 不用 1000 步：本场景任务上限 20 步，千步不真实；200 步已是溢出点（57 步）的 3.5 倍，
        // 足以证明"峰值有界、步数与上下文解耦"
        Run marathon = simulate(200, filler, manager(128000, summaryClient(new AtomicInteger(), null)), true);
        out.append(String.format("200 步长跑：压缩前峰值 %d Token（占用 %.1f%%），压缩后峰值 %d Token（占用 %.1f%%），各层触发次数 %s%n",
                marathon.peakBefore, marathon.peakBefore * 100.0 / 128000,
                marathon.peakAfter, marathon.peakAfter * 100.0 / 128000, marathon.layerCounts));
        assertTrue(marathon.peakAfter < 128000, "200 步长跑压缩后峰值不应超过窗口");
        double savedRatio = 1 - (double) marathon.lastTokens / (off.lastTokens * 2);
        out.append(String.format("第 200 步：%d Token vs 不压缩线性外推 %.0f Token，节省 %.1f%%%n",
                marathon.lastTokens, off.lastTokens * 2.0, savedRatio * 100));

        // B2 真实窗口 128000：默认参数下三层能支撑多少步
        AtomicInteger calls128 = new AtomicInteger();
        Run real = simulate(100, filler, manager(128000, summaryClient(calls128, null)), true);
        out.append(String.format("窗口 128000：压缩前峰值 %d Token（占用 %.1f%%），压缩后峰值 %d Token，各层触发次数 %s，摘要调用 %d 次%n",
                real.peakBefore, real.peakBefore * 100.0 / 128000, real.peakAfter, real.layerCounts, calls128.get()));
        assertTrue(real.peakAfter < 128000, "压缩后峰值不应超过窗口");

        // B3 窗口缩小到 8000：高水位摘要压缩生效
        AtomicInteger calls = new AtomicInteger();
        Run scaled = simulate(100, filler, manager(8000, summaryClient(calls, null)), true);
        out.append(String.format("窗口 8000：压缩前峰值 %d Token，压缩后峰值 %d Token（占用 %.1f%%），各层触发次数 %s，摘要调用 %d 次%n",
                scaled.peakBefore, scaled.peakAfter, scaled.peakAfter * 100.0 / 8000, scaled.layerCounts, calls.get()));
        assertTrue(scaled.layerCounts.getOrDefault(Layer.COMPACT, 0) > 0, "应当触发过摘要压缩");
        assertTrue(scaled.peakAfter < off.lastTokens / 10, "压缩后上下文应当远小于不压缩");
        out.append("说明：每步固定增量的模拟里，占用率从阈值下直接跨过 85%，微压缩没有触发机会；"
                + "真实任务单步增幅波动大（大工具结果一步撑到 50%~85% 区间），微压缩在该区间兜住。"
                + "单独验证见测试 A 与 MicroCompactTest。\n");

        // B4 单步增幅大（一步 8000 字符）：占用率会落在 50%~85% 区间，微压缩生效
        AtomicInteger callsBigStep = new AtomicInteger();
        Run bigStep = simulate(100, filler(8000), manager(128000, summaryClient(callsBigStep, null)), true);
        out.append(String.format("窗口 128000、单步约 6000 Token：各层触发次数 %s，压缩后峰值 %d Token（占用 %.1f%%），摘要调用 %d 次%n",
                bigStep.layerCounts, bigStep.peakAfter, bigStep.peakAfter * 100.0 / 128000, callsBigStep.get()));
        assertTrue(bigStep.layerCounts.getOrDefault(Layer.MICRO, 0) > 0, "单步增幅大时应当触发过微压缩");
        out.append("前 12 步（压缩前 -> 压缩后的估算Token）：").append(scaled.trace.subList(0, 12)).append("\n");

        System.out.println(out);
    }

    // ---------------------------------------------------------------- 测试 D

    @Test
    void D_摘要失败降级与熔断() {
        StringBuilder out = new StringBuilder("\n==== 测试 D：摘要失败降级与熔断 ====\n");
        List<Message> big = history(12, 6000);
        long est = ContextSnapshot.estimateTokens(big);

        // 摘要失败：降级为硬裁剪，原始任务保留、配对完整，不静默丢历史
        ContextManager failing = manager(Math.round(est / 0.90),
                summaryClient(new AtomicInteger(), new RuntimeException("模拟摘要失败")));
        List<Message> degraded = failing.checkAndCompress(snapshot(big, failing));
        assertTrue(degraded.size() < big.size(), "降级硬裁剪应删掉较早消息");
        assertEquals("原始任务", degraded.get(0).getText(), "降级后原始任务仍保留");
        assertPairsComplete(degraded);
        assertTrue(degraded.stream().noneMatch(m -> m instanceof UserMessage u
                && u.getText().startsWith("[对话摘要]")), "失败时不应出现摘要消息");
        out.append(String.format("摘要失败：原 %d 条 -> 降级硬裁剪后 %d 条，原始任务保留，配对完整%n",
                big.size(), degraded.size()));

        // 连续失败 3 次后熔断：不再调用摘要模型
        AtomicInteger calls = new AtomicInteger();
        ContextManager breaker = manager(Math.round(est / 0.90),
                summaryClient(calls, new RuntimeException("模拟摘要失败")));
        int trims = 0;
        for (int round = 0; round < 6; round++) {
            // 每轮用一份新高水位历史，模拟压缩后历史重新涨满
            List<Message> current = history(12 + round, 6000);
            breaker.setModelContextLimit(Math.round(ContextSnapshot.estimateTokens(current) / 0.90));
            List<Message> result = breaker.checkAndCompress(snapshot(current, breaker));
            if (result != current) {
                trims++;
            }
        }
        assertEquals(3, calls.get(), "熔断后不应再调用摘要模型（前 3 次失败后停止）");
        assertTrue(trims >= 6, "熔断期间每轮仍应通过硬裁剪压下去");
        out.append(String.format("连续失败熔断：6 轮高水位，摘要只调用 %d 次，每轮都完成硬裁剪%n", calls.get()));

        System.out.println(out);
    }

    // ---------------------------------------------------------------- 辅助

    enum Layer { NONE, MICRO, COMPACT }

    record Run(long lastTokens, long peakBefore, long peakAfter, int compressions,
               Map<Layer, Integer> layerCounts, List<String> trace) {
    }

    /**
     * 用脚本智能体跑 steps 步：每步加入 提示、工具调用、工具结果，并在调用模型前执行压缩检查
     */
    private static Run simulate(int steps, String toolResult, ContextManager manager, boolean enabled) {
        SimulatedAgent agent = new SimulatedAgent(toolResult);
        manager.setEnabled(enabled);
        agent.setContextManager(manager);

        Map<Layer, Integer> counts = new java.util.EnumMap<>(Layer.class);
        List<String> trace = new ArrayList<>();
        long peakBefore = 0;
        long peakAfter = 0;
        int compressions = 0;
        for (int i = 0; i < steps; i++) {
            agent.step();
            long before = agent.tokensBefore;
            long after = agent.tokensAfter;
            Layer layer = before == after ? Layer.NONE : agent.level;
            peakBefore = Math.max(peakBefore, before);
            peakAfter = Math.max(peakAfter, after);
            if (layer != Layer.NONE) {
                counts.merge(layer, 1, Integer::sum);
                compressions++;
            }
            if (i < 12) {
                trace.add(before + "->" + after);
            }
        }
        return new Run(agent.tokensAfter, peakBefore, peakAfter, compressions, counts, trace);
    }

    static class SimulatedAgent extends ReActAgent {

        private final String toolResult;

        long tokensBefore;

        long tokensAfter;

        Layer level;

        SimulatedAgent(String toolResult) {
            this.toolResult = toolResult;
            setState(AgentState.RUNNING);
            getMessageList().add(new UserMessage("原始任务"));
        }

        @Override
        public boolean think() {
            getMessageList().add(new UserMessage("下一步提示"));
            tokensBefore = ContextSnapshot.estimateTokens(getMessageList());
            level = layerOf(getContextManager(), getMessageList());
            beforeCallLLM();
            tokensAfter = ContextSnapshot.estimateTokens(getMessageList());
            return true;
        }

        @Override
        public String act() {
            int step = getMessageList().size();
            getMessageList().add(new AssistantMessage("", Map.of(),
                    List.of(new AssistantMessage.ToolCall("call_" + step, "function", "readFile", "{}"))));
            getMessageList().add(new ToolResponseMessage(List.of(
                    new ToolResponseMessage.ToolResponse("call_" + step, "readFile", toolResult))));
            return "ok";
        }
    }

    private static void row(StringBuilder out, String name, List<Message> before, List<Message> after, ContextManager manager) {
        long b = ContextSnapshot.estimateTokens(before);
        long a = ContextSnapshot.estimateTokens(after);
        Layer layer = before == after ? Layer.NONE : layerOf(manager, before);
        out.append(String.format("%-36s %-8s %-8s %-12s %-18s %-7s%n",
                name, String.format("%.1f%%", b * 100.0 / manager.getModelContextLimit()), layer,
                before.size() + " -> " + after.size(), b + " -> " + a,
                String.format("%.1f%%", a * 100.0 / b)));
    }

    private static Layer layerOf(ContextManager manager, List<Message> messages) {
        double occupancy = (double) ContextSnapshot.estimateTokens(messages) / manager.getModelContextLimit();
        if (occupancy >= manager.getCompactThreshold()) {
            return Layer.COMPACT;
        }
        if (occupancy >= manager.getMicroCompactThreshold()) {
            return Layer.MICRO;
        }
        return Layer.NONE;
    }

    private static ContextSnapshot snapshot(List<Message> messages, ContextManager manager) {
        return new ContextSnapshot(messages, 0, messages.size(), manager.getCompressorChatClient());
    }

    private static ContextManager manager(long limit, ChatClient summaryClient) {
        ContextManager manager = new ContextManager();
        manager.setModelContextLimit(limit);
        manager.setCompressorChatClient(summaryClient);
        return manager;
    }

    /**
     * 返回固定摘要的替身。failure 不为 null 时抛出异常，用来模拟摘要生成失败
     */
    private static ChatClient summaryClient(AtomicInteger calls, RuntimeException failure) {
        ChatClient client = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(client.prompt().user(anyString()).call().content()).thenAnswer(invocation -> {
            calls.incrementAndGet();
            if (failure != null) {
                throw failure;
            }
            return SUMMARY_TEXT;
        });
        return client;
    }

    /**
     * 一条用户原始任务 + steps 步（提示、工具调用、工具结果），工具结果的长度为 chars
     */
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
