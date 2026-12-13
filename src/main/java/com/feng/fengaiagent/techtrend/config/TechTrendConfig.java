package com.feng.fengaiagent.techtrend.config;

import com.feng.fengaiagent.techtrend.service.CandidateCollector;
import com.feng.fengaiagent.techtrend.service.DigestSelector;
import com.feng.fengaiagent.techtrend.service.DigestService;
import com.feng.fengaiagent.techtrend.service.TopicStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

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
     * 主题配置：用户设置，存独立数据目录 app.data-dir（默认 ./data），不放 tmp/（§13.6）。
     * 上线时把 app.data-dir 指向持久化卷，否则容器重建会丢设置。
     */
    @Bean
    public TopicStore topicStore(@Value("${app.data-dir:${user.dir}/data}") String dataDir,
                                 ObjectMapper objectMapper) {
        return new TopicStore(Path.of(dataDir), objectMapper);
    }

    /**
     * 简报服务；简报是缓存，文件仍在 tmp/tech-trend 下
     */
    @Bean
    public DigestService digestService(CandidateCollector candidateCollector, DigestSelector digestSelector,
                                       TopicStore topicStore, ObjectMapper objectMapper) {
        return new DigestService(candidateCollector, digestSelector, topicStore, objectMapper,
                DigestService.DEFAULT_DIGEST_DIR);
    }
}
