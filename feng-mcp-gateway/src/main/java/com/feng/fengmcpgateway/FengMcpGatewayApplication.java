package com.feng.fengmcpgateway;

import com.feng.fengmcpgateway.meta.MetaTools;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/**
 * 渐进式加载 MCP Server。
 * 对外（tools/list）只有 4 个元工具：listTools / getToolSchema / invokeTool / help。
 * 12 个真实工具藏在 ToolRegistry，AI 三跳按需加载。
 */
@SpringBootApplication
public class FengMcpGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(FengMcpGatewayApplication.class, args);
    }

    @Bean
    public ToolCallbackProvider metaToolProvider(MetaTools metaTools) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(metaTools)
                .build();
    }
}