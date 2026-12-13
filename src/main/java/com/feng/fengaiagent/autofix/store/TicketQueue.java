package com.feng.fengaiagent.autofix.store;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.feng.fengaiagent.autofix.AutofixPaths;
import com.feng.fengaiagent.autofix.model.FixStage;
import com.feng.fengaiagent.autofix.model.FixTicket;
import com.feng.fengaiagent.autofix.model.TicketStatus;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * 队列表：一张被多个运行实例共享的"待办单子表"，用 JSON 文件模拟
 * <p>
 * 并发安全分两层：
 * 1. 进程内：同一个队列文件对应一把 JVM 锁，避免同一进程内两个线程互相打断
 * 2. 跨进程：写入时持有文件锁，避免多个进程同时写坏文件
 * <p>
 * 领单采用"乐观锁"思路：先挑单、写入进行中和运行编号，再重新读一遍确认没被别的实例抢走。
 */
@Slf4j
public class TicketQueue {

    private static final ConcurrentHashMap<Path, ReentrantLock> JVM_LOCKS = new ConcurrentHashMap<>();

    private final Path queueFile;
    private final Path lockFile;
    private final ObjectMapper mapper = new ObjectMapper();
    private final ReentrantLock jvmLock;

    public TicketQueue(Path baseDir) {
        this.queueFile = AutofixPaths.queueFile(baseDir);
        this.lockFile = AutofixPaths.lockFile(baseDir);
        this.jvmLock = JVM_LOCKS.computeIfAbsent(this.queueFile.toAbsolutePath(), k -> new ReentrantLock());
    }

    /**
     * 领取下一张"待处理"的单子（乐观锁）
     * <p>
     * 步骤：挑单 → 写入"进行中"和运行编号 → 重新读一遍，确认这张单仍然属于自己。
     * 如果发现被其他运行实例抢走，就换下一张待处理的单子继续尝试。
     *
     * @param runId 本次运行编号
     * @return 领到的单子；没有可领的单子时返回 null
     */
    public FixTicket claimNextTicket(String runId) {
        List<String> candidates = withLock(() -> {
            List<String> ids = new ArrayList<>();
            for (FixTicket ticket : readUnlocked()) {
                if (ticket.getStatus() == TicketStatus.PENDING) {
                    ids.add(ticket.getId());
                }
            }
            return ids;
        });
        for (String ticketId : candidates) {
            // 钩子：测试时可在此插入延迟，人为制造"多个实例同时挑中同一张单"的场景
            onAfterPick();
            boolean applied = markClaimed(ticketId, runId);
            if (!applied) {
                log.info("[{}] 领单 {} 时发现已被其他实例领走，换下一张", runId, ticketId);
                continue;
            }
            // 写入后再读一遍，确认没有其他实例覆盖自己的领单记录
            FixTicket current = get(ticketId);
            boolean stillMine = current != null
                    && current.getStatus() == TicketStatus.IN_PROGRESS
                    && runId.equals(current.getOwnerRunId());
            if (!stillMine) {
                log.info("[{}] 二次核对发现单子 {} 已不属于自己，放弃", runId, ticketId);
                continue;
            }
            log.info("[{}] 领到单子 {}", runId, ticketId);
            return current;
        }
        return null;
    }

    /**
     * 写入领单记录：只有单子仍是"待处理"时才会写入成功
     *
     * @return 是否写入成功
     */
    public boolean markClaimed(String ticketId, String runId) {
        return withLock(() -> {
            List<FixTicket> all = readUnlocked();
            for (FixTicket ticket : all) {
                if (ticket.getId().equals(ticketId)) {
                    if (ticket.getStatus() != TicketStatus.PENDING) {
                        return false;
                    }
                    ticket.setStatus(TicketStatus.IN_PROGRESS);
                    ticket.setOwnerRunId(runId);
                    ticket.setStage(FixStage.CLAIM);
                    ticket.addHistory(runId, "领单", "状态改为进行中，领单运行编号 " + runId);
                    writeUnlocked(all);
                    return true;
                }
            }
            return false;
        });
    }

    /**
     * 二次核对：确认这张单子仍属于指定运行实例
     */
    public boolean isOwnedBy(String ticketId, String runId) {
        FixTicket ticket = get(ticketId);
        return ticket != null
                && ticket.getStatus() == TicketStatus.IN_PROGRESS
                && runId.equals(ticket.getOwnerRunId());
    }

    /**
     * 更新单子（整条替换）
     */
    public void update(FixTicket updated) {
        withLock(() -> {
            List<FixTicket> all = readUnlocked();
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).getId().equals(updated.getId())) {
                    all.set(i, updated);
                    writeUnlocked(all);
                    return null;
                }
            }
            throw new IllegalArgumentException("单子不存在：" + updated.getId());
        });
    }

    /**
     * 追加单子（例如从工单系统拉取到的新单子）
     */
    public void append(List<FixTicket> tickets) {
        withLock(() -> {
            List<FixTicket> all = readUnlocked();
            for (FixTicket ticket : tickets) {
                boolean exists = all.stream().anyMatch(t -> t.getId().equals(ticket.getId()));
                if (!exists) {
                    all.add(ticket);
                }
            }
            writeUnlocked(all);
            return null;
        });
    }

    /**
     * 读取全部单子
     */
    public List<FixTicket> all() {
        return withLock(this::readUnlocked);
    }

    /**
     * 按编号读取单子
     */
    public FixTicket get(String ticketId) {
        return all().stream().filter(t -> t.getId().equals(ticketId)).findFirst().orElse(null);
    }

    /**
     * 按状态筛选单子
     */
    public List<FixTicket> findByStatus(TicketStatus status) {
        return all().stream().filter(t -> t.getStatus() == status).toList();
    }

    /**
     * 清空队列表
     */
    public void clear() {
        withLock(() -> {
            writeUnlocked(new ArrayList<>());
            return null;
        });
    }

    /**
     * 测试钩子：挑中单子之后、写入领单记录之前触发
     */
    protected void onAfterPick() {
    }

    private List<FixTicket> readUnlocked() {
        if (!Files.exists(queueFile)) {
            return new ArrayList<>();
        }
        try {
            byte[] bytes = Files.readAllBytes(queueFile);
            if (bytes.length == 0) {
                return new ArrayList<>();
            }
            return mapper.readValue(bytes, new TypeReference<List<FixTicket>>() {
            });
        } catch (IOException e) {
            throw new UncheckedIOException("读取队列表失败：" + queueFile, e);
        }
    }

    private void writeUnlocked(List<FixTicket> tickets) {
        try {
            Files.createDirectories(queueFile.getParent());
            Path temp = queueFile.resolveSibling(queueFile.getFileName() + ".tmp");
            mapper.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), tickets);
            try {
                Files.move(temp, queueFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, queueFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("写入队列表失败：" + queueFile, e);
        }
    }

    /**
     * 加锁执行：先拿 JVM 锁，再拿文件锁
     */
    private <T> T withLock(Supplier<T> action) {
        jvmLock.lock();
        try {
            Files.createDirectories(lockFile.getParent());
            try (FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                 FileLock ignored = channel.lock()) {
                return action.get();
            }
        } catch (IOException | OverlappingFileLockException e) {
            throw new IllegalStateException("获取队列文件锁失败：" + lockFile, e);
        } finally {
            jvmLock.unlock();
        }
    }
}
