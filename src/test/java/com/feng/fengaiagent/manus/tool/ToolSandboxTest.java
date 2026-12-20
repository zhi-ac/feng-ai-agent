package com.feng.fengaiagent.manus.tool;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工具沙箱公共规则的离线测试（docs/production/design.md §5）。
 * rejectUrl 用 IP 字面量，不发起 DNS 查询。
 */
class ToolSandboxTest {

    @Test
    void 从工具上下文取用户id() {
        assertNull(ToolSandbox.userId(null));
        assertNull(ToolSandbox.userId(new ToolContext(Map.of())));
        assertEquals(7L, ToolSandbox.userId(new ToolContext(Map.of("userId", 7L))));
        assertEquals(7L, ToolSandbox.userId(new ToolContext(Map.of("userId", 7))));
        assertEquals(7L, ToolSandbox.userId(new ToolContext(Map.of("userId", "7"))));
        assertNull(ToolSandbox.userId(new ToolContext(Map.of("userId", "abc"))));
    }

    @Test
    void 有用户时按用户分目录无用户回落共享目录() {
        assertEquals("tmp/users/7", ToolSandbox.rootFor("tmp", 7L));
        assertEquals("tmp", ToolSandbox.rootFor("tmp", null));
    }

    @Test
    void 文件名白名单拒绝路径穿越() {
        assertTrue(ToolSandbox.isSafeFileName("报告.pdf"));
        assertTrue(ToolSandbox.isSafeFileName("a-b_c.txt"));
        assertFalse(ToolSandbox.isSafeFileName(null));
        assertFalse(ToolSandbox.isSafeFileName(" "));
        assertFalse(ToolSandbox.isSafeFileName("../secret.txt"));
        assertFalse(ToolSandbox.isSafeFileName("..\\secret.txt"));
        assertFalse(ToolSandbox.isSafeFileName("a/b.txt"));
        assertFalse(ToolSandbox.isSafeFileName("a\\b.txt"));
        assertFalse(ToolSandbox.isSafeFileName("a..b"));
        assertFalse(ToolSandbox.isSafeFileName("x".repeat(201)));
    }

    @Test
    void 拼接后仍须在根目录内() {
        Path root = Path.of("tmp/users/7/file");
        assertTrue(ToolSandbox.insideRoot(root, root.resolve("a.txt")));
        assertFalse(ToolSandbox.insideRoot(root, root.resolve("../../8/file/a.txt")));
    }

    @Test
    void 下载url只放行公网http地址() {
        // 内网 / 回环 / 链路本地（云元数据）一律拒绝
        assertNotNull(ToolSandbox.rejectUrl("http://127.0.0.1/a"));
        assertNotNull(ToolSandbox.rejectUrl("http://localhost/a"));
        assertNotNull(ToolSandbox.rejectUrl("http://192.168.1.1/a"));
        assertNotNull(ToolSandbox.rejectUrl("http://10.0.0.8/a"));
        assertNotNull(ToolSandbox.rejectUrl("http://169.254.169.254/latest/meta-data/"));
        assertNotNull(ToolSandbox.rejectUrl("http://[::1]/a"));
        // 协议与格式限制
        assertNotNull(ToolSandbox.rejectUrl("file:///etc/passwd"));
        assertNotNull(ToolSandbox.rejectUrl("ftp://example.com/a"));
        assertNotNull(ToolSandbox.rejectUrl("not a url"));
        assertNotNull(ToolSandbox.rejectUrl("http:///no-host"));
        // 公网 IP 字面量放行（不做 DNS）
        assertNull(ToolSandbox.rejectUrl("https://93.184.216.34/logo.png"));
    }
}
