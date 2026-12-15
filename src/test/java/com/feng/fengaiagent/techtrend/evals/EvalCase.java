package com.feng.fengaiagent.techtrend.evals;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 评测集里的一条标注候选：RawItem 的静态快照 + 人工标注
 * <p>
 * 数据集是文件（src/test/resources/techtrend/evals/dataset-v1.json），随代码提交，
 * 保证每次评测跑的是同一批候选，指标才可对比（提示词、模型改动前后）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class EvalCase {

    /** 人工标注：模型应该保留 */
    public static final String EXPECT_INCLUDE = "include";

    /** 人工标注：模型应该丢弃（含 AI 关键词但不是约定主题的干扰项也标这个） */
    public static final String EXPECT_EXCLUDE = "exclude";

    /** 人工标注：边界情况，保留或丢弃都算对，单独统计不计入查准查全 */
    public static final String EXPECT_BORDERLINE = "borderline";

    /** 编号，和 RawItem 的 id 一致，数据集内唯一 */
    private Integer id;

    /** 来源名 */
    private String source;

    /** 原标题 */
    private String title;

    /** 原文地址 */
    private String url;

    /** 发布时间，格式化好的字符串（yyyy-MM-dd'T'HH:mm:ssxxx），读回后转 OffsetDateTime */
    private String publishedAt;

    /** 给模型看的摘要材料 */
    private String summary;

    /** 人工标注：include / exclude / borderline */
    private String expected;

    /**
     * 事件编号：标同一个 eventId 的候选讲的是同一件具体的事，模型应该把它们合并成一条。
     * 只有存在合并可能时才标；为 null 表示独立事件。
     */
    private String eventId;

    /** 标注理由，一句话；不参与评测计算，用于复核和讲解 */
    private String reason;
}
