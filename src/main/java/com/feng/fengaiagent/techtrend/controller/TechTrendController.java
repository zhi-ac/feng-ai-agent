package com.feng.fengaiagent.techtrend.controller;

import com.feng.fengaiagent.techtrend.model.Digest;
import com.feng.fengaiagent.techtrend.model.Topic;
import com.feng.fengaiagent.techtrend.service.DigestService;
import com.feng.fengaiagent.techtrend.service.TopicStore;
import com.feng.fengaiagent.techtrend.service.TopicsInvalidException;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 技术动向接口
 */
@Slf4j
@RestController
@RequestMapping("/ai/tech-trend")
public class TechTrendController {

    @Resource
    private DigestService digestService;

    @Resource
    private TopicStore topicStore;

    /**
     * 今天的简报：当天的文件存在就直接返回，不存在就生成后返回
     */
    @GetMapping("/today")
    public Digest today() {
        return digestService.today();
    }

    /**
     * 重新生成今天的简报并覆盖
     */
    @PostMapping("/today/regenerate")
    public Digest regenerate() {
        return digestService.regenerate();
    }

    /**
     * 主题配置：当前生效的主题 + 推荐主题（前端一键添加用）
     */
    @GetMapping("/topics")
    public Map<String, List<Topic>> topics() {
        return Map.of("topics", topicStore.load(), "presets", TopicStore.PRESET_TOPICS);
    }

    /**
     * 保存主题：整体替换，校验不通过返回 400 且不落盘
     */
    @PutMapping("/topics")
    public List<Topic> saveTopics(@RequestBody List<Topic> topics) {
        return topicStore.save(topics);
    }

    /**
     * 主题不合法：400，把原因给前端显示在设置弹窗里
     */
    @ExceptionHandler(TopicsInvalidException.class)
    public ResponseEntity<Map<String, String>> invalidTopics(TopicsInvalidException e) {
        return ResponseEntity.badRequest().body(Map.of("message", String.valueOf(e.getMessage())));
    }

    /**
     * 生成失败：接口报错，由前端显示失败和"重新生成"按钮
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> fail(Exception e) {
        log.error("技术动向：本次请求失败", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", String.valueOf(e.getMessage())));
    }
}
