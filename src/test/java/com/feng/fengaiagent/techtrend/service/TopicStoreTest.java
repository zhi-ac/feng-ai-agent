package com.feng.fengaiagent.techtrend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.feng.fengaiagent.techtrend.model.Topic;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 主题配置存取的离线测试：首次初始化落盘、保存读回、校验拒绝、坏文件报错不静默重建
 */
class TopicStoreTest {

    @TempDir
    Path dataDir;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private TopicStore store() {
        return new TopicStore(dataDir, objectMapper);
    }

    private Path topicsFile() {
        return dataDir.resolve("tech-trend").resolve("topics.json");
    }

    @Test
    void load_seedsInitialTopicsIntoFileOnFirstUse() {
        List<Topic> topics = store().load();

        assertEquals(List.of("AI/大模型/Agent", "开源项目"), topics.stream().map(Topic::getName).toList());
        // 首次使用即落盘：之后一切以文件为准
        assertTrue(Files.exists(topicsFile()));
        assertEquals(topics, store().load());
    }

    @Test
    void save_thenLoadReturnsSameContent() {
        List<Topic> saved = store().save(List.of(
                new Topic("Rust", "Rust 语言与生态"),
                new Topic("开源项目", "")));

        List<Topic> loaded = store().load();

        assertEquals(saved, loaded);
        assertTrue(Files.exists(topicsFile()));
    }

    @Test
    void save_trimsWhitespace() {
        List<Topic> saved = store().save(List.of(new Topic("  Rust  ", "  语言与生态  ")));

        assertEquals(new Topic("Rust", "语言与生态"), saved.get(0));
    }

    @Test
    void save_rejectsEmptyList() {
        assertThrows(TopicsInvalidException.class, () -> store().save(List.of()));
        assertThrows(TopicsInvalidException.class, () -> store().save(null));
        assertFalse(Files.exists(topicsFile()));
    }

    @Test
    void save_acceptsMoreThanSixTopics() {
        // 个数不设上限（2026-12-13 用户决定）
        List<Topic> topics = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            topics.add(new Topic("主题" + i, ""));
        }

        assertEquals(10, store().save(topics).size());
        assertEquals(10, store().load().size());
    }

    @Test
    void save_rejectsNameTooShortOrTooLong() {
        assertThrows(TopicsInvalidException.class, () -> store().save(List.of(new Topic("A", ""))));
        assertThrows(TopicsInvalidException.class, () -> store().save(List.of(new Topic("字".repeat(21), ""))));
        assertThrows(TopicsInvalidException.class, () -> store().save(List.of(new Topic("   ", ""))));
    }

    @Test
    void save_rejectsDuplicateNames() {
        TopicsInvalidException e = assertThrows(TopicsInvalidException.class,
                () -> store().save(List.of(new Topic("Rust", ""), new Topic(" Rust ", ""))));

        assertTrue(e.getMessage().contains("重复"));
    }

    @Test
    void save_rejectsGuidanceTooLong() {
        assertThrows(TopicsInvalidException.class,
                () -> store().save(List.of(new Topic("Rust", "字".repeat(TopicStore.GUIDANCE_MAX + 1)))));
    }

    @Test
    void load_throwsOnCorruptedFileInsteadOfSilentlyUsingDefaults() throws IOException {
        Files.createDirectories(topicsFile().getParent());
        Files.writeString(topicsFile(), "{ not json");

        assertThrows(UncheckedIOException.class, () -> store().load());
    }

    @Test
    void load_throwsOnInvalidContentInFile() throws IOException {
        // 手改文件改坏了（重复主题）也要报错，不能带着非法主题去生成
        Files.createDirectories(topicsFile().getParent());
        Files.writeString(topicsFile(), "[{\"name\":\"Rust\"},{\"name\":\"Rust\"}]");

        assertThrows(TopicsInvalidException.class, () -> store().load());
    }

    @Test
    void save_replacesPreviousFileAtomically_leavingNoTempFiles() throws IOException {
        store().save(List.of(new Topic("Rust", "")));
        store().save(List.of(new Topic("Go", "")));

        assertEquals(List.of("Go"), store().load().stream().map(Topic::getName).toList());
        try (var files = Files.list(topicsFile().getParent())) {
            assertEquals(List.of("topics.json"), files.map(p -> p.getFileName().toString()).sorted().toList());
        }
    }

    @Test
    void presets_containDefaultsAndPassValidation() {
        List<Topic> presets = TopicStore.PRESET_TOPICS;

        assertTrue(presets.stream().map(Topic::getName).toList()
                .containsAll(List.of("AI/大模型/Agent", "开源项目")));
        // 每个预设自身都得是合法主题
        for (Topic preset : presets) {
            TopicStore.normalize(List.of(preset));
        }
    }
}
