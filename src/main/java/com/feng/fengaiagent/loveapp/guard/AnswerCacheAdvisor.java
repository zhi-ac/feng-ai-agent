package com.feng.fengaiagent.loveapp.guard;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.advisor.api.AdvisedRequest;
import org.springframework.ai.chat.client.advisor.api.AdvisedResponse;
import org.springframework.ai.chat.client.advisor.api.CallAroundAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAroundAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAroundAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAroundAdvisorChain;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.model.MessageAggregator;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.springframework.ai.chat.client.advisor.AbstractChatMemoryAdvisor.CHAT_MEMORY_CONVERSATION_ID_KEY;

/**
 * 首问答案缓存 Advisor。
 * <p>
 * 核心决策：带对话记忆的服务不能只按问题缓存（模型真实输入 = 历史 + 问题，
 * 只缓存问题会跨会话串答案）。这里按上下文状态分流：
 * <ul>
 *   <li>首问（该 chatId 无历史）：可缓存、可命中，key = hash(规范化问题)；</li>
 *   <li>多轮（有历史）：透传不缓存。</li>
 * </ul>
 * order 必须小于记忆 Advisor（其默认 order 为负极大值附近），保证在历史拼入之前做首问判定；
 * 命中回放时仍把本轮问答写回 ChatMemory，否则第二轮上下文断裂。
 * <p>
 * 命中回放：整段答案切片 + 片间延迟，伪装成流式输出，前端无感知。
 * 写缓存：用 MessageAggregator 聚合流式分片，流正常完成才写，防止缓存半截答案。
 */
@Slf4j
public class AnswerCacheAdvisor implements CallAroundAdvisor, StreamAroundAdvisor {

    /** 比记忆 Advisor 的默认 order（约 Integer.MIN_VALUE+1000）更小，先于它执行 */
    public static final int ORDER = Integer.MIN_VALUE + 500;

    private final ChatMemory chatMemory;
    private final AnswerCacheStore store;
    private final int chunkSize;
    private final long replayDelayMillis;

    public AnswerCacheAdvisor(ChatMemory chatMemory, AnswerCacheStore store,
                              int chunkSize, long replayDelayMillis) {
        this.chatMemory = chatMemory;
        this.store = store;
        this.chunkSize = Math.max(1, chunkSize);
        this.replayDelayMillis = replayDelayMillis;
    }

    @Override
    public String getName() {
        return this.getClass().getSimpleName();
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    @Override
    public AdvisedResponse aroundCall(AdvisedRequest request, CallAroundAdvisorChain chain) {
        String chatId = conversationId(request);
        if (!isFirstQuestion(chatId)) {
            return chain.nextAroundCall(request);
        }
        String key = AnswerCacheStore.keyOf(request.userText());
        String cached = store.get(key);
        if (cached != null) {
            log.info("答案缓存命中（call），chatId={}", chatId);
            remember(chatId, request.userText(), cached);
            return new AdvisedResponse(
                    new ChatResponse(List.of(new Generation(new AssistantMessage(cached)))),
                    request.adviseContext());
        }
        AdvisedResponse response = chain.nextAroundCall(request);
        String answer = textOf(response);
        if (answer != null && !answer.isBlank()) {
            store.put(key, answer);
        }
        return response;
    }

    @Override
    public Flux<AdvisedResponse> aroundStream(AdvisedRequest request, StreamAroundAdvisorChain chain) {
        String chatId = conversationId(request);
        if (!isFirstQuestion(chatId)) {
            return chain.nextAroundStream(request);
        }
        String key = AnswerCacheStore.keyOf(request.userText());
        String cached = store.get(key);
        if (cached != null) {
            log.info("答案缓存命中（stream），chatId={}", chatId);
            remember(chatId, request.userText(), cached);
            return replay(cached, request);
        }
        Flux<AdvisedResponse> responses = chain.nextAroundStream(request);
        // 聚合回调只在流正常完成时触发：出错/取消不会写缓存
        return new MessageAggregator().aggregateAdvisedResponse(responses, aggregated -> {
            String answer = textOf(aggregated);
            if (answer != null && !answer.isBlank()) {
                store.put(key, answer);
            }
        });
    }

    /** 首问判定：该会话在记忆里还没有任何消息 */
    private boolean isFirstQuestion(String chatId) {
        List<Message> history = chatMemory.get(chatId, 1);
        return history == null || history.isEmpty();
    }

    private String conversationId(AdvisedRequest request) {
        Object id = request.advisorParams().get(CHAT_MEMORY_CONVERSATION_ID_KEY);
        return id != null ? id.toString() : "default";
    }

    /** 命中也要写回记忆：本轮问答进历史，第二轮才有上下文 */
    private void remember(String chatId, String question, String answer) {
        chatMemory.add(chatId, List.of(new UserMessage(question), new AssistantMessage(answer)));
    }

    /** 缓存回放的流式伪装：切片 + 片间延迟，前端 EventSource 无感知 */
    private Flux<AdvisedResponse> replay(String answer, AdvisedRequest request) {
        List<AdvisedResponse> chunks = new ArrayList<>();
        for (int i = 0; i < answer.length(); i += chunkSize) {
            String piece = answer.substring(i, Math.min(answer.length(), i + chunkSize));
            chunks.add(new AdvisedResponse(
                    new ChatResponse(List.of(new Generation(new AssistantMessage(piece)))),
                    request.adviseContext()));
        }
        return Flux.fromIterable(chunks).delayElements(Duration.ofMillis(replayDelayMillis));
    }

    private static String textOf(AdvisedResponse response) {
        if (response == null || response.response() == null || response.response().getResult() == null) {
            return null;
        }
        return response.response().getResult().getOutput().getText();
    }
}