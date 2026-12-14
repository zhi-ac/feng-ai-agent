package com.feng.fengaiagent.manus.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ManusFileControllerTest {

    // 下载接口允许的根目录
    @TempDir
    Path root;

    // 根目录之外的目录
    @TempDir
    Path outside;

    @Test
    void fileInsideRootCanBeResolved() throws Exception {
        Files.createDirectories(root.resolve("pdf"));
        Path file = Files.createFile(root.resolve("pdf").resolve("下载测试.pdf"));

        Path resolved = ManusFileController.resolveInsideFileRoot(root, "pdf/下载测试.pdf");

        assertNotNull(resolved);
        assertEquals(file.toAbsolutePath().normalize(), resolved);
    }

    @Test
    void pathOutsideRootIsRejected() throws Exception {
        // 用 ".." 跳出根目录
        assertNull(ManusFileController.resolveInsideFileRoot(root, "../pom.xml"));
        assertNull(ManusFileController.resolveInsideFileRoot(root, "pdf/../../pom.xml"));
        // 直接给一个根目录之外的绝对路径
        Path external = Files.createFile(outside.resolve("外部.txt"));
        assertNull(ManusFileController.resolveInsideFileRoot(root, external.toAbsolutePath().toString()));
    }

    @Test
    void missingAndEmptyPathsAreRejected() throws Exception {
        assertNull(ManusFileController.resolveInsideFileRoot(root, "pdf/not-exist.pdf"));
        assertNull(ManusFileController.resolveInsideFileRoot(root, ""));
    }
}
