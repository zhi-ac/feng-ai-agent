package com.feng.fengaiagent.shared;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

/**
 * 应用用到的两个目录，都可以通过配置修改。
 * <p>
 * | 目录 | 配置项 | 默认值 | 放什么 |
 * | 临时目录 | app.tmp-dir | ${user.dir}/tmp | 可以丢弃、能重新生成的文件（PDF、下载、截图、示例代码；简报/周报已迁 PostgreSQL，见 app.techtrend.store） |
 * | 数据目录 | app.data-dir | ${user.dir}/data | 丢了无法恢复的用户设置（关注的主题） |
 */
@Component
public class AppPaths {

    // 临时目录。保留配置里的写法（例如 D:/project/tmp），工具返回给模型的路径文字和配置一致
    private final String tmpDir;

    private final Path dataDir;

    public AppPaths(@Value("${app.tmp-dir:${user.dir}/tmp}") String tmpDir,
                    @Value("${app.data-dir:${user.dir}/data}") String dataDir) {
        this.tmpDir = tmpDir;
        this.dataDir = Path.of(dataDir);
    }

    /**
     * 临时目录，配置里的写法
     */
    public String tmpDir() {
        return tmpDir;
    }

    /**
     * 临时目录，用于拼接子目录
     */
    public Path tmpPath() {
        return Path.of(tmpDir);
    }

    /**
     * 数据目录
     */
    public Path dataDir() {
        return dataDir;
    }
}
