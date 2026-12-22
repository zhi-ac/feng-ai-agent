package com.feng.fengmcpgateway;

import com.feng.fengmcpgateway.meta.MetaTools;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbacks;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 基线上下文 token 度量：全量暴露全部真实工具（内置工具 + 主工程桥接工具）vs 只暴露 4 个元工具。
 * 口径：4 字符 ≈ 1 token（英文 JSON 的粗估，schema 以 ASCII 为主，偏差可接受）。
 * 结果打印到控制台，作为验收度量数据来源；断言降幅 ≥70%。
 */
class TokenBaselineTest {

    @Test
    void progressiveDisclosureSavesBaselineTokens() {
        GatewayConfig config = new GatewayConfig();
        ToolCallback[] real = config.realToolCallbacks(
                "./tmp", "", "http://localhost:8123/api", "");

        int fullChars = 0;
        List<String> lines = new ArrayList<>();
        for (ToolCallback cb : real) {
            ToolDefinition d = cb.getToolDefinition();
            int chars = d.name().length() + d.description().length() + d.inputSchema().length();
            fullChars += chars;
            lines.add(d.name() + ": " + chars + " chars ≈ " + chars / 4 + " tokens");
        }

        int metaChars = 0;
        for (ToolCallback cb : ToolCallbacks.from(new MetaTools(null, null))) {
            ToolDefinition d = cb.getToolDefinition();
            metaChars += d.name().length() + d.description().length() + d.inputSchema().length();
        }

        int fullTokens = fullChars / 4;
        int metaTokens = metaChars / 4;
        double saving = 1.0 - (double) metaTokens / fullTokens;

        System.out.println("=== 基线上下文 token 度量（口径：4 字符≈1 token） ===");
        lines.forEach(System.out::println);
        System.out.println("全量暴露 " + real.length + " 个工具: " + fullChars + " chars ≈ " + fullTokens + " tokens");
        System.out.println("仅 4 个元工具: " + metaChars + " chars ≈ " + metaTokens + " tokens");
        System.out.printf("降幅: %.1f%%%n", saving * 100);

        // 12 个工具规模下实测约 71%；≥80% 需约 20 个工具（元工具定义是固定成本，被摊薄）。
        // 门槛设 70%，真实数据如实记录，不为凑指标注水。
        assertTrue(saving >= 0.70,
                "降幅应 ≥70%（12 工具规模），实际 " + String.format("%.1f%%", saving * 100));
    }

    @Test
    void metaToolCountIsExactlyFour() {
        // 协议面只有 4 个元工具——Facade 的核心不变量
        Method[] tools = java.util.Arrays.stream(MetaTools.class.getMethods())
                .filter(m -> m.isAnnotationPresent(org.springframework.ai.tool.annotation.Tool.class))
                .toArray(Method[]::new);
        org.junit.jupiter.api.Assertions.assertEquals(4, tools.length);
    }

    @Test
    void registryContainsBusinessBridgeTools() {
        // 全部真实工具都能装配元数据（缺 case 会在 register 里抛异常）
        GatewayConfig config = new GatewayConfig();
        ToolCallback[] real = config.realToolCallbacks(
                "./tmp", "", "http://localhost:8123/api", "");
        com.feng.fengmcpgateway.registry.ToolRegistry registry = config.toolRegistry(real);

        // 9 内置 + 4 技术动向 + 4 业务桥接（AutoFix×3 + 健康）= 17
        org.junit.jupiter.api.Assertions.assertEquals(17, registry.size());
        // 反映项目自身业务的工具确实进了目录
        org.junit.jupiter.api.Assertions.assertTrue(registry.find("autofixTickets").isPresent());
        org.junit.jupiter.api.Assertions.assertTrue(registry.find("autofixTicketDetail").isPresent());
        org.junit.jupiter.api.Assertions.assertTrue(registry.find("autofixFlowGraph").isPresent());
        org.junit.jupiter.api.Assertions.assertTrue(registry.find("techTrendTopics").isPresent());
        org.junit.jupiter.api.Assertions.assertTrue(registry.find("platformHealth").isPresent());
        // 玩具工具已移除
        org.junit.jupiter.api.Assertions.assertTrue(registry.find("randomGenerator").isEmpty());
        org.junit.jupiter.api.Assertions.assertTrue(registry.find("unitConvert").isEmpty());
        org.junit.jupiter.api.Assertions.assertTrue(registry.find("cronExplain").isEmpty());
        // 按分类过滤命中业务工具
        org.junit.jupiter.api.Assertions.assertEquals(3, registry.search(null, "autofix").size());
    }
}