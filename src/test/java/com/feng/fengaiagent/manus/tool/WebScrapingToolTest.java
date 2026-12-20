package com.feng.fengaiagent.manus.tool;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebScrapingToolTest {

    @Test
    void scrapeWebPage() {
        WebScrapingTool webScrapingTool = new WebScrapingTool();
        String url = "https://www.baidu.com";
        String result = webScrapingTool.scrapeWebPage(url, null);
        Assertions.assertNotNull(result);
    }

    @Test
    void extractsMainTextWithoutScriptsAndStyles() {
        String html = """
                <html><head><title>测试页</title><style>p{color:red}</style>
                <script>var a = "<p>假的正文</p>";</script></head>
                <body><nav>菜单</nav><h1>标题一</h1><p>第一段<b>加粗</b>文字</p>
                <p>第二段<br>换行后</p><script>alert(1)</script></body></html>
                """;
        String text = WebScrapingTool.toText(Jsoup.parse(html));
        assertTrue(text.startsWith("标题：测试页\n正文：\n"));
        assertTrue(text.contains("第一段加粗文字"));
        assertTrue(text.contains("换行后"));
        assertFalse(text.contains("假的正文"));
        assertFalse(text.contains("alert(1)"));
        assertFalse(text.contains("color:red"));
        assertFalse(text.contains("<p>"));
    }

    @Test
    void longTextIsTruncated() {
        String paragraph = "<p>内容</p>".repeat(10000);
        String text = WebScrapingTool.toText(Jsoup.parse("<body>" + paragraph + "</body>"));
        assertTrue(text.endsWith("（正文过长，已截断）"));
        assertTrue(text.length() < 20200);
    }
}
