package com.feng.fengaiagent.manus.agent.context;

import cn.hutool.core.collection.CollUtil;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.feng.fengaiagent.manus.agent.ToolCallAgent;
import com.feng.fengaiagent.manus.agent.model.AgentState;
import com.feng.fengaiagent.manus.tool.ToolResultFormatter;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbacks;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.boot.test.context.SpringBootTest;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 滑动窗口是否拆开"工具调用 / 工具结果"的实测。会调用真实模型、产生费用，需要手动运行：
 * mvn -Dtest=SlidingWindowPairingRealTest test
 * <p>
 * 验证两件事：
 * 1. 滑动窗口保留了工具结果、却删掉对应的工具调用时，模型接口是接受还是拒绝；
 * 2. 用户的原始任务被滑动窗口删掉后，模型是否还记得任务内容。
 */
@SpringBootTest
class SlidingWindowPairingRealTest {

    /**
     * 只出现在用户原始任务里的暗号，工具返回的内容里没有它
     */
    private static final String CODE = "PINEAPPLE-42";

    private static final String SYSTEM_PROMPT = """
            You are FengManus, an all-capable AI assistant, aimed at solving any task presented by the user.
            You have various tools at your disposal that you can call upon to efficiently complete complex requests.
            """;

    /**
     * 与 FengManus 相同的每步提示，保证每步产生的消息条数和线上一致
     */
    private static final String NEXT_STEP_PROMPT = """
            Based on user needs, proactively select the most appropriate tool or combination of tools.
            For complex tasks, you can break down the problem and use different tools step by step to solve it.
            After using each tool, clearly explain the execution results and suggest the next steps.
            If you want to stop the interaction at any point, use the `terminate` tool/function call.
            """;

    @Resource
    private ChatModel dashscopeChatModel;

    /**
     * 实验一：走和线上一模一样的执行路径，观察滑动窗口触发后发生了什么
     */
    @Test
    void slidingWindow_realModelRun() {
        RecordingChatModel model = new RecordingChatModel(dashscopeChatModel);
        ProbeTools tools = new ProbeTools();
        ProbeAgent agent = new ProbeAgent(ToolCallbacks.from(tools), model);
        agent.setName("ProbeAgent");
        agent.setSystemPrompt(SYSTEM_PROMPT);
        agent.setNextStepPrompt(NEXT_STEP_PROMPT);
        agent.setMaxSteps(12);
        // 与 BaseAgent.execute 的开头保持一致：进入运行状态，记录用户的原始任务
        agent.setState(AgentState.RUNNING);
        agent.getMessageList().add(new UserMessage(userPrompt()));

        int steps = 0;
        while (agent.getState() == AgentState.RUNNING && steps < 12) {
            agent.step();
            steps++;
        }

        StringBuilder report = new StringBuilder();
        report.append("\n==== 实验一：真实执行路径 ====\n");
        report.append("模型：").append(model.modelName).append("\n");
        for (int i = 0; i < model.sent.size(); i++) {
            String shape = model.sent.get(i);
            String body = shape.replaceFirst("^S", "");
            report.append("第 ").append(i + 1).append(" 次调用发给模型的消息：").append(shape);
            if (body.startsWith("T")) {
                report.append("  <- 第一条就是工具结果，对应的工具调用已被删除");
            }
            report.append("\n");
        }
        report.append("被接口拒绝的调用：").append(model.errors.isEmpty() ? "无" : String.join("；", model.errors)).append("\n");
        report.append("执行步数：").append(steps).append("，结束状态：").append(agent.getState())
                .append("，结束原因：").append(agent.getFinishReason()).append("\n");
        report.append("出错说明：").append(agent.getLastError()).append("\n");
        report.append("nextStep 被调用次数：").append(tools.nextStepCalls).append("\n");
        report.append("模型上报的暗号：").append(tools.reportedTask).append("\n");
        boolean remembered = CODE.equalsIgnoreCase(String.valueOf(tools.reportedTask).trim());
        report.append("原始任务是否被记住：").append(remembered ? "是" : "否").append("\n");
        report.append("模型的最后一句回答：").append(lastAssistantText(agent)).append("\n");
        System.out.println(report);

        Assumptions.assumeTrue(steps >= 3, "任务没有跑到滑动窗口触发的步数，本次结果不能说明问题");
    }

    /**
     * 实验二：直接构造"工具结果在前、工具调用已删除"的消息，排除模型行为的影响
     */
    @Test
    void orphanToolResponse_directCall() {
        ChatClient client = ChatClient.builder(dashscopeChatModel).build();
        ToolCallback[] tools = ToolCallbacks.from(new ProbeTools());

        // 先让模型真实发起一次工具调用，并像 ToolCallAgent.act 一样执行它，拿到带编号的工具结果
        ChatResponse first = client.prompt().system(SYSTEM_PROMPT).user("请调用 nextStep 工具")
                .tools(tools).call().chatResponse();
        AssistantMessage toolCall = first.getResult().getOutput();
        Assumptions.assumeTrue(toolCall.hasToolCalls(), "模型没有发起工具调用，本次无法验证");
        ChatOptions options = DashScopeChatOptions.builder().withProxyToolCalls(true).build();
        ToolExecutionResult executed = ToolCallingManager.builder().build()
                .executeToolCalls(new Prompt(List.of(new UserMessage("请调用 nextStep 工具"), toolCall), options), first);
        ToolResponseMessage toolResult = (ToolResponseMessage) CollUtil.getLast(executed.conversationHistory());

        String control = attempt(client, tools, List.of(toolCall, toolResult, new UserMessage(NEXT_STEP_PROMPT)));
        String orphan = attempt(client, tools, List.of(toolResult, new UserMessage(NEXT_STEP_PROMPT)));

        System.out.println("\n==== 实验二：直接调用 ====\n"
                + "对照组（工具调用和工具结果完整相邻）：" + control + "\n"
                + "实验组（只保留工具结果）：" + orphan + "\n");
    }

    private static String userPrompt() {
        return """
                这是一个测试，请严格按照下面的流程执行，不要调用其他工具，不要提前结束：
                1. 每一步只调用一次 nextStep；
                2. 当 nextStep 返回的内容包含 stop 时，调用一次 reportOriginalTask，把用户最初告诉你的暗号原样填入 task 参数；
                3. 上报后，用一句话写出这个暗号，然后结束。
                暗号是：%s
                """.formatted(CODE);
    }

    private static String attempt(ChatClient client, ToolCallback[] tools, List<Message> messages) {
        try {
            client.prompt(new Prompt(messages)).system(SYSTEM_PROMPT).tools(tools).call().chatResponse();
            return "接口接受";
        } catch (Exception e) {
            return "接口拒绝：" + RecordingChatModel.rootMessage(e);
        }
    }

    private static String lastAssistantText(ProbeAgent agent) {
        for (int i = agent.getMessageList().size() - 1; i >= 0; i--) {
            if (agent.getMessageList().get(i) instanceof AssistantMessage assistantMessage
                    && assistantMessage.getText() != null && !assistantMessage.getText().isBlank()) {
                return assistantMessage.getText();
            }
        }
        return "（没有文字回答）";
    }

    /**
     * 只做转发和记录的模型包装：记下每次实际发出的消息类型顺序，以及接口是否拒绝
     */
    static class RecordingChatModel implements ChatModel {

        private final ChatModel delegate;

        final List<String> sent = new ArrayList<>();

        final List<String> errors = new ArrayList<>();

        String modelName = "未知";

        RecordingChatModel(ChatModel delegate) {
            this.delegate = delegate;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            sent.add(shape(prompt));
            try {
                ChatResponse response = delegate.call(prompt);
                if (response != null && response.getMetadata() != null && response.getMetadata().getModel() != null) {
                    modelName = response.getMetadata().getModel();
                }
                return response;
            } catch (RuntimeException e) {
                errors.add("第 " + sent.size() + " 次调用被拒绝：" + rootMessage(e));
                throw e;
            }
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return delegate.stream(prompt);
        }

        @Override
        public ChatOptions getDefaultOptions() {
            return delegate.getDefaultOptions();
        }

        /**
         * 消息类型顺序，例如 SUUAT 表示 系统提示、用户、用户、助手、工具结果
         */
        static String shape(Prompt prompt) {
            return prompt.getInstructions().stream()
                    .map(message -> message.getMessageType().getValue().substring(0, 1).toUpperCase())
                    .collect(Collectors.joining());
        }

        static String rootMessage(Throwable e) {
            Throwable root = e;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            return String.valueOf(root.getMessage());
        }
    }

    /**
     * 测试用工具。nextStep 只返回 continue 或 stop，不会带出暗号
     */
    static class ProbeTools {

        int nextStepCalls;

        String reportedTask;

        @Tool(description = "推进任务。返回 continue 表示继续调用本工具，返回 stop 表示进入下一步")
        public String nextStep() {
            nextStepCalls++;
            return nextStepCalls >= 6 ? "stop" : "continue";
        }

        @Tool(description = "上报用户最初告诉你的暗号")
        public String reportOriginalTask(@ToolParam(description = "用户最初给出的暗号，原样填写") String task) {
            this.reportedTask = task;
            return "已记录";
        }
    }

    /**
     * 与 FengManus 的组装方式一致（同样的模型、同样的工具调用选项、默认参数的上下文管理器）
     */
    static class ProbeAgent extends ToolCallAgent {

        ProbeAgent(ToolCallback[] tools, ChatModel model) {
            super(tools, new ToolResultFormatter(List.of()));
            setChatClient(ChatClient.builder(model).build());
        }
    }
}
