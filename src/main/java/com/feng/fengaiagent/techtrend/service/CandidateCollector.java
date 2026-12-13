package com.feng.fengaiagent.techtrend.service;

import com.feng.fengaiagent.techtrend.model.RawItem;
import com.feng.fengaiagent.techtrend.source.DevToSource;
import com.feng.fengaiagent.techtrend.source.HackerNewsSource;
import com.feng.fengaiagent.techtrend.source.InfoQSource;
import com.feng.fengaiagent.techtrend.source.OpenAiSource;
import com.feng.fengaiagent.techtrend.source.TrendSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 候选收集：依次抓取全部信息源，合并后统一编号
 * <p>
 * 降级（用户 12-13 批准）：单个源失败只记日志并跳过，用剩下的源继续生成。
 * 全部源都失败时本次生成失败、不写文件，因为没有任何数据的简报没有意义。
 */
@Slf4j
@Component
public class CandidateCollector {

    private final List<TrendSource> sources;

    public CandidateCollector() {
        this(List.of(new InfoQSource(), new OpenAiSource(), new HackerNewsSource(), new DevToSource()));
    }

    public CandidateCollector(List<TrendSource> sources) {
        this.sources = sources;
    }

    /**
     * 抓取全部信息源，返回从 1 开始编号的候选条目和失败的源名；失败的源被跳过
     *
     * @throws IOException 全部源都失败
     */
    public CollectResult collect(ZonedDateTime generatedAt) throws IOException {
        List<RawItem> candidates = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        for (TrendSource source : sources) {
            try {
                candidates.addAll(source.fetch(generatedAt));
            } catch (IOException e) {
                failed.add(source.name());
                log.warn("技术动向：源 {} 抓取失败，跳过：{}", source.name(), e.getMessage());
            }
        }
        if (candidates.isEmpty() && !failed.isEmpty()) {
            throw new IOException("全部信息源都抓取失败：" + String.join("、", failed));
        }
        for (int i = 0; i < candidates.size(); i++) {
            candidates.get(i).setId(i + 1);
        }
        return new CollectResult(candidates, failed);
    }
}
