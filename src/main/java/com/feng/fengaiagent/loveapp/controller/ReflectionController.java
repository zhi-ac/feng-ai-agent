package com.feng.fengaiagent.loveapp.controller;

import com.feng.fengaiagent.loveapp.ReflectionApp;
import com.feng.fengaiagent.shared.auth.AuthUser;
import com.feng.fengaiagent.shared.auth.CurrentUser;
import com.feng.fengaiagent.shared.quota.QuotaService;
import com.feng.fengaiagent.shared.quota.QuotaStore;
import jakarta.annotation.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 日常反思生成器的接口（登录 + 对话额度）
 */
@RestController
@RequestMapping("/ai/reflection")
public class ReflectionController {

    @Resource
    private ReflectionApp reflectionApp;

    @Resource
    private QuotaService quotaService;

    /**
     * Mini Reflection Generator
     * 用户输入一段日记或感受，生成 summary / key_emotion / gentle_next_step 三部分
     *
     * @param request 包含用户输入内容
     * @return 反思结果
     */
    @PostMapping("/generate")
    public ResponseEntity<?> generateReflection(@RequestBody ReflectionRequest request) {
        AuthUser user = CurrentUser.require();
        if (!quotaService.tryAcquire(user.id(), user.tier(), QuotaStore.Kind.CHAT)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("message", QuotaService.exceededMessage(QuotaStore.Kind.CHAT)));
        }
        return ResponseEntity.ok(reflectionApp.generate(request.content()));
    }

    /**
     * 反思请求 DTO
     */
    public record ReflectionRequest(String content) {
    }
}
