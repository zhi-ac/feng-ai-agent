package com.feng.fengaiagent.manus.tool;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.feng.fengaiagent.manus.agent.event.AgentEvent;
import com.feng.fengaiagent.constant.FileConstant;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * 工具结果归一化：把各工具五花八门的原始返回，整理成统一结构
 * （中文名称、是否成功、一句中文说明、原始详情、产生的文件），供页面展示。
 */
public final class ToolResultFormatter {

    private static final int DETAIL_MAX_CHARS = 600;

    private ToolResultFormatter() {
    }

    /**
     * 归一化后的结果
     *
     * @param label     工具中文名称
     * @param success   是否成功
     * @param summary   给用户看的一句中文说明
     * @param detail    原始返回（过长时截断），没有则返回 null
     * @param artifacts 产生的文件
     */
    public record ToolResult(String label, boolean success, String summary, String detail,
                             List<AgentEvent.Artifact> artifacts) {
    }

    public static ToolResult format(String tool, String arguments, String response) {
        String resp = unwrapJsonString(StrUtil.nullToEmpty(response));
        try {
            return switch (tool) {
                case "generatePDF" -> savedFile(resp, "PDF generated successfully to: ", "生成 PDF", "已生成 PDF");
                case "writeFile" -> savedFile(resp, "File written successfully to: ", "写入文件", "已写入文件");
                case "downloadResource" -> savedFile(resp, "Resource downloaded successfully to: ", "下载资源", "已下载文件");
                case "readFile" -> readFile(arguments, resp);
                case "searchWeb" -> searchWeb(arguments, resp);
                case "scrapeWebPage" -> scraped(arguments, resp);
                case "executeTerminalCommand" -> terminal(arguments, resp);
                case "doTerminate" -> new ToolResult("结束任务", true, "任务已结束", null, List.of());
                default -> new ToolResult(tool, true, truncate(resp), null, List.of());
            };
        } catch (Exception e) {
            // 归一化只影响显示，任何异常都不能影响任务执行
            return new ToolResult(tool, !resp.startsWith("Error"), truncate(resp), null, List.of());
        }
    }

    /**
     * 保存文件的三个工具：从返回信息里取出保存路径，换算成相对临时目录的路径，作为可下载的文件
     */
    private static ToolResult savedFile(String resp, String successPrefix, String label, String successText) {
        if (!resp.startsWith(successPrefix)) {
            return new ToolResult(label, false, label + "失败", truncate(resp), List.of());
        }
        String saved = resp.substring(successPrefix.length()).trim();
        String name = Paths.get(saved).getFileName().toString();
        Path root = Paths.get(FileConstant.FILE_SAVE_DIR).toAbsolutePath().normalize();
        Path target = Paths.get(saved).toAbsolutePath().normalize();
        List<AgentEvent.Artifact> artifacts = target.startsWith(root)
                ? List.of(new AgentEvent.Artifact(name, root.relativize(target).toString().replace('\\', '/')))
                : List.of();
        return new ToolResult(label, true, successText + "「" + name + "」", null, artifacts);
    }

    private static ToolResult readFile(String arguments, String resp) {
        String name = argument(arguments, "fileName");
        if (resp.startsWith("Error reading file")) {
            return new ToolResult("读取文件", false, "读取文件「" + name + "」失败", truncate(resp), List.of());
        }
        String summary = "已读取文件「" + name + "」，共 " + resp.length() + " 字";
        return new ToolResult("读取文件", true, summary, truncate(resp), List.of());
    }

    private static ToolResult searchWeb(String arguments, String resp) {
        String query = argument(arguments, "query");
        if (resp.startsWith("Error searching")) {
            return new ToolResult("网页搜索", false, "搜索「" + query + "」失败", truncate(resp), List.of());
        }
        int count = -1;
        try {
            // 工具把前 5 条结果逐个转成 JSON 后用逗号拼接，补上方括号即可按数组解析
            count = JSONUtil.parseArray("[" + resp + "]").size();
        } catch (Exception ignored) {
            // 解析不出条数时不显示条数
        }
        String summary = "已搜索「" + query + "」" + (count >= 0 ? "，找到 " + count + " 条结果" : "");
        return new ToolResult("网页搜索", true, summary, truncate(resp), List.of());
    }

    private static ToolResult scraped(String arguments, String resp) {
        String url = argument(arguments, "url");
        if (resp.startsWith("Error scraping")) {
            return new ToolResult("网页抓取", false, "抓取网页「" + url + "」失败", truncate(resp), List.of());
        }
        return new ToolResult("网页抓取", true,
                "已抓取网页「" + url + "」的正文，共 " + resp.length() + " 字", truncate(resp), List.of());
    }

    private static ToolResult terminal(String arguments, String resp) {
        String command = argument(arguments, "command");
        boolean failed = resp.contains("Command execution failed") || resp.contains("Error executing command");
        String summary = failed ? "命令「" + command + "」执行失败" : "已执行命令「" + command + "」";
        return new ToolResult("执行命令", !failed, summary, truncate(resp), List.of());
    }

    /**
     * 工具返回给模型时会被转成 JSON：字符串两头带引号，里面的引号和反斜杠会被转义
     * （例如 "PDF generated successfully to: D:\\a\\b.pdf"）。这里还原成原始文字。
     */
    static String unwrapJsonString(String response) {
        if (response.length() < 2 || response.charAt(0) != '"' || response.charAt(response.length() - 1) != '"') {
            return response;
        }
        StringBuilder sb = new StringBuilder(response.length());
        for (int i = 1; i < response.length() - 1; i++) {
            char c = response.charAt(i);
            if (c == '\\' && i + 1 < response.length() - 1) {
                i++;
                char next = response.charAt(i);
                switch (next) {
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'u' -> {
                        if (i + 4 < response.length() - 1) {
                            try {
                                sb.append((char) Integer.parseInt(response, i + 1, i + 5, 16));
                                i += 4;
                            } catch (Exception e) {
                                sb.append(next);
                            }
                        } else {
                            sb.append(next);
                        }
                    }
                    default -> sb.append(next);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * 从工具参数（JSON 字符串）里取一个字段，取不到返回空串
     */
    private static String argument(String arguments, String key) {
        if (StrUtil.isBlank(arguments)) {
            return "";
        }
        try {
            JSONObject args = JSONUtil.parseObj(arguments);
            return args.getStr(key, "");
        } catch (Exception e) {
            return "";
        }
    }

    private static String truncate(String text) {
        if (text.length() <= DETAIL_MAX_CHARS) {
            return text;
        }
        return text.substring(0, DETAIL_MAX_CHARS) + "\n…（共 " + text.length() + " 字，仅显示前 " + DETAIL_MAX_CHARS + " 字）";
    }
}
