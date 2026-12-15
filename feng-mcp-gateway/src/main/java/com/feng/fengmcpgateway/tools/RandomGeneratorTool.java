package com.feng.fengmcpgateway.tools;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.UUID;

/**
 * 随机生成：整数 / 字符串 / UUID / 掷骰子。
 */
public class RandomGeneratorTool {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ALPHANUM = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";

    @Tool(description = "Generate random values: integer in range, random alphanumeric string, UUID, or dice rolls")
    public String randomGenerator(
            @ToolParam(description = "type: int | string | uuid | dice") String type,
            @ToolParam(required = false, description = "for int: inclusive lower bound, default 0; for dice: number of dice, default 1") Integer min,
            @ToolParam(required = false, description = "for int: inclusive upper bound, default 100") Integer max,
            @ToolParam(required = false, description = "for string: length, default 16, max 256") Integer length) {
        return switch (type.trim().toLowerCase(Locale.ROOT)) {
            case "int" -> {
                int lo = min == null ? 0 : min;
                int hi = max == null ? 100 : max;
                if (lo > hi) {
                    throw new IllegalArgumentException("min 不能大于 max: " + lo + " > " + hi);
                }
                yield String.valueOf(lo + RANDOM.nextInt(hi - lo + 1));
            }
            case "string" -> {
                int len = length == null ? 16 : length;
                if (len < 1 || len > 256) {
                    throw new IllegalArgumentException("length 需在 1~256，收到: " + len);
                }
                StringBuilder sb = new StringBuilder(len);
                for (int i = 0; i < len; i++) {
                    sb.append(ALPHANUM.charAt(RANDOM.nextInt(ALPHANUM.length())));
                }
                yield sb.toString();
            }
            case "uuid" -> UUID.randomUUID().toString();
            case "dice" -> {
                int n = min == null ? 1 : min;
                if (n < 1 || n > 100) {
                    throw new IllegalArgumentException("骰子数量需在 1~100，收到: " + n);
                }
                int sum = 0;
                StringBuilder rolls = new StringBuilder();
                for (int i = 0; i < n; i++) {
                    int r = 1 + RANDOM.nextInt(6);
                    sum += r;
                    if (i > 0) {
                        rolls.append(", ");
                    }
                    rolls.append(r);
                }
                yield "掷出 [" + rolls + "]，合计 " + sum;
            }
            default -> throw new IllegalArgumentException("type 只支持 int / string / uuid / dice，收到: " + type);
        };
    }
}