package com.feng.fengaiagent.manus.controller;

import cn.hutool.core.util.StrUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.feng.fengaiagent.manus.agent.FengManus;
import com.feng.fengaiagent.manus.agent.context.ConversationStore;
import com.feng.fengaiagent.manus.agent.event.AgentEvent;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.Message;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * AI 超级智能体的接口。
 * 负责把内核报告的事件转成带名字的流式事件；内核本身不认识流式连接。
 */
@Slf4j
@RestController
@RequestMapping("/ai/manus")
public class ManusController {

    // 流式连接的超时时间
    private static final long SSE_TIMEOUT_MILLIS = 300000L; // 5 分钟

    /**
     * 智能体为原型作用域，每次请求从这里取一个新的实例
     */
    @Resource
    private ObjectProvider<FengManus> fengManusProvider;

    @Resource
    private ObjectMapper objectMapper;

    /**
     * 多轮会话记忆：记忆外置存储，智能体仍是每次请求新建的无状态执行器
     */
    @Resource
    private ConversationStore conversationStore;

    /**
     * 流式调用 Manus 超级智能体
     * 推送带类型的事件：conversation（会话 id，最先发）、thought（想法）、tool（工具结果）、finish（任务完成）、fail（运行出错）
     *
     * @param message        用户本轮任务
     * @param conversationId 会话 id；不传或已过期时新建会话，前端后续请求带上它实现多轮记忆
     */
    @GetMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter doChatWithManus(String message, String conversationId) {
        // 原型作用域：每次请求新建一个智能体实例；多轮记忆从外置存储取回灌入
        FengManus fengManus = fengManusProvider.getObject();
        String cid = StrUtil.isNotBlank(conversationId) && conversationStore.exists(conversationId)
                ? conversationId : conversationStore.create();
        List<Message> history = conversationStore.history(cid);
        if (!history.isEmpty()) {
            fengManus.getMessageList().addAll(history);
        }
        SseEmitter sseEmitter = new SseEmitter(SSE_TIMEOUT_MILLIS);
        // 先把会话 id 告诉前端（新会话或过期重建时前端要更新）
        sendRaw(sseEmitter, "conversation", Map.of("conversationId", cid));
        // 连接超时或者被客户端断开：让智能体做完当前这一步就停下，不再继续调用模型
        Runnable stopAgent = () -> {
            log.warn("流式连接已关闭，停止智能体");
            fengManus.stop();
        };
        sseEmitter.onTimeout(stopAgent);
        sseEmitter.onError(throwable -> stopAgent.run());
        sseEmitter.onCompletion(() -> fengManus.stop());
        // 把内核的四种事件翻译成前端监听的四个事件名。对应关系写死在这里，
        // 以后给内核的类改名不会影响前端
        fengManus.setEventListener(event -> {
            if (!send(sseEmitter, eventName(event), event)) {
                // 连接已经断了，后面的内容发不出去，让智能体做完当前这一步就停下
                stopAgent.run();
            }
        });
        // 任务结束时（无论成功还是出错）：把本轮消息存回会话存储，再关闭流式连接。
        // 压缩后的摘要消息就在列表里，下一轮取回时自然带着摘要
        fengManus.runAsync(message).whenComplete((unused, error) -> {
            if (error != null) {
                log.error("智能体任务异常结束", error);
            }
            try {
                conversationStore.save(cid, fengManus.getMessageList());
            } catch (Exception e) {
                log.warn("会话记忆保存失败，下一轮将从当前状态重新开始：{}", e.getMessage());
            }
            sseEmitter.complete();
        });
        return sseEmitter;
    }

    /**
     * 内核事件到前端事件名的对应关系
     */
    static String eventName(AgentEvent event) {
        return switch (event) {
            case AgentEvent.Thought ignored -> "thought";
            case AgentEvent.Tool ignored -> "tool";
            case AgentEvent.Finish ignored -> "finish";
            case AgentEvent.Fail ignored -> "fail";
        };
    }

    /**
     * 发送一条带名字的流式事件。发送失败（通常是连接已经断开）只记录日志并返回 false，
     * 不能让异常传回内核、打断任务的收尾。
     *
     * @return 是否发送成功
     */
    private boolean send(SseEmitter sseEmitter, String eventName, AgentEvent event) {
        return sendRaw(sseEmitter, eventName, event);
    }

    /**
     * 发送任意可序列化载荷的流式事件（内核事件之外的协议消息，如会话 id）
     */
    private boolean sendRaw(SseEmitter sseEmitter, String eventName, Object payload) {
        try {
            sseEmitter.send(SseEmitter.event()
                    .name(eventName)
                    .data(objectMapper.writeValueAsString(payload), MediaType.APPLICATION_JSON));
            return true;
        } catch (IOException | IllegalStateException e) {
            log.warn("流式事件发送失败，事件类型：{}，原因：{}", eventName, e.getMessage());
            return false;
        }
    }
}
