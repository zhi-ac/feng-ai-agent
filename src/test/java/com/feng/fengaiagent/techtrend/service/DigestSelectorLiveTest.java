package com.feng.fengaiagent.techtrend.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.alibaba.cloud.ai.dashscope.api.DashScopeApi;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatModel;
import com.feng.fengaiagent.techtrend.model.DigestItem;
import com.feng.fengaiagent.techtrend.model.RawItem;
import com.feng.fengaiagent.techtrend.source.TrendSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * 模型判断的联网实测：抓当天候选，调用真实模型若干次，记录输出能否稳定通过校验
 * <p>
 * 需要联网并会产生模型调用费用，所以默认不跑；手动验证时加上 -Dtechtrend.live=true。
 * 会读取 application-local.yml 里的模型密钥（只在内存里使用，不输出）。
 * 调用次数可用 -Dtechtrend.runs=N 调整，默认 5 次；对比别的模型用 -Dtechtrend.model=xxx。
 */
@EnabledIfSystemProperty(named = "techtrend.live", matches = "true")
class DigestSelectorLiveTest {

    @Test
    void select_realModelOutputPassesValidationEveryTime() throws IOException {
        // 把模型的原始输出打到测试报告里，便于人工检查
        ((Logger) LoggerFactory.getLogger(DigestSelector.class)).setLevel(Level.DEBUG);

        // 默认用方案约定的模型；可用 -Dtechtrend.model=xxx 换成别的模型做对比
        String model = System.getProperty("techtrend.model", DigestSelector.MODEL);
        ChatClient chatClient = ChatClient.builder(new DashScopeChatModel(new DashScopeApi(dashscopeApiKey()))).build();
        DigestSelector selector = new DigestSelector(chatClient, model);

        long start = System.nanoTime();
        List<RawItem> candidates = new CandidateCollector().collect(ZonedDateTime.now(TrendSource.ZONE)).candidates();
        double fetchSeconds = (System.nanoTime() - start) / 1_000_000_000.0;

        int runs = Integer.getInteger("techtrend.runs", 5);
        int passed = 0;
        StringBuilder report = new StringBuilder();
        for (int i = 1; i <= runs; i++) {
            long callStart = System.nanoTime();
            try {
                List<DigestItem> items = selector.select(candidates, TopicStore.INITIAL_TOPICS);
                passed++;
                long merged = items.stream().filter(item -> item.getStories().size() > 1).count();
                int mostStories = items.stream().mapToInt(item -> item.getStories().size()).max().orElse(0);
                report.append(String.format("第 %d 次：通过，输出 %d 条（其中合并条目 %d 条，单条最多 %d 篇报道）%n",
                        i, items.size(), merged, mostStories));
                // 分源统计，用于确认新加的源（HackerNews、dev.to）真的能被选上，而不是被模型全丢
                Map<String, Long> bySource = items.stream()
                        .flatMap(item -> item.getStories().stream())
                        .collect(java.util.stream.Collectors.groupingBy(
                                story -> story.getSource(), java.util.TreeMap::new,
                                java.util.stream.Collectors.counting()));
                report.append("    入选来源：").append(bySource).append('\n');
                for (DigestItem item : items) {
                    report.append(String.format("    [%s] %s（%d 篇报道）%n",
                            String.join("、", item.getTags()), item.getPoint(), item.getStories().size()));
                }
            } catch (Exception e) {
                report.append(String.format("第 %d 次：失败（%s）：%s%n", i, e.getClass().getSimpleName(), e.getMessage()));
            }
            report.append(String.format("    模型判断耗时 %.1f 秒%n", (System.nanoTime() - callStart) / 1_000_000_000.0));
        }

        System.out.printf("%n========== 模型判断实测（%s）==========%n候选 %d 条（分源：%s），抓取 %.1f 秒，提示词约 %d 字%n%s通过 %d / %d 次%n",
                model, candidates.size(), candidatesBySource(candidates), fetchSeconds, promptChars(candidates), report, passed, runs);

        assertFalse(candidates.isEmpty());
        assertEquals(runs, passed, "有调用没有通过校验，详见上面的实测报告");
    }

    private static String candidatesBySource(List<RawItem> candidates) {
        Map<String, Long> bySource = candidates.stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        RawItem::getSource, java.util.TreeMap::new, java.util.stream.Collectors.counting()));
        return bySource.toString();
    }

    private static int promptChars(List<RawItem> candidates) {
        int chars = 0;
        for (RawItem item : candidates) {
            chars += String.valueOf(item.getTitle()).length() + String.valueOf(item.getSummary()).length() + 20;
        }
        return chars;
    }

    /** 从本地配置里读取模型密钥 */
    @SuppressWarnings("unchecked")
    private static String dashscopeApiKey() throws IOException {
        try (InputStream in = DigestSelectorLiveTest.class.getResourceAsStream("/application-local.yml")) {
            Map<String, Object> root = new Yaml().load(in);
            Map<String, Object> spring = (Map<String, Object>) root.get("spring");
            Map<String, Object> ai = (Map<String, Object>) spring.get("ai");
            Map<String, Object> dashscope = (Map<String, Object>) ai.get("dashscope");
            return (String) dashscope.get("api-key");
        }
    }
}
