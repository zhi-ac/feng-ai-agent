package com.feng.fengaiagent.loveapp.controller;

import com.feng.fengaiagent.loveapp.LoveApp;
import com.feng.fengaiagent.loveapp.guard.AdmissionGate;
import com.feng.fengaiagent.loveapp.guard.FallbackHandler;
import com.feng.fengaiagent.loveapp.guard.GuardProperties;
import jakarta.annotation.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;

import java.io.IOException;

/**
 * AI 恋爱大师的接口。
 * <p>
 * 治理链路：准入（优先级排队 + 过载丢免费）→ 缓存 Advisor（首问命中直接回放）
 * → 主模型（失败/超时降级：缓存兜底 → 小模型）→ SSE 流式返回。
 * tier 参数模拟付费/免费（本期无真实计费，机制演示）。
 * <p>
 * 兼容说明：/chat/sse 原本返回 Flux&lt;String&gt;（无名 data 事件），现统一为
 * Flux&lt;ServerSentEvent&gt; 以便携带 busy/degraded 事件名；正常内容仍是无名 data 事件，
 * 前端 EventSource 的 onmessage 行为不变。
 */
@RestController
@RequestMapping("/ai/love_app")
public class LoveAppController {

    @Resource
    private LoveApp loveApp;

    @Resource
    private AdmissionGate admissionGate;

    @Resource
    private FallbackHandler fallbackHandler;

    @Resource
    private GuardProperties guardProperties;

    /**
     * 同步调用 AI 恋爱大师应用
     */
    @GetMapping("/chat/sync")
    public String doChatWithLoveAppSync(String message, String chatId,
                                        @RequestParam(defaultValue = "free") String tier) {
        if (!guardProperties.isEnabled()) {
            return loveApp.doChat(message, chatId);
        }
        return admissionGate.withAdmission(AdmissionGate.Tier.of(tier),
                () -> loveApp.doChat(message, chatId),
                () -> "系统繁忙，请稍后再试");
    }

    /**
     * SSE 流式调用 AI 恋爱大师应用。
     * 过载拒绝用 busy 事件通知（EventSource 收不到 429 状态码）；
     * 降级用 degraded 事件标注答案来源。
     */
    @GetMapping(value = "/chat/sse", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> doChatWithLoveAppSSE(String message, String chatId,
                                                              @RequestParam(defaultValue = "free") String tier) {
        return guardedStream(message, chatId, tier);
    }

    /**
     * SSE 流式调用（ServerSentEvent 形式，与 /chat/sse 等价，保留兼容）
     */
    @GetMapping(value = "/chat/server_sent_event", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> doChatWithLoveAppServerSentEvent(String message, String chatId,
                                                                          @RequestParam(defaultValue = "free") String tier) {
        return guardedStream(message, chatId, tier);
    }

    /**
     * SSE 流式调用（SseEmitter 形式，保留兼容）
     */
    @GetMapping(value = "/chat/sse_emitter")
    public SseEmitter doChatWithLoveAppServerSseEmitter(String message, String chatId,
                                                        @RequestParam(defaultValue = "free") String tier) {
        SseEmitter sseEmitter = new SseEmitter(180000L); // 3 分钟超时
        AdmissionGate.Admission admission = admissionGate.admit(AdmissionGate.Tier.of(tier));
        if (admission instanceof AdmissionGate.Admission.Rejected rejected) {
            sendQuietly(sseEmitter, "busy", rejected.reason());
            sseEmitter.complete();
            return sseEmitter;
        }
        AdmissionGate.Permit permit = ((AdmissionGate.Admission.Granted) admission).permit();
        // 所有终止路径都归还许可，防止泄漏
        sseEmitter.onCompletion(permit::close);
        sseEmitter.onTimeout(permit::close);
        sseEmitter.onError(t -> permit.close());
        fallbackHandler.guard(message, chatId, ignored -> loveApp.doChatByStream(message, chatId))
                .subscribe(chunk -> {
                    try {
                        if (chunk.startsWith("[[degraded:")) {
                            String source = chunk.substring("[[degraded:".length(), chunk.length() - 2);
                            sseEmitter.send(SseEmitter.event().name("degraded").data(source));
                        } else {
                            sseEmitter.send(chunk);
                        }
                    } catch (IOException | IllegalStateException e) {
                        sseEmitter.completeWithError(e);
                    }
                }, sseEmitter::completeWithError, sseEmitter::complete);
        return sseEmitter;
    }

    /**
     * Flux 版治理流：准入 → 降级包装 → 翻译成带名字的 SSE 事件。
     * 许可在流终止（完成/出错/取消）时归还。
     */
    private Flux<ServerSentEvent<String>> guardedStream(String message, String chatId, String tier) {
        if (!guardProperties.isEnabled()) {
            return loveApp.doChatByStream(message, chatId).map(this::dataEvent);
        }
        AdmissionGate.Admission admission = admissionGate.admit(AdmissionGate.Tier.of(tier));
        if (admission instanceof AdmissionGate.Admission.Rejected rejected) {
            return Flux.just(ServerSentEvent.<String>builder().event("busy").data(rejected.reason()).build());
        }
        AdmissionGate.Permit permit = ((AdmissionGate.Admission.Granted) admission).permit();
        return fallbackHandler.guard(message, chatId, ignored -> loveApp.doChatByStream(message, chatId))
                .map(chunk -> {
                    if (chunk.startsWith("[[degraded:")) {
                        String source = chunk.substring("[[degraded:".length(), chunk.length() - 2);
                        return ServerSentEvent.<String>builder().event("degraded").data(source).build();
                    }
                    return dataEvent(chunk);
                })
                .doFinally(signal -> permit.close());
    }

    private ServerSentEvent<String> dataEvent(String chunk) {
        return ServerSentEvent.<String>builder().data(chunk).build();
    }

    private void sendQuietly(SseEmitter emitter, String event, String data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(data));
        } catch (IOException | IllegalStateException ignored) {
            // 连接已断，忽略
        }
    }
}