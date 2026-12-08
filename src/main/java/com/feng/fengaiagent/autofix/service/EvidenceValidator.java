package com.feng.fengaiagent.autofix.service;

import com.feng.fengaiagent.autofix.model.Evidence;

import java.util.List;
import java.util.Map;

/**
 * 证据校验器（流程第三步的"程序验收"）
 * <p>
 * AI 给出的根因分析必须附带依据，每条依据写明来自日志还是代码、位置、原话。
 * 校验器会到日志和源码里核对这句原话是否真实存在，对不上就判为不合格。
 */
public class EvidenceValidator {

    /** 日志来源类型 */
    public static final String TYPE_LOG = "LOG";
    /** 代码来源类型 */
    public static final String TYPE_CODE = "CODE";

    /**
     * 校验结果
     *
     * @param passed 是否通过
     * @param reason 不通过的原因
     */
    public record ValidationResult(boolean passed, String reason) {
    }

    /**
     * 校验根因分析的依据
     *
     * @param cause       根因结论
     * @param evidence    依据列表
     * @param logContent  下载到的日志内容
     * @param sourceFiles 工作区里的源码：文件名 -> 内容
     */
    public ValidationResult validate(String cause, List<Evidence> evidence, String logContent,
                                    Map<String, String> sourceFiles) {
        if (cause == null || cause.isBlank()) {
            return new ValidationResult(false, "缺少根因结论");
        }
        if (evidence == null || evidence.isEmpty()) {
            return new ValidationResult(false, "缺少依据：必须至少提供一条日志依据和一条代码依据");
        }
        boolean hasLog = false;
        boolean hasCode = false;
        for (Evidence item : evidence) {
            if (item == null || isBlank(item.getType()) || isBlank(item.getQuote())) {
                return new ValidationResult(false, "每条依据都必须写明类型和原话");
            }
            if (TYPE_LOG.equals(item.getType())) {
                if (!containsQuote(logContent, item.getQuote())) {
                    return new ValidationResult(false, "日志依据的原话在日志中找不到：" + item.getQuote());
                }
                hasLog = true;
            } else if (TYPE_CODE.equals(item.getType())) {
                if (isBlank(item.getLocation())) {
                    return new ValidationResult(false, "代码依据必须写明文件名");
                }
                String source = resolveSource(sourceFiles, item.getLocation());
                if (source == null) {
                    return new ValidationResult(false, "代码依据指向的文件不存在：" + item.getLocation());
                }
                if (!containsQuote(source, item.getQuote())) {
                    return new ValidationResult(false, "代码依据的原话在 " + item.getLocation() + " 中找不到：" + item.getQuote());
                }
                hasCode = true;
            } else {
                return new ValidationResult(false, "未知的依据类型：" + item.getType() + "（只能是 LOG 或 CODE）");
            }
        }
        if (!hasLog) {
            return new ValidationResult(false, "缺少日志依据：至少提供一条能在日志中找到原话的依据");
        }
        if (!hasCode) {
            return new ValidationResult(false, "缺少代码依据：至少提供一条能在源码中找到原话的依据");
        }
        return new ValidationResult(true, "依据校验通过");
    }

    /**
     * 按文件名找源码：允许 AI 写带目录的路径，也允许只写文件名
     */
    private static String resolveSource(Map<String, String> sourceFiles, String location) {
        String exact = sourceFiles.get(location);
        if (exact != null) {
            return exact;
        }
        for (Map.Entry<String, String> file : sourceFiles.entrySet()) {
            if (file.getKey().endsWith("/" + location) || file.getKey().equals(location)) {
                return file.getValue();
            }
        }
        return null;
    }

    /**
     * 核对原话：忽略空白字符的差异（换行、缩进），其余必须逐字一致
     */
    private static boolean containsQuote(String text, String quote) {
        if (text == null || quote == null) {
            return false;
        }
        return normalize(text).contains(normalize(quote));
    }

    private static String normalize(String text) {
        return text.replaceAll("\\s+", "");
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
