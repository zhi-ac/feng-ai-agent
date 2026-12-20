package com.feng.fengaiagent.manus.tool;

import cn.hutool.core.util.StrUtil;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.List;

/**
 * 网页抓取工具（只返回网页的正文文字）
 */
public class WebScrapingTool implements ToolResultPresenter {

    // 抓取失败时返回给模型的信息开头，present 里按它判断是否失败
    private static final String ERROR_PREFIX = "Error scraping web page: ";

    // 正文最长保留的字符数，避免整页内容占用过多模型上下文
    private static final int MAX_TEXT_CHARS = 20000;

    private static final int TIMEOUT_MILLIS = 15000;

    // toolContext 由框架注入（模型看不到该参数）。本工具不使用它，但登录用户跑任务时
    // 框架会给所有工具传非空上下文，方法签名必须声明 ToolContext，否则校验直接抛
    // "ToolContext is not supported by the method as an argument"
    @Tool(description = "Scrape the main text content of a web page")
    public String scrapeWebPage(@ToolParam(description = "URL of the web page to scrape") String url,
                                ToolContext toolContext) {
        try {
            Document document = Jsoup.connect(url).timeout(TIMEOUT_MILLIS).get();
            return toText(document);
        } catch (Exception e) {
            return ERROR_PREFIX + e.getMessage();
        }
    }

    @Override
    public ToolResultFormatter.ToolResult present(String tool, String arguments, String response) {
        String url = ToolResultPresenter.argument(arguments, "url");
        if (response.startsWith("Error scraping")) {
            return new ToolResultFormatter.ToolResult("网页抓取", false, "抓取网页「" + url + "」失败",
                    ToolResultPresenter.truncate(response), List.of());
        }
        return new ToolResultFormatter.ToolResult("网页抓取", true,
                "已抓取网页「" + url + "」的正文，共 " + response.length() + " 字", ToolResultPresenter.truncate(response), List.of());
    }

    /**
     * 从网页文档里提取正文文字
     */
    static String toText(Document document) {
        // 标题要先取，后面会连同 head 一起去掉
        String title = document.title();
        // 去掉脚本、样式等不含正文的节点
        document.select("script, style, noscript, template, svg, iframe, head").remove();
        // 让块级元素前后换行，保留段落的分行结构
        document.select("br").append("\n");
        document.select("p, h1, h2, h3, h4, h5, h6, li, tr, blockquote, pre, div, section, article")
                .prepend("\n").append("\n");
        String body = document.body() == null ? "" : document.body().wholeText();
        // 去掉每行首尾的空白，合并连续空行
        String text = body.replaceAll("[\\s\\u00A0]+\\R", "\n")
                .replaceAll("\\R[\\t\\x0B\\f \u00A0]+", "\n")
                .replaceAll("\\R{3,}", "\n\n")
                .strip();
        if (text.length() > MAX_TEXT_CHARS) {
            text = text.substring(0, MAX_TEXT_CHARS) + "\n…（正文过长，已截断）";
        }
        return (StrUtil.isBlank(title) ? "" : "标题：" + title.strip() + "\n") + "正文：\n" + text;
    }
}
