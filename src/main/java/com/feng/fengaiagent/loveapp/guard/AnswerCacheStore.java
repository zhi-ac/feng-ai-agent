package com.feng.fengaiagent.loveapp.guard;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 首问答案缓存：进程内 LRU + TTL，零外部依赖。
 * <p>
 * key = SHA-256(规范化后的问题)。只存"无上下文首问"的答案，
 * 多轮请求不经过这里（分流判定在 {@link AnswerCacheAdvisor}）。
 * <p>
 * 缓存可丢弃：重启即丢，丢了重新调模型生成即可（同 techtrend 周报的思路）。
 */
public class AnswerCacheStore {

    private record Entry(String answer, long expireAt) {
    }

    private final int maxEntries;
    private final long ttlMillis;
    private final Map<String, Entry> map;

    public AnswerCacheStore(int maxEntries, long ttlHours) {
        this.maxEntries = maxEntries;
        this.ttlMillis = ttlHours * 3600_000L;
        // accessOrder=true：get 也会把条目挪到队尾，配合 removeEldestEntry 实现 LRU
        this.map = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) {
                return size() > AnswerCacheStore.this.maxEntries;
            }
        };
    }

    /** 问题规范化：trim + 全角转半角 + 连续空白折叠，让"怎么表白？"和"怎么表白?"命中同一条 */
    public static String normalize(String question) {
        StringBuilder sb = new StringBuilder(question.length());
        for (char c : question.toCharArray()) {
            if (c == '　') {
                c = ' ';
            } else if (c >= '！' && c <= '～') {
                c = (char) (c - 0xFEE0);
            }
            sb.append(c);
        }
        return sb.toString().trim().replaceAll("\\s+", " ");
    }

    public static String keyOf(String question) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(normalize(question).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    /** 命中返回答案；未命中或已过期返回 null（过期条目顺手清掉） */
    public synchronized String get(String key) {
        Entry entry = map.get(key);
        if (entry == null) {
            return null;
        }
        if (System.currentTimeMillis() > entry.expireAt()) {
            map.remove(key);
            return null;
        }
        return entry.answer();
    }

    /** 只缓存非空答案；半截答案由调用方保证不进来（流正常完成才写） */
    public synchronized void put(String key, String answer) {
        if (answer == null || answer.isBlank()) {
            return;
        }
        map.put(key, new Entry(answer, System.currentTimeMillis() + ttlMillis));
    }

    public synchronized int size() {
        return map.size();
    }
}