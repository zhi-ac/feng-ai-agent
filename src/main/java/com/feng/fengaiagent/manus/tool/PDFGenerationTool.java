package com.feng.fengaiagent.manus.tool;

import cn.hutool.core.io.FileUtil;
import com.itextpdf.kernel.font.PdfFont;
import com.itextpdf.kernel.font.PdfFontFactory;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfWriter;
import com.itextpdf.layout.Document;
import com.itextpdf.layout.element.Paragraph;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * PDF 生成工具。沙箱开启时文件名白名单校验 + 按用户分目录（与文件/下载工具同一套规则）。
 */
public class PDFGenerationTool implements ToolResultPresenter {

    // 生成成功时返回给模型的信息开头，present 里按它判断是否成功
    private static final String GENERATED_PREFIX = "PDF generated successfully to: ";

    private final String tmpDir;

    private final boolean sandboxEnabled;

    /**
     * @param tmpDir 临时目录，PDF 保存在它下面的 pdf 子目录
     */
    public PDFGenerationTool(String tmpDir) {
        this(tmpDir, false);
    }

    public PDFGenerationTool(String tmpDir, boolean sandboxEnabled) {
        this.tmpDir = tmpDir;
        this.sandboxEnabled = sandboxEnabled;
    }

    @Tool(description = "Generate a PDF file with given content", returnDirect = false)
    public String generatePDF(
            @ToolParam(description = "Name of the file to save the generated PDF") String fileName,
            @ToolParam(description = "Content to be included in the PDF") String content,
            ToolContext toolContext) {
        Long userId = sandboxEnabled ? ToolSandbox.userId(toolContext) : null;
        String fileDir = ToolSandbox.rootFor(tmpDir, userId) + "/pdf";
        if (sandboxEnabled && !ToolSandbox.isSafeFileName(fileName)) {
            return "Error generating PDF: invalid file name: " + fileName;
        }
        String filePath = fileDir + "/" + fileName;
        if (sandboxEnabled && !ToolSandbox.insideRoot(Path.of(fileDir), Path.of(filePath))) {
            return "Error generating PDF: invalid file name: " + fileName;
        }
        try {
            // 创建目录
            FileUtil.mkdir(fileDir);
            // 创建 PdfWriter 和 PdfDocument 对象
            try (PdfWriter writer = new PdfWriter(filePath);
                 PdfDocument pdf = new PdfDocument(writer);
                 Document document = new Document(pdf)) {
                // 使用系统中文字体（Windows: simhei.ttf 黑体; Linux/Mac 可替换为对应路径）
                String os = System.getProperty("os.name", "").toLowerCase();
                String fontPath;
                if (os.contains("win")) {
                    fontPath = "C:/Windows/Fonts/simhei.ttf";
                } else if (os.contains("mac")) {
                    fontPath = "/System/Library/Fonts/STHeiti Light.ttc";
                } else {
                    fontPath = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf";
                }
                PdfFont font = PdfFontFactory.createFont(fontPath,
                        PdfFontFactory.EmbeddingStrategy.PREFER_EMBEDDED);
                document.setFont(font);
                // 创建段落
                Paragraph paragraph = new Paragraph(content);
                // 添加段落并关闭文档
                document.add(paragraph);
            }
            return GENERATED_PREFIX + filePath;
        } catch (IOException e) {
            return "Error generating PDF: " + e.getMessage();
        }
    }

    @Override
    public ToolResultFormatter.ToolResult present(String tool, String arguments, String response) {
        return ToolResultPresenter.savedFile(response, GENERATED_PREFIX, tmpDir, "生成 PDF", "已生成 PDF");
    }
}
