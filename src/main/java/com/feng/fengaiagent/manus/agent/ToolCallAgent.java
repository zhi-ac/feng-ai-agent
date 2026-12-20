package com.feng.fengaiagent.manus.agent;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.feng.fengaiagent.manus.agent.event.AgentEvent;
import com.feng.fengaiagent.manus.agent.model.AgentState;
import com.feng.fengaiagent.manus.tool.ToolResultFormatter;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.ToolCallback;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 处理工具调用的基础代理类，具体实现了 think 和 act 方法，可以用作创建实例的父类
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Slf4j
public class ToolCallAgent extends ReActAgent {

    /**
     * 接口报"输入过长"时，兜底裁剪后最多重试的次数
     */
    private static final int MAX_LENGTH_RETRY = 2;

    // 可用的工具
    private final ToolCallback[] availableTools;

    // 保存工具调用信息的响应结果（要调用那些工具）
    private ChatResponse toolCallChatResponse;

    // 工具调用管理者
    private final ToolCallingManager toolCallingManager;

    // 禁用 Spring AI 内置的工具调用机制，自己维护选项和消息上下文
    private final ChatOptions chatOptions;

    // 把工具返回整理成给用户看的说明
    private final ToolResultFormatter resultFormatter;

    public ToolCallAgent(ToolCallback[] availableTools, ToolResultFormatter resultFormatter) {
        super();
        this.availableTools = availableTools;
        this.resultFormatter = resultFormatter;
        this.toolCallingManager = ToolCallingManager.builder().build();
        // 禁用 Spring AI 内置的工具调用机制，自己维护选项和消息上下文
        this.chatOptions = DashScopeChatOptions.builder()
                .withProxyToolCalls(true)
                .build();
    }

    /**
     * 处理当前状态并决定下一步行动
     *
     * @return 是否需要执行行动
     */
    @Override
    public boolean think() {
        // 1、校验提示词，拼接用户提示词
        if (StrUtil.isNotBlank(getNextStepPrompt())) {
            UserMessage userMessage = new UserMessage(getNextStepPrompt());
            getMessageList().add(userMessage);
        }
        // 1.5、在调用 LLM 之前执行上下文压缩
        beforeCallLLM();
        // 2、调用 AI 大模型，获取工具调用结果。接口报"输入过长"时兜底裁剪后重试（reactive）
        for (int attempt = 0; ; attempt++) {
            // 系统提示固定放在第一条
            Prompt prompt = buildPrompt(getMessageList(), this.chatOptions);
            try {
                ChatResponse chatResponse = getChatClient().prompt(prompt)
                        .tools(availableTools)
                        // 工具上下文（如沙箱的 userId）随调用传给工具，模型看不到
                        .toolContext(getToolContext())
                        .call()
                        .chatResponse();
                return handleThinkResponse(chatResponse);
            } catch (Exception e) {
                if (attempt < MAX_LENGTH_RETRY && isInputTooLong(e)) {
                    log.warn(getName() + "的输入超过模型上限，兜底裁剪后重试（第 {} 次）：{}", attempt + 1, e.getMessage());
                    setMessageList(getContextManager().emergencyTrim(getMessageList()));
                    continue;
                }
                // 调用模型出错：状态改为出错，执行循环会停止后续步骤并告知用户
                log.error(getName() + "的思考过程遇到了问题：" + e.getMessage());
                setState(AgentState.ERROR);
                setLastError(e.getMessage());
                return false;
            }
        }
    }

    /**
     * 解析思考结果：直接文字回答则结束任务；需要工具则报告想法并返回 true
     */
    private boolean handleThinkResponse(ChatResponse chatResponse) {
        // 记录响应，用于等下 Act
        this.toolCallChatResponse = chatResponse;
        // 助手消息
        AssistantMessage assistantMessage = chatResponse.getResult().getOutput();
        // 获取要调用的工具列表
        List<AssistantMessage.ToolCall> toolCallList = assistantMessage.getToolCalls();
        // 输出提示信息
        String result = assistantMessage.getText();
        log.info(getName() + "的思考：" + result);
        log.info(getName() + "选择了 " + toolCallList.size() + " 个工具来使用");
        String toolCallInfo = toolCallList.stream()
                .map(toolCall -> String.format("工具名称：%s，参数：%s", toolCall.name(), toolCall.arguments()))
                .collect(Collectors.joining("\n"));
        log.info(toolCallInfo);
        // 如果不需要调用工具，返回 false
        if (toolCallList.isEmpty()) {
            // 模型直接给出文字回答：任务结束，回答本身作为结论（由执行循环取出最后一条助手消息）
            getMessageList().add(assistantMessage);
            setState(AgentState.FINISHED);
            setFinishReason(FinishReason.ANSWER);
            return false;
        }
        // 需要调用工具时，无需记录助手消息，因为调用工具时会自动记录
        // 模型在调用工具前后附带的文字，作为"想法"展示给用户
        if (StrUtil.isNotBlank(result)) {
            fire(new AgentEvent.Thought(result));
        }
        return true;
    }

    /**
     * 判断异常链里是否是"输入超过模型上下文上限"类报错。
     * 覆盖百炼/DashScope（Range of input length should be ...）、OpenAI 风格（context length / too long）
     * 和配对错误之外常见的长度报错文案。估算 token 不准时，这是最后一道保险。
     */
    static boolean isInputTooLong(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            String message = t.getMessage();
            if (message == null) {
                continue;
            }
            String lower = message.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("range of input length")
                    || lower.contains("input length")
                    || lower.contains("context length")
                    || lower.contains("maximum context")
                    || lower.contains("prompt is too long")
                    || lower.contains("input too long")
                    || lower.contains("too many tokens")) {
                return true;
            }
        }
        return false;
    }

    /**
     * 执行工具调用并处理结果
     *
     * @return 执行结果
     */
    @Override
    public String act() {
        if (!toolCallChatResponse.hasToolCalls()) {
            return "没有工具需要调用";
        }
        // 调用工具。DefaultToolCallingManager 只认 Prompt 里 options 携带的回调与上下文：
        // 1）工具回调必须在这里显式带上，不能指望 think 阶段 ChatClient.tools(...) 的注册结果；
        // 2）工具上下文（如沙箱 userId）也从这里读出并传给工具方法，模型看不到。
        DashScopeChatOptions actOptions = DashScopeChatOptions.builder()
                .withProxyToolCalls(true)
                .withFunctionCallbacks(List.of(availableTools))
                .withToolContext(getToolContext())
                .build();
        Prompt prompt = new Prompt(getMessageList(), actOptions);
        ToolExecutionResult toolExecutionResult = toolCallingManager.executeToolCalls(prompt, toolCallChatResponse);
        // 记录消息上下文，conversationHistory 已经包含了助手消息和工具调用返回的结果
        setMessageList(toolExecutionResult.conversationHistory());
        ToolResponseMessage toolResponseMessage = (ToolResponseMessage) CollUtil.getLast(toolExecutionResult.conversationHistory());
        // 工具调用列表与返回结果按顺序一一对应，用调用参数做结果归一化
        List<AssistantMessage.ToolCall> toolCallList = toolCallChatResponse.getResult().getOutput().getToolCalls();
        StringBuilder results = new StringBuilder();
        List<ToolResponseMessage.ToolResponse> responses = toolResponseMessage.getResponses();
        for (int i = 0; i < responses.size(); i++) {
            ToolResponseMessage.ToolResponse response = responses.get(i);
            String arguments = i < toolCallList.size() ? toolCallList.get(i).arguments() : "";
            ToolResultFormatter.ToolResult formatted = resultFormatter.format(response.name(), arguments, response.responseData());
            // 把归一化后的结果作为事件报告给监听器
            fire(new AgentEvent.Tool(response.name(), formatted.label(), formatted.success(),
                    formatted.summary(), formatted.detail(), formatted.artifacts()));
            if (results.length() > 0) {
                results.append("\n");
            }
            results.append("工具 ").append(response.name()).append(" 返回的结果：").append(response.responseData());
        }
        // 判断是否调用了终止工具
        boolean terminateToolCalled = responses.stream()
                .anyMatch(response -> response.name().equals("doTerminate"));
        if (terminateToolCalled) {
            // 任务结束，更改状态
            setState(AgentState.FINISHED);
            setFinishReason(FinishReason.TERMINATE);
        }
        log.info(results.toString());
        return results.toString();
    }
}
