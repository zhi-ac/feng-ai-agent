package com.feng.fengaiagent.autofix.agent;

import com.feng.fengaiagent.autofix.model.FixTicket;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.Map;

/**
 * 自动排障的模型出口：负责拼提示词、调用模型、解析模型交回的 JSON
 * <p>
 * 图版本的智能体（{@link BugFixGraphAgent}）通过它问模型两件事：找原因、改代码。
 * 交卷的格式沿用 {@link BugFixAgent} 里公开的两个 record，两套实现共用同一份契约。
 * <p>
 * 这里不用 Spring AI 的结构化输出：当前版本（1.0.0-M6）的这个功能会报
 * "The template string is not valid"，所以让模型直接输出 JSON 文本，由程序解析。
 */
@Slf4j
public class FixModelGateway {

    private final ChatClient chatClient;

    public FixModelGateway(ChatClient chatClient) {
        this.chatClient = chatClient;
    }

    /**
     * 让模型分析根因。返回 null 表示模型没有按要求交卷，调用方应打回重来。
     */
    public BugFixAgent.RootCauseReport askRootCause(FixTicket ticket, String logContent, String logFile,
                                                   Map<String, String> sources, String feedback) {
        String prompt = """
                你是一名资深的故障排查工程师。请结合日志和源码，找出这个问题的根本原因。

                要求：
                1. 结论必须有依据：至少提供一条日志依据和一条代码依据。
                2. 每条依据的 quote 必须是日志或源码中逐字出现的一句原话，不能改写。
                3. 日志依据的 type 填 LOG，location 填日志文件名；代码依据的 type 填 CODE，location 填文件名（例如 src/OrderService.java）。
                4. 只说明原因，不要给出修复方案。
                5. 只输出一个 JSON 对象，格式：{"cause": "根因结论", "evidence": [{"type": "LOG 或 CODE", "location": "文件名", "quote": "原话"}]}，不要输出其他内容。

                单子标题：%s
                问题描述：%s
                上报入口：%s
                复现输入：%s

                日志（文件名 %s）：
                ```
                %s
                ```

                源码：
                %s
                %s
                """.formatted(ticket.getTitle(), ticket.getDescription(),
                "api".equals(ticket.getEntry()) ? "接口端" : "页面端", ticket.getReproInput(),
                logFile, logContent, sourceText(sources),
                feedback.isEmpty() ? "" : "注意：" + feedback);
        try {
            BugFixAgent.RootCauseReport report = chat(prompt, BugFixAgent.RootCauseReport.class);
            return report == null || report.cause() == null || report.cause().isBlank() ? null : report;
        } catch (Exception e) {
            log.warn("分析根因失败：{}", e.getMessage());
            return null;
        }
    }

    /**
     * 让模型给出一次最小改动。返回 null 表示模型没有按要求交卷，调用方应打回重来。
     */
    public BugFixAgent.PatchPlan askPatch(FixTicket ticket, String logContent,
                                         Map<String, String> sources, String feedback) {
        String prompt = """
                你是一名谨慎的工程师，请给出修复这个问题的一次最小改动。

                要求：
                1. 只能修改 src/ 目录下的文件，不允许修改校验程序。
                2. 改动尽量小：最多改 2 个文件、30 行，只改与根因直接相关的代码。
                3. fileName 填文件路径（例如 src/OrderService.java）；oldText 填要替换的原文，必须是文件中逐字出现且唯一的一段；newText 填替换后的内容。
                4. commitMessage 用一句话说明修复了什么。
                5. 只输出一个 JSON 对象，格式：{"fileName": "src/OrderService.java", "oldText": "要替换的原文", "newText": "替换后的内容", "explanation": "修改说明", "commitMessage": "提交说明"}，不要输出其他内容。

                单子标题：%s
                问题描述：%s
                已确认的根因：%s

                源码：
                %s
                %s
                """.formatted(ticket.getTitle(), ticket.getDescription(), ticket.getRootCause(),
                sourceText(sources), feedback.isEmpty() ? "" : "注意：" + feedback);
        try {
            BugFixAgent.PatchPlan plan = chat(prompt, BugFixAgent.PatchPlan.class);
            if (plan == null || isBlank(plan.fileName()) || isBlank(plan.oldText()) || plan.newText() == null) {
                return null;
            }
            return plan;
        } catch (Exception e) {
            log.warn("生成修改方案失败：{}", e.getMessage());
            return null;
        }
    }

    /**
     * 调用模型并解析它返回的 JSON
     */
    private <T> T chat(String prompt, Class<T> type) {
        String text = chatClient.prompt(new Prompt(new UserMessage(prompt))).call().content();
        if (text == null) {
            throw new IllegalStateException("模型没有返回内容");
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalStateException("模型没有返回 JSON：" + text.substring(0, Math.min(200, text.length())));
        }
        try {
            return JSON_MAPPER.readValue(text.substring(start, end + 1), type);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("模型返回的 JSON 无法解析：" + e.getOriginalMessage(), e);
        }
    }

    private static String sourceText(Map<String, String> sources) {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, String> file : sources.entrySet()) {
            text.append("### 文件 ").append(file.getKey()).append("\n```\n").append(file.getValue()).append("\n```\n");
        }
        return text.toString();
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }

    private static final com.fasterxml.jackson.databind.ObjectMapper JSON_MAPPER =
            new com.fasterxml.jackson.databind.ObjectMapper()
                    .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
}
