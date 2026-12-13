package com.feng.fengaiagent.techtrend.service;

import com.feng.fengaiagent.techtrend.model.RawItem;
import com.feng.fengaiagent.techtrend.source.TrendSource;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * 当天候选条目的联网实测：抓真实订阅源和文章页，打印编号、来源、标题、发布时间和摘要
 * <p>
 * 这是方案第 1 步的验收测试，需要联网。
 */
class CandidateCollectorLiveTest {

    @Test
    void collect_printsTodaysCandidates() throws IOException {
        ZonedDateTime generatedAt = ZonedDateTime.now(TrendSource.ZONE);
        long start = System.nanoTime();

        CollectResult result = new CandidateCollector().collect(generatedAt);
        List<RawItem> candidates = result.candidates();

        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
        StringBuilder out = new StringBuilder();
        out.append("\n========== 技术动向候选条目 ==========\n");
        out.append("生成时刻：").append(generatedAt.toOffsetDateTime()).append('\n');
        out.append("窗口起点：").append(generatedAt.minus(TrendSource.WINDOW).toOffsetDateTime()).append('\n');
        out.append("候选条数：").append(candidates.size()).append('\n');
        out.append("失败的源：").append(result.failedSources().isEmpty() ? "无" : String.join("、", result.failedSources())).append('\n');
        for (RawItem item : candidates) {
            out.append('\n').append(format(item));
        }
        out.append("\n========== 抓取耗时：").append(elapsed.toMillis() / 1000.0).append(" 秒 ==========\n");
        System.out.println(out);

        for (int i = 0; i < candidates.size(); i++) {
            org.junit.jupiter.api.Assertions.assertEquals(i + 1, candidates.get(i).getId());
            org.junit.jupiter.api.Assertions.assertFalse(itemBlank(candidates.get(i)));
        }
    }

    private static boolean itemBlank(RawItem item) {
        return isBlank(item.getTitle()) || isBlank(item.getUrl()) || isBlank(item.getSummary())
                || item.getPublishedAt() == null || isBlank(item.getSource());
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String format(RawItem item) {
        return """
                #%d [%s] %s
                   发布时间：%s
                   地址：%s
                   摘要：%s"""
                .formatted(item.getId(), item.getSource(), item.getTitle(),
                        item.getPublishedAt(), item.getUrl(),
                        item.getSummary().replace("\n", "\n                         "));
    }
}
