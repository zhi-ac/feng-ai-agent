package com.feng.fengaiagent.loveapp.guard;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * loveapp 治理层配置（loveapp.guard.*）。
 * enabled=false 时整层旁路，行为回到治理前的现状。
 */
@ConfigurationProperties(prefix = "loveapp.guard")
public class GuardProperties {

    /** 治理总开关 */
    private boolean enabled = true;

    /** 同时在跑的模型调用数上限（并发闸） */
    private int maxConcurrent = 4;

    /** 系统 CPU 使用率超过该值判定过载（0~1） */
    private double cpuThreshold = 0.85;

    /** 排队延迟 P90 超过该毫秒数判定过载 */
    private long queueDelayThresholdMillis = 3000;

    /** 排队延迟统计窗口大小（最近 N 次出队样本） */
    private int queueDelayWindow = 50;

    /** 答案缓存条数上限（LRU 淘汰） */
    private int cacheMaxEntries = 1000;

    /** 答案缓存有效期（小时） */
    private long cacheTtlHours = 24;

    /** 缓存命中回放：每片字符数 */
    private int replayChunkSize = 20;

    /** 缓存命中回放：片间隔毫秒（伪装流式打字效果） */
    private long replayDelayMillis = 30;

    /** 首 token 超时毫秒，超过触发降级 */
    private long firstTokenTimeoutMillis = 15000;

    /** 降级用的小模型（请求级覆盖，不动全局配置） */
    private String fallbackModel = "qwen-turbo";

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getMaxConcurrent() {
        return maxConcurrent;
    }

    public void setMaxConcurrent(int maxConcurrent) {
        this.maxConcurrent = maxConcurrent;
    }

    public double getCpuThreshold() {
        return cpuThreshold;
    }

    public void setCpuThreshold(double cpuThreshold) {
        this.cpuThreshold = cpuThreshold;
    }

    public long getQueueDelayThresholdMillis() {
        return queueDelayThresholdMillis;
    }

    public void setQueueDelayThresholdMillis(long queueDelayThresholdMillis) {
        this.queueDelayThresholdMillis = queueDelayThresholdMillis;
    }

    public int getQueueDelayWindow() {
        return queueDelayWindow;
    }

    public void setQueueDelayWindow(int queueDelayWindow) {
        this.queueDelayWindow = queueDelayWindow;
    }

    public int getCacheMaxEntries() {
        return cacheMaxEntries;
    }

    public void setCacheMaxEntries(int cacheMaxEntries) {
        this.cacheMaxEntries = cacheMaxEntries;
    }

    public long getCacheTtlHours() {
        return cacheTtlHours;
    }

    public void setCacheTtlHours(long cacheTtlHours) {
        this.cacheTtlHours = cacheTtlHours;
    }

    public int getReplayChunkSize() {
        return replayChunkSize;
    }

    public void setReplayChunkSize(int replayChunkSize) {
        this.replayChunkSize = replayChunkSize;
    }

    public long getReplayDelayMillis() {
        return replayDelayMillis;
    }

    public void setReplayDelayMillis(long replayDelayMillis) {
        this.replayDelayMillis = replayDelayMillis;
    }

    public long getFirstTokenTimeoutMillis() {
        return firstTokenTimeoutMillis;
    }

    public void setFirstTokenTimeoutMillis(long firstTokenTimeoutMillis) {
        this.firstTokenTimeoutMillis = firstTokenTimeoutMillis;
    }

    public String getFallbackModel() {
        return fallbackModel;
    }

    public void setFallbackModel(String fallbackModel) {
        this.fallbackModel = fallbackModel;
    }
}