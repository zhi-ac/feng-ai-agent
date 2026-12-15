package com.feng.fengaiagent.autofix.agent;

import org.bsc.langgraph4j.state.AgentState;

import java.util.Map;

/**
 * 自动排障流程的图状态
 * <p>
 * 状态是一张键值表，节点读它、返回要改动的键，由图负责合并。
 * 这里只放"决定下一步往哪走"的业务数据：单号、日志、计数器、标记。
 * <p>
 * 过程事件不放进状态：事件是给页面看的输出，不参与路由决策，
 * 由 {@link BugFixGraphAgent} 在运行时直接推送并自己累积。
 * 这样状态里的值全是字符串和数字，天然可序列化——LangGraph4j 默认用对象流序列化状态，
 * 放进一个没实现 Serializable 的对象就会让整张图跑不起来。
 * <p>
 * 单子对象本身也不放进状态，需要时用单号回队列表读最新的一份，避免两处各存一份事实。
 */
public class BugFixState extends AgentState {

    /** 本次运行编号 */
    public static final String RUN_ID = "runId";
    /** 正在处理的单号，没领到单子时不存在 */
    public static final String TICKET_ID = "ticketId";
    /** 日志内容 */
    public static final String LOG_CONTENT = "logContent";
    /** 日志文件名 */
    public static final String LOG_FILE = "logFile";

    /** 找原因已尝试次数 */
    public static final String ROOT_CAUSE_ATTEMPTS = "rootCauseAttempts";
    /** 找原因是否已通过验收 */
    public static final String ROOT_CAUSE_PASSED = "rootCausePassed";

    /** 本轮改代码已尝试次数 */
    public static final String PATCH_ATTEMPTS = "patchAttempts";
    /** 改代码是否已提交成功 */
    public static final String COMMITTED = "committed";
    /** 验证不通过后重新改代码的轮次，从 1 开始 */
    public static final String FIX_ROUNDS = "fixRounds";
    /** 验证是否通过 */
    public static final String VERIFIED = "verified";

    /** 打回原因，下一次问模型时带上 */
    public static final String FEEDBACK = "feedback";
    /** 终局失败原因，非空即表示流程该走向失败节点 */
    public static final String FAIL_REASON = "failReason";
    /** 运行结果：NO_TICKET / WAITING_HUMAN / FAILED */
    public static final String OUTCOME = "outcome";

    public BugFixState(Map<String, Object> initData) {
        super(initData);
    }

    public String runId() {
        return this.<String>value(RUN_ID).orElse("");
    }

    /**
     * 正在处理的单号，没领到单子时为 null
     */
    public String ticketId() {
        return this.<String>value(TICKET_ID).orElse(null);
    }

    public String logContent() {
        return this.<String>value(LOG_CONTENT).orElse("");
    }

    public String logFile() {
        return this.<String>value(LOG_FILE).orElse("");
    }

    public int rootCauseAttempts() {
        return this.<Integer>value(ROOT_CAUSE_ATTEMPTS).orElse(0);
    }

    public boolean rootCausePassed() {
        return this.<Boolean>value(ROOT_CAUSE_PASSED).orElse(false);
    }

    public int patchAttempts() {
        return this.<Integer>value(PATCH_ATTEMPTS).orElse(0);
    }

    public boolean committed() {
        return this.<Boolean>value(COMMITTED).orElse(false);
    }

    public int fixRounds() {
        return this.<Integer>value(FIX_ROUNDS).orElse(1);
    }

    public boolean verified() {
        return this.<Boolean>value(VERIFIED).orElse(false);
    }

    public String feedback() {
        return this.<String>value(FEEDBACK).orElse("");
    }

    /**
     * 终局失败原因，没有失败时为空字符串
     */
    public String failReason() {
        return this.<String>value(FAIL_REASON).orElse("");
    }

    /**
     * 流程是否已经决定走向失败节点
     */
    public boolean failed() {
        return !failReason().isEmpty();
    }

    public String outcome() {
        return this.<String>value(OUTCOME).orElse("");
    }
}
