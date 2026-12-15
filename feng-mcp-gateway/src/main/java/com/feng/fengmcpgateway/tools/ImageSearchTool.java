package com.feng.fengmcpgateway.tools;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.List;
import java.util.Map;

/**
 * Pexels 关键词搜图，返回中等尺寸图片 URL 列表。
 * 密钥未配置时返回明确的配置提示（结构化失败，走元工具的错误引导）。
 */
public class ImageSearchTool {

    private static final String API_URL = "https://api.pexels.com/v1/search";

    private final String apiKey;

    public ImageSearchTool(String apiKey) {
        this.apiKey = apiKey;
    }

    @Tool(description = "Search images on Pexels by keyword, returns medium-size image URLs")
    public String searchImage(
            @ToolParam(description = "search keyword, e.g. cat") String query) {
        if (StrUtil.isBlank(apiKey)) {
            throw new IllegalStateException("未配置 Pexels 密钥：请在 application-local.yml 设置 gateway.pexels-api-key");
        }
        String response = HttpUtil.createGet(API_URL)
                .header("Authorization", apiKey)
                .form(Map.of("query", query))
                .timeout(15000)
                .execute()
                .body();
        List<String> urls = JSONUtil.parseObj(response)
                .getJSONArray("photos")
                .stream()
                .map(o -> (JSONObject) o)
                .map(o -> o.getJSONObject("src"))
                .map(src -> src.getStr("medium"))
                .filter(StrUtil::isNotBlank)
                .toList();
        return urls.isEmpty() ? "没有找到图片: " + query : String.join(",", urls);
    }
}