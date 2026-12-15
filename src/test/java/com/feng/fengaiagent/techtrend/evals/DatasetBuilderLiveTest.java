package com.feng.fengaiagent.techtrend.evals;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.feng.fengaiagent.techtrend.model.RawItem;
import com.feng.fengaiagent.techtrend.model.Topic;
import com.feng.fengaiagent.techtrend.service.CandidateCollector;
import com.feng.fengaiagent.techtrend.source.TrendSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 评测数据集构建器：抓当天的真实候选，生成待标注的数据集骨架
 * <p>
 * 只发 HTTP 请求，不调模型，不花钱。需要联网，默认不跑；手动执行：
 * JAVA_HOME=F:/install/java/JDK-21 mvn -o test -Dtest='DatasetBuilderLiveTest' -Devals.live=true -DfailIfNoTests=false
 * <p>
 * 产出写到 -Devals.out 指定的文件（默认 tmp/evals/dataset-draft.json）。
 * 骨架里 expected 全是 borderline、reason 是空的，需要人工逐条改成
 * include / exclude / borderline 并写一句理由；同一事件的多篇报道标同一个 eventId。
 * 标注完成后把文件挪到 src/test/resources/techtrend/evals/ 并改名（如 dataset-v2.json）。
 */
@EnabledIfSystemProperty(named = "evals.live", matches = "true")
class DatasetBuilderLiveTest {

    @Test
    void buildDatasetDraft() throws IOException {
        List<RawItem> candidates = new CandidateCollector().collect(ZonedDateTime.now(TrendSource.ZONE)).candidates();

        List<EvalCase> cases = new ArrayList<>();
        for (RawItem item : candidates) {
            EvalCase c = new EvalCase();
            c.setId(item.getId());
            c.setSource(item.getSource());
            c.setTitle(item.getTitle());
            c.setUrl(item.getUrl());
            c.setPublishedAt(item.getPublishedAt().format(DigestItemTimeFormat.FORMATTER));
            c.setSummary(item.getSummary());
            c.setExpected(EvalCase.EXPECT_BORDERLINE);
            cases.add(c);
        }

        EvalDataset dataset = new EvalDataset(
                "draft-" + ZonedDateTime.now(TrendSource.ZONE).toLocalDate(),
                ZonedDateTime.now(TrendSource.ZONE).format(DigestItemTimeFormat.FORMATTER),
                List.of(new Topic("AI/大模型/Agent", "AI 公司、模型发布、Agent 产品与研究"),
                        new Topic("开源项目", "开源软件本身的版本发布、安全更新、重要讨论；讲某个网站或项目自己怎么搭建、怎么使用的实践文章不算")),
                cases);

        Path out = Path.of(System.getProperty("evals.out", "tmp/evals/dataset-draft.json"));
        Files.createDirectories(out.getParent());
        ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
        Files.writeString(out, mapper.writeValueAsString(dataset), StandardCharsets.UTF_8);
        System.out.printf("数据集骨架已写入 %s，共 %d 条候选，请逐条标注 expected/reason/eventId%n", out.toAbsolutePath(), cases.size());
    }
}
