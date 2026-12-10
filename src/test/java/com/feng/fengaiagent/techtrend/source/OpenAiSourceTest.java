package com.feng.fengaiagent.techtrend.source;

import com.feng.fengaiagent.techtrend.model.RawItem;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * OpenAI 源的离线测试：不联网，用一段订阅源样本验证时间窗口和摘要
 */
class OpenAiSourceTest {

    /** 生成时刻：2026-12-10 12:30 北京时间 */
    private static final ZonedDateTime GENERATED_AT = ZonedDateTime.parse("2026-12-10T12:30:00+08:00");

    /**
     * 订阅源样本，时间是照真实格式写的：真的 GMT
     * 窗口是 [12-09 12:30, 12-10 12:30]（北京时间），即 [12-09 04:30, 12-10 04:30] GMT
     */
    private static final String FEED = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
              <channel>
                <title>OpenAI News</title>
                <item>
                  <title><![CDATA[In window]]></title>
                  <description><![CDATA[A short summary &amp; nothing else.]]></description>
                  <link>https://openai.com/index/in-window</link>
                  <pubDate>Thu, 10 Dec 2026 04:30:00 GMT</pubDate>
                </item>
                <item>
                  <title><![CDATA[Out of window]]></title>
                  <description><![CDATA[Old news.]]></description>
                  <link>https://openai.com/index/out-of-window</link>
                  <pubDate>Wed, 09 Dec 2026 04:00:00 GMT</pubDate>
                </item>
                <item>
                  <title><![CDATA[Future]]></title>
                  <description><![CDATA[Not yet.]]></description>
                  <link>https://openai.com/index/future</link>
                  <pubDate>Thu, 10 Dec 2026 04:31:00 GMT</pubDate>
                </item>
              </channel>
            </rss>
            """;

    @Test
    void readFeed_keepsOnlyItemsInsideWindow() throws IOException {
        List<RawItem> items = new OpenAiSource().readFeed(FEED, GENERATED_AT);

        assertEquals(1, items.size());
        assertEquals("In window", items.get(0).getTitle());
    }

    @Test
    void readFeed_parsesRealGmtAndConvertsToBeijingOffset() throws IOException {
        List<RawItem> items = new OpenAiSource().readFeed(FEED, GENERATED_AT);

        // 04:30 GMT 就是北京时间 12:30，正好落在窗口上沿
        assertEquals(ZonedDateTime.parse("2026-12-10T12:30:00+08:00").toOffsetDateTime(), items.get(0).getPublishedAt());
    }

    @Test
    void readFeed_decodesCdataEntitiesIntoPlainSummary() throws IOException {
        List<RawItem> items = new OpenAiSource().readFeed(FEED, GENERATED_AT);

        assertEquals("A short summary & nothing else.", items.get(0).getSummary());
        assertEquals("OpenAI", items.get(0).getSource());
        assertEquals("https://openai.com/index/in-window", items.get(0).getUrl());
    }

    @Test
    void readFeed_failsWhenWeekdayAndDateDisagree() {
        // 星期和日期对不上时解析器直接拒绝，不会悄悄按其中一个解读
        String wrong = FEED.replace("Thu, 10 Dec 2026 04:30:00 GMT", "Wed, 10 Dec 2026 04:30:00 GMT");

        assertThrows(IOException.class, () -> new OpenAiSource().readFeed(wrong, GENERATED_AT));
    }

    @Test
    void readFeed_rejectsInvalidXml() {
        assertThrows(IOException.class, () -> new OpenAiSource().readFeed("<rss><channel></rss", GENERATED_AT));
    }
}
