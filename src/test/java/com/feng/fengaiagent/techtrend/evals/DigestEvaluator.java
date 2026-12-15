package com.feng.fengaiagent.techtrend.evals;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.feng.fengaiagent.techtrend.model.DigestItem;
import com.feng.fengaiagent.techtrend.model.RawItem;
import com.feng.fengaiagent.techtrend.model.Story;
import com.feng.fengaiagent.techtrend.model.Topic;

import java.io.IOException;
import java.io.InputStream;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * 选型质量评测器：拿固定的标注数据集跑一遍选型，把模型输出和人工标注对比，算出可对比的指标
 * <p>
 * 设计要点：
 * 1. 选型逻辑通过函数注入（SelectionFunction），离线用假实现测评测器本身，live 传 DigestSelector::select，
 *    评测器不关心模型怎么调。
 * 2. 指标定义：
 *    - 查准率 = 入选且标注 include 的条数 / 入选且标注非 borderline 的条数（误选的 exclude 拉低它）
 *    - 查全率 = 入选且标注 include 的条数 / 标注 include 的总条数（漏选拉低它）
 *    - 错误合并 = 一条动态里的多篇报道被标注为不同事件（eventId 不同）
 *    - 漏合并 = 同一 eventId 的候选被拆进了多条动态（只提示，不算错误）
 *    borderline 的候选不计入查准查全，单独报告"边界条目的取舍"，用于人工复核口径。
 */
public class DigestEvaluator {

    /** 选型函数：候选 + 主题 → 简报条目；live 传 selector::select，离线传假实现 */
    @FunctionalInterface
    public interface SelectionFunction {
        List<DigestItem> select(List<RawItem> candidates, List<Topic> topics);
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * 从 classpath 读数据集
     *
     * @param resource 例如 /techtrend/evals/dataset-v1.json
     */
    public static EvalDataset loadDataset(String resource) throws IOException {
        try (InputStream in = DigestEvaluator.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("评测数据集不存在：" + resource);
            }
            return MAPPER.readValue(in, EvalDataset.class);
        }
    }

    /** 数据集里的标注候选转成主链路的 RawItem，喂给选型 */
    public static List<RawItem> toRawItems(List<EvalCase> cases) {
        List<RawItem> items = new ArrayList<>();
        for (EvalCase c : cases) {
            items.add(new RawItem(c.getId(), c.getSource(), c.getTitle(), c.getUrl(),
                    OffsetDateTime.parse(c.getPublishedAt()), c.getSummary()));
        }
        return items;
    }

    /**
     * 跑一次评测
     *
     * @throws IOException 选型失败（模型调用失败或输出没通过校验），由调用方决定算不算这次评测失败
     */
    public EvalReport evaluate(EvalDataset dataset, SelectionFunction selection) throws IOException {
        Map<Integer, EvalCase> byId = new HashMap<>();
        for (EvalCase c : dataset.getCases()) {
            byId.put(c.getId(), c);
        }
        List<RawItem> candidates = toRawItems(dataset.getCases());

        List<DigestItem> items;
        try {
            items = selection.select(candidates, dataset.getTopics());
        } catch (RuntimeException e) {
            throw new IOException("选型失败：" + e.getMessage(), e);
        }

        EvalReport report = new EvalReport();
        report.setDatasetName(dataset.getName());
        report.setTotalCases(dataset.getCases().size());
        report.setOutputItems(items.size());

        Set<Integer> selectedIds = new HashSet<>();
        int wrongMerge = 0;
        int mergedItems = 0;
        Map<String, Set<Integer>> eventToItems = new HashMap<>();
        for (int i = 0; i < items.size(); i++) {
            DigestItem item = items.get(i);
            List<Integer> ids = storyIds(item, byId);
            selectedIds.addAll(ids);
            if (ids.size() > 1) {
                mergedItems++;
                Set<String> events = new HashSet<>();
                for (Integer id : ids) {
                    EvalCase c = byId.get(id);
                    // 没标 eventId 的独立候选，用自己的编号当事件标识：和任何东西合并都算错误合并
                    events.add(c.getEventId() != null ? c.getEventId() : "solo-" + id);
                }
                if (events.size() > 1) {
                    wrongMerge++;
                    report.getWrongMergeDetails().add(describe(i, item, ids));
                }
            }
            for (Integer id : ids) {
                EvalCase c = byId.get(id);
                if (c.getEventId() != null) {
                    eventToItems.computeIfAbsent(c.getEventId(), k -> new HashSet<>()).add(i);
                }
            }
        }
        report.setMergedItems(mergedItems);
        report.setWrongMerges(wrongMerge);
        for (Map.Entry<String, Set<Integer>> entry : eventToItems.entrySet()) {
            if (entry.getValue().size() > 1) {
                report.setMissedMerges(report.getMissedMerges() + 1);
                report.getMissedMergeDetails().add("事件 " + entry.getKey() + " 被拆进 " + entry.getValue().size() + " 条动态");
            }
        }

        // 查准 / 查全 / 边界取舍
        int include = 0, exclude = 0, borderline = 0;
        int selectedInclude = 0, selectedExclude = 0, selectedJudged = 0;
        int borderlineKept = 0;
        for (EvalCase c : dataset.getCases()) {
            boolean selected = selectedIds.contains(c.getId());
            switch (c.getExpected()) {
                case EvalCase.EXPECT_INCLUDE -> {
                    include++;
                    if (selected) {
                        selectedInclude++;
                        selectedJudged++;
                    }
                }
                case EvalCase.EXPECT_EXCLUDE -> {
                    exclude++;
                    if (selected) {
                        selectedExclude++;
                        selectedJudged++;
                        report.getFalsePositiveDetails().add(describeCase(c));
                    }
                }
                case EvalCase.EXPECT_BORDERLINE -> {
                    borderline++;
                    if (selected) {
                        borderlineKept++;
                    }
                }
                default -> throw new IllegalArgumentException("未知的标注：" + c.getExpected() + "（候选 #" + c.getId() + "）");
            }
        }
        // 漏选的 include 也列出来，方便复核标注是否过严
        for (EvalCase c : dataset.getCases()) {
            if (EvalCase.EXPECT_INCLUDE.equals(c.getExpected()) && !selectedIds.contains(c.getId())) {
                report.getFalseNegativeDetails().add(describeCase(c));
            }
        }
        report.setIncludeCases(include);
        report.setExcludeCases(exclude);
        report.setBorderlineCases(borderline);
        report.setBorderlineKept(borderlineKept);
        report.setPrecision(selectedJudged == 0 ? 1.0 : (double) selectedInclude / selectedJudged);
        report.setRecall(include == 0 ? 1.0 : (double) selectedInclude / include);
        report.setSelectedCount(selectedIds.size());
        return report;
    }

    /** 简报条目里的报道反查回候选编号：校验后 Story 的 url 一定来自候选，用 url 反查 */
    private static List<Integer> storyIds(DigestItem item, Map<Integer, EvalCase> byId) {
        Map<String, Integer> byUrl = new HashMap<>();
        for (EvalCase c : byId.values()) {
            byUrl.put(c.getUrl(), c.getId());
        }
        List<Integer> ids = new ArrayList<>();
        for (Story story : item.getStories()) {
            Integer id = byUrl.get(story.getUrl());
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    private static String describe(int index, DigestItem item, List<Integer> ids) {
        return "第 " + (index + 1) + " 条把候选 " + ids + " 合成了一条：「" + item.getPoint() + "」";
    }

    private static String describeCase(EvalCase c) {
        return "#" + c.getId() + " [" + c.getSource() + "] " + c.getTitle()
                + (c.getReason() == null ? "" : "（标注理由：" + c.getReason() + "）");
    }
}
