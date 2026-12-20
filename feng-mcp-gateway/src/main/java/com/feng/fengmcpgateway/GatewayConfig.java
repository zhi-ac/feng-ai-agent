package com.feng.fengmcpgateway;

import com.feng.fengmcpgateway.guard.SchemaValidator;
import com.feng.fengmcpgateway.meta.MetaTools;
import com.feng.fengmcpgateway.registry.ToolRegistry;
import com.feng.fengmcpgateway.tools.CalculatorTool;
import com.feng.fengmcpgateway.tools.CronExplainTool;
import com.feng.fengmcpgateway.tools.HashEncodeTool;
import com.feng.fengmcpgateway.tools.ImageSearchTool;
import com.feng.fengmcpgateway.tools.RandomGeneratorTool;
import com.feng.fengmcpgateway.tools.ReadTextFileTool;
import com.feng.fengmcpgateway.tools.TechTrendTool;
import com.feng.fengmcpgateway.tools.TextTools;
import com.feng.fengmcpgateway.tools.TimeTools;
import com.feng.fengmcpgateway.tools.UnitConvertTool;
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
 * mathematical operations, unit conversions, text processing, and more.
 *
 * @param tmpDir The temporary directory path, used by file reading tools
 * @param pexelsApiKey The API key for Pexels image search, can be empty if not configured
 * @return An array of ToolCallback instances providing various tools and utilities
 */
    @Bean
    public ToolCallback[] realToolCallbacks(@Value("${gateway.tmp-dir}") String tmpDir,
                                            @Value("${gateway.pexels-api-key:}") String pexelsApiKey,
                                            @Value("${gateway.techtrend-base-url:}") String techtrendBaseUrl) {
        return ToolCallbacks.from(
                new TimeTools(),                    // Provides time-related utilities
                new CalculatorTool(),                // Provides mathematical calculation functions
                new UnitConvertTool(),               // Provides unit conversion utilities
                new RandomGeneratorTool(),           // Provides random number generation
                new TextTools(),                    // Provides text processing utilities
                new HashEncodeTool(),               // Provides encoding and hashing functions
                new CronExplainTool(),              // Provides cron expression explanation
                new ReadTextFileTool(Path.of(tmpDir)), // Provides text file reading functionality using the temp directory
                new ImageSearchTool(pexelsApiKey),  // Provides image search functionality using Pexels API
                new TechTrendTool(techtrendBaseUrl) // 主工程技术动向只读桥接（今日/归档/周报）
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
            case "unitConvert" -> registry.register(cb, "单位换算：长度/重量/温度/数据大小", "math",
                    "换算等式，如 1 km = 0.621371 mile", "{\"value\":1,\"fromUnit\":\"km\",\"toUnit\":\"mile\"}");
            case "randomGenerator" -> registry.register(cb, "生成随机整数、随机字符串、UUID 或掷骰子", "math",
                    "随机值字符串", "{\"type\":\"int\",\"min\":1,\"max\":10}");
            case "textStats" -> registry.register(cb, "统计文本字符数、词数、行数、中文占比", "text",
                    "统计结果中文摘要", "{\"text\":\"你好 world\"}");
            case "textTransform" -> registry.register(cb, "文本转换：大小写/去空白/反转/截取", "text",
                    "转换后的文本", "{\"text\":\"Hello World\",\"operation\":\"upper\"}");
            case "jsonFormat" -> registry.register(cb, "JSON 格式化、压缩或校验", "text",
                    "处理后的 JSON 或校验结论", "{\"json\":\"{\\\"a\\\":1}\",\"operation\":\"pretty\"}");
            case "hashAndEncode" -> registry.register(cb, "MD5/SHA-256 摘要与 Base64 编解码", "dev",
                    "十六进制摘要或 Base64 字符串", "{\"text\":\"hello\",\"operation\":\"sha256\"}");
            case "cronExplain" -> registry.register(cb, "cron 表达式逐字段翻译成中文", "dev",
                    "字段级中文说明", "{\"expression\":\"0 9 * * 1-5\"}");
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