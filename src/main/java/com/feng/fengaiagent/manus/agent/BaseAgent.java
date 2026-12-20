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
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * 抽象基础代理类，用于管理代理状态和执行流程。
 * <p>
 * 提供状态转换、内存管理和基于步骤的执行循环的基础功能。
 * 子类必须实现step方法。
 * <p>
 * 内核不依赖任何界面技术：运行过程中的想法、工具结果、结束、出错都通过
 * {@link AgentEventListener} 报告，由调用方决定怎么展示（例如转成流式事件推给页面）。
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

    // 上下文管理器（三层压缩机制：微压缩 / 摘要压缩 / 兜底裁剪）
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

    // 随工具调用传给工具的上下文（例如沙箱按用户分目录用的 userId）。
    // 纯 Map，内核不认识 Web 层；由调用方（控制器）在运行前设置
    private java.util.Map<String, Object> toolContext = java.util.Map.of();

    /**
     * 同步运行代理，阻塞到任务结束。
     * 过程中的事件同样会发给监听器，整段文字结果作为返回值。
     *
     * @param userPrompt 用户提示词
     * @return 每一步的结果和最后的结论；出错时返回出错说明
     * @throws IllegalArgumentException 智能体不在空闲状态，或者提示词为空
     */
    public String run(String userPrompt) {
        checkReady(userPrompt);
        try {
            return String.join("\n", execute(userPrompt));
        } catch (Exception e) {
            // 出错事件已经发给监听器，同步调用方通过返回值拿到出错原因
            return "执行错误" + e.getMessage();
        }
    }

    /**
     * 异步运行代理，立即返回。过程中的想法和工具结果通过事件监听器报告，
     * 任务结束时报告结论或出错原因。返回的任务在智能体运行结束时才结束。
     *
     * @param userPrompt 用户提示词
     * @return 任务结束（无论成功还是出错）时完成的任务
     */
    public CompletableFuture<Void> runAsync(String userPrompt) {
        // 使用线程异步处理，避免阻塞调用方
        return CompletableFuture.runAsync(() -> {
            try {
                execute(userPrompt);
            } catch (IllegalArgumentException e) {
                // 参数不合法，任务没有开始：把原因告诉监听器
                fire(new AgentEvent.Fail("错误：" + e.getMessage()));
            } catch (Exception e) {
                // 执行循环之外出错：出错事件已经在 execute 里发出，这里不需要再处理
            }
        });
    }

    /**
     * 请求停止运行。当前这一步执行完后不再继续，结束时按出错报告。
     * 没有在运行时不做任何事。
     */
    public void stop() {
        if (this.state == AgentState.RUNNING) {
            this.state = AgentState.ERROR;
            this.lastError = "运行被中止";
        }
    }

    /**
     * 定义单个步骤
     *
     * @return
     */
    public abstract String step();

    /**
     * 运行前的校验
     *
     * @throws IllegalArgumentException 智能体不在空闲状态，或者提示词为空
     */
    private void checkReady(String userPrompt) {
        if (this.state != AgentState.IDLE) {
            throw new IllegalArgumentException("无法从状态运行代理：" + this.state);
        }
        if (StrUtil.isBlank(userPrompt)) {
            throw new IllegalArgumentException("不能使用空提示词运行代理");
        }
    }

    /**
     * 执行一次完整任务：执行循环、结束处理、清理资源。同步和异步两种运行方式共用这段逻辑。
     *
     * @param userPrompt 用户提示词，调用前必须已通过 {@link #checkReady} 校验
     * @return 每一步的文字结果，最后一项是结论或出错说明
     * @throws RuntimeException 执行循环之外出错。此时出错事件已经发给监听器
     */
    private List<String> execute(String userPrompt) {
        checkReady(userPrompt);
        // 执行，更改状态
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
                // 单步执行（过程由 step 内部通过事件报告）
                String stepResult = step();
                results.add("Step " + stepNumber + ": " + stepResult);
            }
            // 只有步数用完仍在运行，才算达到步数上限；最后一步正常结束的不算
            if (state == AgentState.RUNNING) {
                state = AgentState.FINISHED;
                finishReason = FinishReason.MAX_STEPS;
                results.add("Terminated: Reached max steps (" + maxSteps + ")");
            }
            if (state == AgentState.ERROR) {
                results.add("执行错误：" + lastError);
                fire(new AgentEvent.Fail("任务执行出错：" + lastError));
            } else {
                // 结论：模型直接文字回答时用回答本身，否则补一次总结
                AgentEvent.Finish finish = finishEvent();
                results.add(finish.summary());
                fire(finish);
            }
            return results;
        } catch (Exception e) {
            state = AgentState.ERROR;
            log.error("error executing agent", e);
            fire(new AgentEvent.Fail("执行错误：" + e.getMessage()));
            throw e;
        } finally {
            // 清理资源
            this.cleanup();
        }
    }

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
        return getChatClient().prompt(buildPrompt(messages))
                .call()
                .content();
    }

    /**
     * 组装发给模型的请求：系统提示固定放在第一条，后面是对话记录。
     * 不用 ChatClient 的 system 方法，它会把系统提示追加在末尾，之后被新增的消息夹在中间。
     */
    protected Prompt buildPrompt(List<Message> messages) {
        return buildPrompt(messages, null);
    }

    /**
     * 组装发给模型的请求，并带上调用选项
     */
    protected Prompt buildPrompt(List<Message> messages, ChatOptions options) {
        List<Message> all = new ArrayList<>();
        if (StrUtil.isNotBlank(getSystemPrompt())) {
            all.add(new SystemMessage(getSystemPrompt()));
        }
        all.addAll(messages);
        return new Prompt(all, options != null ? options : ChatOptions.builder().build());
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
