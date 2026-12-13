package com.feng.fengaiagent.manus.tool;

import cn.hutool.core.io.FileUtil;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.List;

/**
 * 文件操作工具类（提供文件读写功能）
 */
public class FileOperationTool implements ToolResultPresenter {

    // 写入成功时返回给模型的信息开头，present 里按它判断是否成功
    private static final String WRITTEN_PREFIX = "File written successfully to: ";

    // 临时目录，只有保存在它里面的文件才提供下载
    private final String tmpDir;

    private final String FILE_DIR;

    /**
     * @param tmpDir 临时目录，文件保存在它下面的 file 子目录
     */
    public FileOperationTool(String tmpDir) {
        this.tmpDir = tmpDir;
        this.FILE_DIR = tmpDir + "/file";
    }

    @Tool(description = "Read content from a file")
    public String readFile(@ToolParam(description = "Name of a file to read") String fileName) {
        String filePath = FILE_DIR + "/" + fileName;
        try {
            return FileUtil.readUtf8String(filePath);
        } catch (Exception e) {
            return "Error reading file: " + e.getMessage();
        }
    }

    @Tool(description = "Write content to a file")
    public String writeFile(@ToolParam(description = "Name of the file to write") String fileName,
                            @ToolParam(description = "Content to write to the file") String content
    ) {
        String filePath = FILE_DIR + "/" + fileName;

        try {
            // 创建目录
            FileUtil.mkdir(FILE_DIR);
            FileUtil.writeUtf8String(content, filePath);
            return WRITTEN_PREFIX + filePath;
        } catch (Exception e) {
            return "Error writing to file: " + e.getMessage();
        }
    }

    @Override
    public ToolResultFormatter.ToolResult present(String tool, String arguments, String response) {
        switch (tool) {
            case "writeFile":
                return ToolResultPresenter.savedFile(response, WRITTEN_PREFIX, tmpDir, "写入文件", "已写入文件");
            case "readFile":
                String name = ToolResultPresenter.argument(arguments, "fileName");
                if (response.startsWith("Error reading file")) {
                    return new ToolResultFormatter.ToolResult("读取文件", false, "读取文件「" + name + "」失败",
                            ToolResultPresenter.truncate(response), List.of());
                }
                return new ToolResultFormatter.ToolResult("读取文件", true,
                        "已读取文件「" + name + "」，共 " + response.length() + " 字", ToolResultPresenter.truncate(response), List.of());
            default:
                return new ToolResultFormatter.ToolResult(tool, true, ToolResultPresenter.truncate(response), null, List.of());
        }
    }
}
