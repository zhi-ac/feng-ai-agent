package com.feng.fengaiagent.loveapp.controller;

import com.feng.fengaiagent.loveapp.LoveApp;
import com.feng.fengaiagent.loveapp.guard.AdmissionGate;
import com.feng.fengaiagent.loveapp.guard.FallbackHandler;
import com.feng.fengaiagent.loveapp.guard.GuardProperties;
import com.feng.fengaiagent.shared.auth.AuthUser;
import com.feng.fengaiagent.shared.auth.CurrentUser;
import com.feng.fengaiagent.shared.quota.QuotaService;
import com.feng.fengaiagent.shared.quota.QuotaStore;
import jakarta.annotation.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.util.Map;

/**
 * AI 恋爱大师的接口（登录 + 对话额度）。
 * <p>
 * 治理链路：配额（每日额度，超额发 quota_exceeded 事件）→ 准入（优先级排队 + 过载丢免费）
 * → 缓存 Advisor（首问命中直接回放）→ 主模型（失败/超时降级：缓存兜底 → 小模型）→ SSE 流式返回。
 * tier 由服务端登录态决定（用户表），不再接受前端传入；chatId 加用户命名空间做归属隔离。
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

    @Resource
    private QuotaService quotaService;

    /**
     * 同步调用 AI 恋爱大师应用
     */
    @GetMapping("/chat/sync")
    public ResponseEntity<?> doChatWithLoveAppSync(String message, String chatId) {
        AuthUser user = CurrentUser.require();
        if (!quotaService.tryAcquire(user.id(), user.tier(), QuotaStore.Kind.CHAT)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("message", QuotaService.exceededMessage(QuotaStore.Kind.CHAT)));
        }
        String scopedChatId = scopedChatId(user, chatId);
        if (!guardProperties.isEnabled()) {
            return ResponseEntity.ok(loveApp.doChat(message, scopedChatId));
        }
        return ResponseEntity.ok(admissionGate.withAdmission(AdmissionGate.Tier.of(user.tier()),
                () -> loveApp.doChat(message, scopedChatId),
                () -> "系统繁忙，请稍后再试"));
    }

    /**
     * SSE 流式调用 AI 恋爱大师应用。
     * 超额用 quota_exceeded 事件、过载拒绝用 busy 事件通知（EventSource 收不到 429 状态码）；
     * 降级用 degraded 事件标注答案来源。
     */
    @GetMapping(value = "/chat/sse", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> doChatWithLoveAppSSE(String message, String chatId) {
        return guardedStream(message, chatId);
    }

    /**
     * SSE 流式调用（ServerSentEvent 形式，与 /chat/sse 等价，保留兼容）
     */
    @GetMapping(value = "/chat/server_sent_event", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> doChatWithLoveAppServerSentEvent(String message, String chatId) {
        return guardedStream(message, chatId);
    }

    /**
     * SSE 流式调用（SseEmitter 形式，保留兼容）
     */
    @GetMapping(value = "/chat/sse_emitter")
    public SseEmitter doChatWithLoveAppServerSseEmitter(String message, String chatId) {
        SseEmitter sseEmitter = new SseEmitter(180000L); // 3 分钟超时
        AuthUser user = CurrentUser.require();
        if (!quotaService.tryAcquire(user.id(), user.tier(), QuotaStore.Kind.CHAT)) {
            sendQuietly(sseEmitter, "quota_exceeded", QuotaService.exceededMessage(QuotaStore.Kind.CHAT));
            sseEmitter.complete();
            return sseEmitter;
        }
        chatId = scopedChatId(user, chatId);
        final String scopedId = chatId;
        AdmissionGate.Admission admission = admissionGate.admit(AdmissionGate.Tier.of(user.tier()));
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
        fallbackHandler.guard(message, scopedId, ignored -> loveApp.doChatByStream(message, scopedId))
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
     * Flux 版治理流：配额 → 准入 → 降级包装 → 翻译成带名字的 SSE 事件。
     * 许可在流终止（完成/出错/取消）时归还。
     */
    private Flux<ServerSentEvent<String>> guardedStream(String message, String chatId) {
        AuthUser user = CurrentUser.require();
        if (!quotaService.tryAcquire(user.id(), user.tier(), QuotaStore.Kind.CHAT)) {
            return Flux.just(ServerSentEvent.<String>builder()
                    .event("quota_exceeded").data(QuotaService.exceededMessage(QuotaStore.Kind.CHAT)).build());
        }
        String scopedId = scopedChatId(user, chatId);
        if (!guardProperties.isEnabled()) {
            return loveApp.doChatByStream(message, scopedId).map(this::dataEvent);
        }
        AdmissionGate.Admission admission = admissionGate.admit(AdmissionGate.Tier.of(user.tier()));
        if (admission instanceof AdmissionGate.Admission.Rejected rejected) {
            return Flux.just(ServerSentEvent.<String>builder().event("busy").data(rejected.reason()).build());
        }
        AdmissionGate.Permit permit = ((AdmissionGate.Admission.Granted) admission).permit();
        return fallbackHandler.guard(message, scopedId, ignored -> loveApp.doChatByStream(message, scopedId))
                .map(chunk -> {
                    if (chunk.startsWith("[[degraded:")) {
                        String source = chunk.substring("[[degraded:".length(), chunk.length() - 2);
                        return ServerSentEvent.<String>builder().event("degraded").data(source).build();
                    }
                    return dataEvent(chunk);
                })
                .doFinally(signal -> permit.close());
    }

    /**
     * 会话归属隔离：外部 chatId 加用户命名空间（userId:chatId），
     * 记忆和首问缓存的 key 随之隔离，拿到别人的 chatId 也读不到别人的对话。
     * 前端协议不变，治理层逻辑不变。
     */
    static String scopedChatId(AuthUser user, String chatId) {
        return user.id() + ":" + (chatId == null ? "" : chatId);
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