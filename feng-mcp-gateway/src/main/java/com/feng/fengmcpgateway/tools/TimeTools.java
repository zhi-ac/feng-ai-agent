package com.feng.fengmcpgateway.tools;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/**
 * 时间类工具：当前时间、日期计算。零依赖。
 */
public class TimeTools {

    @Tool(description = "Get current date and time, optionally in a specific IANA timezone and pattern")
    public String currentTime(
            @ToolParam(required = false, description = "IANA timezone id, e.g. Asia/Shanghai, UTC. Default Asia/Shanghai") String timezone,
            @ToolParam(required = false, description = "java.time pattern, e.g. yyyy-MM-dd HH:mm:ss. Default yyyy-MM-dd HH:mm:ss") String pattern) {
        ZoneId zone = ZoneId.of(timezone == null || timezone.isBlank() ? "Asia/Shanghai" : timezone.trim());
        String p = pattern == null || pattern.isBlank() ? "yyyy-MM-dd HH:mm:ss" : pattern.trim();
        ZonedDateTime now = ZonedDateTime.now(zone);
        return now.format(DateTimeFormatter.ofPattern(p)) + " (" + zone.getId() + ")";
    }

    @Tool(description = "Date arithmetic: add/subtract days from a date, diff two dates, or get weekday of a date")
    public String dateCalculate(
            @ToolParam(description = "operation: add | diff | weekday") String operation,
            @ToolParam(description = "base date in yyyy-MM-dd") String date,
            @ToolParam(required = false, description = "for add: signed integer days, e.g. 7 or -3; for diff: the second date yyyy-MM-dd") String value) {
        LocalDate base = LocalDate.parse(date.trim());
        return switch (operation.trim().toLowerCase(Locale.ROOT)) {
            case "add" -> {
                long days = Long.parseLong(value.trim());
                LocalDate result = base.plusDays(days);
                yield result + " " + weekdayCn(result.getDayOfWeek());
            }
            case "diff" -> {
                LocalDate other = LocalDate.parse(value.trim());
                long days = ChronoUnit.DAYS.between(base, other);
                yield "相差 " + days + " 天（" + other + " 减 " + base + "）";
            }
            case "weekday" -> weekdayCn(base.getDayOfWeek());
            default -> throw new IllegalArgumentException("operation 只支持 add / diff / weekday，收到: " + operation);
        };
    }

    private static String weekdayCn(DayOfWeek d) {
        return d.getDisplayName(TextStyle.FULL, Locale.CHINA);
    }
}