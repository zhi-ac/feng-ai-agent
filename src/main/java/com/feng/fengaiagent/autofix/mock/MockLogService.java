package com.feng.fengaiagent.autofix.mock;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.feng.fengaiagent.autofix.AutofixPaths;
import com.feng.fengaiagent.autofix.model.LogDownloadResult;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 模拟日志服务：用提取码下载日志，提取码会过期
 * <p>
 * 日志文件放在 logs 目录下，提取码与日志的对应关系记录在 index.json 中，重启后仍然有效。
 */
@Slf4j
public class MockLogService {

    /** 默认有效期：30 分钟 */
    public static final Duration DEFAULT_TTL = Duration.ofMinutes(30);

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LogEntry {
        private String code;
        private String ticketId;
        private String scenarioId;
        private String entry;
        private String logFile;
        private long issuedAt;
        private long expiresAt;
        /** 签发序号，同一时间签发多条时按此排序 */
        private long seq;
    }

    private final Path logDir;
    private final Path indexFile;
    private final Clock clock;
    private final ObjectMapper mapper = new ObjectMapper();
    private long seqCounter = 0;

    public MockLogService(Path baseDir) {
        this(baseDir, Clock.systemDefaultZone());
    }

    public MockLogService(Path baseDir, Clock clock) {
        this.logDir = AutofixPaths.logDir(baseDir);
        this.indexFile = logDir.resolve("index.json");
        this.clock = clock;
    }

    /**
     * 签发日志：保存日志内容并生成一个新的提取码
     *
     * @param ticketId   单号
     * @param scenarioId 场景编号
     * @param entry      入口：web 或 api
     * @param content    日志内容
     * @param ttl        提取码有效期
     * @return 提取码
     */
    public synchronized String issue(String ticketId, String scenarioId, String entry, String content, Duration ttl) {
        try {
            Files.createDirectories(logDir);
            String code = "LC-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
            String logFile = code + ".log";
            Files.writeString(logDir.resolve(logFile), content == null ? "" : content, StandardCharsets.UTF_8);

            long now = clock.millis();
            Map<String, LogEntry> index = readIndex();
            long nextSeq = index.values().stream().mapToLong(LogEntry::getSeq).max().orElse(0) + 1;
            index.put(code, new LogEntry(code, ticketId, scenarioId, entry, logFile,
                    now, now + ttl.toMillis(), nextSeq));
            writeIndex(index);
            log.info("签发日志：单子 {}，提取码 {}，有效期至 {}", ticketId, code, now + ttl.toMillis());
            return code;
        } catch (IOException e) {
            throw new UncheckedIOException("保存日志失败", e);
        }
    }

    /**
     * 用提取码下载日志
     *
     * @return 下载结果；提取码过期时 expired 为 true，调用方应重新操作问题场景获取新日志
     */
    public synchronized LogDownloadResult download(String code) {
        Map<String, LogEntry> index = readIndex();
        LogEntry entry = code == null ? null : index.get(code);
        if (entry == null) {
            return new LogDownloadResult(code, false, false, null, null, "提取码不存在");
        }
        if (clock.millis() > entry.getExpiresAt()) {
            return new LogDownloadResult(code, false, true, entry.getLogFile(), null,
                    "提取码已过期，需要重新操作一遍问题场景以获取新日志");
        }
        try {
            String content = Files.readString(logDir.resolve(entry.getLogFile()), StandardCharsets.UTF_8);
            return new LogDownloadResult(code, true, false, entry.getLogFile(), content, "下载成功");
        } catch (IOException e) {
            return new LogDownloadResult(code, false, false, entry.getLogFile(), null, "日志文件读取失败：" + e.getMessage());
        }
    }

    /**
     * 查询某张单子最近一次签发的日志信息
     */
    public synchronized LogEntry latestEntryOf(String ticketId) {
        return readIndex().values().stream()
                .filter(e -> ticketId.equals(e.getTicketId()))
                .max(Comparator.comparingLong(LogEntry::getSeq))
                .orElse(null);
    }

    /**
     * 清空全部日志
     */
    public synchronized void clear() {
        try {
            if (Files.isDirectory(logDir)) {
                try (var stream = Files.list(logDir)) {
                    for (Path file : stream.toList()) {
                        Files.deleteIfExists(file);
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("清空日志失败", e);
        }
    }

    private Map<String, LogEntry> readIndex() {
        try {
            if (!Files.exists(indexFile)) {
                return new HashMap<>();
            }
            List<LogEntry> entries = mapper.readValue(indexFile.toFile(), new TypeReference<List<LogEntry>>() {
            });
            Map<String, LogEntry> index = new HashMap<>();
            for (LogEntry entry : entries) {
                index.put(entry.getCode(), entry);
            }
            return index;
        } catch (IOException e) {
            throw new UncheckedIOException("读取日志索引失败", e);
        }
    }

    private void writeIndex(Map<String, LogEntry> index) throws IOException {
        Files.createDirectories(logDir);
        mapper.writerWithDefaultPrettyPrinter().writeValue(indexFile.toFile(), new ArrayList<>(index.values()));
    }
}
