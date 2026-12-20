package com.feng.fengaiagent.techtrend.store;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 文件版文档存储的离线测试：读写、覆盖、键列表、目录缺失、坏内容原样返回（解析责任在服务层）
 */
class FileDocumentStoreTest {

    @TempDir
    Path dir;

    @Test
    void loadMissing_returnsNull() {
        assertNull(new FileDocumentStore(dir).load("2026-12-20"));
    }

    @Test
    void saveThenLoad_roundTripsExactContent() {
        FileDocumentStore store = new FileDocumentStore(dir);
        String json = "{\"date\":\"2026-12-20\",\"generatedAt\":\"2026-12-20T17:00:00+08:00\"}";

        store.save("2026-12-20", json);

        assertEquals(json, store.load("2026-12-20"));
        assertTrue(Files.exists(dir.resolve("2026-12-20.json")));
    }

    @Test
    void save_overwritesExisting() {
        FileDocumentStore store = new FileDocumentStore(dir);
        store.save("2026-12-20", "{\"v\":1}");
        store.save("2026-12-20", "{\"v\":2}");

        assertEquals("{\"v\":2}", store.load("2026-12-20"));
    }

    @Test
    void save_createsMissingDirectory() {
        Path nested = dir.resolve("tech-trend").resolve("weekly");
        FileDocumentStore store = new FileDocumentStore(nested);

        store.save("2026-W51", "{}");

        assertEquals("{}", store.load("2026-W51"));
    }

    @Test
    void save_leavesNoTempFiles() throws IOException {
        FileDocumentStore store = new FileDocumentStore(dir);
        store.save("2026-12-20", "{}");
        store.save("2026-12-20", "{\"v\":2}");

        try (var files = Files.list(dir)) {
            assertEquals(List.of("2026-12-20.json"),
                    files.map(p -> p.getFileName().toString()).toList());
        }
    }

    @Test
    void keys_sortedNewestFirstAndOnlyJsonFiles() throws IOException {
        FileDocumentStore store = new FileDocumentStore(dir);
        store.save("2026-12-11", "{}");
        store.save("2026-12-14", "{}");
        store.save("2026-12-12", "{}");
        Files.writeString(dir.resolve("notes.txt"), "不是文档", StandardCharsets.UTF_8);
        Files.createDirectories(dir.resolve("weekly"));

        assertEquals(List.of("2026-12-14", "2026-12-12", "2026-12-11"), store.keys());
    }

    @Test
    void keys_emptyWhenDirectoryMissing() {
        assertTrue(new FileDocumentStore(dir.resolve("not-exists")).keys().isEmpty());
    }

    @Test
    void load_corruptContentReturnedAsIs() throws IOException {
        // 存储层不解析 JSON，坏内容原样返回；跳过/报错的策略由服务层决定（recentDigests 跳过，read 报错）
        Files.writeString(dir.resolve("2026-12-12.json"), "{ 坏内容", StandardCharsets.UTF_8);

        assertEquals("{ 坏内容", new FileDocumentStore(dir).load("2026-12-12"));
    }

    @Test
    void save_failureDoesNotDestroyExistingContent() throws IOException {
        FileDocumentStore store = new FileDocumentStore(dir);
        store.save("2026-12-20", "{\"v\":1}");
        // 用同名目录挡住目标文件，让替换失败
        Files.createDirectories(dir.resolve("blocked.json"));
        // 键本身不能带路径分隔符，这里改用一个已存在目录名的键模拟写入失败
        FileDocumentStore blocked = new FileDocumentStore(dir);
        assertThrows(RuntimeException.class, () -> blocked.save("blocked", "{}"));
        // 原有内容不受影响
        assertEquals("{\"v\":1}", store.load("2026-12-20"));
        assertFalse(Files.exists(dir.resolve("blocked.json").resolve("x")));
    }
}
