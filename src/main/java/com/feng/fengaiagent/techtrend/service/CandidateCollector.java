package com.feng.fengaiagent.techtrend.service;

import com.feng.fengaiagent.techtrend.model.RawItem;
import com.feng.fengaiagent.techtrend.source.InfoQSource;
import com.feng.fengaiagent.techtrend.source.OpenAiSource;
import com.feng.fengaiagent.techtrend.source.TrendSource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 候选收集：依次抓取全部信息源，合并后统一编号
 */
@Component
public class CandidateCollector {

    private final List<TrendSource> sources;

    public CandidateCollector() {
        this(List.of(new InfoQSource(), new OpenAiSource()));
    }

    public CandidateCollector(List<TrendSource> sources) {
        this.sources = sources;
    }

    /**
     * 抓取全部信息源，返回从 1 开始编号的候选条目
     *
     * @throws IOException 任何一个源请求失败
     */
    public List<RawItem> collect(ZonedDateTime generatedAt) throws IOException {
        List<RawItem> candidates = new ArrayList<>();
        for (TrendSource source : sources) {
            candidates.addAll(source.fetch(generatedAt));
        }
        for (int i = 0; i < candidates.size(); i++) {
            candidates.get(i).setId(i + 1);
        }
        return candidates;
    }
}
