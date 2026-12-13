package com.feng.fengaiagent.techtrend.source;

import com.feng.fengaiagent.techtrend.model.RawItem;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.IOException;
import java.net.URI;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * InfoQ 中文站：主力信息源
 * <p>
 * 订阅源里只有标题，所以每篇文章要打开文章页，取页面顶部的"摘要 + 关键观点"。
 */
@Slf4j
public class InfoQSource implements TrendSource {

    public static final String NAME = "InfoQ";

    private static final URI FEED = URI.create("https://www.infoq.cn/feed");

    /** 文章页地址的路径前缀；视频页没有摘要块，不取 */
    private static final String ARTICLE_PATH_PREFIX = "/article/";

    /** 摘要段落靠样式名前缀定位，网站改版后取不到 */
    private static final String SUMMARY_CLASS_PREFIX = "_summary-paragraph";

    /** 订阅源的时间标着 GMT，实际是北京时间，所以只取日期和时间部分，再按北京时间解读 */
    private static final DateTimeFormatter FEED_DATE = DateTimeFormatter.RFC_1123_DATE_TIME;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<RawItem> fetch(ZonedDateTime generatedAt) throws IOException {
        List<RawItem> entries = readFeed(TrendHttp.get(FEED), generatedAt);
        List<RawItem> items = new ArrayList<>();
        for (RawItem entry : entries) {
            String html = TrendHttp.get(URI.create(entry.getUrl()));
            String summary = extractSummary(html);
            if (summary == null) {
                log.warn("InfoQ 文章页没有摘要块，不进入候选：{}", entry.getTitle());
                continue;
            }
            entry.setSummary(summary);
            items.add(entry);
        }
        return items;
    }

    /**
     * 解析订阅源，只保留时间窗口内的文章
     */
    List<RawItem> readFeed(String xml, ZonedDateTime generatedAt) throws IOException {
        List<org.w3c.dom.Element> items = RssParser.items(xml, NAME);
        List<RawItem> entries = new ArrayList<>();
        for (org.w3c.dom.Element item : items) {
            String url = TrendSource.stripQuery(RssParser.childText(item, "link"));
            if (!url.contains("infoq.cn" + ARTICLE_PATH_PREFIX)) {
                continue;
            }
            OffsetDateTime publishedAt = parsePublishedAt(RssParser.childText(item, "pubDate"));
            if (!TrendSource.inWindow(publishedAt, generatedAt)) {
                continue;
            }
            String title = RssParser.childText(item, "title").trim();
            entries.add(new RawItem(null, NAME, title, url, publishedAt, null));
        }
        return entries;
    }

    /**
     * 从文章页取摘要块的文字，各段用换行连接；找不到摘要块返回 null
     */
    static String extractSummary(String html) {
        Document document = Jsoup.parse(html);
        List<String> paragraphs = new ArrayList<>();
        for (Element p : document.select("p[class*=" + SUMMARY_CLASS_PREFIX + "]")) {
            if (hasClassWithPrefix(p, SUMMARY_CLASS_PREFIX)) {
                String text = p.text();
                if (!text.isEmpty()) {
                    paragraphs.add(text);
                }
            }
        }
        return paragraphs.isEmpty() ? null : String.join("\n", paragraphs);
    }

    private static boolean hasClassWithPrefix(Element element, String prefix) {
        for (String className : element.classNames()) {
            if (className.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 把订阅源里的发布时间解读成北京时间
     */
    static OffsetDateTime parsePublishedAt(String text) throws IOException {
        try {
            LocalDateTime local = LocalDateTime.parse(text.trim(), FEED_DATE);
            return local.atZone(TrendSource.ZONE).toOffsetDateTime();
        } catch (DateTimeParseException | NullPointerException e) {
            throw new IOException("InfoQ 发布时间无法解析：" + text, e);
        }
    }
}
