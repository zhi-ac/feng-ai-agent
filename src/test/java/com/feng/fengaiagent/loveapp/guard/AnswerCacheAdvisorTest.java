package com.feng.fengaiagent.loveapp.guard;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.advisor.api.AdvisedRequest;
import org.springframework.ai.chat.client.advisor.api.AdvisedResponse;
import org.springframework.ai.chat.client.advisor.api.CallAroundAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAroundAdvisorChain;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.InMemoryChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.ai.chat.client.advisor.AbstractChatMemoryAdvisor.CHAT_MEMORY_CONVERSATION_ID_KEY;

/**
 * 缓存分流的核心正确性测试（纯单测，不调真实模型）：
 * 首问可缓存可命中、命中写回记忆、多轮透传不缓存、跨会话同问题可命中。
 */
class AnswerCacheAdvisorTest {

    private ChatMemory memory;
    private AnswerCacheStore store;
    private AnswerCacheAdvisor advisor;
    private AtomicInteger modelCalls;

    @BeforeEach
    void setUp() {
        memory = new InMemoryChatMemory();
        store = new AnswerCacheStore(100, 24);
        advisor = new AnswerCacheAdvisor(memory, store, 20, 1);
        modelCalls = new AtomicInteger();
    }

    /** 占位模型：AdvisedRequest 校验非空即可，测试里不会真调它 */
    private static final org.springframework.ai.chat.model.ChatModel STUB_MODEL =
            prompt -> {
                throw new UnsupportedOperationException("测试不应调用真实模型");
            };

    private AdvisedRequest request(String chatId, String question) {
        return AdvisedRequest.builder()
                .chatModel(STUB_MODEL)
                .userText(question)
                .advisorParams(Map.of(CHAT_MEMORY_CONVERSATION_ID_KEY, chatId))
                .build();
    }

    private AdvisedResponse modelAnswer(String text) {
        return new AdvisedResponse(
                new ChatResponse(List.of(new Generation(new AssistantMessage(text)))), Map.of());
    }

    private CallAroundAdvisorChain callChain(String answer) {
        return req -> {
            modelCalls.incrementAndGet();
            // 模拟记忆 Advisor：把本轮问答写进历史
            memory.add(req.advisorParams().get(CHAT_MEMORY_CONVERSATION_ID_KEY).toString(),
                    List.of(new org.springframework.ai.chat.messages.UserMessage(req.userText()),
                            new AssistantMessage(answer)));
            return modelAnswer(answer);
        };
    }

    private StreamAroundAdvisorChain streamChain(String answer) {
        return req -> {
            modelCalls.incrementAndGet();
            memory.add(req.advisorParams().get(CHAT_MEMORY_CONVERSATION_ID_KEY).toString(),
                    List.of(new org.springframework.ai.chat.messages.UserMessage(req.userText()),
                            new AssistantMessage(answer)));
            return Flux.just(modelAnswer(answer));
        };
    }

    @Test
    void 首问未命中调模型并写缓存_同会话第二问透传() {
        String chatId = UUID.randomUUID().toString();
        // 首问：未命中，调模型
        AdvisedResponse first = advisor.aroundCall(request(chatId, "怎么表白"), callChain("先建立舒适感"));
        Assertions.assertEquals("先建立舒适感", first.response().getResult().getOutput().getText());
        Assertions.assertEquals(1, modelCalls.get());
        // 同会话第二问：有历史，透传（即使问题相同也不走缓存）
        advisor.aroundCall(request(chatId, "怎么表白"), callChain("结合上文建议"));
        Assertions.assertEquals(2, modelCalls.get());
    }

    @Test
    void 新会话同问题命中缓存_不调模型且写回记忆() {
        String chatA = UUID.randomUUID().toString();
        String chatB = UUID.randomUUID().toString();
        advisor.aroundCall(request(chatA, "怎么表白"), callChain("先建立舒适感"));
        Assertions.assertEquals(1, modelCalls.get());
        // 新会话首问同问题：命中
        AdvisedResponse hit = advisor.aroundCall(request(chatB, "怎么表白"), callChain("不该被调用"));
        Assertions.assertEquals("先建立舒适感", hit.response().getResult().getOutput().getText());
        Assertions.assertEquals(1, modelCalls.get(), "命中不应调模型");
        // 命中也要写回记忆：chatB 的第二问应被判定为多轮
        List<Message> history = memory.get(chatB, 10);
        Assertions.assertFalse(history.isEmpty(), "命中后本轮问答必须进记忆");
    }

    @Test
    void 流式首问命中_切片回放且总内容一致() {
        String chatA = UUID.randomUUID().toString();
        String answer = "这是一段比较长的恋爱建议，用来验证切片回放之后内容完全一致，不会丢字也不会多字。";
        advisor.aroundStream(request(chatA, "异地恋怎么维持"), streamChain(answer)).blockLast();
        Assertions.assertEquals(1, modelCalls.get());

        String chatB = UUID.randomUUID().toString();
        List<AdvisedResponse> chunks = advisor
                .aroundStream(request(chatB, "异地恋怎么维持"), streamChain("不该被调用"))
                .collectList().block();
        Assertions.assertNotNull(chunks);
        Assertions.assertTrue(chunks.size() > 1, "命中应切片回放");
        StringBuilder sb = new StringBuilder();
        chunks.forEach(c -> sb.append(c.response().getResult().getOutput().getText()));
        Assertions.assertEquals(answer, sb.toString());
        Assertions.assertEquals(1, modelCalls.get(), "命中不应调模型");
    }

    @Test
    void 问题规范化_全角半角与空白折叠命中同一条() {
        Assertions.assertEquals(AnswerCacheStore.keyOf("怎么表白？"), AnswerCacheStore.keyOf("怎么表白?"));
        Assertions.assertEquals(AnswerCacheStore.keyOf("怎么  表白"), AnswerCacheStore.keyOf("怎么 表白"));
        Assertions.assertNotEquals(AnswerCacheStore.keyOf("怎么表白"), AnswerCacheStore.keyOf("怎么分手"));
    }

    @Test
    void LRU淘汰_超容量最久未访问被清掉() {
        AnswerCacheStore small = new AnswerCacheStore(2, 24);
        small.put("k1", "a1");
        small.put("k2", "a2");
        small.get("k1"); // k1 变最近访问
        small.put("k3", "a3"); // 淘汰 k2
        Assertions.assertNotNull(small.get("k1"));
        Assertions.assertNull(small.get("k2"));
        Assertions.assertNotNull(small.get("k3"));
    }
}