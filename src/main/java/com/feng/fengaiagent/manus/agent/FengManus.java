package com.feng.fengaiagent.manus.agent;

import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.feng.fengaiagent.advisor.MyLoggerAdvisor;
import com.feng.fengaiagent.manus.tool.ToolResultFormatter;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

/**
 * 风风儿的 AI 超级智能体（拥有自主规划能力，可以直接使用）
 * <p>
 * 原型作用域：每次向 Spring 索取都新建一个实例。
 * 智能体内部保存着本次任务的对话记录和运行状态，不能让多个请求共用同一个实例，否则对话记录会混在一起。
 */
@Component
@Scope("prototype")
public class FengManus extends ToolCallAgent {

    public FengManus(ToolCallback[] allTools, ChatModel dashscopeChatModel, ToolResultFormatter resultFormatter,
                     @Value("${manus.compressor-model}") String compressorModel) {
        super(allTools, resultFormatter);
        this.setName("FengManus");
        // 你是 FengManus，一个全能的 AI 助手，旨在解决用户提出的任何任务。你拥有多种工具可供调用，能够高效地完成复杂的请求
        String SYSTEM_PROMPT = """
                You are FengManus, an all-capable AI assistant, aimed at solving any task presented by the user.
                You have various tools at your disposal that you can call upon to efficiently complete complex requests.
                """;

        this.setSystemPrompt(SYSTEM_PROMPT);
        /*
         * 根据用户需求，主动选择最合适的工具或工具组合。
         * 对于复杂任务，你可以将问题拆解为多个步骤，并逐步使用不同的工具来解决。
         * 每次使用工具后，需要清晰地说明执行结果，并给出后续建议。
         * 如果你想在任何时候终止交互，可以使用 terminate工具/函数调用。
         */
        String NEXT_STEP_PROMPT = """
                Based on user needs, proactively select the most appropriate tool or combination of tools.
                For complex tasks, you can break down the problem and use different tools step by step to solve it.
                After using each tool, clearly explain the execution results and suggest the next steps.
                If you want to stop the interaction at any point, use the `terminate` tool/function call.
                """;
        this.setNextStepPrompt(NEXT_STEP_PROMPT);
        this.setMaxSteps(20);
        // 初始化 AI 对话客户端（主模型 qwen-plus）
        ChatClient chatClient = ChatClient.builder(dashscopeChatModel)
                .defaultAdvisors(new MyLoggerAdvisor())
                .build();
        this.setChatClient(chatClient);

        // 初始化压缩专用 ChatClient（使用配置的便宜模型生成摘要，默认 qwen-turbo）
        ChatClient compressorChatClient = ChatClient.builder(dashscopeChatModel)
                .defaultOptions(DashScopeChatOptions.builder()
                        .withModel(compressorModel)
                        .build())
                .build();
        this.getContextManager().setCompressorChatClient(compressorChatClient);
    }
}
