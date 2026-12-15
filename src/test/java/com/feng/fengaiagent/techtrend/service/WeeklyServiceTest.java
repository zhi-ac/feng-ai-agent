package com.feng.fengaiagent.techtrend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.feng.fengaiagent.techtrend.model.Digest;
import com.feng.fengaiagent.techtrend.model.DigestItem;
import com.feng.fengaiagent.techtrend.model.Story;
import com.feng.fengaiagent.techtrend.model.WeeklyDigest;
import com.feng.fengaiagent.techtrend.model.WeeklyItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 周报服务的离线测试：不联网、不调模型，验证幂等、互斥、日报不足不生成、失败不写文件、缓存读写
 */
class WeeklyServiceTest {

    @TempDir
    Path weeklyDir;

    @TempDir
    Path dataDir;

    /** 假的历史日报，recentDigests 直接返回它 */
    private List<Digest> digests = new ArrayList<>();

    /** 模型聚合被调用的次数 */
    private final AtomicInteger modelCalls = new AtomicInteger();

    /** 让模型聚合失败 */
    private final AtomicBoolean modelFails = new AtomicBoolean(false);

    /** 模型聚合每次耗时（毫秒），用来制造并发 */
    private volatile long modelDelayMillis = 0;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void reset() {
        modelCalls.set(0);
        modelFails.set(false);
        modelDelayMillis = 0;
        digests = new ArrayList<>(List.of(digest("2026-12-13"), digest("2026-12-12"), digest("2026-12-11")));
    }

    @Test
    void current_generatesAndCachesWhenMissing() {
        assertFalse(Files.exists(weekFile()));

        WeeklyDigest weekly = service().current();

        assertNotNull(weekly);
        assertEquals(1, modelCalls.get());
        assertEquals(WeeklyService.currentWeek(), weekly.getWeek());
        assertEquals(List.of("2026-12-11", "2026-12-12", "2026-12-13"), weekly.getDates(), "日期从早到晚");
        assertTrue(Files.exists(weekFile()), "生成后应写入缓存文件");
    }

    @Test
    void current_readsCacheWithoutCallingModel() {
        WeeklyService service = service();
        service.current();
        assertEquals(1, modelCalls.get());

        WeeklyDigest again = service.current();

        assertEquals(1, modelCalls.get(), "有缓存时不应再调模型");
        assertEquals(WeeklyService.currentWeek(), again.getWeek());
    }

    @Test
    void regenerate_ignoresCacheAndOverwrites() {
        WeeklyService service = service();
        service.current();
        assertEquals(1, modelCalls.get());

        WeeklyDigest weekly = service.regenerate();

        assertEquals(2, modelCalls.get(), "重新生成必须再调一次模型");
        assertNotNull(weekly);
    }

    @Test
    void notEnoughDays_returnsNullAndCallsNoModel() {
        digests = List.of(digest("2026-12-13"), digest("2026-12-12"));

        assertNull(service().current(), "日报不足 %d 天应返回 null".formatted(WeeklyService.MIN_DAYS));
        assertEquals(0, modelCalls.get(), "日报不足时不应调模型");
        assertFalse(Files.exists(weekFile()), "日报不足时不应写文件");
    }

    @Test
    void emptyDigests_returnsNull() {
        digests = List.of();

        assertNull(service().current());
        assertEquals(0, modelCalls.get());
    }

    @Test
    void modelFailure_throwsAndWritesNoFile() {
        modelFails.set(true);

        assertThrows(DigestInvalidException.class, () -> service().current());
        assertFalse(Files.exists(weekFile()), "失败不应写文件");
    }

    @Test
    void concurrentRequests_generateOnlyOnce() throws Exception {
        modelDelayMillis = 200;
        WeeklyService service = service();
        int threads = 3;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<WeeklyDigest>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return service.current();
            }));
        }
        start.countDown();
        for (Future<WeeklyDigest> future : futures) {
            assertNotNull(future.get(30, TimeUnit.SECONDS));
        }
        pool.shutdown();
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));

        assertEquals(1, modelCalls.get(), "并发请求只应生成一次");
    }

    @Test
    void cachedFileSurvivesNewServiceInstance() {
        service().current();

        // 模拟后端重启：新实例、同一个目录
        WeeklyDigest weekly = service().current();

        assertNotNull(weekly);
        assertEquals(1, modelCalls.get(), "重启后应读磁盘缓存，不重新生成");
    }

    @Test
    void cachedFileIsReadableBackWithSameContent() throws IOException {
        WeeklyDigest generated = service().current();

        String json = Files.readString(weekFile());
        WeeklyDigest readBack = objectMapper.readValue(json, WeeklyDigest.class);

        assertEquals(generated.getWeek(), readBack.getWeek());
        assertEquals(generated.getDates(), readBack.getDates());
        assertEquals(generated.getItems().size(), readBack.getItems().size());
        // 时间是字符串，写回读回必须一模一样（日报踩过时间类型变 UTC 的坑）
        assertEquals(generated.getGeneratedAt(), readBack.getGeneratedAt());
    }

    @Test
    void readMissingWeek_returnsNull() {
        assertNull(service().read("1999-W01"));
    }

    @Test
    void entriesFlattenFromDigests() {
        // flatten 是把多份日报摊平成带编号条目的唯一入口，编号必须连续且从 1 开始
        List<WeeklySelector.DailyEntry> entries = WeeklySelector.flatten(
                List.of(digest("2026-12-13"), digest("2026-12-12")));

        assertEquals(4, entries.size());
        assertEquals(List.of(1, 2, 3, 4), entries.stream().map(WeeklySelector.DailyEntry::getId).toList());
        assertEquals("2026-12-13", entries.get(0).getDate());
        assertEquals("2026-12-12", entries.get(2).getDate());
    }

    @Test
    void flattenSkipsNullItems() {
        Digest broken = new Digest();
        broken.setDate("2026-12-13");
        broken.setItems(null);

        List<WeeklySelector.DailyEntry> entries = WeeklySelector.flatten(List.of(broken, digest("2026-12-12")));

        assertEquals(2, entries.size());
    }

    // ---------- 装配 ----------

    private WeeklyService service() {
        return new WeeklyService(fakeDigestService(), fakeSelector(),
                new TopicStore(dataDir, objectMapper), objectMapper, weeklyDir);
    }

    /** 假的日报服务：只实现周报用到的 recentDigests，不碰真实目录 */
    private DigestService fakeDigestService() {
        return new DigestService(null, null, new TopicStore(dataDir, objectMapper), objectMapper, weeklyDir) {
            @Override
            public List<Digest> recentDigests(int days) {
                return digests.stream().limit(days).toList();
            }
        };
    }

    /** 假的模型聚合：把前两条日报条目合成一条综述，受开关和延时控制 */
    private WeeklySelector fakeSelector() {
        return new WeeklySelector(null, WeeklySelector.MODEL) {
            @Override
            public List<WeeklyItem> aggregate(List<DailyEntry> entries,
                                              List<com.feng.fengaiagent.techtrend.model.Topic> topics) {
                modelCalls.incrementAndGet();
                if (modelDelayMillis > 0) {
                    try {
                        Thread.sleep(modelDelayMillis);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                if (modelFails.get()) {
                    throw new DigestInvalidException("模型输出校验不通过");
                }
                List<Story> stories = new ArrayList<>();
                List<String> dates = new ArrayList<>();
                for (DailyEntry entry : entries.subList(0, Math.min(2, entries.size()))) {
                    stories.addAll(entry.getItem().getStories());
                    dates.add(entry.getDate());
                }
                dates.sort(String::compareTo);
                return List.of(new WeeklyItem("本周综述：某模型发布并有后续反馈", List.of("AI/大模型/Agent"),
                        dates, stories));
            }
        };
    }

    private Path weekFile() {
        return weeklyDir.resolve(WeeklyService.currentWeek() + ".json");
    }

    /** 一天的日报：两条动态，各一篇报道 */
    private static Digest digest(String date) {
        List<DigestItem> items = new ArrayList<>();
        for (int i = 1; i <= 2; i++) {
            String time = date + "T1" + i + ":00:00+08:00";
            items.add(new DigestItem(date + " 的重点 " + i, List.of("AI/大模型/Agent"),
                    List.of(new Story("InfoQ", "标题" + date + i, "https://example.com/" + date + "/" + i, time))));
        }
        Digest digest = new Digest();
        digest.setDate(date);
        digest.setGeneratedAt(date + "T20:00:00+08:00");
        digest.setWindowStart(date + "T20:00:00+08:00".replace("20:00", "00:00"));
        digest.setItems(items);
        digest.setFailedSources(List.of());
        digest.setTopics(List.of("AI/大模型/Agent"));
        return digest;
    }
}
