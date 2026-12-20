package com.feng.fengaiagent.manus.tool;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;

import java.util.List;

/**
 * 终止工具（作用是让自主规划智能体能够合理地中断）
 */
public class TerminateTool implements ToolResultPresenter {

    @Tool(description = """
            Terminate the interaction when the request is met OR if the assistant cannot proceed further with the task.
            "When you have finished all the tasks, call this tool to end the work.
            """)
    // toolContext 由框架注入（模型看不到）。本工具不使用，但签名必须声明，
    // 否则登录用户带非空上下文调用时框架校验会抛异常（同 WebScrapingTool 的说明）
    public String doTerminate(ToolContext toolContext) {
        return "任务结束";
    }

    @Override
    public ToolResultFormatter.ToolResult present(String tool, String arguments, String response) {
        return new ToolResultFormatter.ToolResult("结束任务", true, "任务已结束", null, List.of());
    }
}
