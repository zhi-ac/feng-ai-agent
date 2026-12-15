package com.feng.fengaiagent.techtrend.config;

import com.feng.fengaiagent.techtrend.service.CandidateCollector;
import com.feng.fengaiagent.techtrend.service.DigestSelector;
import com.feng.fengaiagent.techtrend.service.DigestService;
import com.feng.fengaiagent.techtrend.service.TopicStore;
import com.feng.fengaiagent.techtrend.service.WeeklySelector;
import com.feng.fengaiagent.techtrend.service.WeeklyService;
import com.feng.fengaiagent.shared.AppPaths;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 技术动向模块的装配
 */
@Configuration
public class TechTrendConfig {

    /**
     * 模型判断；用哪个模型由 DigestSelector 在每次请求里显式指定
     */
    @Bean
    public DigestSelector digestSelector(ChatModel dashscopeChatModel) {
        return new DigestSelector(ChatClient.builder(dashscopeChatModel).build(), DigestSelector.MODEL);
    }

    /**
     * 主题配置：用户设置，存独立的数据目录（app.data-dir），不放临时目录（§13.6）。
     * 上线时把 app.data-dir 指向持久化卷，否则容器重建会丢设置。
     */
    @Bean
    public TopicStore topicStore(AppPaths appPaths, ObjectMapper objectMapper) {
        return new TopicStore(appPaths.dataDir(), objectMapper);
    }

    /**
     * 简报服务；简报是缓存，文件仍在临时目录的 tech-trend 子目录下
     */
    @Bean
    public DigestService digestService(CandidateCollector candidateCollector, DigestSelector digestSelector,
                                       TopicStore topicStore, ObjectMapper objectMapper, AppPaths appPaths) {
        return new DigestService(candidateCollector, digestSelector, topicStore, objectMapper,
                appPaths.tmpPath().resolve("tech-trend"));
    }

    /**
     * 周报聚合模型调用；和日报用同一个模型
     */
    @Bean
    public WeeklySelector weeklySelector(ChatModel dashscopeChatModel) {
        return new WeeklySelector(ChatClient.builder(dashscopeChatModel).build(), WeeklySelector.MODEL);
    }

    /**
     * 周报服务；周报也是缓存，存在临时目录的 tech-trend/weekly 子目录下
     */
    @Bean
    public WeeklyService weeklyService(DigestService digestService, WeeklySelector weeklySelector,
                                       TopicStore topicStore, ObjectMapper objectMapper, AppPaths appPaths) {
        return new WeeklyService(digestService, weeklySelector, topicStore, objectMapper,
                appPaths.tmpPath().resolve("tech-trend").resolve("weekly"));
    }
}
