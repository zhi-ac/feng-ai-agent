package com.feng.fengaiagent.techtrend.evals;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.alibaba.cloud.ai.dashscope.api.DashScopeApi;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatModel;
import com.feng.fengaiagent.techtrend.service.DigestSelector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 选型质量的联网实测：用真实模型跑固定评测集，产出可对比的指标
 * <p>
 * 默认不跑（产生模型调用费用）；手动执行：
 * JAVA_HOME=F:/install/java/JDK-21 mvn -o test -Dtest='DigestEvaluatorLiveTest' -Devals.live=true -DfailIfNoTests=false
 * <p>
 * 换模型对比：-Devals.model=qwen-flash
 * 跑多次看稳定性：-Devals.runs=3
 * <p>
 * 什么时候跑：改了提示词、换了模型、调整了主题归属说明之后，跑一遍和基线对比，
 * 指标回退就不合入。基线数据记录在 docs/techtrend/eval-report.md。
 */
@EnabledIfSystemProperty(named = "evals.live", matches = "true")
class DigestEvaluatorLiveTest {

    /**
     * 回归门槛：低于基线就判失败。门槛不是"理想值"，而是"当前实测基线减去波动余量"，
     * 它的作用是防止质量继续变差，不是用来判现在的实现好不好。
     * <p>
     * 2026-12-15 提示词修复前基线（qwen-plus，dataset-v1）：查准率 90%、查全率 50%、错误合并 2~3。
     * 修复后实测（两轮）：查准率 100%、查全率 68%~74%、错误合并 0~4（轮次间波动大）。
     * <p>
     * 门槛据此调整，但三项的修复程度不同，必须如实区分：
     * - MIN_PRECISION 0.85→0.90：查准率缺陷（标签兜底混入）已彻底修复，稳定 100%，提门槛锁住成果。
     * - MIN_RECALL 0.40→0.60：查全率缺陷（HN 短标题漏选）明显改善但未到理想的 80%；
     *   残留漏选是冷门 HN 项（论文/缺陷报告/小众开源），提示词继续加码会牺牲查准率，
     *   按"实测下限 68% 留波动余量"定 0.60，而不是拍脑袋写 0.80 让测试随机失败。
     * - MAX_WRONG_MERGES 维持 3：错误合并缺陷**没能用提示词修复**。试过两版规则2
     *   （举证责任反转、细分会议/观点文不合并），错误合并不降反升，且同一提示词下
     *   轮次间从 0 跳到 4——模型的合并行为本身是随机的，规则压不住。
     *   门槛维持 3 只是"不许比修复前更差"的底线，不代表问题已解决。
     *   真要解决得上程序侧相似度校验或分批选型（见 eval-report.md §4.2），属于独立改动。
     */
    private static final double MIN_PRECISION = 0.90;
    private static final double MIN_RECALL = 0.60;
    private static final int MAX_WRONG_MERGES = 3;

    @Test
    void realModel_meetsBaseline() throws IOException {
        ((Logger) LoggerFactory.getLogger(DigestSelector.class)).setLevel(Level.DEBUG);

        String model = System.getProperty("evals.model", DigestSelector.MODEL);
        String datasetResource = System.getProperty("evals.dataset", "/techtrend/evals/dataset-v1.json");
        int runs = Integer.getInteger("evals.runs", 1);

        ChatClient chatClient = ChatClient.builder(new DashScopeChatModel(new DashScopeApi(dashscopeApiKey()))).build();
        DigestSelector selector = new DigestSelector(chatClient, model);
        EvalDataset dataset = DigestEvaluator.loadDataset(datasetResource);
        DigestEvaluator evaluator = new DigestEvaluator();

        double precisionSum = 0, recallSum = 0;
        int wrongMergeSum = 0, passed = 0;
        StringBuilder all = new StringBuilder();
        for (int i = 1; i <= runs; i++) {
            long start = System.nanoTime();
            try {
                EvalReport report = evaluator.evaluate(dataset, selector::select);
                passed++;
                precisionSum += report.getPrecision();
                recallSum += report.getRecall();
                wrongMergeSum += report.getWrongMerges();
                all.append(String.format("%n---------- 第 %d 次 ----------%n", i)).append(report.toText(model));
            } catch (IOException e) {
                all.append(String.format("%n---------- 第 %d 次 ----------%n选型失败：%s%n", i, e.getMessage()));
            }
            all.append(String.format("耗时 %.1f 秒%n", (System.nanoTime() - start) / 1_000_000_000.0));
        }

        System.out.printf("%n%s%n通过 %d / %d 次，平均查准率 %.1f%%，平均查全率 %.1f%%，错误合并共 %d 次%n",
                all, passed, runs, precisionSum / runs * 100, recallSum / runs * 100, wrongMergeSum);

        assertEquals(runs, passed, "有调用没通过校验，详见上面的实测报告");
        assertTrue(precisionSum / runs >= MIN_PRECISION,
                String.format("平均查准率 %.1f%% 低于门槛 %.0f%%，选型质量回退", precisionSum / runs * 100, MIN_PRECISION * 100));
        assertTrue(recallSum / runs >= MIN_RECALL,
                String.format("平均查全率 %.1f%% 低于门槛 %.0f%%，漏选变多", recallSum / runs * 100, MIN_RECALL * 100));
        assertTrue(wrongMergeSum <= MAX_WRONG_MERGES * runs,
                "错误合并 " + wrongMergeSum + " 次，超过门槛 " + MAX_WRONG_MERGES * runs);
    }

    /** 从本地配置里读取模型密钥（只在内存里使用，不输出） */
    @SuppressWarnings("unchecked")
    private static String dashscopeApiKey() throws IOException {
        try (InputStream in = DigestEvaluatorLiveTest.class.getResourceAsStream("/application-local.yml")) {
            Map<String, Object> root = new Yaml().load(in);
            Map<String, Object> spring = (Map<String, Object>) root.get("spring");
            Map<String, Object> ai = (Map<String, Object>) spring.get("ai");
            Map<String, Object> dashscope = (Map<String, Object>) ai.get("dashscope");
            return (String) dashscope.get("api-key");
        }
    }
}
