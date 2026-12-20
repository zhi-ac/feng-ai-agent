package com.feng.fengaiagent.manus.agent.context;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.Message;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 多轮会话记忆存储：conversationId → 对话消息列表。
 * <p>
 * 记忆外置、执行器无状态：智能体仍是原型作用域（每次请求新建实例），
 * 运行前从这里取回历史灌入，结束后把（可能已被压缩的）消息存回。
 * 摘要压缩产生的摘要消息就在列表里，跨轮自然生效。
 * <p>
 * 内存实现，带空闲过期清理；重启即失。要持久化时换 Redis/DB 实现即可，调用方不变。
 */
@Data
@Slf4j
@Component
public class ConversationStore {

    /**
     * 会话空闲多久后过期（毫秒），默认 2 小时
     */
    private long idleTimeoutMillis = 2 * 60 * 60 * 1000L;

    /**
     * 最多同时保留多少个会话，超过时淘汰最久未使用的
     */
    private int maxConversations = 1000;

    private final Map<String, Entry> conversations = new ConcurrentHashMap<>();

    /**
     * 新建会话，返回会话 id（无属主，兼容旧调用/测试）
     */
    public String create() {
        return create(null);
    }

    /**
     * 新建会话并记录属主。属主用于归属校验：别人的 conversationId 拿过来也读不到。
     *
     * @param ownerId 属主用户 id；null 表示不做归属限制
     */
    public String create(Long ownerId) {
        evictExpired();
        String id = UUID.randomUUID().toString();
        conversations.put(id, new Entry(new ArrayList<>(), ownerId));
        return id;
    }

    /**
     * 会话是否存在且属于该用户。ownerId 为 null 的会话（旧数据）对任何人可见；
     * 传入 userId 为 null 时只匹配无主会话。
     */
    public boolean existsFor(String conversationId, Long userId) {
        evictExpired();
        Entry entry = conversations.get(conversationId);
        if (entry == null) {
            return false;
        }
        return entry.ownerId == null || entry.ownerId.equals(userId);
    }

    /**
     * 取回会话历史的副本；会话不存在（过期/重启）时返回空列表，调用方按新会话处理
     */
    public List<Message> history(String conversationId) {
        Entry entry = conversations.get(conversationId);
        if (entry == null) {
            return new ArrayList<>();
        }
        entry.lastAccess = System.currentTimeMillis();
        synchronized (entry) {
            return new ArrayList<>(entry.messages);
        }
    }

    /**
     * 存回本轮结束后的消息列表（覆盖式：压缩后的列表就是新的历史）
     */
    public void save(String conversationId, List<Message> messages) {
        Entry entry = conversations.computeIfAbsent(conversationId, k -> new Entry(new ArrayList<>()));
        entry.lastAccess = System.currentTimeMillis();
        synchronized (entry) {
            entry.messages.clear();
            entry.messages.addAll(messages);
        }
        if (conversations.size() > maxConversations) {
            evictOldest();
        }
    }

    /**
     * 会话是否存在
     */
    public boolean exists(String conversationId) {
        evictExpired();
        return conversations.containsKey(conversationId);
    }

    /**
     * 当前会话数（测试与观测用）
     */
    public int size() {
        return conversations.size();
    }

    private void evictExpired() {
        long now = System.currentTimeMillis();
        conversations.entrySet().removeIf(e -> now - e.getValue().lastAccess > idleTimeoutMillis);
    }

    private void evictOldest() {
        conversations.entrySet().stream()
                .min(Map.Entry.comparingByValue((a, b) -> Long.compare(a.lastAccess, b.lastAccess)))
                .ifPresent(oldest -> {
                    conversations.remove(oldest.getKey());
                    log.info("[会话存储] 超过容量上限，淘汰最久未使用的会话 {}", oldest.getKey());
                });
    }

    private static class Entry {
        final List<Message> messages;
        final Long ownerId;
        volatile long lastAccess = System.currentTimeMillis();

        Entry(List<Message> messages) {
            this(messages, null);
        }

        Entry(List<Message> messages, Long ownerId) {
            this.messages = messages;
            this.ownerId = ownerId;
        }
    }
}
