package com.feng.fengaiagent.techtrend.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.feng.fengaiagent.techtrend.model.Topic;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 主题配置的存取：用户设置，随仓库带预设（data/tech-trend/topics.json 入库，普通跟踪，改动由用户决定是否提交）
 * <p>
 * 一切以文件为准；文件缺失（如误删）时用初始两个主题重建。
 * 文件读不出来时报错而不是静默重建，防止用户设置被悄悄覆盖。
 * 写入用临时文件加原子替换，避免写一半掉电得到坏 JSON。
 */
@Slf4j
public class TopicStore {

    /** 主题名长度限制（字符数）。个数不设上限（2026-12-13 用户决定） */
    public static final int NAME_MIN = 2;
    public static final int NAME_MAX = 20;

    /** 归属说明长度上限（字符数），可选 */
    public static final int GUIDANCE_MAX = 100;

    /** 初始主题：仓库已带预设文件，这里只作文件缺失时的重建值；口径沿用 §12.3/§12.6/§14.4 */
    public static final List<Topic> INITIAL_TOPICS = List.of(
            new Topic("AI/大模型/Agent", "AI 公司或 AI 工具（如 OpenAI）的模型发布、Agent 产品与研究都算"),
            // 排除口径是评测暴露的缺陷（eval-report §4.3）：模型会把前端迁移、建站实践塞进「开源项目」当兜底筐
            new Topic("开源项目", "开源软件本身的版本发布、安全更新、重要讨论都算；讲某个网站或项目自己怎么搭建、怎么使用的实践文章不算"));

    /** 推荐主题：前端一键添加用；覆盖强弱按现有四源的内容特点标注（§13.3） */
    public static final List<Topic> PRESET_TOPICS = List.of(
            new Topic("AI/大模型/Agent", INITIAL_TOPICS.get(0).getGuidance()),
            new Topic("开源项目", INITIAL_TOPICS.get(1).getGuidance()),
            new Topic("Java 后端", "JVM 生态、Spring、后端框架与中间件的发布和重要进展"),
            new Topic("前端", "前端框架、浏览器、工程化"),
            new Topic("云原生与基础设施", "Kubernetes、数据库、云平台、运维"),
            new Topic("安全动态", "漏洞披露、供应链安全、攻击事件"),
            new Topic("芯片与算力", "GPU/芯片、算力硬件、性能"),
            new Topic("开发者工具", "IDE、CLI、CI/CD、效率工具"));

    private final Path file;

    private final ObjectMapper objectMapper;

    public TopicStore(Path dataDir, ObjectMapper objectMapper) {
        this.file = dataDir.resolve("tech-trend").resolve("topics.json");
        this.objectMapper = objectMapper;
    }

    /**
     * 当前生效的主题：一切以文件为准；文件缺失（正常部署不会发生，仓库自带）时用初始主题重建
     */
    public synchronized List<Topic> load() {
        if (!Files.exists(file)) {
            log.info("技术动向：主题文件缺失，用初始主题重建：{}", file);
            return save(INITIAL_TOPICS);
        }
        List<Topic> topics;
        try {
            topics = objectMapper.readValue(Files.readString(file, StandardCharsets.UTF_8),
                    new TypeReference<List<Topic>>() {});
        } catch (IOException e) {
            throw new UncheckedIOException("读取主题配置失败：" + file, e);
        }
        // 文件里的内容也过一遍校验：手改坏了要报错，不能带着非法主题去生成
        return normalize(topics);
    }

    /**
     * 保存主题：先整体校验，通过后原子替换文件；任何不合法都不落盘
     *
     * @throws TopicsInvalidException 主题不合法
     */
    public synchronized List<Topic> save(List<Topic> topics) {
        List<Topic> normalized = normalize(topics);
        try {
            Files.createDirectories(file.getParent());
            Path tmp = Files.createTempFile(file.getParent(), "topics-", ".tmp");
            try {
                Files.writeString(tmp, objectMapper.writeValueAsString(normalized), StandardCharsets.UTF_8);
                try {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("写入主题配置失败：" + file, e);
        }
        log.info("技术动向：主题已保存，共 {} 个：{}", normalized.size(),
                normalized.stream().map(Topic::getName).toList());
        return normalized;
    }

    /**
     * 校验并规范化：去首尾空白、去重（保序）、名称与说明限长；至少一个，个数不设上限
     */
    public static List<Topic> normalize(List<Topic> topics) {
        if (topics == null || topics.isEmpty()) {
            throw new TopicsInvalidException("至少要保留一个主题");
        }
        List<Topic> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Topic topic : topics) {
            if (topic == null || topic.getName() == null) {
                throw new TopicsInvalidException("主题名不能为空");
            }
            String name = topic.getName().trim();
            if (name.length() < NAME_MIN || name.length() > NAME_MAX) {
                throw new TopicsInvalidException("主题名需要 " + NAME_MIN + "～" + NAME_MAX + " 个字：" + name);
            }
            if (!seen.add(name)) {
                throw new TopicsInvalidException("主题重复：" + name);
            }
            String guidance = topic.getGuidance() == null ? "" : topic.getGuidance().trim();
            if (guidance.length() > GUIDANCE_MAX) {
                throw new TopicsInvalidException("归属说明最多 " + GUIDANCE_MAX + " 个字：" + name);
            }
            result.add(new Topic(name, guidance));
        }
        return result;
    }
}
