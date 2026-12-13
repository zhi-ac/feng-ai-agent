package com.feng.fengaiagent.autofix;

import java.nio.file.Path;

/**
 * 自动排障模块的文件目录约定
 * <p>
 * 所有模拟数据都放在临时目录的 autofix 子目录下，不碰项目源码。
 */
public final class AutofixPaths {

    /** autofix 子目录名 */
    private static final String BASE_DIR_NAME = "autofix";

    private AutofixPaths() {
    }

    /** 模块在临时目录下的根目录 */
    public static Path base(Path tmpDir) {
        return tmpDir.resolve(BASE_DIR_NAME);
    }

    /** 队列表文件 */
    public static Path queueFile(Path base) {
        return base.resolve("queue.json");
    }

    /** 队列表文件锁 */
    public static Path lockFile(Path base) {
        return base.resolve("queue.lock");
    }

    /** 日志目录 */
    public static Path logDir(Path base) {
        return base.resolve("logs");
    }

    /** 待修复的示例代码仓库 */
    public static Path workspace(Path base) {
        return base.resolve("workspace");
    }

    /** 截图目录 */
    public static Path screenshotDir(Path base) {
        return base.resolve("screenshots");
    }
}
