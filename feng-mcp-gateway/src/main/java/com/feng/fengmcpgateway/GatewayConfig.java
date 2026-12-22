package com.feng.fengmcpgateway;

import com.feng.fengmcpgateway.guard.SchemaValidator;
import com.feng.fengmcpgateway.meta.MetaTools;
import com.feng.fengmcpgateway.registry.ToolRegistry;
import com.feng.fengmcpgateway.tools.AppBridgeTool;
import com.feng.fengmcpgateway.tools.CalculatorTool;
import com.feng.fengmcpgateway.tools.HashEncodeTool;
import com.feng.fengmcpgateway.tools.ImageSearchTool;
import com.feng.fengmcpgateway.tools.ReadTextFileTool;
import com.feng.fengmcpgateway.tools.TechTrendTool;
import com.feng.fengmcpgateway.tools.TextTools;
import com.feng.fengmcpgateway.tools.TimeTools;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbacks;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

/**
 * 网关装配：真实工具进 ToolRegistry（对外不可见），只有 MetaTools 的 4 个元工具
 * 通过 ToolCallbackProvider 暴露给 MCP 客户端。
 * <p>
 * 新增真实工具：写工具类 -> realToolCallbacks 加一项 -> registerAll 加一行注册元数据。
 * 元工具永远不进注册表。
 */
@Configuration
public class GatewayConfig {

/**
 * Creates and returns an array of ToolCallback instances.
 * These callbacks provide various functionalities like time calculations,
 * mathematical operations, text processing, and read-only bridges to the
 * main platform (tech trend digests, AutoFix tickets, health check).
 *
 * @param tmpDir The temporary directory path, used by file reading tools
 * @param pexelsApiKey The API key for Pexels image search, can be empty if not configured
 * @param techtrendBaseUrl The main app base url for tech trend bridge tools
 * @param appBaseUrl The main app base url for AutoFix/health bridge tools,
 *                   falls back to techtrendBaseUrl when not configured
 * @return An array of ToolCallback instances providing various tools and utilities
 */
    @Bean
    public ToolCallback[] realToolCallbacks(@Value("${gateway.tmp-dir}") String tmpDir,
                                            @Value("${gateway.pexels-api-key:}") String pexelsApiKey,
                                            @Value("${gateway.techtrend-base-url:}") String techtrendBaseUrl,
                                            @Value("${gateway.app-base-url:}") String appBaseUrl) {
        // 业务桥接与技术动向默认同一个主应用；app-base-url 未配置时回退，配了才生效
        String effectiveAppBaseUrl = appBaseUrl == null || appBaseUrl.isBlank() ? techtrendBaseUrl : appBaseUrl;
        return ToolCallbacks.from(
                new TimeTools(),                    // Provides time-related utilities
                new CalculatorTool(),                // Provides mathematical calculation functions
                new TextTools(),                    // Provides text processing utilities
                new HashEncodeTool(),               // Provides encoding and hashing functions
                new ReadTextFileTool(Path.of(tmpDir)), // Provides text file reading functionality using the temp directory
                new ImageSearchTool(pexelsApiKey),  // Provides image search functionality using Pexels API
                new TechTrendTool(techtrendBaseUrl), // 主工程技术动向只读桥接（今日/归档/周报/主题）
                new AppBridgeTool(effectiveAppBaseUrl) // 主工程业务只读桥接（AutoFix 工单/流程图、平台健康）
        );
    }

    @Bean
    public ToolRegistry toolRegistry(ToolCallback[] realToolCallbacks) {
        ToolRegistry registry = new ToolRegistry();
        for (ToolCallback cb : realToolCallbacks) {
            register(registry, cb);
        }
        return registry;
    }

    /** 每个工具的目录摘要（≤50 token）、分类、输出说明、调用示例 */
    private void register(ToolRegistry registry, ToolCallback cb) {
        String name = cb.getToolDefinition().name();
        switch (name) {
            case "currentTime" -> registry.register(cb, "获取当前日期时间，可指定时区和格式", "time",
                    "格式化后的时间字符串，附带时区", "{}");
            case "dateCalculate" -> registry.register(cb, "日期加减天数、两日期差、求星期几", "time",
                    "计算结果日期或天数差或星期", "{\"operation\":\"add\",\"date\":\"2026-12-15\",\"value\":\"7\"}");
            case "calculator" -> registry.register(cb, "数学表达式求值，支持四则、幂、括号", "math",
                    "数值结果字符串", "{\"expression\":\"(1+2)*3^2\"}");
            case "textStats" -> registry.register(cb, "统计文本字符数、词数、行数、中文占比", "text",
                    "统计结果中文摘要", "{\"text\":\"你好 world\"}");
            case "textTransform" -> registry.register(cb, "文本转换：大小写/去空白/反转/截取", "text",
                    "转换后的文本", "{\"text\":\"Hello World\",\"operation\":\"upper\"}");
            case "jsonFormat" -> registry.register(cb, "JSON 格式化、压缩或校验", "text",
                    "处理后的 JSON 或校验结论", "{\"json\":\"{\\\"a\\\":1}\",\"operation\":\"pretty\"}");
            case "hashAndEncode" -> registry.register(cb, "MD5/SHA-256 摘要与 Base64 编解码", "dev",
                    "十六进制摘要或 Base64 字符串", "{\"text\":\"hello\",\"operation\":\"sha256\"}");
            case "readTextFile" -> registry.register(cb, "读取 tmp 目录下的 UTF-8 文本文件", "file",
                    "文件内容，超 2 万字截断", "{\"path\":\"notes/a.txt\"}");
            case "searchImage" -> registry.register(cb, "Pexels 关键词搜图，返回图片 URL 列表", "image",
                    "逗号分隔的图片 URL", "{\"query\":\"cat\"}");
            case "techDigestToday" -> registry.register(cb, "今日 AI 技术动向简报（近24h，每条一句重点+原文链接）", "tech",
                    "简报 JSON；未生成时返回 available=false 提示", "{}");
            case "techDigestByDate" -> registry.register(cb, "按日期查技术动向归档简报（yyyy-MM-dd）", "tech",
                    "该日简报 JSON；无归档时返回 available=false 提示", "{\"date\":\"2026-12-19\"}");
            case "techDigestWeekly" -> registry.register(cb, "本周 AI 技术动向综述（日报分层聚合）", "tech",
                    "周报 JSON；数据不足/未生成时返回 available=false 提示", "{}");
            case "techTrendTopics" -> registry.register(cb, "技术动向的主题配置（生效主题+推荐主题）", "tech",
                    "主题配置 JSON", "{}");
            case "autofixTickets" -> registry.register(cb, "AutoFix 排障工单列表（单号/标题/状态/阶段/根因）", "autofix",
                    "工单数组 JSON", "{}");
            case "autofixTicketDetail" -> registry.register(cb, "按单号查一张 AutoFix 工单详情（根因/依据/历史）", "autofix",
                    "工单 JSON；不存在时返回 available=false 提示", "{\"ticketId\":\"BUG-001\"}");
            case "autofixFlowGraph" -> registry.register(cb, "AutoFix 智能体工作流程图（LangGraph4j 状态图 Mermaid 源码）", "autofix",
                    "Mermaid 文本", "{}");
            case "platformHealth" -> registry.register(cb, "探测主平台是否在线，返回状态与延迟", "ops",
                    "up/latencyMs JSON；不可达时报错", "{}");
            default -> throw new IllegalStateException("工具缺少注册元数据（摘要/分类/示例）: " + name);
        }
    }

    @Bean
    public SchemaValidator schemaValidator() {
        return new SchemaValidator();
    }

    @Bean
    public MetaTools metaTools(ToolRegistry registry, SchemaValidator validator) {
        return new MetaTools(registry, validator);
    }
}