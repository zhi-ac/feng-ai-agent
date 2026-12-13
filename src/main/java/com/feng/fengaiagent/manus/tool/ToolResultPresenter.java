package com.feng.fengaiagent.manus.tool;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.feng.fengaiagent.manus.agent.event.AgentEvent;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * 工具自带结果说明：每个工具自己解释自己的返回，判断是否成功、生成给用户看的中文说明。
 * <p>
 * 工具返回给模型的文字（例如 "File written successfully to: 路径"）由工具自己写，
 * 怎么判断这段文字也由同一个类负责。写和解析放在一处，改一边时能立刻看到另一边。
 */
public interface ToolResultPresenter {

    /**
     * @param tool      工具方法名
     * @param arguments 工具参数（JSON 字符串）
     * @param response  工具的原始返回，已经还原成原始文字（去掉了外面的 JSON 引号）
     * @return 这条结果给用户看的说明
     */
    ToolResultFormatter.ToolResult present(String tool, String arguments, String response);

    /**
     * 详情最多显示的字符数
     */
    int DETAIL_MAX_CHARS = 600;

    /**
     * 保存文件的三个工具共用：从返回信息里取出保存路径，换算成相对临时目录的路径，作为可下载的文件
     *
     * @param response      工具的原始返回
     * @param successPrefix 成功时返回信息的开头
     * @param root          临时目录，只有保存在它里面的文件才提供下载
     * @param label         工具中文名称
     * @param successText   成功时的说明开头，后面会接上文件名
     */
    static ToolResultFormatter.ToolResult savedFile(String response, String successPrefix, String root,
                                                    String label, String successText) {
        if (!response.startsWith(successPrefix)) {
            return new ToolResultFormatter.ToolResult(label, false, label + "失败", truncate(response), List.of());
        }
        String saved = response.substring(successPrefix.length()).trim();
        String name = Paths.get(saved).getFileName().toString();
        Path rootPath = Paths.get(root).toAbsolutePath().normalize();
        Path target = Paths.get(saved).toAbsolutePath().normalize();
        List<AgentEvent.Artifact> artifacts = target.startsWith(rootPath)
                ? List.of(new AgentEvent.Artifact(name, rootPath.relativize(target).toString().replace('\\', '/')))
                : List.of();
        return new ToolResultFormatter.ToolResult(label, true, successText + "「" + name + "」", null, artifacts);
    }

    /**
     * 从工具参数（JSON 字符串）里取一个字段，取不到返回空串
     */
    static String argument(String arguments, String key) {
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

    /**
     * 过长的内容截断后再展示
     */
    static String truncate(String text) {
        if (text.length() <= DETAIL_MAX_CHARS) {
            return text;
        }
        return text.substring(0, DETAIL_MAX_CHARS) + "\n…（共 " + text.length() + " 字，仅显示前 " + DETAIL_MAX_CHARS + " 字）";
    }
}
