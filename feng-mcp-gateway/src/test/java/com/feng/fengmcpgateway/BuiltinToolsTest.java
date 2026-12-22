package com.feng.fengmcpgateway;

import com.feng.fengmcpgateway.tools.CalculatorTool;
import com.feng.fengmcpgateway.tools.HashEncodeTool;
import com.feng.fengmcpgateway.tools.ReadTextFileTool;
import com.feng.fengmcpgateway.tools.TextTools;
import com.feng.fengmcpgateway.tools.TimeTools;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 自包含内置工具中可离线验证的核心逻辑（searchImage 需密钥与外网，不在此测；
 * 桥接类工具见 TechTrendToolTest / AppBridgeToolTest）。
 */
class BuiltinToolsTest {

    @Test
    void calculatorPrecedencePowerAndParentheses() {
        CalculatorTool c = new CalculatorTool();
        assertEquals("27", c.calculator("(1+2)*3^2"));
        assertEquals("7", c.calculator("1+2*3"));
        assertEquals("512", c.calculator("2^3^2")); // 幂右结合
        assertEquals("-5", c.calculator("-2-3"));
        assertEquals("2.5", c.calculator("5/2"));
        assertThrows(IllegalArgumentException.class, () -> c.calculator("1/0"));
        assertThrows(IllegalArgumentException.class, () -> c.calculator("1+"));
        assertThrows(IllegalArgumentException.class, () -> c.calculator("(1+2"));
    }

    @Test
    void textStatsCountsChineseAndWords() {
        String s = new TextTools().textStats("你好 world\n第二行");
        assertTrue(s.contains("中文占比"));
        assertTrue(s.contains("行数 2"));
    }

    @Test
    void textTransformOperations() {
        TextTools t = new TextTools();
        assertEquals("ABC", t.textTransform("abc", "upper", null, null));
        assertEquals("cba", t.textTransform("abc", "reverse", null, null));
        assertEquals("a b", t.textTransform("  a   b  ", "trim", null, null));
        assertEquals("bc", t.textTransform("abcd", "substring", 1, 3));
        assertThrows(IllegalArgumentException.class, () -> t.textTransform("ab", "substring", 0, 5));
    }

    @Test
    void jsonFormatPrettyMinifyValidate() {
        TextTools t = new TextTools();
        assertTrue(t.jsonFormat("{\"a\":1}", "pretty").contains("\n"));
        assertEquals("{\"a\":1}", t.jsonFormat("{ \"a\" : 1 }", "minify"));
        assertEquals("合法 JSON", t.jsonFormat("[1,2]", "validate"));
        assertTrue(t.jsonFormat("{bad", "validate").startsWith("非法 JSON"));
        assertThrows(IllegalArgumentException.class, () -> t.jsonFormat("{bad", "pretty"));
    }

    @Test
    void hashAndBase64RoundTrip() {
        HashEncodeTool h = new HashEncodeTool();
        assertEquals("5d41402abc4b2a76b9719d911017c592", h.hashAndEncode("hello", "md5"));
        assertEquals(64, h.hashAndEncode("hello", "sha256").length());
        String encoded = h.hashAndEncode("你好", "base64encode");
        assertEquals("你好", h.hashAndEncode(encoded, "base64decode"));
    }

    @Test
    void dateCalculateAddDiffWeekday() {
        TimeTools t = new TimeTools();
        assertTrue(t.dateCalculate("add", "2026-12-15", "7").startsWith("2026-12-22"));
        assertTrue(t.dateCalculate("diff", "2026-12-15", "2026-12-20").contains("5"));
        assertTrue(t.dateCalculate("weekday", "2026-12-15", null).contains("星期二"));
        assertTrue(t.currentTime("UTC", null).contains("UTC"));
    }

    @Test
    void readTextFileGuardsTraversal(@TempDir Path tmp) throws Exception {
        Files.writeString(tmp.resolve("a.txt"), "内容OK");
        ReadTextFileTool tool = new ReadTextFileTool(tmp);
        assertEquals("内容OK", tool.readTextFile("a.txt"));
        assertThrows(IllegalArgumentException.class, () -> tool.readTextFile("../secret.txt"));
        assertThrows(IllegalArgumentException.class, () -> tool.readTextFile("missing.txt"));
    }
}