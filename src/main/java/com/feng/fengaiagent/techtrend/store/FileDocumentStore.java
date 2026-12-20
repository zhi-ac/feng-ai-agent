package com.feng.fengaiagent.techtrend.store;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * 文件版文档存储：一个键一个 JSON 文件（{dir}/{key}.json），行为与旧版直接读写文件一致。
 * <p>
 * 用于离线测试（不依赖数据库）和需要退回文件存储的场景；生产默认走 {@link JdbcDocumentStore}。
 */
public class FileDocumentStore implements DocumentStore {

    private final Path dir;

    public FileDocumentStore(Path dir) {
        this.dir = dir;
    }

    @Override
    public String load(String key) {
        Path file = fileOf(key);
        if (!Files.exists(file)) {
            return null;
        }
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("读取文档失败：" + file, e);
        }
    }

    @Override
    public void save(String key, String json) {
        Path file = fileOf(key);
        try {
            Files.createDirectories(file.getParent());
            // 临时文件 + 原子替换：写一半掉电不会留下坏 JSON，旧内容也不丢
            Path tmp = Files.createTempFile(file.getParent(), key + "-", ".tmp");
            try {
                Files.writeString(tmp, json, StandardCharsets.UTF_8);
                try {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("写入文档失败：" + file, e);
        }
    }

    @Override
    public List<String> keys() {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<String> keys = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .filter(name -> name.endsWith(".json"))
                    .map(name -> name.substring(0, name.length() - ".json".length()))
                    .forEach(keys::add);
        } catch (IOException e) {
            throw new UncheckedIOException("列出文档失败：" + dir, e);
        }
        keys.sort(Comparator.reverseOrder());
        return keys;
    }

    private Path fileOf(String key) {
        return dir.resolve(key + ".json");
    }
}
