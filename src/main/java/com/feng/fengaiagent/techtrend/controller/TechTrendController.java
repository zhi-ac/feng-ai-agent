package com.feng.fengaiagent.techtrend.controller;

import com.feng.fengaiagent.shared.auth.AuthUser;
import com.feng.fengaiagent.shared.auth.CurrentUser;
import com.feng.fengaiagent.shared.quota.QuotaService;
import com.feng.fengaiagent.shared.quota.QuotaStore;
import com.feng.fengaiagent.techtrend.model.Digest;
import com.feng.fengaiagent.techtrend.model.Topic;
import com.feng.fengaiagent.techtrend.model.WeeklyDigest;
import com.feng.fengaiagent.techtrend.service.DigestService;
import com.feng.fengaiagent.techtrend.service.TopicStore;
import com.feng.fengaiagent.techtrend.service.TopicsInvalidException;
import com.feng.fengaiagent.techtrend.service.WeeklyService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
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

    @Resource
    private WeeklyService weeklyService;

    @Resource
    private QuotaService quotaService;

    private ResponseEntity<Map<String, String>> quotaExceeded() {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(Map.of("message", QuotaService.exceededMessage(QuotaStore.Kind.TASK)));
    }

    /**
     * 今天的简报：文件存在直接返回（读缓存不花钱、不扣额度）；
     * 不存在时登录用户触发生成（计任务额度），游客返回 204（匿名不能触发模型调用）
     */
    @GetMapping("/today")
    public ResponseEntity<?> today() {
        Digest existing = digestService.readTodayOnly();
        if (existing != null) {
            return ResponseEntity.ok(existing);
        }
        Long userId = CurrentUser.idOrNull();
        if (userId == null) {
            return ResponseEntity.noContent().build();
        }
        AuthUser user = CurrentUser.require();
        if (!quotaService.tryAcquire(user.id(), user.tier(), QuotaStore.Kind.TASK)) {
            return quotaExceeded();
        }
        return ResponseEntity.ok(digestService.today());
    }

    /**
     * 重新生成今天的简报并覆盖（登录 + 任务额度）
     */
    @PostMapping("/today/regenerate")
    public ResponseEntity<?> regenerate() {
        AuthUser user = CurrentUser.require();
        if (!quotaService.tryAcquire(user.id(), user.tier(), QuotaStore.Kind.TASK)) {
            return quotaExceeded();
        }
        return ResponseEntity.ok(digestService.regenerate());
    }

    /**
     * 归档：已有的简报日期，从新到旧
     */
    @GetMapping("/archive")
    public List<String> archive() {
        return digestService.archiveDates().stream().map(LocalDate::toString).toList();
    }

    /**
     * 归档里指定一天的简报；没有这一天返回 404
     */
    @GetMapping("/archive/{date}")
    public ResponseEntity<Digest> archiveOf(@PathVariable String date) {
        LocalDate parsed;
        try {
            parsed = LocalDate.parse(date);
        } catch (DateTimeParseException e) {
            return ResponseEntity.badRequest().build();
        }
        Digest digest = digestService.read(parsed);
        return digest == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(digest);
    }

    /**
     * 本周综述：缓存存在直接返回（不扣额度）；不存在时登录用户触发聚合（计任务额度），
     * 游客返回 204。日报不足 {@link WeeklyService#MIN_DAYS} 天时同样 204，前端提示"数据还不够"
     */
    @GetMapping("/weekly")
    public ResponseEntity<?> weekly() {
        WeeklyDigest existing = weeklyService.readCurrentOnly();
        if (existing != null) {
            return ResponseEntity.ok(existing);
        }
        Long userId = CurrentUser.idOrNull();
        if (userId == null) {
            return ResponseEntity.noContent().build();
        }
        AuthUser user = CurrentUser.require();
        if (!quotaService.tryAcquire(user.id(), user.tier(), QuotaStore.Kind.TASK)) {
            return quotaExceeded();
        }
        WeeklyDigest weekly = weeklyService.current();
        return weekly == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(weekly);
    }

    /**
     * 重新聚合本周综述并覆盖缓存（登录 + 任务额度）；日报不足时同样返回 204
     */
    @PostMapping("/weekly/regenerate")
    public ResponseEntity<?> regenerateWeekly() {
        AuthUser user = CurrentUser.require();
        if (!quotaService.tryAcquire(user.id(), user.tier(), QuotaStore.Kind.TASK)) {
            return quotaExceeded();
        }
        WeeklyDigest weekly = weeklyService.regenerate();
        return weekly == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(weekly);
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
