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
 * dev.to：海外开发者社区，直连可用
 * <p>
 * 订阅源的 description 是全文 HTML，一篇上万字，直接给模型太贵。
 * 只取正文前 400 字当摘要，够模型判断主题和写重点。
 */
public class DevToSource implements TrendSource {

    public static final String NAME = "dev.to";

    private static final URI FEED = URI.create("https://dev.to/feed");

    /** 订阅源的时间是真的 GMT */
    private static final DateTimeFormatter FEED_DATE = DateTimeFormatter.RFC_1123_DATE_TIME;

    /** 摘要截取的字数上限 */
    private static final int SUMMARY_LIMIT = 400;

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
            OffsetDateTime publishedAt = parsePublishedAt(RssParser.childText(item, "pubDate"));
            if (!TrendSource.inWindow(publishedAt, generatedAt)) {
                continue;
            }
            String title = RssParser.childText(item, "title").trim();
            String url = TrendSource.stripQuery(RssParser.childText(item, "link"));
            entries.add(new RawItem(null, NAME, title, url, publishedAt, summarize(RssParser.childText(item, "description"))));
        }
        return entries;
    }

    /**
     * 把全文 HTML 变成纯文本，截前 400 字；正文为空时返回标题
     */
    static String summarize(String html) {
        String text = Jsoup.parse(html == null ? "" : html).text().trim();
        if (text.isEmpty()) {
            return "（订阅源没有正文）";
        }
        return text.length() <= SUMMARY_LIMIT ? text : text.substring(0, SUMMARY_LIMIT) + "…";
    }

    /**
     * 按标准时区解析发布时间，再统一成 +08:00
     */
    static OffsetDateTime parsePublishedAt(String text) throws IOException {
        try {
            return OffsetDateTime.parse(text.trim(), FEED_DATE).withOffsetSameInstant(ZoneOffset.ofHours(8));
        } catch (DateTimeParseException | NullPointerException e) {
            throw new IOException("dev.to 发布时间无法解析：" + text, e);
        }
    }
}
