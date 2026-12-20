package com.feng.fengaiagent.manus.tool;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.List;

/**
 * 终端操作工具
 */
public class TerminalOperationTool implements ToolResultPresenter {

    // 执行失败时返回信息里包含的文字
    private static final String[] FAILURE_MARKS = {"Command execution failed", "Error executing command"};

    // toolContext 由框架注入（模型看不到）。本工具不使用，但签名必须声明，
    // 否则登录用户带非空上下文调用时框架校验会抛异常（同 WebScrapingTool 的说明）
    @Tool(description = "Execute a command in the terminal")
    public String executeTerminalCommand(@ToolParam(description = "Command to execute in the terminal") String command,
                                         ToolContext toolContext) {
        StringBuilder output = new StringBuilder();
        try {
            ProcessBuilder builder = new ProcessBuilder("cmd.exe", "/c", command);
//            Process process = Runtime.getRuntime().exec(command);
            Process process = builder.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append("\n");
                }
            }
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                output.append(FAILURE_MARKS[0]).append(" with exit code: ").append(exitCode);
            }
        } catch (IOException | InterruptedException e) {
            output.append(FAILURE_MARKS[1]).append(": ").append(e.getMessage());
        }
        return output.toString();
    }

    @Override
    public ToolResultFormatter.ToolResult present(String tool, String arguments, String response) {
        String command = ToolResultPresenter.argument(arguments, "command");
        boolean failed = response.contains(FAILURE_MARKS[0]) || response.contains(FAILURE_MARKS[1]);
        String summary = failed ? "命令「" + command + "」执行失败" : "已执行命令「" + command + "」";
        return new ToolResultFormatter.ToolResult("执行命令", !failed, summary, ToolResultPresenter.truncate(response), List.of());
    }
}
