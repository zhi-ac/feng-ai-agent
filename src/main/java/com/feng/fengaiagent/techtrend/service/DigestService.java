package com.feng.fengaiagent.techtrend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.feng.fengaiagent.constant.FileConstant;
import com.feng.fengaiagent.techtrend.model.Digest;
import com.feng.fengaiagent.techtrend.model.DigestItem;
import com.feng.fengaiagent.techtrend.model.RawItem;
import com.feng.fengaiagent.techtrend.model.Topic;
import com.feng.fengaiagent.techtrend.source.TrendSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * 简报服务：生成、读取、重新生成
 * <p>
 * 每天一个文件。任何一步出错，本次生成失败，不写文件，由人点"重新生成"。
 */
@Slf4j
@Service
public class DigestService {

    /** 简报文件的目录，每天一个文件：日期.json */
    public static final Path DEFAULT_DIGEST_DIR = Path.of(FileConstant.FILE_SAVE_DIR, "tech-trend");

    private final CandidateCollector collector;

    private final DigestSelector selector;

    private final TopicStore topicStore;

    private final ObjectMapper objectMapper;

    private final Path digestDir;

    /** 生成过程的互斥锁：同一时刻只允许一次生成 */
    private final Object lock = new Object();

    public DigestService(CandidateCollector collector, DigestSelector selector, TopicStore topicStore,
                         ObjectMapper objectMapper, Path digestDir) {
        this.collector = collector;
        this.selector = selector;
        this.topicStore = topicStore;
        this.objectMapper = objectMapper;
        this.digestDir = digestDir;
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
        log.info("技术动向：生成完成，候选 {} 条，简报 {} 条，失败的源 {}，文件 {}，总耗时 {} 秒",
                candidates.size(), items.size(), result.failedSources(),
                fileOf(digestDir, digest.getDate()), String.format("%.1f", seconds));
        return digest;
    }

    private Digest readToday() {
        Path file = fileOf(digestDir, ZonedDateTime.now(TrendSource.ZONE).toLocalDate().toString());
        if (!Files.exists(file)) {
            return null;
        }
        try {
            return objectMapper.readValue(Files.readString(file, StandardCharsets.UTF_8), Digest.class);
        } catch (IOException e) {
            throw new UncheckedIOException("读取简报文件失败：" + file, e);
        }
    }

    private void write(Digest digest) {
        Path file = fileOf(digestDir, digest.getDate());
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, objectMapper.writeValueAsString(digest), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("写入简报文件失败：" + file, e);
        }
    }

    private static Path fileOf(Path digestDir, String date) {
        return digestDir.resolve(date + ".json");
    }
}
