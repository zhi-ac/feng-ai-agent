package com.feng.fengaiagent.techtrend.source;

import com.feng.fengaiagent.techtrend.model.RawItem;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * 技术动向的信息源：抓取订阅源，只返回时间窗口内的条目
 */
public interface TrendSource {

    /** 简报使用的时区，生成时刻和文件日期都按北京时间算 */
    ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /** 时间窗口：生成时刻之前 24 小时 */
    Duration WINDOW = Duration.ofHours(24);

    /**
     * 源名称，用于日志里的降级提示和简报里的来源标注
     */
    String name();

    /**
     * 抓取本源在时间窗口内的条目
     *
     * @param generatedAt 生成时刻
     * @throws IOException 任何一次请求失败、返回非 200 或订阅源解析失败
     */
    List<RawItem> fetch(ZonedDateTime generatedAt) throws IOException;

    /**
     * 发布时间是否落在 [生成时刻 - 24 小时, 生成时刻] 之内；晚于生成时刻的也丢掉
     */
    static boolean inWindow(OffsetDateTime publishedAt, ZonedDateTime generatedAt) {
        Instant end = generatedAt.toInstant();
        Instant at = publishedAt.toInstant();
        return !at.isBefore(end.minus(WINDOW)) && !at.isAfter(end);
    }

    /**
     * 去掉地址里的跟踪参数（问号和井号之后的部分）
     */
    static String stripQuery(String url) throws IOException {
        try {
            URI uri = new URI(url.trim());
            String path = uri.getPath() == null ? "" : uri.getPath();
            return new URI(uri.getScheme(), uri.getHost(), path, null, null).toString();
        } catch (URISyntaxException e) {
            throw new IOException("原文地址无法解析：" + url, e);
        }
    }
}
