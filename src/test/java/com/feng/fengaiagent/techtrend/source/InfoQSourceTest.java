package com.feng.fengaiagent.techtrend.source;

import com.feng.fengaiagent.techtrend.model.RawItem;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * InfoQ 源的离线测试：不联网，用一段订阅源样本验证过滤规则
 */
class InfoQSourceTest {

    /** 生成时刻：2026-12-10 12:30 北京时间 */
    private static final ZonedDateTime GENERATED_AT = ZonedDateTime.parse("2026-12-10T12:30:00+08:00");

    /**
     * 订阅源样本，时间是照真实格式写的：标着 GMT，实际是北京时间
     * 窗口是 [12-09 12:30, 12-10 12:30]
     */
    private static final String FEED = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
              <channel>
                <title>InfoQ</title>
                <item>
                  <title>窗口内的文章（带跟踪参数）</title>
                  <link>https://www.infoq.cn/article/AAAA?utm_source=rss&amp;utm_medium=feed</link>
                  <pubDate>Thu, 10 Dec 2026 08:00:00 GMT</pubDate>
                </item>
                <item>
                  <title>视频页，不在 24 小时外但要剔除</title>
                  <link>https://www.infoq.cn/video/BBBB</link>
                  <pubDate>Thu, 10 Dec 2026 09:00:00 GMT</pubDate>
                </item>
                <item>
                  <title>刚出窗口的文章（12-09 12:00）</title>
                  <link>https://www.infoq.cn/article/CCCC</link>
                  <pubDate>Wed, 09 Dec 2026 12:00:00 GMT</pubDate>
                </item>
                <item>
                  <title>晚于生成时刻的文章</title>
                  <link>https://www.infoq.cn/article/DDDD</link>
                  <pubDate>Thu, 10 Dec 2026 13:00:00 GMT</pubDate>
                </item>
                <item>
                  <title>窗口下沿的文章（12-09 12:30，刚好在窗口内）</title>
                  <link>https://www.infoq.cn/article/EEEE</link>
                  <pubDate>Wed, 09 Dec 2026 12:30:00 GMT</pubDate>
                </item>
              </channel>
            </rss>
            """;

    @Test
    void readFeed_keepsOnlyArticlesInsideWindow() throws IOException {
        List<RawItem> items = new InfoQSource().readFeed(FEED, GENERATED_AT);

        assertEquals(2, items.size());
        assertEquals("窗口内的文章（带跟踪参数）", items.get(0).getTitle());
        assertEquals("窗口下沿的文章（12-09 12:30，刚好在窗口内）", items.get(1).getTitle());
    }

    @Test
    void readFeed_readsLabelledGmtAsBeijingTime() throws IOException {
        List<RawItem> items = new InfoQSource().readFeed(FEED, GENERATED_AT);

        // 如果按标注的 GMT 解读，这条会是北京时间 16:00；按北京时间解读是 08:00
        assertEquals(ZonedDateTime.parse("2026-12-10T08:00:00+08:00").toOffsetDateTime(), items.get(0).getPublishedAt());
    }

    @Test
    void readFeed_stripsTrackingParameters() throws IOException {
        List<RawItem> items = new InfoQSource().readFeed(FEED, GENERATED_AT);

        assertEquals("https://www.infoq.cn/article/AAAA", items.get(0).getUrl());
    }

    @Test
    void readFeed_setsSourceAndLeavesSummaryEmpty() throws IOException {
        RawItem item = new InfoQSource().readFeed(FEED, GENERATED_AT).get(0);

        assertEquals("InfoQ", item.getSource());
        assertNull(item.getSummary());
        assertNull(item.getId());
    }

    @Test
    void readFeed_rejectsInvalidXml() {
        assertThrows(IOException.class, () -> new InfoQSource().readFeed("<rss><item><title>", GENERATED_AT));
    }

    @Test
    void readFeed_failsWhenPublishDateIsUnreadable() {
        String broken = FEED.replace("Thu, 10 Dec 2026 08:00:00 GMT", "2026/12/10 早上");

        IOException e = assertThrows(IOException.class, () -> new InfoQSource().readFeed(broken, GENERATED_AT));
        assertTrue(e.getMessage().contains("发布时间无法解析"));
    }

    @Test
    void extractSummary_joinsSummaryParagraphs() {
        String html = """
                <html><body>
                <style>._summary-paragraph_1ssal_95{font-size:14px}</style>
                <div class="_summary-content_1ssal_88">
                  <p class="_summary-paragraph_1ssal_95">第一段摘要。</p>
                  <p class="_summary-paragraph_1ssal_95">关键观点：1. 观点一；2. 观点二。</p>
                  <p class="_summary-paragraph_1ssal_95">适合后端工程师阅读。</p>
                </div>
                <article><p data-type="paragraph">正文第一段，不属于摘要块。</p></article>
                </body></html>
                """;

        assertEquals("第一段摘要。\n关键观点：1. 观点一；2. 观点二。\n适合后端工程师阅读。", InfoQSource.extractSummary(html));
    }

    @Test
    void extractSummary_returnsNullWhenBlockIsMissing() {
        String html = "<html><body><article><p>只有正文。</p></article></body></html>";

        assertNull(InfoQSource.extractSummary(html));
    }
}
