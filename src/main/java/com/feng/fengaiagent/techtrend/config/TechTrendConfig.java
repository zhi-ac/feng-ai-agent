package com.feng.fengaiagent.techtrend.config;

import com.feng.fengaiagent.techtrend.service.CandidateCollector;
import com.feng.fengaiagent.techtrend.service.DigestSelector;
import com.feng.fengaiagent.techtrend.service.DigestService;
import com.feng.fengaiagent.techtrend.service.TopicStore;
import com.feng.fengaiagent.techtrend.service.WeeklySelector;
import com.feng.fengaiagent.techtrend.service.WeeklyService;
import com.feng.fengaiagent.techtrend.store.DocumentStore;
import com.feng.fengaiagent.techtrend.store.FileDocumentStore;
import com.feng.fengaiagent.techtrend.store.JdbcDocumentStore;
import com.feng.fengaiagent.shared.AppPaths;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Path;

/**
 * 技术动向模块的装配。
 * <p>
 * 简报/周报存储按 app.techtrend.store 切换：jdbc（默认，PostgreSQL 的 tech_trend_document 表）
 * / file（兜底，仍存 tmp/tech-trend/，仅开发调试）。主题配置不受此开关影响，始终存文件（§13.6）。
 */
@Slf4j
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
     * 日报文档存储。首次切到 jdbc 时把 tmp/tech-trend/ 下的历史日报一次性迁进库（只补缺，不覆盖已有行）
     */
    @Bean
    public DocumentStore digestDocumentStore(@Value("${app.techtrend.store:jdbc}") String store,
                                             JdbcTemplate jdbcTemplate, AppPaths appPaths, ObjectMapper objectMapper) {
        return documentStore(store, jdbcTemplate, appPaths.tmpPath().resolve("tech-trend"), "digest", objectMapper);
    }

    /**
     * 周报文档存储。同样一次性迁移 tmp/tech-trend/weekly/ 下的历史周报
     */
    @Bean
    public DocumentStore weeklyDocumentStore(@Value("${app.techtrend.store:jdbc}") String store,
                                             JdbcTemplate jdbcTemplate, AppPaths appPaths, ObjectMapper objectMapper) {
        return documentStore(store, jdbcTemplate, appPaths.tmpPath().resolve("tech-trend").resolve("weekly"),
                "weekly", objectMapper);
    }

    private DocumentStore documentStore(String store, JdbcTemplate jdbcTemplate, Path legacyDir, String kind,
                                        ObjectMapper objectMapper) {
        if ("file".equalsIgnoreCase(store)) {
            return new FileDocumentStore(legacyDir);
        }
        DocumentStore jdbcStore = new JdbcDocumentStore(jdbcTemplate, kind);
        migrateLegacyFiles(new FileDocumentStore(legacyDir), jdbcStore, kind, legacyDir, objectMapper);
        return jdbcStore;
    }

    /**
     * 一次性迁移：旧文件里有、库里没有的键才写入，库里已有的不覆盖（以库为准）。
     * 只认键是合法日期/周号的文件（日报目录下的杂项文件不迁）。
     * 迁移不删旧文件；单个坏文件跳过，不阻断启动（缓存本来就可丢弃）。
     */
    private void migrateLegacyFiles(FileDocumentStore legacy, DocumentStore target, String kind, Path legacyDir,
                                    ObjectMapper objectMapper) {
        int migrated = 0;
        for (String key : legacy.keys()) {
            if (!isKeyOfKind(key, kind)) {
                continue;
            }
            try {
                if (target.load(key) != null) {
                    continue;
                }
                String json = legacy.load(key);
                // 先确认是合法 JSON 再入库，坏文件跳过
                objectMapper.readTree(json);
                target.save(key, json);
                migrated++;
            } catch (Exception e) {
                log.warn("技术动向：迁移历史{} {} 失败，跳过：{}", kind, key, e.getMessage());
            }
        }
        if (migrated > 0) {
            log.info("技术动向：已把 {} 份历史{}从 {} 迁入数据库", migrated, kind, legacyDir);
        }
    }

    /** 日报的键是日期（2026-12-20），周报的键是 ISO 周号（2026-W51） */
    private static boolean isKeyOfKind(String key, String kind) {
        try {
            if ("digest".equals(kind)) {
                java.time.LocalDate.parse(key);
            } else {
                return key.matches("\\d{4}-W\\d{2}");
            }
            return true;
        } catch (java.time.format.DateTimeParseException e) {
            return false;
        }
    }

    /**
     * 简报服务；生产存 PostgreSQL（digestDocumentStore），app.techtrend.store=file 时退回文件
     */
    @Bean
    public DigestService digestService(CandidateCollector candidateCollector, DigestSelector digestSelector,
                                       TopicStore topicStore, ObjectMapper objectMapper, DocumentStore digestDocumentStore) {
        return new DigestService(candidateCollector, digestSelector, topicStore, objectMapper, digestDocumentStore);
    }

    /**
     * 周报聚合模型调用；和日报用同一个模型
     */
    @Bean
    public WeeklySelector weeklySelector(ChatModel dashscopeChatModel) {
        return new WeeklySelector(ChatClient.builder(dashscopeChatModel).build(), WeeklySelector.MODEL);
    }

    /**
     * 周报服务；生产存 PostgreSQL（weeklyDocumentStore），app.techtrend.store=file 时退回文件
     */
    @Bean
    public WeeklyService weeklyService(DigestService digestService, WeeklySelector weeklySelector,
                                       TopicStore topicStore, ObjectMapper objectMapper, DocumentStore weeklyDocumentStore) {
        return new WeeklyService(digestService, weeklySelector, topicStore, objectMapper, weeklyDocumentStore);
    }
}
