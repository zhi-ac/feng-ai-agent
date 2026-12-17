package com.feng.fengaiagent.loveapp.guard;

import com.feng.fengaiagent.loveapp.LoveApp;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * loveapp 治理层装配。所有 Bean 只在 loveapp 内使用，不进 shared。
 */
@Configuration
@EnableConfigurationProperties(GuardProperties.class)
public class LoveAppGuardConfig {

    @Bean
    public AnswerCacheStore answerCacheStore(GuardProperties properties) {
        return new AnswerCacheStore(properties.getCacheMaxEntries(), properties.getCacheTtlHours());
    }

    @Bean
    public OverloadMonitor overloadMonitor(GuardProperties properties) {
        return new OverloadMonitor(properties);
    }

    @Bean
    public AdmissionGate admissionGate(GuardProperties properties, OverloadMonitor monitor) {
        AdmissionGate gate = new AdmissionGate(properties, monitor);
        gate.start();
        return gate;
    }

    @Bean
    public FallbackHandler fallbackHandler(LoveApp loveApp, AnswerCacheStore store, GuardProperties properties) {
        return new FallbackHandler(loveApp, store, properties);
    }
}