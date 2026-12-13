package com.feng.fengaiagent.manus.agent;

import com.feng.fengaiagent.manus.agent.model.AgentState;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.extern.slf4j.Slf4j;

/**
 * ReAct (Reasoning and Acting) 模式的代理抽象类
 * 实现了思考-行动的循环模式
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Slf4j
public abstract class ReActAgent extends BaseAgent {

    /**
     * 处理当前状态并决定下一步行动
     *
     * @return 是否需要执行行动，true表示需要执行，false表示不需要执行
     */
    public abstract boolean think();

    /**
     * 执行决定的行动
     *
     * @return 行动执行结果
     */
    public abstract String act();

    /**
     * 执行单个步骤：思考和行动
     *
     * @return 步骤执行结果
     */
    @Override
    public String step() {
        try {
            // 先思考
            boolean shouldAct = think();
            if (getState() == AgentState.ERROR) {
                // 思考阶段已经出错，停止，不再继续行动
                return "思考出错：" + getLastError();
            }
            if (!shouldAct) {
                // 模型没有调用工具：它的文字回答就是最终结论
                return "思考完成 - 无需行动";
            }
            // 再行动
            return act();
        } catch (Exception e) {
            // 记录异常日志，状态改为出错，由执行循环停止后续步骤
            log.error("步骤执行失败", e);
            setState(AgentState.ERROR);
            setLastError(e.getMessage());
            return "步骤执行失败：" + e.getMessage();
        }
    }

}
