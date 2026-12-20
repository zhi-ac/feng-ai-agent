package com.feng.fengaiagent.manus.tool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class PDFGenerationToolTest {

    @TempDir
    Path tempDir;

    @Test
    void generatePDF() {
        PDFGenerationTool tool = new PDFGenerationTool(tempDir.toString());
        String fileName = "风风儿学习.pdf";
        String content = "学习网站 www.baidu.com https://www.codefather.cn";
        String result = tool.generatePDF(fileName, content, null);
        assertTrue(result.startsWith("PDF generated successfully to: "), result);
        assertTrue(Files.exists(tempDir.resolve("pdf").resolve(fileName)));
    }
}
