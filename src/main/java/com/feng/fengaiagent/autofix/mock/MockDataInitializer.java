package com.feng.fengaiagent.autofix.mock;

import com.feng.fengaiagent.autofix.model.FixTicket;
import com.feng.fengaiagent.autofix.model.TicketStatus;
import com.feng.fengaiagent.autofix.scenario.ScenarioRunner;
import com.feng.fengaiagent.autofix.store.TicketQueue;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.List;

/**
 * 模拟数据初始化：把队列表、工单系统、日志恢复到初始状态，方便重复演示
 * <p>
 * 示例程序只有一个 bug：优惠券的优惠金额被乘以了商品件数。
 * 六张单子是同一个 bug 在不同输入下的表现，现象各不相同：
 * - 队列表里 2 张"待处理"：其中 BUG-001 的日志提取码已过期，用来触发"重新操作拿新日志"
 * - 工单系统里 2 张：用来触发"从工单系统拉取新单子"
 * - 队列表里 2 张"已跳过"：原因是"只在页面端出现"，用来触发"翻旧单并确认接口端是否有同样问题"
 */
@Slf4j
public class MockDataInitializer {

    /** 优惠券金额计算场景 */
    public static final String SCENARIO_COUPON = "coupon";

    private final TicketQueue queue;
    private final MockTicketSystem ticketSystem;
    private final MockLogService logService;
    private final ScenarioRunner scenarioRunner;

    public MockDataInitializer(TicketQueue queue, MockTicketSystem ticketSystem,
                               MockLogService logService, ScenarioRunner scenarioRunner) {
        this.queue = queue;
        this.ticketSystem = ticketSystem;
        this.logService = logService;
        this.scenarioRunner = scenarioRunner;
    }

    /**
     * 重置全部模拟数据
     */
    public void reset() {
        queue.clear();
        ticketSystem.clear();
        logService.clear();
        scenarioRunner.clearWorkspaces();
        scenarioRunner.clearScreenshots();

        // 1. 待处理：提取码已过期
        FixTicket bug001 = ticket("BUG-001", "页面端：买两件商品时优惠券优惠金额翻倍",
                "在页面端提交订单：商品单价 60 元、数量 2 件，订单金额 120 元，使用一张满 100 减 20 的优惠券。"
                        + "期望优惠 20 元、实付 100 元，实际优惠了 40 元、实付 80 元。",
                "web", "unitPrice=60;quantity=2;coupon=FULL_100_MINUS_20", TicketStatus.PENDING);
        bug001.setLogCode(issueLog(bug001, Duration.ofMinutes(-1)));

        // 2. 待处理：提取码有效
        FixTicket bug002 = ticket("BUG-002", "接口端：优惠金额被扣减了两次",
                "调用下单接口：商品单价 100 元、数量 2 件，订单金额 200 元，使用一张满 100 减 20 的优惠券。"
                        + "期望实付 180 元，实际实付 160 元，优惠像是被扣了两次。",
                "api", "unitPrice=100;quantity=2;coupon=FULL_100_MINUS_20", TicketStatus.PENDING);
        bug002.setLogCode(issueLog(bug002, MockLogService.DEFAULT_TTL));

        queue.append(List.of(bug001, bug002));

        // 3. 工单系统里的新单子
        FixTicket bug003 = ticket("BUG-003", "接口端：商品越多优惠金额越大",
                "调用下单接口：商品单价 25 元、数量 4 件，订单金额 100 元，使用一张满 100 减 20 的优惠券。"
                        + "期望实付 80 元，实际实付 20 元，商品件数越多优惠越大。",
                "api", "unitPrice=25;quantity=4;coupon=FULL_100_MINUS_20", TicketStatus.PENDING);
        bug003.setLogCode(issueLog(bug003, MockLogService.DEFAULT_TTL));
        FixTicket bug004 = ticket("BUG-004", "页面端：商品数量多时实付金额为负数",
                "在页面端提交订单：商品单价 10 元、数量 15 件，订单金额 150 元，使用一张满 100 减 20 的优惠券。"
                        + "期望实付 130 元，实际实付 -150 元。",
                "web", "unitPrice=10;quantity=15;coupon=FULL_100_MINUS_20", TicketStatus.PENDING);
        bug004.setLogCode(issueLog(bug004, MockLogService.DEFAULT_TTL));
        ticketSystem.add(bug003);
        ticketSystem.add(bug004);

        // 4. 已跳过：只在页面端出现（搁置已久，当时的日志提取码也已过期）
        FixTicket bug005 = ticket("BUG-005", "页面端：订单实付金额显示为 0 元",
                "在页面端提交订单：商品单价 20 元、数量 5 件，订单金额 100 元，使用一张满 100 减 20 的优惠券。"
                        + "期望实付 80 元，实际实付 0 元。",
                "web", "unitPrice=20;quantity=5;coupon=FULL_100_MINUS_20", TicketStatus.SKIPPED);
        bug005.setLogCode(issueLog(bug005, Duration.ofMinutes(-1)));
        bug005.setSkippedReason("只在页面端出现");
        bug005.addHistory("", "跳过", "只在页面端出现，当时未确认接口端是否有同样问题");
        FixTicket bug006 = ticket("BUG-006", "页面端：三件商品时优惠金额变成三倍",
                "在页面端提交订单：商品单价 50 元、数量 3 件，订单金额 150 元，使用一张满 100 减 20 的优惠券。"
                        + "期望实付 130 元，实际实付 90 元。",
                "web", "unitPrice=50;quantity=3;coupon=FULL_100_MINUS_20", TicketStatus.SKIPPED);
        bug006.setLogCode(issueLog(bug006, Duration.ofMinutes(-1)));
        bug006.setSkippedReason("只在页面端出现");
        bug006.addHistory("", "跳过", "只在页面端出现，当时未确认接口端是否有同样问题");
        queue.append(List.of(bug005, bug006));

        log.info("模拟数据已重置：队列表 {} 张，工单系统 {} 张", queue.all().size(), ticketSystem.remaining());
    }

    private FixTicket ticket(String id, String title, String description, String entry,
                             String reproInput, TicketStatus status) {
        FixTicket ticket = new FixTicket();
        ticket.setId(id);
        ticket.setTitle(title);
        ticket.setDescription(description);
        ticket.setScenarioId(SCENARIO_COUPON);
        ticket.setEntry(entry);
        ticket.setReproInput(reproInput);
        ticket.setStatus(status);
        return ticket;
    }

    private String issueLog(FixTicket ticket, Duration ttl) {
        String content = scenarioRunner.produceLog(ticket);
        return logService.issue(ticket.getId(), ticket.getScenarioId(), ticket.getEntry(), content, ttl);
    }
}
