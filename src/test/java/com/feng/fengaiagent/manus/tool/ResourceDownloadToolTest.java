package com.feng.fengaiagent.manus.tool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotNull;

public class ResourceDownloadToolTest {

    @TempDir
    Path tempDir;

    @Test
    public void testDownloadResource() {
        ResourceDownloadTool tool = new ResourceDownloadTool(tempDir.toString());
        String url = "https://www.codefather.cn/logo.png";
        String fileName = "logo.png";
        String result = tool.downloadResource(url, fileName, null);
        assertNotNull(result);
    }
}