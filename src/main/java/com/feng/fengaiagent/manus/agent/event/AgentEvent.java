package com.feng.fengaiagent.manus.agent.event;

/**
 * 智能体运行过程中对外报告的事件。
 * 智能体核心只负责"发生了什么"，不关心页面怎么显示；由控制器转成流式事件推送给前端。
 */
public sealed interface AgentEvent permits AgentEvent.Thought, AgentEvent.Tool, AgentEvent.Finish, AgentEvent.Fail {

    /**
     * 模型的想法（调用工具前后附带的文字说明）
     */
    record Thought(String text) implements AgentEvent {
    }

    /**
     * 一次工具调用的归一化结果
     *
     * @param tool      工具方法名
     * @param label     工具中文名称
     * @param success   是否成功
     * @param summary   给用户看的一句中文说明
     * @param detail    原始返回（过长时截断），供用户展开查看
     * @param artifacts 本次调用产生的文件
     */
    record Tool(String tool, String label, boolean success, String summary, String detail,
                java.util.List<Artifact> artifacts) implements AgentEvent {
    }

    /**
     * 任务结束
     *
     * @param summary       最终结论
     * @param reason        结束原因：answer（模型直接文字回答）、terminate（调用了终止工具）、max_steps（达到步数上限）
     * @param summaryFailed 结论是否生成失败
     * @param artifacts     本次任务产生的全部文件
     * @param steps         实际执行的步数
     */
    record Finish(String summary, String reason, boolean summaryFailed,
                  java.util.List<Artifact> artifacts, int steps) implements AgentEvent {
    }

    /**
     * 运行出错，任务没有完成
     */
    record Fail(String message) implements AgentEvent {
    }

    /**
     * 任务产生的文件
     *
     * @param name 文件名
     * @param path 相对临时目录（tmp）的路径，用于拼接下载地址
     */
    record Artifact(String name, String path) {
    }
}
