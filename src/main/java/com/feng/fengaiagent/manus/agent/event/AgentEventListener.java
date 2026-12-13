package com.feng.fengaiagent.manus.agent.event;

/**
 * 智能体事件监听器。每产生一个事件调用一次。
 */
@FunctionalInterface
public interface AgentEventListener {

    void onEvent(AgentEvent event);
}
