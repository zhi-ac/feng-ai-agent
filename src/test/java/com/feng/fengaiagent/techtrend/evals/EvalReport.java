package com.feng.fengaiagent.techtrend.evals;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 一次评测的结果：指标 + 需要人工复核的明细
 */
@Data
public class EvalReport {

    private String datasetName;

    /** 数据集候选总数 */
    private int totalCases;

    /** 标注 include / exclude / borderline 的条数 */
    private int includeCases;
    private int excludeCases;
    private int borderlineCases;

    /** 模型输出的动态条数 */
    private int outputItems;

    /** 被选中的候选总数（合并条目按多篇算） */
    private int selectedCount;

    /** 查准率：入选且非边界的候选里，标注 include 的比例 */
    private double precision;

    /** 查全率：标注 include 的候选里，被选中的比例 */
    private double recall;

    /** 边界候选里被保留的条数（不计入查准查全，用于人工复核口径） */
    private int borderlineKept;

    /** 合并出来的动态条数（一条含多篇报道） */
    private int mergedItems;

    /** 错误合并条数：一条动态里混进了不同事件 */
    private int wrongMerges;

    /** 漏合并个数：同一事件被拆进多条动态 */
    private int missedMerges;

    private List<String> wrongMergeDetails = new ArrayList<>();
    private List<String> missedMergeDetails = new ArrayList<>();

    /** 误选明细：标注 exclude 却被选中 */
    private List<String> falsePositiveDetails = new ArrayList<>();

    /** 漏选明细：标注 include 却没被选中 */
    private List<String> falseNegativeDetails = new ArrayList<>();

    /** 生成可读的评测报告文本 */
    public String toText(String model) {
        StringBuilder text = new StringBuilder();
        text.append(String.format("========== 选型质量评测（%s / %s）==========%n", datasetName, model));
        text.append(String.format("数据集 %d 条候选：include %d，exclude %d，borderline %d%n",
                totalCases, includeCases, excludeCases, borderlineCases));
        text.append(String.format("模型输出 %d 条动态，选中候选 %d 条，其中合并条目 %d 条%n",
                outputItems, selectedCount, mergedItems));
        text.append(String.format("查准率 %.1f%%    查全率 %.1f%%%n", precision * 100, recall * 100));
        text.append(String.format("错误合并 %d / %d 条；漏合并 %d 个事件%n", wrongMerges, mergedItems, missedMerges));
        text.append(String.format("边界候选保留 %d / %d 条%n", borderlineKept, borderlineCases));
        appendDetails(text, "误选（标注 exclude 却入选）", falsePositiveDetails);
        appendDetails(text, "漏选（标注 include 却未入选）", falseNegativeDetails);
        appendDetails(text, "错误合并明细", wrongMergeDetails);
        appendDetails(text, "漏合并明细", missedMergeDetails);
        return text.toString();
    }

    private static void appendDetails(StringBuilder text, String title, List<String> details) {
        if (details.isEmpty()) {
            return;
        }
        text.append(title).append("：\n");
        for (String detail : details) {
            text.append("  - ").append(detail).append('\n');
        }
    }
}
