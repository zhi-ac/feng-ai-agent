package com.feng.fengaiagent.techtrend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.feng.fengaiagent.techtrend.model.Digest;
import com.feng.fengaiagent.techtrend.model.DigestItem;
import com.feng.fengaiagent.techtrend.model.RawItem;
import com.feng.fengaiagent.techtrend.model.Story;
import com.feng.fengaiagent.techtrend.model.Topic;
import com.feng.fengaiagent.techtrend.source.TrendSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 简报服务的离线测试：不联网、不调模型，验证一天只生成一次、互斥、覆盖、失败不写文件
 */
class DigestServiceTest {

    @TempDir
    Path dir;

    /** 可切换成失败的信息源 */
    private final AtomicBoolean sourceDown = new AtomicBoolean(false);

    /** 模型判断被调用的次数 */
    private final AtomicInteger modelCalls = new AtomicInteger();

    /** 模型判断每次耗时（毫秒），用来制造并发生成 */
    private volatile long modelDelayMillis = 0;

    /** 让模型判断失败的开关 */
    private final AtomicBoolean modelOutputInvalid = new AtomicBoolean(false);

    /** 简报里只有字符串和列表，用最普通的 ObjectMapper 就能读写，不依赖任何时间配置 */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 主题配置用独立的临时目录，不碰真实的 data/ */
    @TempDir
    Path dataDir;

    @BeforeEach
    void reset() {
        sourceDown.set(false);
        modelOutputInvalid.set(false);
        modelCalls.set(0);
        modelDelayMillis = 0;
    }

    @Test
    void today_generatesAndWritesFileWhenMissing() {
        assertFalse(Files.exists(todayFile()));

        Digest digest = service().today();

        assertEquals(1, modelCalls.get());
        assertEquals(today(), digest.getDate());
        assertEquals(1, digest.getItems().size());
        assertEquals("重点：标题1", digest.getItems().get(0).getPoint());
        // 简报记录生成时的主题快照（默认两个）
        assertEquals(List.of("AI/大模型/Agent", "开源项目"), digest.getTopics());
        // 时间是带时区的字符串，窗口起点正好早 24 小时
        assertTrue(digest.getGeneratedAt().endsWith("+08:00"), digest.getGeneratedAt());
        assertEquals(Duration.ofHours(24), Duration.between(
                OffsetDateTime.parse(digest.getWindowStart()), OffsetDateTime.parse(digest.getGeneratedAt())));
        assertTrue(Files.exists(todayFile()));
    }

    @Test
    void today_returnsExistingFileWithoutGeneratingAgain() throws IOException {
        Digest first = service().today();
        String fileContent = Files.readString(todayFile());

        Digest second = regenerateNeverCalled().today();

        assertEquals(1, modelCalls.get());
        // 读回来的内容和首次生成时完全一样，时间字符串不会被改写
        assertEquals(first.getGeneratedAt(), second.getGeneratedAt());
        assertEquals(first.getItems(), second.getItems());
        assertEquals(fileContent, Files.readString(todayFile()));
    }

    @Test
    void today_concurrentRequestsGenerateOnlyOnce() throws Exception {
        modelDelayMillis = 500;
        int threads = 4;
        // 生产环境里服务是单例，锁跟着实例走，所以这里所有线程共用同一个实例
        DigestService service = service();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(1);
        List<Future<Digest>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.await();
                    return service.today();
                }));
            }
            ready.countDown();
            List<Digest> results = new ArrayList<>();
            for (Future<Digest> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            for (Digest result : results) {
                assertEquals(results.get(0).getGeneratedAt(), result.getGeneratedAt());
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(1, modelCalls.get());
    }

    @Test
    void regenerate_ignoresExistingFileAndOverwrites() throws IOException {
        Digest first = service().today();
        modelDelayMillis = 1;

        Digest second = service().regenerate();

        assertEquals(2, modelCalls.get());
        assertTrue(second.getGeneratedAt().compareTo(first.getGeneratedAt()) >= 0);
        assertEquals(1, Files.list(dir).count());
    }

    @Test
    void generate_fetchFailureWritesNoFile() {
        sourceDown.set(true);

        UncheckedIOException e = assertThrows(UncheckedIOException.class, () -> service().today());

        assertTrue(e.getMessage().contains("抓取信息源失败"));
        assertEquals(0, modelCalls.get());
        assertFalse(Files.exists(todayFile()));
    }

    @Test
    void generate_modelOutputInvalidWritesNoFile() {
        modelOutputInvalid.set(true);

        DigestInvalidException e = assertThrows(DigestInvalidException.class, () -> service().today());

        assertEquals("模型输出校验不通过", e.getMessage());
        assertFalse(Files.exists(todayFile()));
    }

    @Test
    void regenerate_failureKeepsPreviousFile() throws IOException {
        service().today();
        String before = Files.readString(todayFile());

        sourceDown.set(true);
        assertThrows(UncheckedIOException.class, () -> service().regenerate());

        assertEquals(before, Files.readString(todayFile()));
    }

    @Test
    void generate_noCandidatesWritesEmptyDigestWithoutCallingModel() throws IOException {
        // 信息源在窗口内没有返回任何条目
        DigestService service = new DigestService(
                new CandidateCollector(List.of(emptySource())), neverModel(),
                new TopicStore(dataDir, objectMapper), objectMapper, dir);

        Digest digest = service.today();

        assertEquals(0, modelCalls.get());
        assertTrue(digest.getItems().isEmpty());
        assertEquals(List.of(), digest.getFailedSources());
        assertTrue(Files.readString(todayFile()).contains("\"items\":[]"));
    }

    @Test
    void generate_partialSourceFailureKeepsOtherSourcesAndRecordsFailedNames() throws IOException {
        // 一个源失败、一个源正常：简报照常生成，失败的源名记进简报
        TrendSource down = new TrendSource() {
            @Override
            public String name() {
                return "down";
            }

            @Override
            public List<RawItem> fetch(ZonedDateTime generatedAt) throws IOException {
                throw new IOException("network down");
            }
        };
        TrendSource ok = new TrendSource() {
            @Override
            public String name() {
                return "ok";
            }

            @Override
            public List<RawItem> fetch(ZonedDateTime generatedAt) {
                return new ArrayList<>(List.of(raw(1)));
            }
        };
        DigestService service = new DigestService(
                new CandidateCollector(List.of(down, ok)), fakeSelector(),
                new TopicStore(dataDir, objectMapper), objectMapper, dir);

        Digest digest = service.today();

        assertEquals(List.of("down"), digest.getFailedSources());
        assertEquals(1, digest.getItems().size());
        assertTrue(Files.readString(todayFile()).contains("\"failedSources\":[\"down\"]"));
    }

    @Test
    void generate_usesSavedTopicsAsSnapshot() throws IOException {
        // 用户保存过自定义主题后，生成按新主题走，且快照写进文件
        TopicStore store = new TopicStore(dataDir, objectMapper);
        store.save(List.of(new Topic("Rust", "Rust 语言与生态")));
        DigestService service = new DigestService(
                new CandidateCollector(List.of(emptySource())), neverModel(), store, objectMapper, dir);

        Digest digest = service.today();

        assertEquals(List.of("Rust"), digest.getTopics());
        assertTrue(Files.readString(todayFile()).contains("\"topics\":[\"Rust\"]"));
    }

    /** 用可控的信息源和假的模型判断装配服务 */
    private DigestService service() {
        TrendSource source = new TrendSource() {
            @Override
            public String name() {
                return "fake";
            }

            @Override
            public List<RawItem> fetch(ZonedDateTime generatedAt) throws IOException {
                if (sourceDown.get()) {
                    throw new IOException("network down");
                }
                return new ArrayList<>(List.of(raw(1)));
            }
        };
        DigestSelector selector = fakeSelector();
        return new DigestService(new CandidateCollector(List.of(source)), selector,
                new TopicStore(dataDir, objectMapper), objectMapper, dir);
    }

    /** 假的模型判断：把每条候选原样变成一条简报条目，受 modelDelayMillis 和 modelOutputInvalid 控制 */
    private DigestSelector fakeSelector() {
        return new DigestSelector(null, DigestSelector.MODEL) {
            @Override
            public List<DigestItem> select(List<RawItem> candidates, List<Topic> topics) {
                modelCalls.incrementAndGet();
                if (modelDelayMillis > 0) {
                    try {
                        Thread.sleep(modelDelayMillis);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                if (modelOutputInvalid.get()) {
                    throw new DigestInvalidException("模型输出校验不通过");
                }
                List<Story> stories = new ArrayList<>();
                for (RawItem candidate : candidates) {
                    stories.add(new Story(candidate.getSource(), candidate.getTitle(), candidate.getUrl(),
                            Digest.format(candidate.getPublishedAt())));
                }
                return List.of(new DigestItem("重点：标题1", List.of("开源项目"), stories));
            }
        };
    }

    /** 一旦被调用就让测试失败的模型判断 */
    private DigestSelector neverModel() {
        return new DigestSelector(null, DigestSelector.MODEL) {
            @Override
            public List<DigestItem> select(List<RawItem> candidates, List<Topic> topics) {
                modelCalls.incrementAndGet();
                throw new AssertionError("没有候选时不应调用模型");
            }
        };
    }

    /** regenerateNeverCalled：读已有文件时不应触发生成 */
    private DigestService regenerateNeverCalled() {
        return new DigestService(new CandidateCollector(List.of(new TrendSource() {
            @Override
            public String name() {
                return "never";
            }

            @Override
            public List<RawItem> fetch(ZonedDateTime generatedAt) {
                throw new AssertionError("读已有文件时不应抓取");
            }
        })), neverModel(), new TopicStore(dataDir, objectMapper), objectMapper, dir);
    }

    /** 窗口内没有任何条目的假信息源 */
    private TrendSource emptySource() {
        return new TrendSource() {
            @Override
            public String name() {
                return "empty";
            }

            @Override
            public List<RawItem> fetch(ZonedDateTime generatedAt) {
                return List.of();
            }
        };
    }

    private Path todayFile() {
        return dir.resolve(today() + ".json");
    }

    private static String today() {
        return LocalDate.now(ZoneId.of("Asia/Shanghai")).toString();
    }

    private static RawItem raw(int id) {
        return new RawItem(id, "InfoQ", "标题" + id, "https://example.com/" + id,
                OffsetDateTime.parse("2026-12-10T08:00:00+08:00"), "摘要" + id);
    }
}
