package com.feng.fengaiagent.manus.tool;

import cn.hutool.core.util.StrUtil;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

/**
 * 网页抓取工具（只返回网页的正文文字）
 */
public class WebScrapingTool {

    // 正文最长保留的字符数，避免整页内容占用过多模型上下文
    private static final int MAX_TEXT_CHARS = 20000;

    private static final int TIMEOUT_MILLIS = 15000;

    @Tool(description = "Scrape the main text content of a web page")
    public String scrapeWebPage(@ToolParam(description = "URL of the web page to scrape") String url) {
        try {
            Document document = Jsoup.connect(url).timeout(TIMEOUT_MILLIS).get();
            return toText(document);
        } catch (Exception e) {
            return "Error scraping web page: " + e.getMessage();
        }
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
