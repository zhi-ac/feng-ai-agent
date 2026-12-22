package com.feng.fengmcpgateway.meta;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.feng.fengmcpgateway.guard.SchemaValidator;
import com.feng.fengmcpgateway.registry.ToolEntry;
import com.feng.fengmcpgateway.registry.ToolRegistry;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 对外暴露的全部 4 个元工具（Facade）。真实工具藏在 ToolRegistry 里，
 * AI 按 list_tools → get_tool_schema → invoke_tool 三跳按需加载。
 * <p>
 * 所有失败路径都返回结构化错误 + nextStep 指引（错误即引导），不抛裸异常；
 * help 不靠 AI 自觉：连续失败 2 次或目录无匹配时由服务端主动附带摘要。
 */
public class MetaTools {

    /** 连续失败达到该次数时，错误响应里附带 help 摘要 */
    static final int HELP_TRIGGER_FAILURES = 2;
    /** 执行异常摘要的最大长度 */
    private static final int ERROR_DETAIL_LIMIT = 500;

    private final ToolRegistry registry;
    private final SchemaValidator validator;

    /**
     * 会话级状态。MCP 无会话概念，网关以 MCP 连接（SSE 连接 / stdio 进程）为会话粒度。
     * 首版单进程内共享一个默认会话即可满足演示与兜底语义；多连接隔离留二期。
     */
    private final Map<String, SessionState> sessions = new ConcurrentHashMap<>();

    private record SessionState(Map<String, String> fetchedSchemaHashes,
                                Map<String, AtomicInteger> consecutiveFailures) {
        static SessionState create() {
            return new SessionState(new ConcurrentHashMap<>(), new ConcurrentHashMap<>());
        }
    }

    public MetaTools(ToolRegistry registry, SchemaValidator validator) {
        this.registry = registry;
        this.validator = validator;
    }

    // ---------- 1. 目录页 ----------

    @Tool(name = "list_tools", description = "List tools: name + one-line summary + category, no schemas. "
            + "Step 1 of 3, then get_tool_schema, then invoke_tool. Optional keyword/category filters.")
    public String listTools(
            @ToolParam(required = false, description = "keyword matching name or summary, case-insensitive") String keyword,
            @ToolParam(required = false, description = "category: text/math/time/file/image/dev/tech/autofix/ops") String category) {
        List<ToolEntry> found = registry.search(keyword, category);
        JSONObject result = new JSONObject();
        result.set("total", found.size());
        result.set("tools", found.stream().map(e -> new JSONObject()
                .set("name", e.name())
                .set("summary", e.summary())
                .set("category", e.category())).toList());
        if (found.isEmpty()) {
            result.set("hint", "没有匹配的工具。可去掉过滤条件重试，或调用 help 查看用法。");
            result.set("helpDigest", helpDigest());
        } else {
            result.set("nextStep", "选中工具后调用 get_tool_schema(name) 获取参数定义");
        }
        return result.toString();
    }

    // ---------- 2. 详情页 ----------

    @Tool(name = "get_tool_schema", description = "Get a tool's inputSchema, invoke example and schemaHash. "
            + "Step 2 of 3, before invoke_tool. Cache by schemaHash within the session.")
    public String getToolSchema(
            @ToolParam(description = "exact tool name from list_tools") String name) {
        return registry.find(name).map(e -> {
            session().fetchedSchemaHashes().put(e.name(), e.schemaHash());
            return new JSONObject()
                    .set("name", e.name())
                    .set("description", e.description())
                    .set("inputSchema", JSONUtil.parseObj(e.inputSchema()))
                    .set("outputHint", e.outputHint())
                    .set("schemaHash", e.schemaHash())
                    .set("invokeExample", new JSONObject()
                            .set("name", e.name())
                            .set("arguments", JSONUtil.parseObj(e.exampleArguments())))
                    .set("nextStep", "按 inputSchema 组装 arguments，调用 invoke_tool(name, arguments)")
                    .toString();
        }).orElseGet(() -> error("UNKNOWN_TOOL",
                "工具不存在: " + name,
                "list_tools",
                new JSONObject().set("candidates", registry.suggest(name))).toString());
    }

    // ---------- 3. 执行 ----------

    @Tool(name = "invoke_tool", description = "Invoke a tool with JSON arguments (step 3 of 3). "
            + "Arguments are schema-validated first; failures return a structured error with nextStep.")
    public String invokeTool(
            @ToolParam(description = "exact tool name from list_tools") String name,
            @ToolParam(description = "JSON object string matching inputSchema, e.g. {\"expression\":\"1+2\"}") String arguments) {
        SessionState s = session();

        // 闸 1：白名单
        ToolEntry entry = registry.find(name).orElse(null);
        if (entry == null) {
            return failure(s, name, error("UNKNOWN_TOOL",
                    "工具不在注册表内: " + name,
                    "list_tools",
                    new JSONObject().set("candidates", registry.suggest(name))));
        }

        // 闸 2：schema 校验
        List<String> violations = validator.validate(entry.inputSchema(), arguments);
        if (!violations.isEmpty()) {
            return failure(s, name, error("INVALID_ARGUMENTS",
                    "参数不符合 inputSchema",
                    "get_tool_schema",
                    new JSONObject().set("violations", violations).set("tool", name)));
        }

        // 闸 3：未取参直调——不拦截，只软引导
        boolean schemaFetched = entry.schemaHash().equals(s.fetchedSchemaHashes().get(name));

        // 闸 4：执行，异常不外抛
        try {
            String raw = entry.callback().call(arguments == null || arguments.isBlank() ? "{}" : arguments);
            s.consecutiveFailures().remove(name);
            JSONObject ok = new JSONObject()
                    .set("success", true)
                    .set("tool", name)
                    // Spring AI 把 String 返回转成 JSON（两头带引号），还原成原始文字，省 token 且可读
                    .set("result", unquote(raw));
            if (!schemaFetched) {
                ok.set("hint", "本次跳过了 get_tool_schema。建议先取 schema 再调用，可减少参数错误。");
            }
            return ok.toString();
        } catch (Exception e) {
            String detail = String.valueOf(e.getMessage());
            if (detail.length() > ERROR_DETAIL_LIMIT) {
                detail = detail.substring(0, ERROR_DETAIL_LIMIT) + "…(截断)";
            }
            return failure(s, name, error("TOOL_EXECUTION_ERROR",
                    "工具执行失败: " + detail,
                    "get_tool_schema",
                    new JSONObject().set("tool", name)));
        }
    }

    // ---------- 4. 说明书 ----------

    @Tool(name = "help", description = "Explain the 3-step flow and the 4 meta-tools. "
            + "Call only when lost or calls keep failing, not routinely.")
    public String help() {
        return new JSONObject()
                .set("flow", "list_tools(找工具) -> get_tool_schema(取参数) -> invoke_tool(执行)")
                .set("metaTools", List.of(
                        "list_tools(keyword?, category?): 工具目录，只有名称+一句话摘要，不含参数",
                        "get_tool_schema(name): 某工具的完整 inputSchema + 调用示例 + schemaHash",
                        "invoke_tool(name, arguments): 校验参数后执行真实工具，arguments 是 JSON 对象字符串",
                        "help(): 本说明，仅在迷路时调用"))
                .set("rules", List.of(
                        "同一会话内已取过 schema 且 hash 未变的工具可直接 invoke_tool",
                        "调用失败时按返回的 nextStep 指引行动，不要盲目重试",
                        "arguments 必须符合 inputSchema，缺参/类型错会在校验层被拦下"))
                .set("endToEndExample", "任务：算 1+2。第一步 list_tools(keyword=\"计算\") 找到 calculator；"
                        + "第二步 get_tool_schema(\"calculator\") 得知需要 expression；"
                        + "第三步 invoke_tool(\"calculator\", \"{\\\"expression\\\":\\\"1+2\\\"}\") 得到 3")
                .toString();
    }

    // ---------- 内部 ----------

    /**
     * 工具返回若是 JSON 字符串字面量（"..."），还原为原始文字；否则原样返回。
     * 注意不能用 JSONUtil.parse：hutool 对裸字符串会原样返回而非解引号，
     * 这里手动去引号并还原标准 JSON 转义。
     */
    static String unquote(String raw) {
        if (raw == null || raw.length() < 2 || !raw.startsWith("\"") || !raw.endsWith("\"")) {
            return raw;
        }
        String body = raw.substring(1, raw.length() - 1);
        StringBuilder sb = new StringBuilder(body.length());
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '\\' && i + 1 < body.length()) {
                char n = body.charAt(++i);
                switch (n) {
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    case '/' -> sb.append('/');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'u' -> {
                        if (i + 4 < body.length()) {
                            sb.append((char) Integer.parseInt(body.substring(i + 1, i + 5), 16));
                            i += 4;
                        } else {
                            sb.append('\\').append(n);
                        }
                    }
                    default -> sb.append('\\').append(n);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private SessionState session() {
        return sessions.computeIfAbsent("default", k -> SessionState.create());
    }

    /** 记一次失败；达到阈值时在错误响应里附带 help 摘要（服务端兜底，不赌 AI 自觉） */
    private String failure(SessionState s, String toolName, JSONObject error) {
        int count = s.consecutiveFailures()
                .computeIfAbsent(toolName == null ? "?" : toolName, k -> new AtomicInteger())
                .incrementAndGet();
        if (count >= HELP_TRIGGER_FAILURES) {
            error.set("helpDigest", helpDigest());
        }
        return error.toString();
    }

    private String helpDigest() {
        return "用法：list_tools 找工具 -> get_tool_schema 取参数 -> invoke_tool 执行；完整说明调 help()";
    }

    private JSONObject error(String code, String message, String nextStep, JSONObject extra) {
        JSONObject o = new JSONObject()
                .set("success", false)
                .set("code", code)
                .set("message", message)
                .set("nextStep", "调用 " + nextStep);
        extra.forEach(o::set);
        return o;
    }
}