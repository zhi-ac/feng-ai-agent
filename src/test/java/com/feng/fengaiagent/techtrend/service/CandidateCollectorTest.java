package com.feng.fengaiagent.techtrend.service;

import com.feng.fengaiagent.techtrend.model.RawItem;
import com.feng.fengaiagent.techtrend.source.TrendSource;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 候选收集的离线测试：验证多源合并后的编号
 */
class CandidateCollectorTest {

    @Test
    void collect_mergesSourcesAndNumbersFromOne() throws IOException {
        List<String> fetchOrder = new ArrayList<>();
        TrendSource first = generatedAt -> {
            fetchOrder.add("first");
            return new ArrayList<>(List.of(
                    new RawItem(null, "first", "a", "https://a", null, "sa"),
                    new RawItem(null, "first", "b", "https://b", null, "sb")));
        };
        TrendSource second = generatedAt -> {
            fetchOrder.add("second");
            return new ArrayList<>(List.of(new RawItem(null, "second", "c", "https://c", null, "sc")));
        };

        List<RawItem> candidates = new CandidateCollector(List.of(first, second))
                .collect(ZonedDateTime.parse("2026-12-10T12:30:00+08:00"));

        assertEquals(List.of("first", "second"), fetchOrder);
        assertEquals(List.of(1, 2, 3), candidates.stream().map(RawItem::getId).toList());
        assertEquals(List.of("a", "b", "c"), candidates.stream().map(RawItem::getTitle).toList());
    }
}
