package com.feng.fengaiagent.manus.tool;

import cn.hutool.core.util.StrUtil;
import com.feng.fengaiagent.manus.agent.event.AgentEvent;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbacks;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具结果归一化的分发器：按工具名找到对应的工具，请它解释自己的返回。
 * <p>
 * 它只负责所有工具都用得上的处理：把 JSON 字符串还原成原始文字、按工具名分发、
 * 工具解释出错时兜底。每种工具"是否成功、给用户看什么说明"由工具类自己决定
 * （见 {@link ToolResultPresenter}）。
 */
public final class ToolResultFormatter {

    // 工具名 → 负责解释它的工具
    private final Map<String, ToolResultPresenter> presenters;

    /**
     * @param tools 全部工具。工具名由 Spring AI 从工具方法的 @Tool 注解里读出，不需要另外登记
     */
    public ToolResultFormatter(List<ToolResultPresenter> tools) {
        Map<String, ToolResultPresenter> mapping = new HashMap<>();
        for (ToolResultPresenter tool : tools) {
            // 一个工具类里可以有多个工具方法，它们都由同一个对象解释
            for (ToolCallback callback : ToolCallbacks.from(tool)) {
                mapping.put(callback.getToolDefinition().name(), tool);
            }
        }
        this.presenters = Map.copyOf(mapping);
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

    public ToolResult format(String tool, String arguments, String response) {
        String resp = unwrapJsonString(StrUtil.nullToEmpty(response));
        ToolResultPresenter presenter = presenters.get(tool);
        try {
            if (presenter == null) {
                // 没有自带说明的工具：原文直接给用户看
                return new ToolResult(tool, true, ToolResultPresenter.truncate(resp), null, List.of());
            }
            return presenter.present(tool, arguments, resp);
        } catch (Exception e) {
            // 归一化只影响显示，任何异常都不能影响任务执行
            return new ToolResult(tool, !resp.startsWith("Error"), ToolResultPresenter.truncate(resp), null, List.of());
        }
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
}
