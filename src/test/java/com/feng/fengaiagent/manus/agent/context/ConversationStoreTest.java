package com.feng.fengaiagent.manus.agent.context;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 多轮会话存储的离线测试：存取、隔离、覆盖式保存（压缩后历史）、过期与容量淘汰。
 */
class ConversationStoreTest {

    @Test
    void 新建会话取回为空且互不影响() {
        ConversationStore store = new ConversationStore();
        String a = store.create();
        String b = store.create();

        assertNotEquals(a, b);
        assertTrue(store.history(a).isEmpty());

        store.save(a, List.of(new UserMessage("A 的任务")));
        store.save(b, List.of(new UserMessage("B 的任务")));

        assertEquals("A 的任务", store.history(a).get(0).getText());
        assertEquals("B 的任务", store.history(b).get(0).getText());
    }

    @Test
    void 存回是覆盖式的压缩后历史成为新历史() {
        ConversationStore store = new ConversationStore();
        String id = store.create();
        store.save(id, List.of(new UserMessage("第一轮"), new UserMessage("第一轮结果")));

        // 第二轮结束后存回的是压缩过的列表（含摘要），旧消息不再保留
        store.save(id, List.of(new UserMessage("[对话摘要] 之前完成了…"), new UserMessage("第二轮")));

        List<Message> history = store.history(id);
        assertEquals(2, history.size());
        assertTrue(history.get(0).getText().startsWith("[对话摘要]"));
    }

    @Test
    void 取回的是副本外部修改不影响存储() {
        ConversationStore store = new ConversationStore();
        String id = store.create();
        store.save(id, List.of(new UserMessage("任务")));

        List<Message> copy = store.history(id);
        copy.clear();

        assertEquals(1, store.history(id).size());
    }

    @Test
    void 不存在的会话返回空列表按新会话处理() {
        ConversationStore store = new ConversationStore();

        assertFalse(store.exists("no-such-id"));
        assertTrue(store.history("no-such-id").isEmpty());
    }

    @Test
    void 空闲过期后会话消失() {
        ConversationStore store = new ConversationStore();
        store.setIdleTimeoutMillis(-1);
        String id = store.create();
        store.save(id, List.of(new UserMessage("任务")));

        assertFalse(store.exists(id));
        assertTrue(store.history(id).isEmpty());
    }

    @Test
    void 归属校验别人的会话读不到() {
        ConversationStore store = new ConversationStore();
        String mine = store.create(1L);
        String legacy = store.create(); // 旧数据无属主

        assertTrue(store.existsFor(mine, 1L));
        assertFalse(store.existsFor(mine, 2L), "别人的 conversationId 拿过来也不能续聊");
        assertFalse(store.existsFor(mine, null));
        assertFalse(store.existsFor("no-such-id", 1L));
        // 无属主的旧会话对任何人可见（兼容既有数据）
        assertTrue(store.existsFor(legacy, 2L));
        assertTrue(store.existsFor(legacy, null));
    }

    @Test
    void 超过容量淘汰最久未使用的会话() throws InterruptedException {
        ConversationStore store = new ConversationStore();
        store.setMaxConversations(2);
        String oldest = store.create();
        store.save(oldest, List.of(new UserMessage("老会话")));
        Thread.sleep(5);
        String second = store.create();
        store.save(second, List.of(new UserMessage("第二个")));
        Thread.sleep(5);
        String third = store.create();
        store.save(third, List.of(new UserMessage("第三个")));

        assertEquals(2, store.size());
        assertFalse(store.exists(oldest));
        assertTrue(store.exists(second));
        assertTrue(store.exists(third));
    }
}
