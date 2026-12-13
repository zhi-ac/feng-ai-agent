package com.feng.fengaiagent.manus.tool;

import cn.hutool.core.io.FileUtil;
import cn.hutool.http.HttpUtil;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.io.File;

/**
 * 资源下载工具
 */
public class ResourceDownloadTool implements ToolResultPresenter {

    // 下载成功时返回给模型的信息开头，present 里按它判断是否成功
    private static final String DOWNLOADED_PREFIX = "Resource downloaded successfully to: ";

    private final String tmpDir;

    /**
     * @param tmpDir 临时目录，下载的文件保存在它下面的 download 子目录
     */
    public ResourceDownloadTool(String tmpDir) {
        this.tmpDir = tmpDir;
    }

    @Tool(description = "Download a resource from a given URL")
    public String downloadResource(@ToolParam(description = "URL of the resource to download") String url, @ToolParam(description = "Name of the file to save the downloaded resource") String fileName) {
        String fileDir = tmpDir + "/download";
        String filePath = fileDir + "/" + fileName;
        try {
            // 创建目录
            FileUtil.mkdir(fileDir);
            // 使用 Hutool 的 downloadFile 方法下载资源
            HttpUtil.downloadFile(url, new File(filePath));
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
