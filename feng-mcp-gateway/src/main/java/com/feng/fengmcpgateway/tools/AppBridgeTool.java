package com.feng.fengmcpgateway.tools;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONObject;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.regex.Pattern;

/**
 * 主工程业务能力的只读桥接（docs/mcp-gateway/platform-tools-design.md）。
 * 与技术动向三工具同一模式：只 GET 主应用匿名放行的只读接口，不触发模型调用、不扣配额；
 * 404/204 转结构化提示走元工具的"错误即引导"链路。
 * <p>
 * 覆盖两个业务域：AutoFix 排障工单（列表/详情/流程图）与平台健康检查。
 * HTTP 层经 {@link HttpGet} 注入，离线单测用桩替换，不依赖真实主应用。
 */
public class AppBridgeTool {

    /** 上游读接口是内存/文件查询，正常毫秒级；10s 足够覆盖冷启动 */
    private static final int TIMEOUT_MS = 10_000;

    /** 工单号白名单：只允许字母数字下划线中划线，挡掉路径拼接注入（如 ../、%2F） */
    private static final Pattern TICKET_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    /** GET 抽象：返回状态码 + body，便于单测注入桩 */
    @FunctionalInterface
    public interface HttpGet {
        Reply get(String url);
    }

    public record Reply(int status, String body) {
    }

    private final String baseUrl;
    private final HttpGet httpGet;

    public AppBridgeTool(String baseUrl) {
        this(baseUrl, defaultHttpGet());
    }

    public AppBridgeTool(String baseUrl, HttpGet httpGet) {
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

    @Tool(description = "List AutoFix bug-fix tickets of the platform (id, title, status, stage, root cause). "
            + "Read-only view of the automated bug-fixing module's work queue.")
    public String autofixTickets() {
        return fetch("/ai/autofix/tickets", null);
    }

    @Tool(description = "Get one AutoFix ticket by id (e.g. BUG-001): description, root cause, evidence, "
            + "stage history and review state. Read-only; returns a hint if the ticket does not exist.")
    public String autofixTicketDetail(
            @ToolParam(description = "ticket id, e.g. BUG-001") String ticketId) {
        String id = StrUtil.trimToEmpty(ticketId);
        if (!TICKET_ID.matcher(id).matches()) {
            throw new IllegalArgumentException("工单号非法: " + ticketId + "，只允许字母/数字/下划线/中划线，如 BUG-001");
        }
        return fetch("/ai/autofix/tickets/" + id,
                "工单不存在: " + id + "。可先调 autofixTickets 查看全部工单号。");
    }

    @Tool(description = "Get the AutoFix agent's workflow graph as Mermaid source (LangGraph4j state graph). "
            + "Read-only; can be rendered by any Mermaid viewer.")
    public String autofixFlowGraph() {
        return fetch("/ai/autofix/graph", null);
    }

    @Tool(description = "Check whether the main platform (feng-ai-agent) is up. Returns status and latency.")
    public String platformHealth() {
        long start = System.currentTimeMillis();
        String body = fetch("/health", null);
        long cost = System.currentTimeMillis() - start;
        return new JSONObject()
                .set("up", true)
                .set("response", body)
                .set("latencyMs", cost)
                .toString();
    }

    /** 统一请求与边界语义：200 返回 body；204/404 返回结构化提示；其余状态抛异常走闸④ */
    private String fetch(String path, String absentHint) {
        if (baseUrl.isEmpty()) {
            throw new IllegalStateException("未配置主应用地址：gateway.app-base-url");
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
