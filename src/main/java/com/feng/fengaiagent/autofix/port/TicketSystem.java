package com.feng.fengaiagent.autofix.port;

import com.feng.fengaiagent.autofix.model.FixTicket;

import java.util.List;

/**
 * 工单系统接口（端口）：自动排障的业务代码需要工单系统提供的能力。
 * <p>
 * 业务代码只依赖这个接口，不关心背后是模拟的工单系统还是真实的系统。
 * 当前的实现是 mock 包里的 MockTicketSystem；换成真实系统时，再写一个实现类替换它，业务代码不用改。
 */
public interface TicketSystem {

    /**
     * 拉取全部新单子（拉取后工单系统里不再保留）
     *
     * @return 拉取到的单子列表
     */
    List<FixTicket> pullTickets();
}
