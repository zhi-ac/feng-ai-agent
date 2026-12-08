package com.feng.fengaiagent.autofix.mock;

import com.feng.fengaiagent.autofix.model.LogDownloadResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MockLogServiceTest {

    /** 可手动拨动的时钟，用来测试提取码过期 */
    static class MutableClock extends Clock {
        private Instant instant = Instant.parse("2026-12-08T10:00:00Z");

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public Instant instant() {
            return instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    @TempDir
    Path base;

    private MutableClock clock;
    private MockLogService logService;

    @BeforeEach
    void setUp() {
        clock = new MutableClock();
        logService = new MockLogService(base, clock);
    }

    @Test
    void issueThenDownloadSucceeds() {
        String code = logService.issue("BUG-001", "coupon", "web", "下单日志：实付 80 元", Duration.ofMinutes(30));

        LogDownloadResult result = logService.download(code);
        assertTrue(result.success());
        assertFalse(result.expired());
        assertEquals("下单日志：实付 80 元", result.content());
        assertNotNull(result.logFile());
    }

    @Test
    void codeExpiresAfterTtl() {
        String code = logService.issue("BUG-001", "coupon", "web", "下单日志", Duration.ofMinutes(30));

        clock.advance(Duration.ofMinutes(31));
        LogDownloadResult result = logService.download(code);

        assertFalse(result.success());
        assertTrue(result.expired());
        assertNull(result.content());
    }

    @Test
    void codeStillValidJustBeforeExpiry() {
        String code = logService.issue("BUG-001", "coupon", "web", "下单日志", Duration.ofMinutes(30));

        clock.advance(Duration.ofMinutes(29));
        assertTrue(logService.download(code).success());
    }

    @Test
    void unknownCodeIsRejected() {
        LogDownloadResult result = logService.download("LC-NOT-EXIST");
        assertFalse(result.success());
        assertFalse(result.expired());
    }

    @Test
    void reissueGivesNewCodeAndKeepsOldOne() {
        String oldCode = logService.issue("BUG-001", "coupon", "web", "旧日志", Duration.ofMinutes(30));
        String newCode = logService.issue("BUG-001", "coupon", "web", "重新操作后的新日志", Duration.ofMinutes(30));

        assertTrue(logService.download(oldCode).success());
        assertEquals("重新操作后的新日志", logService.download(newCode).content());
        assertEquals(newCode, logService.latestEntryOf("BUG-001").getCode());
    }

    @Test
    void clearRemovesEverything() {
        String code = logService.issue("BUG-001", "coupon", "web", "下单日志", Duration.ofMinutes(30));
        logService.clear();
        assertFalse(logService.download(code).success());
        assertNull(logService.latestEntryOf("BUG-001"));
    }
}
