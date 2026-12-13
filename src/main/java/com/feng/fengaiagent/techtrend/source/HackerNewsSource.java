package com.feng.fengaiagent.techtrend.source;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.feng.fengaiagent.techtrend.model.RawItem;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Hacker News 首页：海外技术圈热度，官方搜索接口，直连可用，不需要代理
 * <p>
 * 摘要由点赞数和评论数组成，是四个源里唯一带真实热度的。
 * 没有外链的条目（Ask HN 一类纯讨论帖）不取，因为简报要求"点击看全文"指向原文。
 */
public class HackerNewsSource implements TrendSource {

    public static final String NAME = "HackerNews";

    private static final URI API = URI.create("https://hn.algolia.com/api/v1/search?tags=front_page&hitsPerPage=30");

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<RawItem> fetch(ZonedDateTime generatedAt) throws IOException {
        JsonNode root;
        try {
            root = MAPPER.readTree(TrendHttp.get(API));
        } catch (IOException e) {
            throw new IOException("HackerNews 接口请求失败：" + e.getMessage(), e);
        }
        JsonNode hits = root.get("hits");
        if (hits == null || !hits.isArray()) {
            throw new IOException("HackerNews 接口返回里没有 hits 数组");
        }
        List<RawItem> entries = new ArrayList<>();
        for (JsonNode hit : hits) {
            String url = hit.path("url").asText(null);
            if (url == null || url.isBlank()) {
                continue;
            }
            OffsetDateTime publishedAt = parsePublishedAt(hit.path("created_at_i").asLong(0));
            if (!TrendSource.inWindow(publishedAt, generatedAt)) {
                continue;
            }
            String title = hit.path("title").asText("").trim();
            String summary = "Hacker News 热度：" + hit.path("points").asInt(0) + " 分、"
                    + hit.path("num_comments").asInt(0) + " 条评论";
            entries.add(new RawItem(null, NAME, title, TrendSource.stripQuery(url), publishedAt, summary));
        }
        return entries;
    }

    /**
     * created_at_i 是 Unix 秒，转成 +08:00
     */
    static OffsetDateTime parsePublishedAt(long epochSecond) throws IOException {
        if (epochSecond <= 0) {
            throw new IOException("HackerNews 发布时间缺失");
        }
        return OffsetDateTime.ofInstant(Instant.ofEpochSecond(epochSecond), ZoneOffset.ofHours(8));
    }
}
