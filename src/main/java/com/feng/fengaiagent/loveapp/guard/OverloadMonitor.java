package com.feng.fengaiagent.loveapp.guard;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

import java.lang.management.ManagementFactory;
import java.lang.management.OperatingSystemMXBean;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

/**
 * 过载信号采集：CPU 使用率 + 排队延迟 P90，任一超阈即判定过载。
 * <p>
 * CPU 由后台线程每秒采样，取最近 5 次平均，避免瞬时毛刺误判；
 * 排队延迟由准入层在请求出队时上报，维护最近 N 次样本的滑动窗口。
 * <p>
 * 注意：getSystemCpuLoad 是"整机 CPU"，容器里看到的可能是宿主机负载，
 * 生产环境应换成容器指标（cgroup）；本项目为单机演示，口径如实注明。
 */
@Slf4j
public class OverloadMonitor {

    private static final int CPU_SAMPLES = 5;

    private final GuardProperties properties;
    private final OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();
    private final Deque<Double> cpuSamples = new ArrayDeque<>();
    private final Deque<Long> queueDelays = new ArrayDeque<>();
    private Thread sampler;
    private volatile boolean running;

    public OverloadMonitor(GuardProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    public void start() {
        running = true;
        sampler = new Thread(this::sampleLoop, "loveapp-overload-monitor");
        sampler.setDaemon(true);
        sampler.start();
    }

    @PreDestroy
    public void stop() {
        running = false;
        if (sampler != null) {
            sampler.interrupt();
        }
    }

    private void sampleLoop() {
        while (running) {
            double load = systemCpuLoad();
            if (load >= 0) {
                synchronized (cpuSamples) {
                    cpuSamples.addLast(load);
                    if (cpuSamples.size() > CPU_SAMPLES) {
                        cpuSamples.removeFirst();
                    }
                }
            }
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private double systemCpuLoad() {
        // JDK 14+ 的 com.sun.management 扩展接口；拿不到时返回 -1，该信号不参与判定
        if (osBean instanceof com.sun.management.OperatingSystemMXBean sunOs) {
            return sunOs.getCpuLoad();
        }
        return -1;
    }

    /** 准入层在请求出队（拿到许可）时上报本次排队等待时长 */
    public void recordQueueDelay(long millis) {
        synchronized (queueDelays) {
            queueDelays.addLast(millis);
            if (queueDelays.size() > properties.getQueueDelayWindow()) {
                queueDelays.removeFirst();
            }
        }
    }

    /** 最近窗口排队延迟 P90；无样本返回 0 */
    public long queueDelayP90() {
        List<Long> snapshot;
        synchronized (queueDelays) {
            snapshot = new ArrayList<>(queueDelays);
        }
        if (snapshot.isEmpty()) {
            return 0;
        }
        Collections.sort(snapshot);
        int index = (int) Math.ceil(snapshot.size() * 0.9) - 1;
        return snapshot.get(Math.max(0, index));
    }

    /** 最近 CPU 采样均值；无有效样本返回 0 */
    public double cpuLoad() {
        synchronized (cpuSamples) {
            return cpuSamples.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        }
    }

    /** 任一信号超阈即过载 */
    public boolean isOverloaded() {
        return cpuLoad() > properties.getCpuThreshold()
                || queueDelayP90() > properties.getQueueDelayThresholdMillis();
    }
}