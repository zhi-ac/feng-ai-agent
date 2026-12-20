package com.feng.fengaiagent.manus.tool;

import cn.hutool.core.io.FileUtil;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.nio.file.Path;
import java.util.List;

/**
 * 文件操作工具类（提供文件读写功能）。
 * <p>
 * 沙箱开启时：fileName 是不可信输入，先过文件名校验（禁分隔符与 ".."），
 * 拼接后再校验目标仍在根目录内；有 userId（经 ToolContext 传入）时按用户分目录。
 * 沙箱关闭时行为与原来一致（共享 tmp/file 目录）。
 */
public class FileOperationTool implements ToolResultPresenter {

    // 写入成功时返回给模型的信息开头，present 里按它判断是否成功
    private static final String WRITTEN_PREFIX = "File written successfully to: ";

    // 非法文件名的统一返回，present 里按它判断失败
    private static final String INVALID_NAME = "Error: invalid file name";

    // 临时目录，只有保存在它里面的文件才提供下载
    private final String tmpDir;

    private final boolean sandboxEnabled;

    /**
     * @param tmpDir 临时目录，文件保存在它下面的 file 子目录
     */
    public FileOperationTool(String tmpDir) {
        this(tmpDir, false);
    }

    public FileOperationTool(String tmpDir, boolean sandboxEnabled) {
        this.tmpDir = tmpDir;
        this.sandboxEnabled = sandboxEnabled;
    }

    @Tool(description = "Read content from a file")
    public String readFile(@ToolParam(description = "Name of a file to read") String fileName, ToolContext toolContext) {
        String fileDir = fileDir(toolContext);
        if (sandboxEnabled && !ToolSandbox.isSafeFileName(fileName)) {
            return INVALID_NAME + ": " + fileName;
        }
        String filePath = fileDir + "/" + fileName;
        if (sandboxEnabled && !ToolSandbox.insideRoot(Path.of(fileDir), Path.of(filePath))) {
            return INVALID_NAME + ": " + fileName;
        }
        try {
            return FileUtil.readUtf8String(filePath);
        } catch (Exception e) {
            return "Error reading file: " + e.getMessage();
        }
    }

    @Tool(description = "Write content to a file")
    public String writeFile(@ToolParam(description = "Name of the file to write") String fileName,
                            @ToolParam(description = "Content to write to the file") String content,
                            ToolContext toolContext) {
        String fileDir = fileDir(toolContext);
        if (sandboxEnabled && !ToolSandbox.isSafeFileName(fileName)) {
            return INVALID_NAME + ": " + fileName;
        }
        String filePath = fileDir + "/" + fileName;
        if (sandboxEnabled && !ToolSandbox.insideRoot(Path.of(fileDir), Path.of(filePath))) {
            return INVALID_NAME + ": " + fileName;
        }
        try {
            // 创建目录
            FileUtil.mkdir(fileDir);
            FileUtil.writeUtf8String(content, filePath);
            return WRITTEN_PREFIX + filePath;
        } catch (Exception e) {
            return "Error writing to file: " + e.getMessage();
        }
    }

    /**
     * 文件目录：沙箱开启且有用户时 tmp/users/{userId}/file，否则共享 tmp/file
     */
    private String fileDir(ToolContext toolContext) {
        Long userId = sandboxEnabled ? ToolSandbox.userId(toolContext) : null;
        return ToolSandbox.rootFor(tmpDir, userId) + "/file";
    }

    @Override
    public ToolResultFormatter.ToolResult present(String tool, String arguments, String response) {
        switch (tool) {
            case "writeFile":
                if (response.startsWith(INVALID_NAME)) {
                    return new ToolResultFormatter.ToolResult("写入文件", false, "文件名不合法，已拒绝",
                            ToolResultPresenter.truncate(response), List.of());
                }
                return ToolResultPresenter.savedFile(response, WRITTEN_PREFIX, tmpDir, "写入文件", "已写入文件");
            case "readFile":
                String name = ToolResultPresenter.argument(arguments, "fileName");
                if (response.startsWith("Error reading file") || response.startsWith(INVALID_NAME)) {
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