package com.feng.fengaiagent.manus.agent;

import com.feng.fengaiagent.manus.agent.model.AgentState;
import com.feng.fengaiagent.manus.tool.ToolResultFormatter;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.tool.ToolCallback;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 接口报"输入过长"时的兜底裁剪重试（reactive）离线测试：
 * 用脚本化的 ChatModel 代替真实模型，不产生费用。
 */
class ToolCallAgentLengthRetryTest {

    private static final String LENGTH_ERROR = "InvalidParameter: Range of input length should be [1, 129024]";

    @Test
    void 输入过长时裁剪后重试成功() {
        List<Integer> sentSizes = new ArrayList<>();
        ScriptedModel model = new ScriptedModel(prompt -> {
            sentSizes.add(prompt.getInstructions().size());
            if (sentSizes.size() == 1) {
                throw new RuntimeException(LENGTH_ERROR);
            }
            return new ChatResponse(List.of(new Generation(new AssistantMessage("裁剪后的回答"))));
        });

        ToolCallAgent agent = agent(model);
        agent.setState(AgentState.RUNNING);
        agent.getMessageList().addAll(longHistory());

        boolean shouldAct = agent.think();

        assertFalse(shouldAct, "重试成功后模型直接回答，任务结束");
        assertEquals(AgentState.FINISHED, agent.getState());
        assertEquals(2, sentSizes.size(), "应当恰好重试一次");
        assertTrue(sentSizes.get(1) < sentSizes.get(0), "重试时发出的消息应比首次少（已裁剪）");
        assertEquals("原始任务", agent.getMessageList().get(0).getText(), "裁剪后原始任务仍保留");
    }

    @Test
    void 重试两次仍过长则报错停止() {
        List<Integer> sentSizes = new ArrayList<>();
        ScriptedModel model = new ScriptedModel(prompt -> {
            sentSizes.add(prompt.getInstructions().size());
            throw new RuntimeException(LENGTH_ERROR);
        });

        ToolCallAgent agent = agent(model);
        agent.setState(AgentState.RUNNING);
        agent.getMessageList().addAll(longHistory());

        agent.think();

        assertEquals(AgentState.ERROR, agent.getState());
        assertEquals(3, sentSizes.size(), "首次 + 最多 2 次重试");
    }

    @Test
    void 普通报错不触发裁剪重试() {
        List<Integer> sentSizes = new ArrayList<>();
        ScriptedModel model = new ScriptedModel(prompt -> {
            sentSizes.add(prompt.getInstructions().size());
            throw new RuntimeException("Connection reset");
        });

        ToolCallAgent agent = agent(model);
        agent.setState(AgentState.RUNNING);
        agent.getMessageList().addAll(longHistory());

        agent.think();

        assertEquals(AgentState.ERROR, agent.getState());
        assertEquals(1, sentSizes.size(), "非长度报错不应重试");
    }

    @Test
    void 长度报错识别覆盖常见文案与异常链() {
        assertTrue(ToolCallAgent.isInputTooLong(new RuntimeException(LENGTH_ERROR)));
        assertTrue(ToolCallAgent.isInputTooLong(new RuntimeException("wrapped",
                new IllegalStateException("This model's maximum context length is 8192 tokens"))));
        assertTrue(ToolCallAgent.isInputTooLong(new RuntimeException("prompt is too long: 210000 tokens")));
        assertFalse(ToolCallAgent.isInputTooLong(new RuntimeException("Connection reset")));
        assertFalse(ToolCallAgent.isInputTooLong(new RuntimeException((String) null)));
    }

    private static ToolCallAgent agent(ChatModel model) {
        ToolCallAgent agent = new ToolCallAgent(new ToolCallback[0], new ToolResultFormatter(List.of()));
        agent.setName("LengthRetryAgent");
        agent.setChatClient(ChatClient.builder(model).build());
        return agent;
    }

    /**
     * 脚本化模型：每次调用交给脚本函数决定返回或抛错
     */
    record ScriptedModel(Function<Prompt, ChatResponse> script) implements ChatModel {

        @Override
        public ChatResponse call(Prompt prompt) {
            return script.apply(prompt);
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.just(call(prompt));
        }

        @Override
        public ChatOptions getDefaultOptions() {
            return ChatOptions.builder().build();
        }
    }

    /**
     * 一条原始任务 + 8 步完整记录（提示、工具调用、工具结果）
     */
    private static List<Message> longHistory() {
        List<Message> messages = new ArrayList<>();
        messages.add(new UserMessage("原始任务"));
        for (int i = 1; i <= 8; i++) {
            messages.add(new UserMessage("下一步提示"));
            messages.add(new AssistantMessage("", Map.of(),
                    List.of(new AssistantMessage.ToolCall("call_" + i, "function", "readFile", "{}"))));
            messages.add(new ToolResponseMessage(List.of(
                    new ToolResponseMessage.ToolResponse("call_" + i, "readFile", "内容"))));
        }
        return messages;
    }
}
