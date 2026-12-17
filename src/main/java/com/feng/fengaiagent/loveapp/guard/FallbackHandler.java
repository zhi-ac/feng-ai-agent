package com.feng.fengaiagent.loveapp.guard;

import com.feng.fengaiagent.loveapp.LoveApp;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * 流式降级：主模型失败或首 token 超时 → 缓存兜底 → 小模型 → 固定文案。
 * <p>
 * 只处理"还没发出任何分片"的失败：一旦有内容发给用户就无法撤回，
 * 中途失败直接追加说明并正常结束流，不做二次生成（避免答案拼接错乱）。
 * <p>
 * 降级答案同样写回 ChatMemory，保证后续轮次上下文不断裂；
 * 但不写答案缓存（降级答案质量/来源不同，不该被当成正常首问答案复用）。
 */
@Slf4j
public class FallbackHandler {

    private static final String LAST_RESORT = "抱歉，当前服务繁忙，暂时无法生成回答。请稍后再试，或换个更简短的问题。";

    private final LoveApp loveApp;
    private final AnswerCacheStore store;
    private final GuardProperties properties;

    public FallbackHandler(LoveApp loveApp, AnswerCacheStore store, GuardProperties properties) {
        this.loveApp = loveApp;
        this.store = store;
        this.properties = properties;
    }

    /**
     * 包装主模型的流式调用。
     *
     * @param primary 主模型调用（延迟执行）
     * @return 带降级能力的流；降级发生时流末尾追加一条 "[[degraded:cache]]" / "[[degraded:small-model]]" 标记，
     *         由 Controller 翻译成 SSE 事件
     */
    public Flux<String> guard(String message, String chatId, Function<Void, Flux<String>> primary) {
        if (!properties.isEnabled()) {
            return primary.apply(null);
        }
        AtomicBoolean emitted = new AtomicBoolean(false);
        Flux<String> source = primary.apply(null);
        // 首 token 超时：第一个分片前计时；每个后续分片的计时器用 Flux.never()（永不超时）
        Flux<String> main = source
                .timeout(Flux.just("").delayElements(Duration.ofMillis(properties.getFirstTokenTimeoutMillis())),
                        item -> Flux.never(),
                        Flux.error(new java.util.concurrent.TimeoutException("首 token 超时")))
                .doOnNext(chunk -> emitted.set(true));
        return main.onErrorResume(error -> {
            if (emitted.get()) {
                // 已有内容发出，无法撤回：如实告知并结束
                log.warn("流式中途失败，已发出部分内容，追加说明结束：{}", error.getMessage());
                return Flux.just("\n\n（回答中断：服务异常，以上内容可能不完整）");
            }
            log.warn("主模型失败/超时，触发降级：{}", error.getMessage());
            return degrade(message, chatId);
        });
    }

    private Flux<String> degrade(String message, String chatId) {
        // 1. 缓存兜底：同问题有历史答案直接回放
        String cached = store.get(AnswerCacheStore.keyOf(message));
        if (cached != null) {
            log.info("降级命中缓存兜底，chatId={}", chatId);
            remember(chatId, message, cached);
            return Flux.just(cached, "[[degraded:cache]]");
        }
        // 2. 切小模型（请求级覆盖，不动全局 bean）
        AtomicReference<StringBuilder> smallAnswer = new AtomicReference<>(new StringBuilder());
        return loveApp.doChatByStreamFallback(message, properties.getFallbackModel())
                .doOnNext(smallAnswer.get()::append)
                .concatWith(Flux.defer(() -> {
                    remember(chatId, message, smallAnswer.get().toString());
                    return Flux.just("[[degraded:small-model]]");
                }))
                .onErrorResume(smallError -> {
                    // 3. 小模型也失败：固定文案，正常结束流
                    log.error("小模型降级也失败：{}", smallError.getMessage());
                    remember(chatId, message, LAST_RESORT);
                    return Flux.just(LAST_RESORT, "[[degraded:small-model]]");
                });
    }

    private void remember(String chatId, String question, String answer) {
        if (answer == null || answer.isBlank()) {
            return;
        }
        loveApp.getChatMemory().add(chatId, List.of(new UserMessage(question), new AssistantMessage(answer)));
    }
}