package com.feng.fengaiagent.loveapp.controller;

import com.feng.fengaiagent.loveapp.ReflectionApp;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 日常反思生成器的接口
 */
@RestController
@RequestMapping("/ai/reflection")
public class ReflectionController {

    @Resource
    private ReflectionApp reflectionApp;

    /**
     * Mini Reflection Generator
     * 用户输入一段日记或感受，生成 summary / key_emotion / gentle_next_step 三部分
     *
     * @param request 包含用户输入内容
     * @return 反思结果
     */
    @PostMapping("/generate")
    public ReflectionApp.ReflectionResult generateReflection(@RequestBody ReflectionRequest request) {
        return reflectionApp.generate(request.content());
    }

    /**
     * 反思请求 DTO
     */
    public record ReflectionRequest(String content) {
    }
}
