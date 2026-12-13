package com.feng.fengaiagent.autofix.agent;

import com.feng.fengaiagent.autofix.model.Evidence;
import com.feng.fengaiagent.autofix.model.FixTicket;
import com.feng.fengaiagent.autofix.model.TicketStatus;
import com.feng.fengaiagent.autofix.store.TicketQueue;
import com.feng.fengaiagent.autofix.service.CodeFixService;
import com.feng.fengaiagent.autofix.service.EvidenceValidator;
import com.feng.fengaiagent.autofix.service.LogCollectService;
import com.feng.fengaiagent.autofix.service.TicketClaimService;
import com.feng.fengaiagent.autofix.service.VerifyService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 自动排障智能体：按固定顺序把一张单子处理到"等待人工确认"
 * <p>
 * 步骤由代码控制顺序，AI 只负责两处判断：找原因、改代码。
 * AI 每次都要按固定格式"交卷"，由程序验收；验收不合格就带着原因打回重做，超过次数则单子标记为处理失败。
 * 流程走到"人工确认"就停下，由人查看截图决定是否流转。
 */
@Slf4j
public class BugFixAgent {

    /** 找原因最多尝试次数 */
    public static final int MAX_ROOT_CAUSE_ATTEMPTS = 3;
    /** 改代码每轮最多尝试次数 */
    public static final int MAX_PATCH_ATTEMPTS = 3;
    /** 验证不通过时，最多重新改几轮 */
    public static final int MAX_FIX_ROUNDS = 2;

    private final TicketQueue queue;
    private final TicketClaimService claimService;
    private final LogCollectService logService;
    private final EvidenceValidator evidenceValidator;
    private final CodeFixService codeFixService;
    private final VerifyService verifyService;
    private final ChatClient chatClient;

    public BugFixAgent(TicketQueue queue, TicketClaimService claimService, LogCollectService logService,
                       EvidenceValidator evidenceValidator, CodeFixService codeFixService,
                       VerifyService verifyService, ChatClient chatClient) {
        this.queue = queue;
        this.claimService = claimService;
        this.logService = logService;
        this.evidenceValidator = evidenceValidator;
        this.codeFixService = codeFixService;
        this.verifyService = verifyService;
        this.chatClient = chatClient;
    }

    /**
     * 运行结果
     *
     * @param runId    本次运行编号
     * @param ticketId 处理的单号（没有领到单子时为 null）
     * @param outcome  结果：NO_TICKET 没有可领的单子；WAITING_HUMAN 已完成修复和验证，等待人工确认；FAILED 处理失败
     * @param events   过程事件
     */
    public record RunReport(String runId, String ticketId, String outcome, List<FixEvent> events) {
    }

    /**
     * 过程事件（用于流式推送给前端）
     */
    public record FixEvent(String runId, String ticketId, String stage, String message) {
    }

    /**
     * 运行一次：领一张单子并处理到"等待人工确认"
     */
    public RunReport run(String runId) {
        return run(runId, event -> {
        });
    }

    /**
     * 运行一次，过程事件通过 listener 实时推送
     */
    public RunReport run(String runId, java.util.function.Consumer<FixEvent> listener) {
        List<FixEvent> events = new ArrayList<>();
        java.util.concurrent.atomic.AtomicReference<String> currentTicketId = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.function.BiConsumer<String, String> emit = (stage, message) -> {
            FixEvent event = event(runId, currentTicketId.get(), stage, message);
            events.add(event);
            listener.accept(event);
        };

        // 1. 领单
        TicketClaimService.ClaimResult claim = claimService.claim(runId);
        if (!claim.hasTicket()) {
            emit.accept("领单", "没有可领的单子：" + claim.reason());
            return new RunReport(runId, null, "NO_TICKET", events);
        }
        FixTicket ticket = claim.ticket();
        currentTicketId.set(ticket.getId());
        emit.accept("领单", "领到单子「" + ticket.getTitle() + "」，来源：" + claim.reason());
        emit.accept("领单", "领单运行编号 " + runId + "，已二次核对没有被其他运行实例抢走");

        // 2. 拿日志
        LogCollectService.LogCollectResult logs = logService.collect(runId, ticket);
        if (logs.logContent() == null) {
            return fail(runId, ticket, events, emit, "拿日志失败：" + logs.message());
        }
        emit.accept("拿日志", logs.message() + "，日志文件：" + logs.logFile());

        // 3. 找原因（必须有依据）
        RootCauseReport report = null;
        String feedback = "";
        for (int attempt = 1; attempt <= MAX_ROOT_CAUSE_ATTEMPTS; attempt++) {
            Map<String, String> sources = codeFixService.readSourceFiles(ticket.getId());
            RootCauseReport candidate = askRootCause(ticket, logs.logContent(), logs.logFile(), sources, feedback);
            if (candidate == null) {
                feedback = "上一次没有按要求的格式返回结果，请严格按格式输出。";
                continue;
            }
            StringBuilder submitted = new StringBuilder(candidate.cause());
            for (Evidence item : candidate.toEvidence()) {
                submitted.append(" | ").append(item.getType()).append(" ").append(item.getLocation())
                        .append(" 「").append(item.getQuote()).append("」");
            }
            log.info("[{}] 根因交卷：{}", runId, submitted);
            EvidenceValidator.ValidationResult validation = evidenceValidator.validate(
                    candidate.cause(), candidate.toEvidence(), logs.logContent(), sources);
            if (validation.passed()) {
                report = candidate;
                break;
            }
            feedback = "上一次的结论被打回：" + validation.reason() + "。请重新分析，依据的原话必须逐字来自日志或源码。";
            emit.accept("找原因", "第 " + attempt + " 次交卷被打回：" + validation.reason());
        }
        ticket = queue.get(ticket.getId());
        if (report == null) {
            return fail(runId, ticket, events, emit, "经过 " + MAX_ROOT_CAUSE_ATTEMPTS + " 次尝试，仍无法给出有依据的根因");
        }
        ticket.setRootCause(report.cause());
        ticket.setEvidence(report.toEvidence());
        ticket.setAttempts(ticket.getAttempts() + 1);
        TicketClaimService.moveToStage(ticket, com.feng.fengaiagent.autofix.model.FixStage.ROOT_CAUSE, runId, "根因：" + report.cause());
        queue.update(ticket);
        emit.accept("找原因", "根因：" + report.cause());
        for (Evidence item : ticket.getEvidence()) {
            emit.accept("找原因",
                    ("LOG".equals(item.getType()) ? "日志依据" : "代码依据") + "：" + item.getLocation() + "「" + item.getQuote() + "」");
        }

        // 4 + 5. 改代码并提交，然后验证截图；验证不通过就再改一轮
        boolean waitingHuman = false;
        for (int round = 1; round <= MAX_FIX_ROUNDS && !waitingHuman; round++) {
            String patchFeedback = "";
            boolean committed = false;
            for (int attempt = 1; attempt <= MAX_PATCH_ATTEMPTS && !committed; attempt++) {
                Map<String, String> sources = codeFixService.readSourceFiles(ticket.getId());
                PatchPlan plan = askPatch(ticket, logs.logContent(), sources, patchFeedback);
                if (plan == null) {
                    patchFeedback = "上一次没有按要求的格式返回结果，请严格按格式输出。";
                    continue;
                }
                String applied = codeFixService.applyPatch(ticket.getId(), plan.fileName(), plan.oldText(), plan.newText());
                if (applied.startsWith("错误")) {
                    patchFeedback = applied;
                    emit.accept("改代码", "第 " + attempt + " 次修改被打回：" + applied);
                    continue;
                }
                CodeFixService.ChangeCheck check = codeFixService.checkChanges(ticket.getId());
                if (!check.allowed()) {
                    codeFixService.discardChanges(ticket.getId());
                    patchFeedback = "改动不符合最小变更要求：" + check.detail() + "。请缩小改动范围。";
                    emit.accept("改代码", "第 " + attempt + " 次修改被打回：" + check.detail());
                    continue;
                }
                String commitResult = codeFixService.commit(ticket.getId(), plan.commitMessage());
                if (commitResult.startsWith("错误")) {
                    codeFixService.discardChanges(ticket.getId());
                    patchFeedback = commitResult;
                    emit.accept("改代码", "提交失败：" + commitResult);
                    continue;
                }
                committed = true;
                emit.accept("改代码", check.detail());
                emit.accept("改代码", commitResult);
            }
            if (!committed) {
                return fail(runId, queue.get(ticket.getId()), events, emit, "经过 " + MAX_PATCH_ATTEMPTS + " 次尝试，仍无法提交合格的修改");
            }
            FixTicket verified = verifyService.verify(runId, queue.get(ticket.getId()));
            if (verified.getStatus() == TicketStatus.WAITING_HUMAN) {
                waitingHuman = true;
                emit.accept("验证截图", "重新操作后校验通过，截图：" + verified.getScreenshotPath());
                emit.accept("人工确认", "流程已暂停，请查看截图判断是否修好；确认后才会流转单子");
            } else {
                emit.accept("验证截图", "重新操作后校验未通过，需要重新修改");
            }
        }
        if (!waitingHuman) {
            return fail(runId, queue.get(ticket.getId()), events, emit, "经过 " + MAX_FIX_ROUNDS + " 轮修改，验证仍未通过");
        }
        return new RunReport(runId, ticket.getId(), "WAITING_HUMAN", events);
    }

    private RunReport fail(String runId, FixTicket ticket, List<FixEvent> events,
                           java.util.function.BiConsumer<String, String> emit, String reason) {
        FixTicket current = queue.get(ticket.getId());
        current.setStatus(TicketStatus.FAILED);
        current.addHistory(runId, "处理失败", reason);
        queue.update(current);
        emit.accept("处理失败", reason);
        return new RunReport(runId, ticket.getId(), "FAILED", events);
    }

    private FixEvent event(String runId, String ticketId, String stage, String message) {
        log.info("[{}] {} - {}", runId, stage, message);
        return new FixEvent(runId, ticketId, stage, message);
    }

    /**
     * 让 AI 分析根因（结构化交卷）
     */
    private RootCauseReport askRootCause(FixTicket ticket, String logContent, String logFile,
                                         Map<String, String> sources, String feedback) {
        StringBuilder sourceText = new StringBuilder();
        for (Map.Entry<String, String> file : sources.entrySet()) {
            sourceText.append("### 文件 ").append(file.getKey()).append("\n```\n").append(file.getValue()).append("\n```\n");
        }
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
                logFile, logContent, sourceText,
                feedback.isEmpty() ? "" : "注意：" + feedback);
        try {
            RootCauseReport report = chat(prompt, RootCauseReport.class);
            return report == null || report.cause() == null || report.cause().isBlank() ? null : report;
        } catch (Exception e) {
            log.warn("分析根因失败：{}", e.getMessage());
            return null;
        }
    }

    /**
     * 让 AI 给出修改方案（结构化交卷）
     */
    private PatchPlan askPatch(FixTicket ticket, String logContent, Map<String, String> sources, String feedback) {
        StringBuilder sourceText = new StringBuilder();
        for (Map.Entry<String, String> file : sources.entrySet()) {
            sourceText.append("### 文件 ").append(file.getKey()).append("\n```\n").append(file.getValue()).append("\n```\n");
        }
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
                sourceText, feedback.isEmpty() ? "" : "注意：" + feedback);
        try {
            PatchPlan plan = chat(prompt, PatchPlan.class);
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
     * <p>
     * 当前 Spring AI 版本的结构化输出功能有缺陷（报 "The template string is not valid"），
     * 所以这里让模型直接输出 JSON 文本，由程序自己解析。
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

    private static final com.fasterxml.jackson.databind.ObjectMapper JSON_MAPPER =
            new com.fasterxml.jackson.databind.ObjectMapper()
                    .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    /**
     * 根因分析交卷内容
     */
    public record RootCauseReport(String cause, List<EvidenceItem> evidence) {
        List<Evidence> toEvidence() {
            List<Evidence> list = new ArrayList<>();
            if (evidence != null) {
                for (EvidenceItem item : evidence) {
                    if (item != null) {
                        list.add(new Evidence(item.type(), item.location(), item.quote()));
                    }
                }
            }
            return list;
        }
    }

    public record EvidenceItem(String type, String location, String quote) {
    }

    /**
     * 修改方案交卷内容
     */
    public record PatchPlan(String fileName, String oldText, String newText, String explanation, String commitMessage) {
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
