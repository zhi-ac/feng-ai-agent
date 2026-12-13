package com.feng.fengaiagent.controller;

import com.feng.fengaiagent.constant.FileConstant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ManusFileControllerTest {

    @TempDir
    Path tempDir;

    @Test
    void fileInsideRootCanBeResolved() throws Exception {
        // 在真实的临时目录下建一个文件，测完删除
        Path root = Paths.get(FileConstant.FILE_SAVE_DIR);
        Files.createDirectories(root.resolve("pdf"));
        Path file = Files.createFile(root.resolve("pdf").resolve("下载测试-" + System.nanoTime() + ".pdf"));
        try {
            Path resolved = ManusFileController.resolveInsideFileRoot(root.relativize(file).toString().replace('\\', '/'));
            assertNotNull(resolved);
            assertEquals(file.toAbsolutePath().normalize(), resolved);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    void pathOutsideRootIsRejected() throws Exception {
        assertNull(ManusFileController.resolveInsideFileRoot("../pom.xml"));
        assertNull(ManusFileController.resolveInsideFileRoot("pdf/../../pom.xml"));
        assertNull(ManusFileController.resolveInsideFileRoot(
                Files.createFile(tempDir.resolve("外部.txt")).toAbsolutePath().toString()));
    }

    @Test
    void missingAndEmptyPathsAreRejected() throws Exception {
        assertNull(ManusFileController.resolveInsideFileRoot("pdf/not-exist.pdf"));
        assertNull(ManusFileController.resolveInsideFileRoot(""));
    }
}
