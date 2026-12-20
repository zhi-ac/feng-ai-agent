package com.feng.fengaiagent.manus.agent;

import com.feng.fengaiagent.manus.agent.model.AgentState;
import com.feng.fengaiagent.manus.tool.ToolResultFormatter;
import com.feng.fengaiagent.manus.tool.ToolSandbox;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * act() 工具执行的离线回归测试。
 *
 * 背景：DefaultToolCallingManager 只从「本次 Prompt 的 options」里按名字找工具回调，
 * 不会复用 think() 阶段 ChatClient.tools(...) 的注册结果。DashScopeChatOptions 实现的是
 * FunctionCallingOptions，走 getFunctionCallbacks() 分支，所以 act() 必须显式带上
 * withFunctionCallbacks(...)，否则每次工具调用都抛
 * IllegalStateException: No ToolCallback found for tool name: xxx。
 *
 * 这里用假的 ToolCallback 代替真实工具，不调模型、不产生费用、不落盘。
 */
class ToolCallAgentActTest {

    @Test
    void act能按名字找到工具并执行且userId随上下文传入() {
        AtomicReference<ToolContext> seenContext = new AtomicReference<>();
        AtomicInteger calls = new AtomicInteger();
        ToolCallback scrape = recordingTool("scrapeWebPage", seenContext, calls);

        ToolCallAgent agent = new ToolCallAgent(new ToolCallback[]{scrape}, new ToolResultFormatter(List.of()));
        agent.setName("ActTestAgent");
        agent.getMessageList().add(new UserMessage("帮我抓取一个网页"));
        // 沙箱用的 userId 由 Web 层放进 toolContext，内核只负责透传
        agent.setToolContext(Map.of(ToolSandbox.USER_ID_KEY, 42L));
        agent.setToolCallChatResponse(toolCallResponse("scrapeWebPage"));

        String result = agent.act();

        assertEquals(1, calls.get(), "工具应当被真正执行一次（回调解析成功）");
        assertTrue(result.contains("scrapeWebPage"), "返回里应带上工具名");
        assertTrue(result.contains("抓取完成"), "返回里应带上工具的原始结果");
        // userId 必须传到工具方法，否则沙箱会回落到共享目录，用户之间文件互相可见
        assertNotNull(seenContext.get(), "工具应收到 ToolContext");
        assertEquals(42L, ToolSandbox.userId(seenContext.get()), "userId 应经 ToolContext 透传给工具");
        // 执行后消息上下文要补上助手消息与工具返回，供下一轮 think 使用
        assertTrue(agent.getMessageList().stream().anyMatch(m -> m instanceof ToolResponseMessage),
                "消息列表应包含工具返回消息");
    }

    @Test
    void 多个工具各自按名字匹配() {
        AtomicReference<ToolContext> ctxA = new AtomicReference<>();
        AtomicReference<ToolContext> ctxB = new AtomicReference<>();
        AtomicInteger callsA = new AtomicInteger();
        AtomicInteger callsB = new AtomicInteger();
        ToolCallback a = recordingTool("scrapeWebPage", ctxA, callsA);
        ToolCallback b = recordingTool("doTerminate", ctxB, callsB);

        ToolCallAgent agent = new ToolCallAgent(new ToolCallback[]{a, b}, new ToolResultFormatter(List.of()));
        agent.setName("ActMultiToolAgent");
        agent.getMessageList().add(new UserMessage("抓完就结束"));
        agent.setToolCallChatResponse(toolCallResponse("scrapeWebPage", "doTerminate"));

        agent.act();

        assertEquals(1, callsA.get(), "第一个工具按名字匹配执行");
        assertEquals(1, callsB.get(), "第二个工具按名字匹配执行");
        // doTerminate 是终止工具，调用后任务应结束
        assertEquals(AgentState.FINISHED, agent.getState());
    }

    /**
     * 造一个「模型要求调用这些工具」的响应
     */
    private static ChatResponse toolCallResponse(String... toolNames) {
        List<AssistantMessage.ToolCall> toolCalls = new java.util.ArrayList<>();
        for (int i = 0; i < toolNames.length; i++) {
            toolCalls.add(new AssistantMessage.ToolCall("call_" + i, "function", toolNames[i], "{}"));
        }
        AssistantMessage assistantMessage = new AssistantMessage("", Map.of(), toolCalls);
        return new ChatResponse(List.of(new Generation(assistantMessage)));
    }

    /**
     * 记录调用次数与收到的 ToolContext 的假工具
     */
    private static ToolCallback recordingTool(String name, AtomicReference<ToolContext> seenContext,
                                              AtomicInteger calls) {
        return new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return ToolDefinition.builder()
                        .name(name)
                        .description("离线测试用的假工具")
                        .inputSchema("{\"type\":\"object\",\"properties\":{}}")
                        .build();
            }

            @Override
            public String call(String toolInput) {
                return call(toolInput, null);
            }

            @Override
            public String call(String toolInput, ToolContext toolContext) {
                calls.incrementAndGet();
                seenContext.set(toolContext);
                return "抓取完成";
            }
        };
    }
}
