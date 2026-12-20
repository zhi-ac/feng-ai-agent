package com.feng.fengaiagent.techtrend.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.feng.fengaiagent.techtrend.model.Digest;
import com.feng.fengaiagent.techtrend.model.DigestItem;
import com.feng.fengaiagent.techtrend.model.RawItem;
import com.feng.fengaiagent.techtrend.model.Topic;
import com.feng.fengaiagent.techtrend.source.TrendSource;
import com.feng.fengaiagent.techtrend.store.DocumentStore;
import com.feng.fengaiagent.techtrend.store.FileDocumentStore;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * 简报服务：生成、读取、重新生成
 * <p>
 * 每天一份文档，存取交给 {@link DocumentStore}（生产存 PostgreSQL，离线测试用文件版）。
 * 任何一步出错，本次生成失败，不写存储，由人点"重新生成"。
 * 在模块配置类 TechTrendConfig 里创建。
 */
@Slf4j
public class DigestService {

    private final CandidateCollector collector;

    private final DigestSelector selector;

    private final TopicStore topicStore;

    private final ObjectMapper objectMapper;

    private final DocumentStore store;

    /** 生成过程的互斥锁：同一时刻只允许一次生成 */
    private final Object lock = new Object();

    public DigestService(CandidateCollector collector, DigestSelector selector, TopicStore topicStore,
                         ObjectMapper objectMapper, DocumentStore store) {
        this.collector = collector;
        this.selector = selector;
        this.topicStore = topicStore;
        this.objectMapper = objectMapper;
        this.store = store;
    }

    /** 文件版便捷构造：行为与旧版直接读写目录一致，离线测试和文件兜底用 */
    public DigestService(CandidateCollector collector, DigestSelector selector, TopicStore topicStore,
                         ObjectMapper objectMapper, Path digestDir) {
        this(collector, selector, topicStore, objectMapper, new FileDocumentStore(digestDir));
    }

    /**
     * 今天的简报：当天的文件存在就直接返回，不存在就生成后返回
     */
    public Digest today() {
        synchronized (lock) {
            Digest existing = readToday();
            return existing != null ? existing : generate();
        }
    }

    /**
     * 只读今天的简报，不触发生成；没有返回 null。
     * 游客浏览走这个入口（匿名请求不能触发花钱的模型调用），生成由登录用户的 today() 负责。
     */
    public Digest readTodayOnly() {
        return readToday();
    }

    /**
     * 重新生成：忽略已有文件，按当前时刻重新走一遍并覆盖
     */
    public Digest regenerate() {
        synchronized (lock) {
            return generate();
        }
    }

    private Digest generate() {
        ZonedDateTime generatedAt = ZonedDateTime.now(TrendSource.ZONE);
        long start = System.nanoTime();
        log.info("技术动向：开始生成，窗口 [{}, {}]",
                Digest.format(generatedAt.minus(TrendSource.WINDOW).toOffsetDateTime()),
                Digest.format(generatedAt.toOffsetDateTime()));

        // 主题在生成开始时取一次快照：生成期间用户改主题不影响本次，下一次生成才用新的
        List<Topic> topics = topicStore.load();
        CollectResult result;
        try {
            result = collector.collect(generatedAt);
        } catch (IOException e) {
            throw new UncheckedIOException("抓取信息源失败：" + e.getMessage(), e);
        }
        List<RawItem> candidates = result.candidates();
        // 没有候选就不用问模型，直接得到一份空简报
        List<DigestItem> items = candidates.isEmpty() ? List.of() : selector.select(candidates, topics);

        Digest digest = new Digest(generatedAt.toLocalDate().toString(), Digest.format(generatedAt.toOffsetDateTime()),
                Digest.format(generatedAt.minus(TrendSource.WINDOW).toOffsetDateTime()), items,
                result.failedSources(), topics.stream().map(Topic::getName).toList());
        write(digest);
        double seconds = (System.nanoTime() - start) / 1_000_000_000.0;
        log.info("技术动向：生成完成，候选 {} 条，简报 {} 条，失败的源 {}，日期 {}，总耗时 {} 秒",
                candidates.size(), items.size(), result.failedSources(),
                digest.getDate(), String.format("%.1f", seconds));
        return digest;
    }

    /**
     * 已有的简报日期，从新到旧。只认键是合法日期的文档，别的键忽略
     */
    public List<LocalDate> archiveDates() {
        List<LocalDate> dates = new ArrayList<>();
        for (String key : store.keys()) {
            try {
                dates.add(LocalDate.parse(key));
            } catch (DateTimeParseException ignored) {
                // 不是日报的键，忽略
            }
        }
        return dates;
    }

    /**
     * 读取指定日期的简报；没有这一天返回 null
     */
    public Digest read(LocalDate date) {
        String json = store.load(date.toString());
        return json == null ? null : parse(json, date.toString());
    }

    /**
     * 读取指定天数的最近简报，从新到旧。缺的天跳过，不补跑
     * <p>
     * 读坏的文件也跳过：一份坏缓存不应该让整个归档和周报功能不可用。
     * 需要单独读某天时用 {@link #read(LocalDate)}，那个方法遇坏文件会报错。
     *
     * @param days 最多取几天
     */
    public List<Digest> recentDigests(int days) {
        List<Digest> digests = new ArrayList<>();
        for (LocalDate date : archiveDates()) {
            if (digests.size() >= days) {
                break;
            }
            Digest digest;
            try {
                digest = read(date);
            } catch (UncheckedIOException e) {
                log.warn("技术动向：读取 {} 的简报失败，归档和周报跳过这一天：{}", date, e.getMessage());
                continue;
            }
            if (digest != null && digest.getItems() != null && !digest.getItems().isEmpty()) {
                digests.add(digest);
            }
        }
        return digests;
    }

    private Digest readToday() {
        return read(ZonedDateTime.now(TrendSource.ZONE).toLocalDate());
    }

    private Digest parse(String json, String key) {
        try {
            return objectMapper.readValue(json, Digest.class);
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException("解析简报失败：" + key, e);
        }
    }

    private void write(Digest digest) {
        try {
            store.save(digest.getDate(), objectMapper.writeValueAsString(digest));
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException("序列化简报失败：" + digest.getDate(), e);
        }
    }
}
