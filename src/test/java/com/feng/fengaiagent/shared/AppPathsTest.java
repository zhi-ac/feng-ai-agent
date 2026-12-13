package com.feng.fengaiagent.shared;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AppPathsTest {

    @Test
    void keepsConfiguredTmpDirTextAndResolvesDataDir() {
        AppPaths appPaths = new AppPaths("D:/project/tmp", "D:/project/data");

        // 临时目录保留配置里的写法，工具返回给模型的路径文字和配置一致
        assertEquals("D:/project/tmp", appPaths.tmpDir());
        assertEquals(Path.of("D:/project/tmp"), appPaths.tmpPath());
        assertEquals(Path.of("D:/project/data"), appPaths.dataDir());
    }
}
