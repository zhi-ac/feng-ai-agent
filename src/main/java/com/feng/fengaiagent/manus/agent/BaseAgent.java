package com.feng.fengaiagent.manus.agent;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.feng.fengaiagent.manus.agent.context.ContextManager;
import com.feng.fengaiagent.manus.agent.context.ContextSnapshot;
import com.feng.fengaiagent.manus.agent.event.AgentEvent;
import com.feng.fengaiagent.manus.agent.event.AgentEventListener;
import com.feng.fengaiagent.manus.agent.model.AgentState;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * 抽象基础代理类，用于管理代理状态和执行流程。
 * <p>
 * 提供状态转换、内存管理和基于步骤的执行循环的基础功能。
 * 子类必须实现step方法。
 */
@Data
@Slf4j
public abstract class BaseAgent {

    // 核心属性
    private String name;

    // 提示词
    private String systemPrompt;
    private String nextStepPrompt;

    // 代理状态
    private AgentState state = AgentState.IDLE;

    // 执行步骤控制
    private int currentStep = 0;
    private int maxSteps = 10;

    // LLM 大模型
    private ChatClient chatClient;

    // Memory 记忆（需要自主维护会话上下文）
    private List<Message> messageList = new ArrayList<>();

    // 上下文管理器（三级压缩机制）
    private ContextManager contextManager = new ContextManager();

    /**
     * 结束原因：区分"模型直接文字回答""调用终止工具""达到步数上限"
     */
    public enum FinishReason { ANSWER, TERMINATE, MAX_STEPS }

    // 本次运行为什么结束，运行中或出错时为 null
    private FinishReason finishReason;

    // 最近一次出错的说明，状态为 ERROR 时有效
    private String lastError;

    // 本次运行产生的全部文件，结束时随结论一起报告
    private final List<AgentEvent.Artifact> artifacts = new ArrayList<>();

    // 事件监听器：接收运行过程中的想法、工具结果、结束、出错；默认不处理
    private AgentEventListener eventListener = event -> {
    };

    /**
     * 运行代理
     *
     * @param userPrompt 用户提示词
     * @return 执行结果
     */
    public String run(String userPrompt) {
        // 1、基础校验
        if (this.state != AgentState.IDLE) {
            throw new RuntimeException("Cannot run agent from state: " + this.state);
        }
        if (StrUtil.isBlank(userPrompt)) {
            throw new RuntimeException("Cannot run agent with empty user prompt");
        }
        // 2、执行，更改状态
        this.state = AgentState.RUNNING;
        // 记录消息上下文
        messageList.add(new UserMessage(userPrompt));
        // 保存结果列表
        List<String> results = new ArrayList<>();
        try {
            // 执行循环（出错时立即停止，不再继续后续步骤）
            for (int i = 0; i < maxSteps && state == AgentState.RUNNING; i++) {
                int stepNumber = i + 1;
                currentStep = stepNumber;
                log.info("Executing step {}/{}", stepNumber, maxSteps);
                // 单步执行
                String stepResult = step();
                String result = "Step " + stepNumber + ": " + stepResult;
                results.add(result);
            }
            // 只有步数用完仍在运行，才算达到步数上限；最后一步正常结束的不算
            if (state == AgentState.RUNNING) {
                state = AgentState.FINISHED;
                finishReason = FinishReason.MAX_STEPS;
                results.add("Terminated: Reached max steps (" + maxSteps + ")");
            }
            if (state == AgentState.ERROR) {
                results.add("执行错误：" + lastError);
            } else {
                // 结论：模型直接文字回答时用回答本身，否则补一次总结
                results.add(conclusion());
            }
            return String.join("\n", results);
        } catch (Exception e) {
            state = AgentState.ERROR;
            log.error("error executing agent", e);
            return "执行错误" + e.getMessage();
        } finally {
            // 3、清理资源
            this.cleanup();
        }
    }

    /**
     * 运行代理（流式输出）：每一步的想法和工具结果通过事件监听器推送，结束时推送结论或出错原因
     *
     * @param userPrompt 用户提示词
     * @return 执行结果
     */
    public SseEmitter runStream(String userPrompt) {
        // 创建一个超时时间较长的 SseEmitter
        return runStream(userPrompt, new SseEmitter(300000L)); // 5 分钟超时
    }

    /**
     * 运行代理（流式输出），使用调用方提供的 SseEmitter。
     * 调用方可以先设置事件监听器 {@link #setEventListener(AgentEventListener)}，把事件转成流式事件推送。
     *
     * @param userPrompt 用户提示词
     * @param sseEmitter 由调用方创建的流式连接
     * @return 执行结果
     */
    public SseEmitter runStream(String userPrompt, SseEmitter sseEmitter) {
        // 使用线程异步处理，避免阻塞主线程
        CompletableFuture.runAsync(() -> {
            // 1、基础校验
            try {
                if (this.state != AgentState.IDLE) {
                    sseEmitter.send("错误：无法从状态运行代理：" + this.state);
                    sseEmitter.complete();
                    return;
                }
                if (StrUtil.isBlank(userPrompt)) {
                    sseEmitter.send("错误：不能使用空提示词运行代理");
                    sseEmitter.complete();
                    return;
                }
            } catch (Exception e) {
                sseEmitter.completeWithError(e);
            }
            // 2、执行，更改状态
            this.state = AgentState.RUNNING;
            // 记录消息上下文
            messageList.add(new UserMessage(userPrompt));
            try {
                // 执行循环（出错时立即停止，不再继续后续步骤）
                for (int i = 0; i < maxSteps && state == AgentState.RUNNING; i++) {
                    int stepNumber = i + 1;
                    currentStep = stepNumber;
                    log.info("Executing step {}/{}", stepNumber, maxSteps);
                    // 单步执行（过程由 step 内部通过事件报告）
                    step();
                }
                // 只有步数用完仍在运行，才算达到步数上限；最后一步正常结束的不算
                if (state == AgentState.RUNNING) {
                    state = AgentState.FINISHED;
                    finishReason = FinishReason.MAX_STEPS;
                }
                if (state == AgentState.ERROR) {
                    fire(new AgentEvent.Fail("任务执行出错：" + lastError));
                } else {
                    fire(finishEvent());
                }
                // 正常完成
                sseEmitter.complete();
            } catch (Exception e) {
                state = AgentState.ERROR;
                log.error("error executing agent", e);
                try {
                    sseEmitter.send("执行错误：" + e.getMessage());
                    sseEmitter.complete();
                } catch (IOException ex) {
                    sseEmitter.completeWithError(ex);
                }
            } finally {
                // 3、清理资源
                this.cleanup();
            }
        });

        // 设置超时回调
        sseEmitter.onTimeout(() -> {
            this.state = AgentState.ERROR;
            this.cleanup();
            log.warn("SSE connection timeout");
        });
        // 设置完成回调
        sseEmitter.onCompletion(() -> {
            if (this.state == AgentState.RUNNING) {
                this.state = AgentState.FINISHED;
            }
            this.cleanup();
            log.info("SSE connection completed");
        });
        return sseEmitter;
    }

    /**
     * 定义单个步骤
     *
     * @return
     */
    public abstract String step();

    /**
     * 清理资源
     */
    protected void cleanup() {
        // 子类可以重写此方法来清理资源
        finishReason = null;
        lastError = null;
        artifacts.clear();
    }

    /**
     * 向监听器报告一个事件，并记录其中产生的文件
     */
    protected void fire(AgentEvent event) {
        if (event instanceof AgentEvent.Tool tool) {
            artifacts.addAll(tool.artifacts());
        }
        eventListener.onEvent(event);
    }

    /**
     * 组装结束事件。模型直接文字回答时，回答本身就是结论；其余情况补一次总结。
     * 总结失败不影响"任务已结束"这一事实，在事件里标记出来即可。
     */
    private AgentEvent.Finish finishEvent() {
        String reason = finishReason.name().toLowerCase(Locale.ROOT);
        List<AgentEvent.Artifact> files = List.copyOf(artifacts);
        if (finishReason == FinishReason.ANSWER) {
            return new AgentEvent.Finish(lastAssistantText(), reason, false, files, currentStep);
        }
        try {
            return new AgentEvent.Finish(synthesizeConclusion(), reason, false, files, currentStep);
        } catch (Exception e) {
            log.error("生成最终结论失败", e);
            return new AgentEvent.Finish("任务已执行完毕，但结论生成失败：" + e.getMessage(), reason, true, files, currentStep);
        }
    }

    /**
     * 同步运行时的结论文本，逻辑与 {@link #finishEvent()} 一致
     */
    private String conclusion() {
        return finishEvent().summary();
    }

    /**
     * 最终答案合成：不带工具，让模型根据完整执行记录写出给用户看的结论
     */
    protected String synthesizeConclusion() {
        String SUMMARY_PROMPT = """
                以上是你完成用户任务的完整执行记录。
                请用用户提问所使用的语言，直接向用户给出最终结论，要求：
                1. 先说清楚任务的结果，再说明做了什么；
                2. 如果生成或下载了文件，写明文件名；
                3. 如有必要，给出后续建议；
                4. 只输出结论本身，不要提到「记录」「步骤」「工具」等内部过程；
                5. 如果生成或下载了文件，页面会直接提供下载入口，只需写出文件名，不需要另外下载文件或生成链接。
                """;
        List<Message> messages = new ArrayList<>(messageList);
        messages.add(new UserMessage(SUMMARY_PROMPT));
        return getChatClient().prompt(new Prompt(messages))
                .system(getSystemPrompt())
                .call()
                .content();
    }

    /**
     * 模型最近一次直接给出的文字回答
     */
    private String lastAssistantText() {
        Message last = CollUtil.getLast(messageList);
        if (last instanceof AssistantMessage assistantMessage && StrUtil.isNotBlank(assistantMessage.getText())) {
            return assistantMessage.getText();
        }
        return "任务已结束，模型没有给出文字说明。";
    }

    /**
     * 在调用 LLM 之前触发的钩子方法
     * 用于执行上下文压缩等操作，防止消息列表无限增长导致超出模型上下文窗口
     */
    protected void beforeCallLLM() {
        if (contextManager == null || !contextManager.isEnabled()) {
            return;
        }
        ContextSnapshot snapshot = new ContextSnapshot(
                messageList,
                0,
                messageList.size(),
                // 优先使用压缩专用 ChatClient（便宜模型），未设置则回退主 ChatClient
                contextManager.getCompressorChatClient() != null
                        ? contextManager.getCompressorChatClient()
                        : chatClient
        );
        List<Message> compressed = contextManager.checkAndCompress(snapshot);
        if (compressed != messageList) {
            // 压缩生效，替换消息列表
            messageList = compressed;
            log.info("上下文压缩完成，压缩后消息数：{}", messageList.size());
        }
    }
}
