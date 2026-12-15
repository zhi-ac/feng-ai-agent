package com.feng.fengmcpgateway.tools;

import cn.hutool.json.JSONUtil;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.Locale;

/**
 * 文本类工具：统计、转换。
 */
public class TextTools {

    @Tool(description = "Count characters, words, lines and Chinese-character ratio of a text")
    public String textStats(
            @ToolParam(description = "the text to analyze") String text) {
        String t = text == null ? "" : text;
        int chars = t.length();
        int charsNoSpace = (int) t.chars().filter(c -> !Character.isWhitespace(c)).count();
        int lines = t.isEmpty() ? 0 : t.split("\r\n|\r|\n", -1).length;
        // 词：连续的字母/数字段 + 每个汉字各算一个词
        int words = 0;
        boolean inWord = false;
        int chinese = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (isChinese(c)) {
                chinese++;
                words++;
                inWord = false;
            } else if (Character.isLetterOrDigit(c)) {
                if (!inWord) {
                    words++;
                    inWord = true;
                }
            } else {
                inWord = false;
            }
        }
        String ratio = charsNoSpace == 0 ? "0%"
                : String.format(Locale.ROOT, "%.1f%%", chinese * 100.0 / charsNoSpace);
        return "字符数 " + chars + "（不含空白 " + charsNoSpace + "），词数 " + words
                + "，行数 " + lines + "，中文占比 " + ratio;
    }

    @Tool(description = "Transform text: upper/lower case, trim whitespace, reverse, or substring")
    public String textTransform(
            @ToolParam(description = "the text to transform") String text,
            @ToolParam(description = "operation: upper | lower | trim | reverse | substring") String operation,
            @ToolParam(required = false, description = "for substring: start index (0-based, inclusive)") Integer start,
            @ToolParam(required = false, description = "for substring: end index (exclusive), default text length") Integer end) {
        String t = text == null ? "" : text;
        return switch (operation.trim().toLowerCase(Locale.ROOT)) {
            case "upper" -> t.toUpperCase(Locale.ROOT);
            case "lower" -> t.toLowerCase(Locale.ROOT);
            case "trim" -> t.replaceAll("\\s+", " ").trim();
            case "reverse" -> new StringBuilder(t).reverse().toString();
            case "substring" -> {
                int s = start == null ? 0 : start;
                int e = end == null ? t.length() : end;
                if (s < 0 || e > t.length() || s > e) {
                    throw new IllegalArgumentException("substring 越界: start=" + s + ", end=" + e + ", 文本长度=" + t.length());
                }
                yield t.substring(s, e);
            }
            default -> throw new IllegalArgumentException("operation 只支持 upper/lower/trim/reverse/substring，收到: " + operation);
        };
    }

    @Tool(description = "Format (pretty-print), minify or validate a JSON string; invalid JSON returns the parse error")
    public String jsonFormat(
            @ToolParam(description = "the JSON string to process") String json,
            @ToolParam(description = "operation: pretty | minify | validate") String operation) {
        String op = operation.trim().toLowerCase(Locale.ROOT);
        if ("validate".equals(op)) {
            boolean ok = JSONUtil.isTypeJSON(json);
            return ok ? "合法 JSON" : "非法 JSON：无法解析为 JSON 对象或数组";
        }
        Object parsed;
        try {
            parsed = JSONUtil.parse(json);
        } catch (Exception e) {
            throw new IllegalArgumentException("JSON 解析失败: " + e.getMessage());
        }
        return switch (op) {
            case "pretty" -> JSONUtil.toJsonPrettyStr(parsed);
            case "minify" -> JSONUtil.toJsonStr(parsed);
            default -> throw new IllegalArgumentException("operation 只支持 pretty/minify/validate，收到: " + operation);
        };
    }

    private static boolean isChinese(char c) {
        return c >= 0x4E00 && c <= 0x9FFF;
    }
}