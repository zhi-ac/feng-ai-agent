package com.feng.fengaiagent.techtrend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.feng.fengaiagent.techtrend.model.Digest;
import com.feng.fengaiagent.techtrend.model.DigestItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 归档功能的离线测试：日期列表、按日期读取、取最近 N 天
 * <p>
 * 不联网、不调模型，直接往目录里写简报文件再读回来。
 */
class DigestArchiveTest {

    @TempDir
    Path dir;

    @TempDir
    Path dataDir;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void archiveDates_sortedNewestFirst() throws IOException {
        write(digest("2026-12-11"));
        write(digest("2026-12-14"));
        write(digest("2026-12-12"));

        assertEquals(List.of(LocalDate.parse("2026-12-14"), LocalDate.parse("2026-12-12"),
                        LocalDate.parse("2026-12-11")),
                service().archiveDates());
    }

    @Test
    void archiveDates_emptyWhenNoDirectory() {
        DigestService service = new DigestService(new CandidateCollector(), null,
                new TopicStore(dataDir, objectMapper), objectMapper, dir.resolve("not-exists"));

        assertTrue(service.archiveDates().isEmpty());
    }

    @Test
    void archiveDates_ignoresNonDateFiles() throws IOException {
        write(digest("2026-12-13"));
        Files.createDirectories(dir.resolve("weekly"));
        Files.writeString(dir.resolve("weekly").resolve("2026-W51.json"), "{}", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("notes.txt"), "不是简报", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("not-a-date.json"), "{}", StandardCharsets.UTF_8);

        assertEquals(List.of(LocalDate.parse("2026-12-13")), service().archiveDates(),
                "周报子目录和非日期名的文件都不该被当成日报");
    }

    @Test
    void read_returnsDigestOfThatDay() throws IOException {
        write(digest("2026-12-13"));

        Digest digest = service().read(LocalDate.parse("2026-12-13"));

        assertEquals("2026-12-13", digest.getDate());
        assertEquals(1, digest.getItems().size());
    }

    @Test
    void read_returnsNullWhenMissing() {
        assertNull(service().read(LocalDate.parse("1999-01-01")));
    }

    @Test
    void recentDigests_limitsToRequestedDays() throws IOException {
        write(digest("2026-12-14"));
        write(digest("2026-12-13"));
        write(digest("2026-12-12"));
        write(digest("2026-12-11"));

        List<Digest> recent = service().recentDigests(3);

        assertEquals(3, recent.size());
        assertEquals(List.of("2026-12-14", "2026-12-13", "2026-12-12"),
                recent.stream().map(Digest::getDate).toList(), "从新到旧");
    }

    @Test
    void recentDigests_skipsEmptyAndCorruptFiles() throws IOException {
        write(digest("2026-12-14"));
        // 空简报：没有条目，对周报没有贡献，跳过
        Digest empty = digest("2026-12-13");
        empty.setItems(List.of());
        write(empty);
        // 坏文件：跳过而不是让整个归档不可用
        Files.writeString(dir.resolve("2026-12-12.json"), "{ 这不是合法 JSON", StandardCharsets.UTF_8);
        write(digest("2026-12-11"));

        List<Digest> recent = service().recentDigests(7);

        assertEquals(List.of("2026-12-14", "2026-12-11"), recent.stream().map(Digest::getDate).toList());
    }

    @Test
    void recentDigests_corruptFileThrowsForReadButNotForList() throws IOException {
        // read 单个坏文件仍然报错（不静默返回 null），recentDigests 才做跳过
        Files.writeString(dir.resolve("2026-12-14.json"), "{ 坏文件", StandardCharsets.UTF_8);

        assertThrows(RuntimeException.class, () -> service().read(LocalDate.parse("2026-12-14")));
    }

    @Test
    void recentDigests_emptyWhenNoFiles() {
        assertTrue(service().recentDigests(7).isEmpty());
    }

    private DigestService service() {
        return new DigestService(new CandidateCollector(), null,
                new TopicStore(dataDir, objectMapper), objectMapper, dir);
    }

    private void write(Digest digest) throws IOException {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(digest.getDate() + ".json"),
                objectMapper.writeValueAsString(digest), StandardCharsets.UTF_8);
    }

    private static Digest digest(String date) {
        Digest digest = new Digest();
        digest.setDate(date);
        digest.setGeneratedAt(date + "T20:00:00+08:00");
        digest.setWindowStart(date + "T00:00:00+08:00");
        digest.setItems(List.of(new DigestItem(date + " 的重点", List.of("AI/大模型/Agent"), List.of())));
        digest.setFailedSources(List.of());
        digest.setTopics(List.of("AI/大模型/Agent"));
        return digest;
    }

    @Test
    void archiveDates_survivesManyFiles() throws IOException {
        for (int day = 1; day <= 30; day++) {
            write(digest(String.format("2026-11-%02d", day)));
        }
        List<LocalDate> dates = service().archiveDates();
        assertEquals(30, dates.size());
        assertEquals(LocalDate.parse("2026-11-30"), dates.get(0));
        assertEquals(LocalDate.parse("2026-11-01"), dates.get(29));
    }
}
