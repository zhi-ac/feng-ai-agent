package com.feng.fengaiagent.autofix.model;

/**
 * 单子状态
 * <p>
 * 正向流转：待处理 → 进行中 → 待人工确认 → 已修复
 * 分支状态：处理失败、已打回（打回后可回到进行中）
 */
public enum TicketStatus {

    /** 待处理：队列中等待被领走 */
    PENDING("待处理"),

    /** 进行中：已被某个运行实例领走 */
    IN_PROGRESS("进行中"),

    /** 待人工确认：智能体已完成修复和验证，等待人查看截图 */
    WAITING_HUMAN("待人工确认"),

    /** 已修复：人确认通过后流转到该状态 */
    FIXED("已修复"),

    /** 处理失败：尝试次数超限等原因，智能体无法继续 */
    FAILED("处理失败"),

    /** 已打回：人查看截图后认为没有修好 */
    REJECTED("已打回"),

    /** 已跳过：之前因为"只在页面端出现"等原因被搁置 */
    SKIPPED("已跳过");

    private final String label;

    TicketStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
