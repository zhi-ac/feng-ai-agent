package com.feng.fengaiagent.manus.tool;

import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 网页搜索工具
 */
public class WebSearchTool implements ToolResultPresenter {

    // SearchAPI 的搜索接口地址
    private static final String SEARCH_API_URL = "https://www.searchapi.io/api/v1/search";

    // 搜索失败时返回给模型的信息开头，present 里按它判断是否失败
    private static final String ERROR_PREFIX = "Error searching Baidu: ";

    private final String apiKey;

    public WebSearchTool(String apiKey) {
        this.apiKey = apiKey;
    }

    // toolContext 由框架注入（模型看不到）。本工具不使用，但签名必须声明，
    // 否则登录用户带非空上下文调用时框架校验会抛异常（同 WebScrapingTool 的说明）
    @Tool(description = "Search for information from Baidu Search Engine")
    public String searchWeb(
            @ToolParam(description = "Search query keyword") String query,
            ToolContext toolContext) {
        Map<String, Object> paramMap = new HashMap<>();
        paramMap.put("q", query);
        paramMap.put("api_key", apiKey);
        paramMap.put("engine", "baidu");
        try {
            String response = HttpUtil.get(SEARCH_API_URL, paramMap);
            // 取出返回结果的前 5 条
            JSONObject jsonObject = JSONUtil.parseObj(response);
            // 提取 organic_results 部分
            JSONArray organicResults = jsonObject.getJSONArray("organic_results");
            List<Object> objects = organicResults.subList(0, 5);
            // 拼接搜索结果为字符串
            String result = objects.stream().map(obj -> {
                JSONObject tmpJSONObject = (JSONObject) obj;
                return tmpJSONObject.toString();
            }).collect(Collectors.joining(","));
            return result;
        } catch (Exception e) {
            return ERROR_PREFIX + e.getMessage();
        }
    }

    @Override
    public ToolResultFormatter.ToolResult present(String tool, String arguments, String response) {
        String query = ToolResultPresenter.argument(arguments, "query");
        if (response.startsWith("Error searching")) {
            return new ToolResultFormatter.ToolResult("网页搜索", false, "搜索「" + query + "」失败",
                    ToolResultPresenter.truncate(response), List.of());
        }
        int count = -1;
        try {
            // 工具把前 5 条结果逐个转成 JSON 后用逗号拼接，补上方括号即可按数组解析
            count = JSONUtil.parseArray("[" + response + "]").size();
        } catch (Exception ignored) {
            // 解析不出条数时不显示条数
        }
        String summary = "已搜索「" + query + "」" + (count >= 0 ? "，找到 " + count + " 条结果" : "");
        return new ToolResultFormatter.ToolResult("网页搜索", true, summary, ToolResultPresenter.truncate(response), List.of());
    }
}
