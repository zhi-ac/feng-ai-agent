package com.feng.fengaiagent.manus.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.feng.fengaiagent.manus.agent.FengManus;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * AI 超级智能体的接口
 */
@RestController
@RequestMapping("/ai/manus")
public class ManusController {

    /**
     * 智能体为原型作用域，每次请求从这里取一个新的实例
     */
    @Resource
    private ObjectProvider<FengManus> fengManusProvider;

    @Resource
    private ObjectMapper objectMapper;

    /**
     * 流式调用 Manus 超级智能体
     * 推送四种带类型的事件，事件名分别为：thought（想法）、tool（工具结果）、finish（任务完成）、fail（运行出错）
     *
     * @param message
     * @return
     */
    @GetMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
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
}
