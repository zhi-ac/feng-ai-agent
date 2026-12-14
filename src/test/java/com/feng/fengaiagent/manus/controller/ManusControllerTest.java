package com.feng.fengaiagent.manus.controller;

import com.feng.fengaiagent.manus.agent.event.AgentEvent;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ManusControllerTest {

    @Test
    void kernelEventsAreMappedToFrontEndEventNames() {
        assertEquals("thought", ManusController.eventName(new AgentEvent.Thought("想法")));
        assertEquals("tool", ManusController.eventName(new AgentEvent.Tool("t", "工具", true, "说明", null, List.of())));
        assertEquals("finish", ManusController.eventName(new AgentEvent.Finish("结论", "answer", false, List.of(), 1)));
        assertEquals("fail", ManusController.eventName(new AgentEvent.Fail("出错")));
    }
}
