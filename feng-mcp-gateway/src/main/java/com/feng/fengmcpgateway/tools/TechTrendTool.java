package com.feng.fengmcpgateway.tools;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONObject;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * 主工程"每日技术动向"的只读桥接（docs/mcp-gateway/techtrend-tool-design.md）。
 * 三个工具全部只读主应用缓存，不触发生成、不产生模型费用；
 * 上游 GET 本就匿名放行，204/404 转成结构化提示走元工具的"错误即引导"链路。
 * <p>
 * HTTP 层经 {@link HttpGet} 注入，离线单测用桩替换，不依赖真实主应用。
 */
public class TechTrendTool {

    /** 上游读缓存是本地文件 IO，正常毫秒级；10s 足够覆盖冷启动 */
    private static final int TIMEOUT_MS = 10_000;

    /** GET 抽象：返回状态码 + body，便于单测注入桩 */
    @FunctionalInterface
    public interface HttpGet {
        Reply get(String url);
    }

    public record Reply(int status, String body) {
    }

    private final String baseUrl;
    private final HttpGet httpGet;

    public TechTrendTool(String baseUrl) {
        this(baseUrl, defaultHttpGet());
    }

    public TechTrendTool(String baseUrl, HttpGet httpGet) {
        // 容忍配置尾部带 /，统一去掉，拼接时不出现双斜杠
        this.baseUrl = StrUtil.removeSuffix(StrUtil.trimToEmpty(baseUrl), "/");
        this.httpGet = httpGet;
    }

    private static HttpGet defaultHttpGet() {
        return url -> {
            try (HttpResponse resp = HttpRequest.get(url).timeout(TIMEOUT_MS).execute()) {
                return new Reply(resp.getStatus(), resp.body());
            }
        };
    }

    @Tool(description = "Get today's AI tech trend digest (last 24h, one-line highlight + source link per item). "
            + "Read-only cache; if not generated yet, returns a hint instead of triggering generation.")
    public String techDigestToday() {
        return fetch("/ai/tech-trend/today",
                "今日简报尚未生成。请打开平台的技术动向页面触发生成后再来查询。");
    }

    @Tool(description = "Get the tech trend digest of an archived date (yyyy-MM-dd). "
            + "Read-only; returns a hint if that date has no archive.")
    public String techDigestByDate(
            @ToolParam(description = "archive date, format yyyy-MM-dd, e.g. 2026-12-19") String date) {
        LocalDate parsed;
        try {
            parsed = LocalDate.parse(StrUtil.trimToEmpty(date));
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("日期格式非法: " + date + "，须为 yyyy-MM-dd，如 2026-12-19");
        }
        return fetch("/ai/tech-trend/archive/" + parsed,
                "该日无归档简报: " + parsed + "。可先调 techDigestToday 看今天，或换个日期。");
    }

    @Tool(description = "Get this week's AI tech trend weekly summary (aggregated from daily digests). "
            + "Read-only cache; returns a hint when data is insufficient or not generated yet.")
    public String techDigestWeekly() {
        return fetch("/ai/tech-trend/weekly",
                "本周综述尚未生成或日报天数不足。请在平台技术动向页面查看/触发生成。");
    }

    @Tool(description = "Get the tech trend module's topic configuration: currently effective topics "
            + "plus recommended presets. Read-only; does not modify anything.")
    public String techTrendTopics() {
        return fetch("/ai/tech-trend/topics", null);
    }

    /** 统一请求与边界语义：200 返回 body；204/404 返回结构化提示；其余状态抛异常走闸④ */
    private String fetch(String path, String absentHint) {
        if (baseUrl.isEmpty()) {
            throw new IllegalStateException("未配置主应用地址：gateway.techtrend-base-url");
        }
        Reply reply;
        try {
            reply = httpGet.get(baseUrl + path);
        } catch (Exception e) {
            throw new IllegalStateException("主应用不可达（" + baseUrl + "）: " + e.getMessage(), e);
        }
        return switch (reply.status()) {
            case 200 -> reply.body();
            case 204, 404 -> hint(absentHint == null ? "上游无内容（" + path + "）" : absentHint);
            default -> throw new IllegalStateException(
                    "主应用返回异常状态 " + reply.status() + "（" + path + "）");
        };
    }

    private String hint(String message) {
        return new JSONObject().set("available", false).set("message", message).toString();
    }
}