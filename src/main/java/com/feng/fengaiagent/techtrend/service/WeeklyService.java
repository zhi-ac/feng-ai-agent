package com.feng.fengaiagent.techtrend.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.feng.fengaiagent.techtrend.model.Digest;
import com.feng.fengaiagent.techtrend.model.Topic;
import com.feng.fengaiagent.techtrend.model.WeeklyDigest;
import com.feng.fengaiagent.techtrend.model.WeeklyItem;
import com.feng.fengaiagent.techtrend.source.TrendSource;
import com.feng.fengaiagent.techtrend.store.DocumentStore;
import com.feng.fengaiagent.techtrend.store.FileDocumentStore;
import lombok.extern.slf4j.Slf4j;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.List;

/**
 * 周报服务：读取、生成、缓存
 * <p>
 * 和日报一样的三条约定：
 * 1. **幂等 + 互斥**：同一周只生成一次，生成期间加锁，后到的请求等它完成后直接读缓存。
 * 2. **失败不写存储**：任何一步出错就不落库/落盘，由前端显示失败并让用户手动重试，不自动重试。
 * 3. **缓存可丢弃**：周报存 PostgreSQL（{@link DocumentStore}，生产），丢了重新生成即可。
 * <p>
 * 输入是日报的产物而不是重新抓取——日报已经筛选过一轮，周报只做归纳（分层聚合，见 {@link WeeklySelector}）。
 * 日报不足 {@link #MIN_DAYS} 天时不生成，返回 null 让前端提示"数据还不够"。
 */
@Slf4j
public class WeeklyService {

    /** 至少要几天的日报才生成周报：太少归纳不出"本周" */
    public static final int MIN_DAYS = 3;

    /** 最多回溯几天的日报 */
    public static final int MAX_DAYS = 7;

    private final DigestService digestService;

    private final WeeklySelector selector;

    private final TopicStore topicStore;

    private final ObjectMapper objectMapper;

    private final DocumentStore store;

    /** 生成过程的互斥锁：同一时刻只允许一次周报生成 */
    private final Object lock = new Object();

    public WeeklyService(DigestService digestService, WeeklySelector selector, TopicStore topicStore,
                         ObjectMapper objectMapper, DocumentStore store) {
        this.digestService = digestService;
        this.selector = selector;
        this.topicStore = topicStore;
        this.objectMapper = objectMapper;
        this.store = store;
    }

    /** 文件版便捷构造：行为与旧版直接读写目录一致，离线测试和文件兜底用 */
    public WeeklyService(DigestService digestService, WeeklySelector selector, TopicStore topicStore,
                         ObjectMapper objectMapper, Path weeklyDir) {
        this(digestService, selector, topicStore, objectMapper, new FileDocumentStore(weeklyDir));
    }

    /** 本周的 ISO 周号，例如 2026-W51 */
    public static String currentWeek() {
        LocalDate today = ZonedDateTime.now(TrendSource.ZONE).toLocalDate();
        WeekFields weekFields = WeekFields.ISO;
        return String.format("%d-W%02d", today.get(weekFields.weekBasedYear()), today.get(weekFields.weekOfWeekBasedYear()));
    }

    /**
     * 本周综述：缓存存在就直接返回，不存在就生成后返回；日报不足 MIN_DAYS 天时返回 null
     */
    public WeeklyDigest current() {
        synchronized (lock) {
            WeeklyDigest existing = read(currentWeek());
            return existing != null ? existing : generate();
        }
    }

    /**
     * 只读本周综述缓存，不触发生成；没有返回 null。游客浏览走这个入口。
     */
    public WeeklyDigest readCurrentOnly() {
        return read(currentWeek());
    }

    /**
     * 重新生成：忽略缓存，重新聚合并覆盖；日报不足时返回 null
     */
    public WeeklyDigest regenerate() {
        synchronized (lock) {
            return generate();
        }
    }

    private WeeklyDigest generate() {
        // 先取日报（新到旧），不足就不生成，也不写文件
        List<Digest> digests = digestService.recentDigests(MAX_DAYS);
        if (digests.size() < MIN_DAYS) {
            log.info("技术动向周报：日报只有 {} 天，少于 {} 天，不生成", digests.size(), MIN_DAYS);
            return null;
        }
        ZonedDateTime generatedAt = ZonedDateTime.now(TrendSource.ZONE);
        long start = System.nanoTime();

        List<WeeklySelector.DailyEntry> entries = WeeklySelector.flatten(digests);
        // 主题在聚合开始时取一次快照，和日报口径一致（§13）
        List<Topic> topics = topicStore.load();
        List<String> topicNames = topics.stream().map(Topic::getName).toList();
        if (entries.isEmpty()) {
            log.info("技术动向周报：日报里没有任何条目，生成空周报");
            WeeklyDigest empty = new WeeklyDigest(currentWeek(), Digest.format(generatedAt.toOffsetDateTime()),
                    datesOf(digests), List.of(), topicNames);
            write(empty);
            return empty;
        }

        List<WeeklyItem> items = selector.aggregate(entries, topics);

        WeeklyDigest weekly = new WeeklyDigest(currentWeek(), Digest.format(generatedAt.toOffsetDateTime()),
                datesOf(digests), items, topicNames);
        write(weekly);
        double seconds = (System.nanoTime() - start) / 1_000_000_000.0;
        log.info("技术动向周报：生成完成，日报 {} 天，条目 {} 条，综述 {} 条，周号 {}，总耗时 {} 秒",
                digests.size(), entries.size(), items.size(), weekly.getWeek(),
                String.format("%.1f", seconds));
        return weekly;
    }

    /** 日报日期从早到晚（recentDigests 返回的是从新到旧，这里翻转） */
    private static List<String> datesOf(List<Digest> digests) {
        List<String> dates = new ArrayList<>();
        for (int i = digests.size() - 1; i >= 0; i--) {
            dates.add(digests.get(i).getDate());
        }
        return dates;
    }

    /**
     * 读取指定周的周报缓存；没有返回 null
     */
    public WeeklyDigest read(String week) {
        String json = store.load(week);
        if (json == null) {
            return null;
        }
        try {
            return objectMapper.readValue(json, WeeklyDigest.class);
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException("解析周报失败：" + week, e);
        }
    }

    private void write(WeeklyDigest weekly) {
        try {
            store.save(weekly.getWeek(), objectMapper.writeValueAsString(weekly));
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException("序列化周报失败：" + weekly.getWeek(), e);
        }
    }
}
