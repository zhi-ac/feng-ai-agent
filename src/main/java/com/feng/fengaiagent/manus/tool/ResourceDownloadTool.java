package com.feng.fengaiagent.manus.tool;

import cn.hutool.core.io.FileUtil;
import cn.hutool.http.HttpUtil;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.io.File;
import java.nio.file.Path;

/**
 * 资源下载工具。
 * <p>
 * 沙箱开启时：URL 过 SSRF 校验（仅 http/https、禁内网/本机地址）、文件名白名单校验、
 * 按用户分目录、下载大小上限 20MB、超时 30 秒。关闭时行为与原来一致。
 */
public class ResourceDownloadTool implements ToolResultPresenter {

    // 下载成功时返回给模型的信息开头，present 里按它判断是否成功
    private static final String DOWNLOADED_PREFIX = "Resource downloaded successfully to: ";

    // 沙箱下载上限与超时
    private static final long MAX_BYTES = 20L * 1024 * 1024;
    private static final int TIMEOUT_MILLIS = 30_000;

    private final String tmpDir;

    private final boolean sandboxEnabled;

    /**
     * @param tmpDir 临时目录，下载的文件保存在它下面的 download 子目录
     */
    public ResourceDownloadTool(String tmpDir) {
        this(tmpDir, false);
    }

    public ResourceDownloadTool(String tmpDir, boolean sandboxEnabled) {
        this.tmpDir = tmpDir;
        this.sandboxEnabled = sandboxEnabled;
    }

    @Tool(description = "Download a resource from a given URL")
    public String downloadResource(@ToolParam(description = "URL of the resource to download") String url,
                                   @ToolParam(description = "Name of the file to save the downloaded resource") String fileName,
                                   ToolContext toolContext) {
        Long userId = sandboxEnabled ? ToolSandbox.userId(toolContext) : null;
        String fileDir = ToolSandbox.rootFor(tmpDir, userId) + "/download";
        if (sandboxEnabled) {
            String rejected = ToolSandbox.rejectUrl(url);
            if (rejected != null) {
                return "Error downloading resource: " + rejected;
            }
            if (!ToolSandbox.isSafeFileName(fileName)) {
                return "Error downloading resource: invalid file name: " + fileName;
            }
        }
        String filePath = fileDir + "/" + fileName;
        if (sandboxEnabled && !ToolSandbox.insideRoot(Path.of(fileDir), Path.of(filePath))) {
            return "Error downloading resource: invalid file name: " + fileName;
        }
        try {
            // 创建目录
            FileUtil.mkdir(fileDir);
            File target = new File(filePath);
            if (sandboxEnabled) {
                // 带上限与超时的下载：超过 20MB 中断并删除半截文件
                long size = HttpUtil.downloadFile(url, target, TIMEOUT_MILLIS);
                if (size > MAX_BYTES || target.length() > MAX_BYTES) {
                    FileUtil.del(target);
                    return "Error downloading resource: file exceeds 20MB limit";
                }
            } else {
                HttpUtil.downloadFile(url, target);
            }
            return DOWNLOADED_PREFIX + filePath;
        } catch (Exception e) {
            return "Error downloading resource: " + e.getMessage();
        }
    }

    @Override
    public ToolResultFormatter.ToolResult present(String tool, String arguments, String response) {
        return ToolResultPresenter.savedFile(response, DOWNLOADED_PREFIX, tmpDir, "下载资源", "已下载文件");
    }
}