package com.feng.fengaiagent.techtrend.config;

import com.feng.fengaiagent.techtrend.service.CandidateCollector;
import com.feng.fengaiagent.techtrend.service.DigestSelector;
import com.feng.fengaiagent.techtrend.service.DigestService;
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
     * 简报服务；简报文件存在 tmp/tech-trend 下
     */
    @Bean
    public DigestService digestService(CandidateCollector candidateCollector, DigestSelector digestSelector,
                                       ObjectMapper objectMapper) {
        return new DigestService(candidateCollector, digestSelector, objectMapper, DigestService.DEFAULT_DIGEST_DIR);
    }
}
