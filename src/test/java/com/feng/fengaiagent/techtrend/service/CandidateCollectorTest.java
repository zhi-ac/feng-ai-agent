package com.feng.fengaiagent.techtrend.service;

import com.feng.fengaiagent.techtrend.model.RawItem;
import com.feng.fengaiagent.techtrend.source.TrendSource;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 候选收集的离线测试：验证多源合并后的编号和单源失败的降级
 */
class CandidateCollectorTest {

    private static final ZonedDateTime AT = ZonedDateTime.parse("2026-12-10T12:30:00+08:00");

    @Test
    void collect_mergesSourcesAndNumbersFromOne() throws IOException {
        List<String> fetchOrder = new ArrayList<>();
        TrendSource first = source("first", generatedAt -> {
            fetchOrder.add("first");
            return new ArrayList<>(List.of(
                    new RawItem(null, "first", "a", "https://a", null, "sa"),
                    new RawItem(null, "first", "b", "https://b", null, "sb")));
        });
        TrendSource second = source("second", generatedAt -> {
            fetchOrder.add("second");
            return new ArrayList<>(List.of(new RawItem(null, "second", "c", "https://c", null, "sc")));
        });

        CollectResult result = new CandidateCollector(List.of(first, second)).collect(AT);

        assertEquals(List.of("first", "second"), fetchOrder);
        assertEquals(List.of(1, 2, 3), result.candidates().stream().map(RawItem::getId).toList());
        assertEquals(List.of("a", "b", "c"), result.candidates().stream().map(RawItem::getTitle).toList());
        assertEquals(List.of(), result.failedSources());
    }

    @Test
    void collect_skipsFailedSourceAndKeepsTheRest() throws IOException {
        TrendSource ok = source("ok", generatedAt -> new ArrayList<>(List.of(
                new RawItem(null, "ok", "a", "https://a", null, "sa"))));
        TrendSource down = source("down", generatedAt -> {
            throw new IOException("network down");
        });

        CollectResult result = new CandidateCollector(List.of(down, ok)).collect(AT);

        assertEquals(List.of("a"), result.candidates().stream().map(RawItem::getTitle).toList());
        assertEquals(List.of(1), result.candidates().stream().map(RawItem::getId).toList());
        assertEquals(List.of("down"), result.failedSources());
    }

    @Test
    void collect_allSourcesFailThrows() {
        TrendSource down = source("down", generatedAt -> {
            throw new IOException("network down");
        });

        IOException e = assertThrows(IOException.class, () -> new CandidateCollector(List.of(down)).collect(AT));

        assertEquals("全部信息源都抓取失败：down", e.getMessage());
    }

    /** 抓取动作，测试内部用，让假源可以写成 lambda */
    @FunctionalInterface
    private interface Fetcher {
        List<RawItem> fetch(ZonedDateTime generatedAt) throws IOException;
    }

    /** 带名字的假信息源 */
    private static TrendSource source(String name, Fetcher body) {
        return new TrendSource() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public List<RawItem> fetch(ZonedDateTime generatedAt) throws IOException {
                return body.fetch(generatedAt);
            }
        };
    }
}
