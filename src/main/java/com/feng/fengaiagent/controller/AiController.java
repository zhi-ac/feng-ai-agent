package com.feng.fengaiagent.controller;

import com.feng.fengaiagent.agent.FengManus;
import com.feng.fengaiagent.app.LoveApp;
import com.feng.fengaiagent.app.ReflectionApp;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.io.UncheckedIOException;

@RestController
@RequestMapping("/ai")
public class AiController {

    @Resource
    private LoveApp loveApp;

    @Resource
    private ReflectionApp reflectionApp;

    /**
     * 智能体为原型作用域，每次请求从这里取一个新的实例
     */
    @Resource
    private ObjectProvider<FengManus> fengManusProvider;

    @Resource
    private ObjectMapper objectMapper;

    /**
     * 同步调用 AI 恋爱大师应用
     *
     * @param message
     * @param chatId
     * @return
     */
    @GetMapping("/love_app/chat/sync")
    public String doChatWithLoveAppSync(String message, String chatId) {
        return loveApp.doChat(message, chatId);
    }

    /**
     * SSE 流式调用 AI 恋爱大师应用
     *
     * @param message
     * @param chatId
     * @return
     */
    @GetMapping(value = "/love_app/chat/sse", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> doChatWithLoveAppSSE(String message, String chatId) {
        return loveApp.doChatByStream(message, chatId);
    }

    /**
     * SSE 流式调用 AI 恋爱大师应用
     *
     * @param message
     * @param chatId
     * @return
     */
    @GetMapping(value = "/love_app/chat/server_sent_event")
    public Flux<ServerSentEvent<String>> doChatWithLoveAppServerSentEvent(String message, String chatId) {
        return loveApp.doChatByStream(message, chatId)
                .map(chunk -> ServerSentEvent.<String>builder()
                        .data(chunk)
                        .build());
    }

    /**
     * SSE 流式调用 AI 恋爱大师应用
     *
     * @param message
     * @param chatId
     * @return
     */
    @GetMapping(value = "/love_app/chat/sse_emitter")
    public SseEmitter doChatWithLoveAppServerSseEmitter(String message, String chatId) {
        // 创建一个超时时间较长的 SseEmitter
        SseEmitter sseEmitter = new SseEmitter(180000L); // 3 分钟超时
        // 获取 Flux 响应式数据流并且直接通过订阅推送给 SseEmitter
        loveApp.doChatByStream(message, chatId)
                .subscribe(chunk -> {
                    try {
                        sseEmitter.send(chunk);
                    } catch (IOException e) {
                        sseEmitter.completeWithError(e);
                    }
                }, sseEmitter::completeWithError, sseEmitter::complete);
        // 返回
        return sseEmitter;
    }

    /**
     * 流式调用 Manus 超级智能体
     * 推送四种带类型的事件，事件名分别为：thought（想法）、tool（工具结果）、finish（任务完成）、fail（运行出错）
     *
     * @param message
     * @return
     */
    @GetMapping(value = "/manus/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter doChatWithManus(String message) {
        // 原型作用域：每次请求新建一个智能体，对话记录互不影响
        FengManus fengManus = fengManusProvider.getObject();
        SseEmitter sseEmitter = new SseEmitter(300000L); // 5 分钟超时
        // 把智能体事件转成带类型的流式事件，前端按事件名分别处理
        fengManus.setEventListener(event -> {
            try {
                String eventName = event.getClass().getSimpleName().toLowerCase();
                sseEmitter.send(SseEmitter.event()
                        .name(eventName)
                        .data(objectMapper.writeValueAsString(event), MediaType.APPLICATION_JSON));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        return fengManus.runStream(message, sseEmitter);
    }

    /**
     * Mini Reflection Generator
     * 用户输入一段日记或感受，生成 summary / key_emotion / gentle_next_step 三部分
     *
     * @param request 包含用户输入内容
     * @return 反思结果
     */
    @PostMapping("/reflection/generate")
    public ReflectionApp.ReflectionResult generateReflection(@RequestBody ReflectionRequest request) {
        return reflectionApp.generate(request.content());
    }

    /**
     * 反思请求 DTO
     */
    public record ReflectionRequest(String content) {
    }
}
