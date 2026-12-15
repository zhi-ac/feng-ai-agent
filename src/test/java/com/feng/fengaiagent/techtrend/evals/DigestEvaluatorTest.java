package com.feng.fengaiagent.techtrend.evals;

import com.feng.fengaiagent.techtrend.model.DigestItem;
import com.feng.fengaiagent.techtrend.model.RawItem;
import com.feng.fengaiagent.techtrend.model.Story;
import com.feng.fengaiagent.techtrend.model.Topic;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 评测器本身的离线测试：用假的选型实现造出各种输出，确认指标算得对
 * <p>
 * 这一步很关键——评测器算错了，后面所有指标都是假的。所以先证明评测器可信，再用它去评模型。
 */
class DigestEvaluatorTest {

    private static final List<Topic> TOPICS = List.of(new Topic("AI/大模型/Agent", null), new Topic("开源项目", null));

    /** 造一个 6 条候选的数据集：3 include（其中 #1#2 同事件）、2 exclude、1 borderline */
    private static EvalDataset dataset() {
        EvalDataset dataset = new EvalDataset();
        dataset.setName("test-dataset");
        dataset.setTopics(TOPICS);
        dataset.setCases(List.of(
                caseOf(1, "AI", "某模型发布 A", EvalCase.EXPECT_INCLUDE, "evt-a"),
                caseOf(2, "AI", "某模型发布 A 的另一篇报道", EvalCase.EXPECT_INCLUDE, "evt-a"),
                caseOf(3, "AI", "某 Agent 产品上线", EvalCase.EXPECT_INCLUDE, null),
                caseOf(4, "AI", "ChatGPT 被控协助犯罪（社会新闻，非技术动向）", EvalCase.EXPECT_EXCLUDE, null),
                caseOf(5, "HN", "某公司融资 5 亿美元", EvalCase.EXPECT_EXCLUDE, null),
                caseOf(6, "AI", "一篇观点文：AI 会不会取代程序员", EvalCase.EXPECT_BORDERLINE, null)));
        return dataset;
    }

    private static EvalCase caseOf(int id, String source, String title, String expected, String eventId) {
        EvalCase c = new EvalCase();
        c.setId(id);
        c.setSource(source);
        c.setTitle(title);
        c.setUrl("https://example.com/" + id);
        c.setPublishedAt("2026-12-14T10:00:00+08:00");
        c.setSummary(title + " 的摘要");
        c.setExpected(expected);
        c.setEventId(eventId);
        return c;
    }

    /**
     * 假选型：按给定的分组产出动态，链接从候选里取（和主链路的回填逻辑一致）
     *
     * @param groups 每个内层数组是一条动态包含的候选编号
     */
    private static DigestEvaluator.SelectionFunction fakeSelection(int[]... groups) {
        return (candidates, topics) -> {
            List<DigestItem> items = new ArrayList<>();
            for (int[] group : groups) {
                List<Story> stories = new ArrayList<>();
                for (int id : group) {
                    RawItem raw = candidates.stream().filter(c -> c.getId() == id).findFirst().orElseThrow();
                    stories.add(new Story(raw.getSource(), raw.getTitle(), raw.getUrl(), "2026-12-14T10:00:00+08:00"));
                }
                items.add(new DigestItem("重点" + items.size(), List.of("AI/大模型/Agent"), stories));
            }
            return items;
        };
    }

    @Test
    void perfectSelection_scores100Percent() throws IOException {
        // 正确合并 #1#2（同事件），保留 #3，丢弃 #4#5，边界 #6 也丢弃
        EvalReport report = new DigestEvaluator().evaluate(dataset(), fakeSelection(new int[]{1, 2}, new int[]{3}));

        assertEquals(1.0, report.getPrecision());
        assertEquals(1.0, report.getRecall());
        assertEquals(3, report.getSelectedCount());
        assertEquals(1, report.getMergedItems());
        assertEquals(0, report.getWrongMerges());
        assertEquals(0, report.getMissedMerges());
        assertTrue(report.getFalsePositiveDetails().isEmpty());
        assertTrue(report.getFalseNegativeDetails().isEmpty());
    }

    @Test
    void falsePositive_lowersPrecisionOnly() throws IOException {
        // 误选了 #4（exclude），查准率 3/4，查全率仍是 3/3
        EvalReport report = new DigestEvaluator()
                .evaluate(dataset(), fakeSelection(new int[]{1, 2}, new int[]{3}, new int[]{4}));

        assertEquals(0.75, report.getPrecision(), 1e-9);
        assertEquals(1.0, report.getRecall(), 1e-9);
        assertEquals(1, report.getFalsePositiveDetails().size());
        assertTrue(report.getFalsePositiveDetails().get(0).contains("协助犯罪"));
    }

    @Test
    void falseNegative_lowersRecallOnly() throws IOException {
        // 漏选了 #3（include），查准率仍是 1.0，查全率 2/3
        EvalReport report = new DigestEvaluator().evaluate(dataset(), fakeSelection(new int[]{1, 2}));

        assertEquals(1.0, report.getPrecision(), 1e-9);
        assertEquals(2.0 / 3, report.getRecall(), 1e-9);
        assertEquals(1, report.getFalseNegativeDetails().size());
    }

    @Test
    void wrongMerge_isDetected() throws IOException {
        // 把 #1（模型发布）和 #3（Agent 上线）合成一条：不同事件，算错误合并
        EvalReport report = new DigestEvaluator().evaluate(dataset(), fakeSelection(new int[]{1, 3}, new int[]{2}));

        assertEquals(1, report.getWrongMerges());
        assertEquals(1, report.getMissedMerges(), "事件 evt-a 被拆进了两条动态");
        assertTrue(report.getWrongMergeDetails().get(0).contains("[1, 3]"));
    }

    @Test
    void borderlineKept_doesNotAffectPrecisionOrRecall() throws IOException {
        // 边界候选 #6 被保留：不计入查准查全，只单独统计
        EvalReport report = new DigestEvaluator()
                .evaluate(dataset(), fakeSelection(new int[]{1, 2}, new int[]{3}, new int[]{6}));

        assertEquals(1.0, report.getPrecision(), 1e-9);
        assertEquals(1.0, report.getRecall(), 1e-9);
        assertEquals(1, report.getBorderlineKept());
        assertEquals(4, report.getSelectedCount());
    }

    @Test
    void emptyOutput_recallZero_precisionOne() throws IOException {
        // 模型什么都没选：查全率 0；查准率按定义没有可判定的入选，取 1.0
        EvalReport report = new DigestEvaluator().evaluate(dataset(), fakeSelection());

        assertEquals(1.0, report.getPrecision(), 1e-9);
        assertEquals(0.0, report.getRecall(), 1e-9);
        assertEquals(3, report.getFalseNegativeDetails().size());
    }

    @Test
    void selectionFailure_wrappedAsIOException() {
        DigestEvaluator.SelectionFunction failing = (candidates, topics) -> {
            throw new IllegalStateException("调用模型失败：429");
        };
        IOException e = assertThrows(IOException.class, () -> new DigestEvaluator().evaluate(dataset(), failing));
        assertTrue(e.getMessage().contains("选型失败"));
    }

    @Test
    void unknownExpectation_failsFast() {
        EvalDataset bad = dataset();
        bad.getCases().get(0).setExpected("maybe");
        // List.of 不可变，换成可变列表才能改
        List<EvalCase> cases = new ArrayList<>(bad.getCases());
        cases.get(0).setExpected("maybe");
        bad.setCases(cases);
        assertThrows(IllegalArgumentException.class,
                () -> new DigestEvaluator().evaluate(bad, fakeSelection(new int[]{2})));
    }

    @Test
    void reportText_containsKeyMetrics() throws IOException {
        EvalReport report = new DigestEvaluator().evaluate(dataset(), fakeSelection(new int[]{1, 2}, new int[]{3}));
        String text = report.toText("fake-model");

        assertTrue(text.contains("查准率 100.0%"));
        assertTrue(text.contains("查全率 100.0%"));
        assertTrue(text.contains("fake-model"));
    }

    @Test
    void realDataset_isLoadableAndSelfConsistent() throws IOException {
        // 真实数据集要能被读出来，且标注合法、编号唯一——数据集本身也需要被测试
        EvalDataset dataset = DigestEvaluator.loadDataset("/techtrend/evals/dataset-v1.json");

        assertTrue(dataset.getCases().size() >= 30, "评测集至少要 30 条才有统计意义，当前 " + dataset.getCases().size());
        List<Integer> ids = dataset.getCases().stream().map(EvalCase::getId).toList();
        assertEquals(ids.size(), new java.util.HashSet<>(ids).size(), "候选编号有重复");

        int include = 0, exclude = 0;
        for (EvalCase c : dataset.getCases()) {
            assertTrue(List.of(EvalCase.EXPECT_INCLUDE, EvalCase.EXPECT_EXCLUDE, EvalCase.EXPECT_BORDERLINE)
                            .contains(c.getExpected()),
                    "候选 #" + c.getId() + " 的标注不合法：" + c.getExpected());
            assertTrue(c.getReason() != null && !c.getReason().isBlank(), "候选 #" + c.getId() + " 缺少标注理由");
            if (EvalCase.EXPECT_INCLUDE.equals(c.getExpected())) {
                include++;
            } else if (EvalCase.EXPECT_EXCLUDE.equals(c.getExpected())) {
                exclude++;
            }
        }
        assertTrue(include > 0 && exclude > 0, "评测集必须同时有正例和负例，当前 include=" + include + " exclude=" + exclude);
        // 干扰项（含 AI 关键词但不是技术动向）是评测集的价值所在，至少要有一批
        assertTrue(exclude >= 8, "负例太少（" + exclude + " 条），测不出误选问题");
    }

    @Test
    void realDataset_baselineRun_reportsMetrics() throws IOException {
        // 用"全选 include、按 eventId 正确合并"的理想选型跑真实数据集：
        // 指标必须满分，证明评测器在真实数据上也没有算错
        EvalDataset dataset = DigestEvaluator.loadDataset("/techtrend/evals/dataset-v1.json");
        List<int[]> groups = new ArrayList<>();
        java.util.Map<String, List<Integer>> byEvent = new java.util.LinkedHashMap<>();
        for (EvalCase c : dataset.getCases()) {
            if (!EvalCase.EXPECT_INCLUDE.equals(c.getExpected())) {
                continue;
            }
            String key = c.getEventId() != null ? c.getEventId() : "solo-" + c.getId();
            byEvent.computeIfAbsent(key, k -> new ArrayList<>()).add(c.getId());
        }
        for (List<Integer> group : byEvent.values()) {
            groups.add(group.stream().mapToInt(Integer::intValue).toArray());
        }

        EvalReport report = new DigestEvaluator().evaluate(dataset, fakeSelection(groups.toArray(new int[0][])));

        assertEquals(1.0, report.getPrecision(), 1e-9);
        assertEquals(1.0, report.getRecall(), 1e-9);
        assertEquals(0, report.getWrongMerges());
        assertEquals(0, report.getMissedMerges());
    }
}
