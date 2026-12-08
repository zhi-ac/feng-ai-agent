package com.feng.fengaiagent.autofix.mock;

import com.feng.fengaiagent.autofix.model.FixTicket;

import java.util.ArrayList;
import java.util.List;

/**
 * 模拟的工单系统：存放尚未进入队列表的新单子
 * <p>
 * 队列表里没有"待处理"的单子时，运行实例会来这里拉取新单子并追加到队列表。
 */
public class MockTicketSystem {

    private final List<FixTicket> tickets = new ArrayList<>();

    /**
     * 放入一张新单子
     */
    public synchronized void add(FixTicket ticket) {
        tickets.add(ticket);
    }

    /**
     * 拉取全部新单子（拉取后工单系统里不再保留）
     *
     * @return 拉取到的单子列表
     */
    public synchronized List<FixTicket> pullTickets() {
        List<FixTicket> pulled = new ArrayList<>(tickets);
        tickets.clear();
        return pulled;
    }

    /**
     * 剩余未拉取的单子数量
     */
    public synchronized int remaining() {
        return tickets.size();
    }

    /**
     * 清空
     */
    public synchronized void clear() {
        tickets.clear();
    }
}
