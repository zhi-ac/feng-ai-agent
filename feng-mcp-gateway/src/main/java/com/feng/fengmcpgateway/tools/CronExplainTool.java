package com.feng.fengmcpgateway.tools;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

/**
 * cron 表达式翻译成中文。支持标准 5 位（分 时 日 月 周）和 6 位（秒 分 时 日 月 周）。
 * 逐字段解释，不做完整语义合成——诚实标注这是字段级说明。
 */
public class CronExplainTool {

    @Tool(description = "Explain a standard cron expression (5 fields: min hour dom month dow; or 6 fields with leading seconds) in Chinese, field by field")
    public String cronExplain(
            @ToolParam(description = "cron expression, e.g. 0 9 * * 1-5") String expression) {
        String[] parts = expression.trim().split("\\s+");
        String[] names;
        if (parts.length == 5) {
            names = new String[]{"分钟", "小时", "日", "月份", "星期"};
        } else if (parts.length == 6) {
            names = new String[]{"秒", "分钟", "小时", "日", "月份", "星期"};
        } else {
            throw new IllegalArgumentException("只支持 5 位或 6 位 cron，收到 " + parts.length + " 段: " + expression);
        }
        StringBuilder sb = new StringBuilder("cron「" + expression.trim() + "」字段级说明：");
        for (int i = 0; i < names.length; i++) {
            sb.append("\n").append(names[i]).append(": ")
                    .append(explainField(parts[i], i == names.length - 1));
        }
        return sb.toString();
    }

    private static String explainField(String field, boolean isDow) {
        if ("*".equals(field)) {
            return "每个值都匹配（不限制）";
        }
        if ("?".equals(field)) {
            return "不指定（与 * 等效，用于日/星期互斥占位）";
        }
        StringBuilder sb = new StringBuilder();
        for (String seg : field.split(",")) {
            if (sb.length() > 0) {
                sb.append("、");
            }
            if (seg.contains("/")) {
                String[] sp = seg.split("/", 2);
                sb.append("从 ").append(sp[0].equals("*") ? "起点" : sp[0]).append(" 开始每 ").append(sp[1]).append(" 个单位");
            } else if (seg.contains("-")) {
                String[] rg = seg.split("-", 2);
                sb.append(isDow ? weekday(rg[0]) + "到" + weekday(rg[1]) : rg[0] + " 到 " + rg[1]);
            } else {
                sb.append(isDow ? weekday(seg) : seg);
            }
        }
        return sb.toString();
    }

    private static String weekday(String v) {
        return switch (v) {
            case "0", "7" -> "周日";
            case "1" -> "周一";
            case "2" -> "周二";
            case "3" -> "周三";
            case "4" -> "周四";
            case "5" -> "周五";
            case "6" -> "周六";
            default -> v;
        };
    }
}