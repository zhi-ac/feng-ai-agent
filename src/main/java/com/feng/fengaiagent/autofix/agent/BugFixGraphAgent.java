package com.feng.fengaiagent.autofix.agent;

import com.feng.fengaiagent.autofix.model.Evidence;
import com.feng.fengaiagent.autofix.model.FixStage;
import com.feng.fengaiagent.autofix.model.FixTicket;
import com.feng.fengaiagent.autofix.model.TicketStatus;
import com.feng.fengaiagent.autofix.service.CodeFixService;
import com.feng.fengaiagent.autofix.service.EvidenceValidator;
import com.feng.fengaiagent.autofix.service.LogCollectService;
import com.feng.fengaiagent.autofix.service.TicketClaimService;
import com.feng.fengaiagent.autofix.service.VerifyService;
import com.feng.fengaiagent.autofix.store.TicketQueue;
import lombok.extern.slf4j.Slf4j;
import org.bsc.langgraph4j.CompileConfig;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphRepresentation;
import org.bsc.langgraph4j.StateGraph;
import org.bsc.langgraph4j.state.Channel;
import org.bsc.langgraph4j.state.Channels;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;
import static org.bsc.langgraph4j.action.AsyncNodeAction.node_async;

/**
 * 自动排障智能体的图版本：把七步流程画成一张有环状态图
 * <p>
 * 与 {@link BugFixAgent} 并存，两者行为一致、对外契约一致（RunReport / FixEvent 共用），
 * 区别只在流程怎么表达：
 * <ul>
 *   <li>{@link BugFixAgent}：控制流写在语法里——三层嵌套 for、committed/waitingHuman 标志位、多处提前 return。</li>
 *   <li>本类：控制流是数据——节点描述"做什么"，条件边描述"去哪"，重试是图上的一条回边。</li>
 * </ul>
 * 好处有三：流程可被导出成图（见 {@link #graphDiagram()}）、每一步的中间值都落在一张可检查的键值表上、
 * 调重试次数或加一个节点不用动别的节点的代码。
 * <p>
 * 只依赖 langgraph4j-core，不依赖它的 Spring AI 集成模块——集成模块编译期依赖 Spring AI GA（1.1.x/2.x），
 * 与本项目锁定的 1.0.0-M6 冲突。节点内部照旧调用 Spring AI 的 ChatClient（经 {@link FixModelGateway}）。
 *
 * <h3>图的形状</h3>
 * <pre>
 *   START → 领单 → 拿日志 → 找原因 ⇄ 改代码 ⇄ 验证截图 → 人工确认 → END
 *              ↘       ↓         ↘      ↓          ↓
 *                ──────┴──────────→  失败  ←────────┘        （任何一步超次数上限）
 * </pre>
 * 「找原因」「改代码」各有一条打回自己的回边；「验证截图」有一条回到「改代码」的回边（最多两轮）。
 *
 * <h3>为什么每次运行都重新建图</h3>
 * 节点要把过程事件推给本次请求的连接，这个出口不能存在字段上（多个请求会串），
 * 也不适合放进状态里（它是运行期上下文，不是业务数据）。
 * 建图是纯内存操作，没有 IO，相比一次模型调用可以忽略，所以在 {@link #run} 里建，让节点闭包捕获本次的出口。
 */
@Slf4j
public class BugFixGraphAgent {

    /** 找原因最多尝试次数 */
    public static final int MAX_ROOT_CAUSE_ATTEMPTS = BugFixAgent.MAX_ROOT_CAUSE_ATTEMPTS;
    /** 改代码每轮最多尝试次数 */
    public static final int MAX_PATCH_ATTEMPTS = BugFixAgent.MAX_PATCH_ATTEMPTS;
    /** 验证不通过时，最多重新改几轮 */
    public static final int MAX_FIX_ROUNDS = BugFixAgent.MAX_FIX_ROUNDS;

    /** 节点名 */
    private static final String CLAIM = "claim";
    private static final String COLLECT_LOG = "collect_log";
    private static final String ROOT_CAUSE = "root_cause";
    private static final String PATCH = "patch";
    private static final String VERIFY = "verify";
    private static final String HUMAN_GATE = "human_gate";
    private static final String FAIL = "fail";

    /** 条件边的去向标记 */
    private static final String GO_END = "end";
    private static final String GO_FAIL = "fail";
    private static final String GO_RETRY = "retry";
    private static final String GO_NEXT = "next";

    /** 递归上限：最长路径约 15 个节点，留足余量，同时防止图上出现意外的死循环 */
    private static final int RECURSION_LIMIT = 60;

    /** 改代码次数用尽时的终局失败原因 */
    private static final String PATCH_FAIL_REASON = "经过 " + MAX_PATCH_ATTEMPTS + " 次尝试，仍无法提交合格的修改";

    private final TicketQueue queue;
    private final TicketClaimService claimService;
    private final LogCollectService logService;
    private final EvidenceValidator evidenceValidator;
    private final CodeFixService codeFixService;
    private final VerifyService verifyService;
    private final FixModelGateway gateway;

    public BugFixGraphAgent(TicketQueue queue, TicketClaimService claimService, LogCollectService logService,
                            EvidenceValidator evidenceValidator, CodeFixService codeFixService,
                            VerifyService verifyService, FixModelGateway gateway) {
        this.queue = queue;
        this.claimService = claimService;
        this.logService = logService;
        this.evidenceValidator = evidenceValidator;
        this.codeFixService = codeFixService;
        this.verifyService = verifyService;
        this.gateway = gateway;
    }

    // ---------------------------------------------------------------- 对外入口

    /**
     * 运行一次：领一张单子并处理到"等待人工确认"
     */
    public BugFixAgent.RunReport run(String runId) {
        return run(runId, event -> {
        });
    }

    /**
     * 运行一次，过程事件通过 onEvent 实时推送
     * <p>
     * 事件不经过状态：这里用一个本地列表把每个事件先接住再转推给 onEvent，
     * 运行结束后用它组装 {@link BugFixAgent.RunReport}。这样状态里全是可序列化的值，
     * 也保证了并发运行时各自的事件不会串到一起（列表是本次调用私有的）。
     */
    public BugFixAgent.RunReport run(String runId, Consumer<BugFixAgent.FixEvent> onEvent) {
        List<BugFixAgent.FixEvent> collected = new ArrayList<>();
        Consumer<BugFixAgent.FixEvent> sink = event -> {
            collected.add(event);
            onEvent.accept(event);
        };
        try {
            Optional<BugFixState> finalState = build(sink).invoke(Map.of(BugFixState.RUN_ID, runId));
            BugFixState state = finalState.orElseThrow(() -> new IllegalStateException("图没有返回最终状态"));
            return new BugFixAgent.RunReport(runId, state.ticketId(), state.outcome(), collected);
        } catch (Exception e) {
            log.error("[{}] 图运行失败", runId, e);
            String message = "运行出错：" + e.getMessage();
            sink.accept(new BugFixAgent.FixEvent(runId, null, "处理失败", message));
            return new BugFixAgent.RunReport(runId, null, "FAILED", collected);
        }
    }

    /**
     * 把这张图导出成 Mermaid 源码，前端可以直接渲染成流程图
     */
    public String graphDiagram() {
        try {
            return build(event -> {
            }).getGraph(GraphRepresentation.Type.MERMAID, "自动排障流程").content();
        } catch (Exception e) {
            throw new IllegalStateException("导出流程图失败", e);
        }
    }

    // ---------------------------------------------------------------- 建图

    /**
     * 声明每个状态键怎么合并：全是"后写覆盖"，并声明默认值以免节点读到 null。
     * <p>
     * 注意事件不在这里：事件是给页面看的输出，不参与路由，不进状态（进了状态就要可序列化，
     * 而 FixEvent 没有也不该实现 Serializable）。事件由 {@link #run} 里的本地列表累积。
     */
    private static Map<String, Channel<?>> channels() {
        Map<String, Channel<?>> channels = new HashMap<>();
        channels.put(BugFixState.ROOT_CAUSE_ATTEMPTS, Channels.base(() -> 0));
        channels.put(BugFixState.PATCH_ATTEMPTS, Channels.base(() -> 0));
        channels.put(BugFixState.FIX_ROUNDS, Channels.base(() -> 1));
        channels.put(BugFixState.COMMITTED, Channels.base(() -> false));
        channels.put(BugFixState.ROOT_CAUSE_PASSED, Channels.base(() -> false));
        channels.put(BugFixState.VERIFIED, Channels.base(() -> false));
        channels.put(BugFixState.FEEDBACK, Channels.base(() -> ""));
        channels.put(BugFixState.FAIL_REASON, Channels.base(() -> ""));
        channels.put(BugFixState.OUTCOME, Channels.base(() -> ""));
        return channels;
    }

    /**
     * 组装并编译这张图
     *
     * @param onEvent 本次运行的事件出口，被节点闭包捕获，不会串到别的运行上
     */
    private CompiledGraph<BugFixState> build(Consumer<BugFixAgent.FixEvent> onEvent) {
        try {
            StateGraph<BugFixState> workflow = new StateGraph<>(channels(), BugFixState::new)
                    .addNode(CLAIM, node_async(s -> claim(s, onEvent)))
                    .addNode(COLLECT_LOG, node_async(s -> collectLog(s, onEvent)))
                    .addNode(ROOT_CAUSE, node_async(s -> rootCause(s, onEvent)))
                    .addNode(PATCH, node_async(s -> patch(s, onEvent)))
                    .addNode(VERIFY, node_async(s -> verify(s, onEvent)))
                    .addNode(HUMAN_GATE, node_async(s -> humanGate()))
                    .addNode(FAIL, node_async(s -> fail(s, onEvent)))

                    .addEdge(StateGraph.START, CLAIM)
                    // 没领到单子：结果已定为 NO_TICKET，直接结束；领到了：去拿日志
                    .addConditionalEdges(CLAIM, edge_async(s -> s.ticketId() == null ? GO_END : GO_NEXT),
                            Map.of(GO_END, StateGraph.END, GO_NEXT, COLLECT_LOG))
                    .addConditionalEdges(COLLECT_LOG, edge_async(this::failOrNext),
                            Map.of(GO_FAIL, FAIL, GO_NEXT, ROOT_CAUSE))
                    // 找原因：验收通过去改代码；被打回且没超次数就回自己重来；超次数去失败
                    .addConditionalEdges(ROOT_CAUSE, edge_async(s -> s.rootCausePassed() ? GO_NEXT : failOrRetry(s)),
                            Map.of(GO_NEXT, PATCH, GO_RETRY, ROOT_CAUSE, GO_FAIL, FAIL))
                    // 改代码：提交成功去验证，否则同上
                    .addConditionalEdges(PATCH, edge_async(s -> s.committed() ? GO_NEXT : failOrRetry(s)),
                            Map.of(GO_NEXT, VERIFY, GO_RETRY, PATCH, GO_FAIL, FAIL))
                    // 验证：通过去人工确认；不通过回改代码再修一轮；轮次用尽去失败
                    .addConditionalEdges(VERIFY, edge_async(s -> s.verified() ? GO_NEXT : failOrRetry(s)),
                            Map.of(GO_NEXT, HUMAN_GATE, GO_RETRY, PATCH, GO_FAIL, FAIL))
                    .addEdge(HUMAN_GATE, StateGraph.END)
                    .addEdge(FAIL, StateGraph.END);

            return workflow.compile(CompileConfig.builder().recursionLimit(RECURSION_LIMIT).build());
        } catch (Exception e) {
            throw new IllegalStateException("自动排障流程图构建失败", e);
        }
    }

    /**
     * 节点已经写明失败原因就走失败，否则继续下一步
     */
    private String failOrNext(BugFixState state) {
        return state.failed() ? GO_FAIL : GO_NEXT;
    }

    /**
     * 节点写明失败原因就走失败，否则打回重来
     * <p>
     * 次数上限的判断放在节点里而不是边上：只有节点知道自己这是第几次尝试、为什么没过，
     * 边只读结论做路由。这样"要不要放弃"和"为什么放弃"在同一处产生，不会两处对不上。
     */
    private String failOrRetry(BugFixState state) {
        return state.failed() ? GO_FAIL : GO_RETRY;
    }

    // ---------------------------------------------------------------- 节点

    /**
     * 第一步：领一张单子。领不到就把结果定成 NO_TICKET，条件边会直接走到 END。
     */
    private Map<String, Object> claim(BugFixState state, Consumer<BugFixAgent.FixEvent> onEvent) {
        String runId = state.runId();
        TicketClaimService.ClaimResult claim = claimService.claim(runId);
        if (!claim.hasTicket()) {
            emit(onEvent, runId, null, "领单", "没有可领的单子：" + claim.reason());
            return Map.of(BugFixState.OUTCOME, "NO_TICKET");
        }
        String ticketId = claim.ticket().getId();
        emit(onEvent, runId, ticketId,
                "领单", "领到单子「" + claim.ticket().getTitle() + "」，来源：" + claim.reason(),
                "领单", "领单运行编号 " + runId + "，已二次核对没有被其他运行实例抢走");
        return Map.of(BugFixState.TICKET_ID, ticketId);
    }

    /**
     * 第二步：拿日志。提取码过期时由 LogCollectService 自己重新操作一遍拿新日志。
     */
    private Map<String, Object> collectLog(BugFixState state, Consumer<BugFixAgent.FixEvent> onEvent) {
        String runId = state.runId();
        String ticketId = state.ticketId();
        LogCollectService.LogCollectResult logs = logService.collect(runId, queue.get(ticketId));
        if (logs.logContent() == null) {
            return Map.of(BugFixState.FAIL_REASON, "拿日志失败：" + logs.message());
        }
        emit(onEvent, runId, ticketId, "拿日志", logs.message() + "，日志文件：" + logs.logFile());
        // 用 HashMap 而不是 Map.of：Map.of 不允许值为 null，日志文件名理论上可能为空
        Map<String, Object> result = new HashMap<>();
        result.put(BugFixState.LOG_CONTENT, logs.logContent());
        result.put(BugFixState.LOG_FILE, logs.logFile() == null ? "" : logs.logFile());
        return result;
    }

    /**
     * 第三步：让模型找原因，程序逐字核对它给的依据。不合格就留下打回原因，回边会重来。
     */
    private Map<String, Object> rootCause(BugFixState state, Consumer<BugFixAgent.FixEvent> onEvent) {
        String runId = state.runId();
        String ticketId = state.ticketId();
        int attempt = state.rootCauseAttempts() + 1;
        Map<String, String> sources = codeFixService.readSourceFiles(ticketId);

        BugFixAgent.RootCauseReport candidate = gateway.askRootCause(queue.get(ticketId),
                state.logContent(), state.logFile(), sources, state.feedback());

        if (candidate == null) {
            // 模型没按格式交卷：不推事件（与原实现一致），只把要求留给下一轮提示词
            return retry("找原因", null, attempt, MAX_ROOT_CAUSE_ATTEMPTS,
                    BugFixState.ROOT_CAUSE_ATTEMPTS, BugFixState.ROOT_CAUSE_PASSED,
                    "上一次没有按要求的格式返回结果，请严格按格式输出。",
                    "经过 " + MAX_ROOT_CAUSE_ATTEMPTS + " 次尝试，仍无法给出有依据的根因",
                    state, onEvent);
        }

        EvidenceValidator.ValidationResult validation = evidenceValidator.validate(
                candidate.cause(), candidate.toEvidence(), state.logContent(), sources);
        log.info("[{}] 根因交卷：{}", runId, describe(candidate));

        if (!validation.passed()) {
            return retry("找原因", "第 " + attempt + " 次交卷被打回：" + validation.reason(),
                    attempt, MAX_ROOT_CAUSE_ATTEMPTS,
                    BugFixState.ROOT_CAUSE_ATTEMPTS, BugFixState.ROOT_CAUSE_PASSED,
                    "上一次的结论被打回：" + validation.reason() + "。请重新分析，依据的原话必须逐字来自日志或源码。",
                    "经过 " + MAX_ROOT_CAUSE_ATTEMPTS + " 次尝试，仍无法给出有依据的根因",
                    state, onEvent);
        }

        // 验收通过：把根因写进单子，阶段推进到"找原因"
        FixTicket updated = queue.get(ticketId);
        updated.setRootCause(candidate.cause());
        updated.setEvidence(candidate.toEvidence());
        updated.setAttempts(updated.getAttempts() + 1);
        TicketClaimService.moveToStage(updated, FixStage.ROOT_CAUSE, runId, "根因：" + candidate.cause());
        queue.update(updated);

        emit(onEvent, runId, ticketId, "找原因", "根因：" + candidate.cause());
        for (Evidence item : candidate.toEvidence()) {
            emit(onEvent, runId, ticketId, "找原因",
                    ("LOG".equals(item.getType()) ? "日志依据" : "代码依据") + "："
                            + item.getLocation() + "「" + item.getQuote() + "」");
        }
        Map<String, Object> result = new HashMap<>();
        result.put(BugFixState.ROOT_CAUSE_PASSED, true);
        result.put(BugFixState.ROOT_CAUSE_ATTEMPTS, attempt);
        result.put(BugFixState.FEEDBACK, "");
        return result;
    }

    /**
     * 第四步：让模型给出一次最小改动，程序管住改动范围，通过后提交到 fix 分支
     */
    private Map<String, Object> patch(BugFixState state, Consumer<BugFixAgent.FixEvent> onEvent) {
        String runId = state.runId();
        String ticketId = state.ticketId();
        int attempt = state.patchAttempts() + 1;
        Map<String, String> sources = codeFixService.readSourceFiles(ticketId);

        BugFixAgent.PatchPlan plan = gateway.askPatch(queue.get(ticketId), state.logContent(), sources, state.feedback());
        if (plan == null) {
            // 模型没按格式交卷：不推事件（与原实现一致），只把要求留给下一轮提示词
            return retry("改代码", null, attempt, MAX_PATCH_ATTEMPTS,
                    BugFixState.PATCH_ATTEMPTS, BugFixState.COMMITTED,
                    "上一次没有按要求的格式返回结果，请严格按格式输出。",
                    PATCH_FAIL_REASON, state, onEvent);
        }

        String applied = codeFixService.applyPatch(ticketId, plan.fileName(), plan.oldText(), plan.newText());
        if (applied.startsWith("错误")) {
            return retry("改代码", "第 " + attempt + " 次修改被打回：" + applied,
                    attempt, MAX_PATCH_ATTEMPTS,
                    BugFixState.PATCH_ATTEMPTS, BugFixState.COMMITTED, applied,
                    PATCH_FAIL_REASON, state, onEvent);
        }

        CodeFixService.ChangeCheck check = codeFixService.checkChanges(ticketId);
        if (!check.allowed()) {
            codeFixService.discardChanges(ticketId);
            return retry("改代码", "第 " + attempt + " 次修改被打回：" + check.detail(),
                    attempt, MAX_PATCH_ATTEMPTS,
                    BugFixState.PATCH_ATTEMPTS, BugFixState.COMMITTED,
                    "改动不符合最小变更要求：" + check.detail() + "。请缩小改动范围。",
                    PATCH_FAIL_REASON, state, onEvent);
        }

        String commitResult = codeFixService.commit(ticketId, plan.commitMessage());
        if (commitResult.startsWith("错误")) {
            codeFixService.discardChanges(ticketId);
            return retry("改代码", "提交失败：" + commitResult,
                    attempt, MAX_PATCH_ATTEMPTS,
                    BugFixState.PATCH_ATTEMPTS, BugFixState.COMMITTED, commitResult,
                    PATCH_FAIL_REASON, state, onEvent);
        }

        emit(onEvent, runId, ticketId,
                "改代码", check.detail(),
                "改代码", commitResult);
        Map<String, Object> result = new HashMap<>();
        result.put(BugFixState.PATCH_ATTEMPTS, attempt);
        result.put(BugFixState.COMMITTED, true);
        result.put(BugFixState.FEEDBACK, "");
        return result;
    }

    /**
     * 第五步：把出问题的操作重新走一遍并截图。
     * 通过则单子停在"待人工确认"；不通过则清掉本轮进度，回边去改代码，最多两轮。
     */
    private Map<String, Object> verify(BugFixState state, Consumer<BugFixAgent.FixEvent> onEvent) {
        String runId = state.runId();
        String ticketId = state.ticketId();
        int round = state.fixRounds();
        FixTicket verified = verifyService.verify(runId, queue.get(ticketId));

        if (verified.getStatus() == TicketStatus.WAITING_HUMAN) {
            emit(onEvent, runId, ticketId,
                    "验证截图", "重新操作后校验通过，截图：" + verified.getScreenshotPath(),
                    "人工确认", "流程已暂停，请查看截图判断是否修好；确认后才会流转单子");
            return Map.of(BugFixState.VERIFIED, true);
        }

        emit(onEvent, runId, ticketId, "验证截图", "重新操作后校验未通过，需要重新修改");
        Map<String, Object> result = new HashMap<>();
        result.put(BugFixState.VERIFIED, false);
        if (round >= MAX_FIX_ROUNDS) {
            result.put(BugFixState.FAIL_REASON, "经过 " + MAX_FIX_ROUNDS + " 轮修改，验证仍未通过");
        } else {
            // 开下一轮：轮次加一，本轮的尝试次数和提交标记清零
            result.put(BugFixState.FIX_ROUNDS, round + 1);
            result.put(BugFixState.PATCH_ATTEMPTS, 0);
            result.put(BugFixState.COMMITTED, false);
            result.put(BugFixState.FEEDBACK, "");
        }
        return result;
    }

    /**
     * 第六步：人工确认关卡。图在这里结束，单子停在"待人工确认"，
     * 由人调用 /review 接口决定流转还是打回——AI 自己无法推进单子状态。
     * <p>
     * 这个节点只写结果标记，不推送事件：验证节点已经把"流程已暂停，请查看截图"推出去了。
     */
    private Map<String, Object> humanGate() {
        return Map.of(BugFixState.OUTCOME, "WAITING_HUMAN");
    }

    /**
     * 终局失败：把单子标记成"处理失败"并记下原因
     */
    private Map<String, Object> fail(BugFixState state, Consumer<BugFixAgent.FixEvent> onEvent) {
        String runId = state.runId();
        String ticketId = state.ticketId();
        String reason = state.failReason();
        if (ticketId != null) {
            FixTicket current = queue.get(ticketId);
            current.setStatus(TicketStatus.FAILED);
            current.addHistory(runId, "处理失败", reason);
            queue.update(current);
        }
        emit(onEvent, runId, ticketId, "处理失败", reason);
        return Map.of(BugFixState.OUTCOME, "FAILED");
    }

    // ---------------------------------------------------------------- 小工具

    /**
     * 一步没过：记下次数和打回原因；次数用尽时同时写下终局失败原因，
     * 由条件边决定是回边重来还是走向失败节点。
     *
     * @param stage       事件属于哪个阶段，与前端进度条上的阶段名一致
     * @param message     推给用户看的一句话；为 null 表示这一步不推送（模型没交卷时只留给下一轮提示词）
     * @param attempt     这是第几次尝试
     * @param max         次数上限
     * @param attemptsKey 次数在状态里的键
     * @param passedKey   通过标记在状态里的键，重来时置为 false
     * @param feedback    下一次问模型时带上的打回原因
     * @param failReason  次数用尽时的终局失败原因
     */
    private Map<String, Object> retry(String stage, String message, int attempt, int max,
                                      String attemptsKey, String passedKey,
                                      String feedback, String failReason, BugFixState state,
                                      Consumer<BugFixAgent.FixEvent> onEvent) {
        Map<String, Object> result = new HashMap<>();
        result.put(attemptsKey, attempt);
        result.put(passedKey, false);
        result.put(BugFixState.FEEDBACK, feedback);
        if (message != null) {
            emit(onEvent, state.runId(), state.ticketId(), stage, message);
        }
        if (attempt >= max) {
            result.put(BugFixState.FAIL_REASON, failReason);
        }
        return result;
    }

    private String describe(BugFixAgent.RootCauseReport report) {
        StringBuilder text = new StringBuilder(report.cause());
        for (Evidence item : report.toEvidence()) {
            text.append(" | ").append(item.getType()).append(' ').append(item.getLocation())
                    .append(" 「").append(item.getQuote()).append('」');
        }
        return text.toString();
    }

    /**
     * 推送事件：只负责实时推给本次运行的出口（出口内部会累积，见 {@link #run}），
     * 不返回任何要写进状态的东西。
     *
     * @param stageAndMessage 按"阶段、内容"成对传入
     */
    private void emit(Consumer<BugFixAgent.FixEvent> onEvent, String runId, String ticketId,
                      String... stageAndMessage) {
        for (int i = 0; i + 1 < stageAndMessage.length; i += 2) {
            String stage = stageAndMessage[i];
            String message = stageAndMessage[i + 1];
            log.info("[{}] {} - {}", runId, stage, message);
            onEvent.accept(new BugFixAgent.FixEvent(runId, ticketId, stage, message));
        }
    }
}
