package com.feng.fengaiagent.manus;

import com.feng.fengaiagent.constant.FileConstant;
import com.feng.fengaiagent.manus.tool.FileOperationTool;
import com.feng.fengaiagent.manus.tool.PDFGenerationTool;
import com.feng.fengaiagent.manus.tool.ResourceDownloadTool;
import com.feng.fengaiagent.manus.tool.TerminalOperationTool;
import com.feng.fengaiagent.manus.tool.TerminateTool;
import com.feng.fengaiagent.manus.tool.ToolResultFormatter;
import com.feng.fengaiagent.manus.tool.ToolResultPresenter;
import com.feng.fengaiagent.manus.tool.WebScrapingTool;
import com.feng.fengaiagent.manus.tool.WebSearchTool;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbacks;
import org.springframework.beans.factory.annotation.Value;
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

    @Bean
    public FileOperationTool fileOperationTool() {
        return new FileOperationTool(FileConstant.FILE_SAVE_DIR);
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
    public ResourceDownloadTool resourceDownloadTool() {
        return new ResourceDownloadTool(FileConstant.FILE_SAVE_DIR);
    }

    @Bean
    public TerminalOperationTool terminalOperationTool() {
        return new TerminalOperationTool();
    }

    @Bean
    public PDFGenerationTool pdfGenerationTool() {
        return new PDFGenerationTool(FileConstant.FILE_SAVE_DIR);
    }

    @Bean
    public TerminateTool terminateTool() {
        return new TerminateTool();
    }

    /**
     * 超级智能体可以调用的全部工具
     */
    @Bean
    public ToolCallback[] allTools(FileOperationTool fileOperationTool,
                                   WebSearchTool webSearchTool,
                                   WebScrapingTool webScrapingTool,
                                   ResourceDownloadTool resourceDownloadTool,
                                   TerminalOperationTool terminalOperationTool,
                                   PDFGenerationTool pdfGenerationTool,
                                   TerminateTool terminateTool) {
        return ToolCallbacks.from(
                fileOperationTool,
                webSearchTool,
                webScrapingTool,
                resourceDownloadTool,
                terminalOperationTool,
                pdfGenerationTool,
                terminateTool
        );
    }

    /**
     * 工具结果格式化器：按工具名把结果分给对应的工具解释
     */
    @Bean
    public ToolResultFormatter toolResultFormatter(List<ToolResultPresenter> tools) {
        return new ToolResultFormatter(tools);
    }
}
