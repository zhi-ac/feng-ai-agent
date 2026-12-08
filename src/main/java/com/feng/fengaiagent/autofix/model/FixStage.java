package com.feng.fengaiagent.autofix.model;

/**
 * 修复流程的阶段（对应七步流程）
 * <p>
 * 阶段由程序控制顺序推进，AI 只在当前阶段内做判断。
 */
public enum FixStage {

    /** 领单 */
    CLAIM("领单"),

    /** 拿日志 */
    COLLECT_LOG("拿日志"),

    /** 找原因 */
    ROOT_CAUSE("找原因"),

    /** 改代码并提交 */
    FIX_CODE("改代码"),

    /** 验证并截图 */
    VERIFY("验证截图"),

    /** 人工判断（流程在这里暂停） */
    WAITING_HUMAN("人工确认"),

    /** 流转单子 */
    ADVANCE("流转单子");

    private final String label;

    FixStage(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
