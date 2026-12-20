package com.feng.fengaiagent.manus;

import com.feng.fengaiagent.shared.AppPaths;
import com.feng.fengaiagent.manus.tool.FileOperationTool;
import com.feng.fengaiagent.manus.tool.ManusToolCallbacks;
import com.feng.fengaiagent.manus.tool.PDFGenerationTool;
import com.feng.fengaiagent.manus.tool.ResourceDownloadTool;
import com.feng.fengaiagent.manus.tool.TerminalOperationTool;
import com.feng.fengaiagent.manus.tool.TerminateTool;
import com.feng.fengaiagent.manus.tool.ToolResultFormatter;
import com.feng.fengaiagent.manus.tool.ToolResultPresenter;
import com.feng.fengaiagent.manus.tool.WebScrapingTool;
import com.feng.fengaiagent.manus.tool.WebSearchTool;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * 超级智能体模块的装配：在这里创建模块里用到的工具和工具结果格式化器。
 * <p>
 * 新增一个工具：写一个实现 {@link ToolResultPresenter} 的工具类，在下面加一个 @Bean 方法，
 * 再把它加进 allTools。工具名由 Spring AI 从 @Tool 注解里读出，不需要在别处再写一遍。
 */
@Configuration
public class ManusConfig {

    /**
     * 工具沙箱开关：local 默认关（保持开发体验，终端工具可用），prod 默认开。
     * 开启时终端工具不注册，文件/下载/PDF 按用户分目录并做路径与 URL 校验。
     */
    @Bean
    public FileOperationTool fileOperationTool(AppPaths appPaths,
                                               @Value("${manus.sandbox.enabled:false}") boolean sandbox) {
        return new FileOperationTool(appPaths.tmpDir(), sandbox);
    }

    @Bean
    public WebSearchTool webSearchTool(@Value("${search-api.api-key}") String searchApiKey) {
        return new WebSearchTool(searchApiKey);
    }

    @Bean
    public WebScrapingTool webScrapingTool() {
        return new WebScrapingTool();
    }

    @Bean
    public ResourceDownloadTool resourceDownloadTool(AppPaths appPaths,
                                                     @Value("${manus.sandbox.enabled:false}") boolean sandbox) {
        return new ResourceDownloadTool(appPaths.tmpDir(), sandbox);
    }

    /**
     * 终端工具只在沙箱关闭时注册（local 开发演示用）。
     * 公网环境任意命令执行没有可靠的黑名单防线，开启沙箱直接不给这个工具。
     */
    @Bean
    @ConditionalOnProperty(name = "manus.sandbox.enabled", havingValue = "false", matchIfMissing = true)
    public TerminalOperationTool terminalOperationTool() {
        return new TerminalOperationTool();
    }

    @Bean
    public PDFGenerationTool pdfGenerationTool(AppPaths appPaths,
                                               @Value("${manus.sandbox.enabled:false}") boolean sandbox) {
        return new PDFGenerationTool(appPaths.tmpDir(), sandbox);
    }

    @Bean
    public TerminateTool terminateTool() {
        return new TerminateTool();
    }

    /**
     * 超级智能体可以调用的全部工具。终端工具用 ObjectProvider 取：
     * 沙箱开启时它不注册，这里自然缺席，其余工具不受影响。
     */
    @Bean
    public ToolCallback[] allTools(FileOperationTool fileOperationTool,
                                   WebSearchTool webSearchTool,
                                   WebScrapingTool webScrapingTool,
                                   ResourceDownloadTool resourceDownloadTool,
                                   ObjectProvider<TerminalOperationTool> terminalOperationTool,
                                   PDFGenerationTool pdfGenerationTool,
                                   TerminateTool terminateTool) {
        List<Object> tools = new java.util.ArrayList<>(List.of(
                fileOperationTool,
                webSearchTool,
                webScrapingTool,
                resourceDownloadTool,
                pdfGenerationTool,
                terminateTool));
        terminalOperationTool.ifAvailable(tools::add);
        // 统一出口：剔除 schema 里的 ToolContext 参数（M6 会把它当必填参数暴露给模型）
        return ManusToolCallbacks.from(tools.toArray());
    }

    /**
     * 工具结果格式化器：按工具名把结果分给对应的工具解释
     */
    @Bean
    public ToolResultFormatter toolResultFormatter(List<ToolResultPresenter> tools) {
        return new ToolResultFormatter(tools);
    }
}
