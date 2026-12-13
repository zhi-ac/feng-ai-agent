package com.feng.fengaiagent.autofix.config;

import com.feng.fengaiagent.autofix.AutofixPaths;
import com.feng.fengaiagent.autofix.mock.MockDataInitializer;
import com.feng.fengaiagent.shared.AppPaths;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 应用启动完成后，把自动排障的模拟数据恢复到初始状态
 */
@Slf4j
@Component
public class AutoFixDataBootstrap {

    @Resource
    private MockDataInitializer mockDataInitializer;

    @Resource
    private AppPaths appPaths;

    @EventListener(ApplicationReadyEvent.class)
    public void resetMockData() {
        try {
            mockDataInitializer.reset();
            log.info("自动排障模拟数据已初始化，目录：{}",
                    AutofixPaths.base(appPaths.tmpPath()).toAbsolutePath());
        } catch (Exception e) {
            // 初始化失败不应该影响整个应用启动，之后可以通过重置接口重试
            log.error("自动排障模拟数据初始化失败，可调用重置接口重试", e);
        }
    }
}
