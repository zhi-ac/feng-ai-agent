package com.feng.fengaiagent.manus.agent;

import com.feng.fengaiagent.manus.agent.event.AgentEvent;
import com.feng.fengaiagent.manus.agent.model.AgentState;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 内核执行循环的离线测试：用写好的脚本代替模型，不调用真实模型，也不启动 Web 服务。
 */
class BaseAgentRunTest {

    /**
     * 按脚本逐步执行的智能体。每一步从脚本里取一个动作：
     * thought（报告想法后调用工具）、tool（调用工具）、answer（直接文字回答）、error（模型调用出错）
     */
    static class ScriptedAgent extends ReActAgent {

        private final Deque<String> script;

        // 让结论生成失败的开关
        boolean failConclusion;

        ScriptedAgent(String... actions) {
            this.script = new ArrayDeque<>(List.of(actions));
        }

        @Override
        public boolean think() {
            String action = script.pollFirst();
            switch (action) {
                case "thought" -> {
                    fire(new AgentEvent.Thought("先查一下资料"));
                    return true;
                }
                case "answer" -> {
                    getMessageList().add(new AssistantMessage("直接回答"));
                    setState(AgentState.FINISHED);
                    setFinishReason(FinishReason.ANSWER);
                    return false;
                }
                case "error" -> {
                    setState(AgentState.ERROR);
                    setLastError("模型调用失败");
                    return false;
                }
                default -> {
                    return true;
                }
            }
        }

        @Override
        public String act() {
            fire(new AgentEvent.Tool("someTool", "测试工具", true, "工具完成", null,
                    List.of(new AgentEvent.Artifact("a.pdf", "pdf/a.pdf"))));
            return "工具结果";
        }

        @Override
        protected String synthesizeConclusion() {
            if (failConclusion) {
                throw new IllegalStateException("boom");
            }
            return "补充的结论";
        }
    }

    private static List<AgentEvent> runAndCollect(BaseAgent agent, String prompt) throws Exception {
        List<AgentEvent> events = new ArrayList<>();
        agent.setEventListener(events::add);
        agent.runAsync(prompt).get(5, TimeUnit.SECONDS);
        return events;
    }

    @Test
    void eventsAreReportedInOrderAndTaskFinishes() throws Exception {
        ScriptedAgent agent = new ScriptedAgent("thought", "tool", "answer");

        List<AgentEvent> events = runAndCollect(agent, "你好");

        // 第一步：想法 + 工具；第二步：工具；第三步：直接回答
        assertEquals(List.of(AgentEvent.Thought.class, AgentEvent.Tool.class, AgentEvent.Tool.class,
                        AgentEvent.Finish.class),
                events.stream().map(Object::getClass).toList());
        AgentEvent.Finish finish = (AgentEvent.Finish) events.get(3);
        assertEquals("直接回答", finish.summary());
        assertEquals("answer", finish.reason());
        assertFalse(finish.summaryFailed());
        assertEquals(3, finish.steps());
        // 每次工具调用产生的文件都会累计到结束事件里
        assertEquals(List.of(new AgentEvent.Artifact("a.pdf", "pdf/a.pdf"), new AgentEvent.Artifact("a.pdf", "pdf/a.pdf")),
                finish.artifacts());
        assertEquals(AgentState.FINISHED, agent.getState());
    }

    @Test
    void stepFailureIsReportedWithoutFinishEvent() throws Exception {
        ScriptedAgent agent = new ScriptedAgent("error");

        List<AgentEvent> events = runAndCollect(agent, "你好");

        assertEquals(List.of(new AgentEvent.Fail("任务执行出错：模型调用失败")), events);
        assertEquals(AgentState.ERROR, agent.getState());
    }

    @Test
    void reachingMaxStepsStopsAndSynthesizesConclusion() throws Exception {
        ScriptedAgent agent = new ScriptedAgent("tool", "tool", "tool");
        agent.setMaxSteps(2);

        List<AgentEvent> events = runAndCollect(agent, "你好");

        assertEquals(3, events.size());
        AgentEvent.Finish finish = (AgentEvent.Finish) events.get(2);
        assertEquals("补充的结论", finish.summary());
        assertEquals("max_steps", finish.reason());
        assertEquals(2, finish.steps());
    }

    @Test
    void conclusionFailureDoesNotHideThatTaskFinished() throws Exception {
        ScriptedAgent agent = new ScriptedAgent("tool");
        agent.setMaxSteps(1);
        agent.failConclusion = true;

        List<AgentEvent> events = runAndCollect(agent, "你好");

        AgentEvent.Finish finish = (AgentEvent.Finish) events.get(1);
        assertTrue(finish.summaryFailed());
        assertTrue(finish.summary().contains("结论生成失败"));
    }

    @Test
    void emptyPromptIsReportedAsFailureEvent() throws Exception {
        ScriptedAgent agent = new ScriptedAgent("answer");

        List<AgentEvent> events = runAndCollect(agent, "  ");

        // 参数不合法时任务没有开始，状态保持空闲，页面能收到出错原因
        assertEquals(List.of(new AgentEvent.Fail("错误：不能使用空提示词运行代理")), events);
        assertEquals(AgentState.IDLE, agent.getState());
        assertNull(agent.getFinishReason());
    }

    @Test
    void stopEndsRunAfterCurrentStep() throws Exception {
        ScriptedAgent agent = new ScriptedAgent("tool", "tool", "tool");
        List<AgentEvent> events = new ArrayList<>();
        agent.setEventListener(event -> {
            events.add(event);
            // 收到第一个工具结果后请求停止
            agent.stop();
        });

        agent.runAsync("你好").get(5, TimeUnit.SECONDS);

        assertEquals(2, events.size(), "停止后不应再执行后面的步骤");
        assertEquals(AgentEvent.Tool.class, events.get(0).getClass());
        assertEquals(new AgentEvent.Fail("任务执行出错：运行被中止"), events.get(1));
    }

    @Test
    void runReturnsStepResultsAndConclusion() {
        ScriptedAgent agent = new ScriptedAgent("thought", "tool", "answer");

        String result = agent.run("你好");

        assertEquals("Step 1: 工具结果\nStep 2: 工具结果\nStep 3: 思考完成 - 无需行动\n直接回答", result);
    }

    @Test
    void runRejectsEmptyPromptAndKeepsAgentIdle() {
        ScriptedAgent agent = new ScriptedAgent("answer");

        assertThrows(IllegalArgumentException.class, () -> agent.run(""));

        assertEquals(AgentState.IDLE, agent.getState());
    }
}
