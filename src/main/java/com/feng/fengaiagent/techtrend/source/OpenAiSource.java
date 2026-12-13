package com.feng.fengaiagent.techtrend.source;

import com.feng.fengaiagent.techtrend.model.RawItem;
import org.jsoup.Jsoup;

import java.io.IOException;
import java.net.URI;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * OpenAI 官方新闻：AI 方向的第一手发布
 * <p>
 * 订阅源自带摘要，不用打开文章页。一次会返回全部历史，必须按时间窗口过滤。
 */
public class OpenAiSource implements TrendSource {

    public static final String NAME = "OpenAI";

    private static final URI FEED = URI.create("https://openai.com/news/rss.xml");

    /** 订阅源的时间是真的 GMT */
    private static final DateTimeFormatter FEED_DATE = DateTimeFormatter.RFC_1123_DATE_TIME;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<RawItem> fetch(ZonedDateTime generatedAt) throws IOException {
        return readFeed(TrendHttp.get(FEED), generatedAt);
    }

    /**
     * 解析订阅源，只保留时间窗口内的条目
     */
    List<RawItem> readFeed(String xml, ZonedDateTime generatedAt) throws IOException {
        List<org.w3c.dom.Element> items = RssParser.items(xml, NAME);
        List<RawItem> entries = new ArrayList<>();
        for (org.w3c.dom.Element item : items) {
            String url = TrendSource.stripQuery(RssParser.childText(item, "link"));
            OffsetDateTime publishedAt = parsePublishedAt(RssParser.childText(item, "pubDate"));
            if (!TrendSource.inWindow(publishedAt, generatedAt)) {
                continue;
            }
            String title = RssParser.childText(item, "title").trim();
            String summary = Jsoup.parse(RssParser.childText(item, "description")).text();
            entries.add(new RawItem(null, NAME, title, url, publishedAt, summary));
        }
        return entries;
    }

    /**
     * 按标准时区解析发布时间，再统一成 +08:00
     */
    static OffsetDateTime parsePublishedAt(String text) throws IOException {
        try {
            return OffsetDateTime.parse(text.trim(), FEED_DATE).withOffsetSameInstant(ZoneOffset.ofHours(8));
        } catch (DateTimeParseException | NullPointerException e) {
            throw new IOException("OpenAI 发布时间无法解析：" + text, e);
        }
    }
}
