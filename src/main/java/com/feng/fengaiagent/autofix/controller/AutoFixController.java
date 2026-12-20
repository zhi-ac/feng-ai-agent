package com.feng.fengaiagent.autofix.controller;

import com.feng.fengaiagent.autofix.AutofixPaths;
import com.feng.fengaiagent.autofix.agent.BugFixAgent;
import com.feng.fengaiagent.autofix.agent.BugFixGraphAgent;
import com.feng.fengaiagent.autofix.mock.MockDataInitializer;
import com.feng.fengaiagent.autofix.mock.RunIds;
import com.feng.fengaiagent.autofix.model.FixTicket;
import com.feng.fengaiagent.autofix.model.LogEntry;
import com.feng.fengaiagent.autofix.port.LogPlatform;
import com.feng.fengaiagent.autofix.store.TicketQueue;
import com.feng.fengaiagent.autofix.service.VerifyService;
import com.feng.fengaiagent.shared.AppPaths;
import com.feng.fengaiagent.shared.auth.AuthUser;
import com.feng.fengaiagent.shared.auth.CurrentUser;
import com.feng.fengaiagent.shared.quota.QuotaService;
import com.feng.fengaiagent.shared.quota.QuotaStore;
import jakarta.annotation.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * 自动排障接口
 */
@RestController
@RequestMapping("/ai/autofix")
public class AutoFixController {

    @Resource
    private BugFixAgent bugFixAgent;

    // 图版本智能体，与 bugFixAgent 并存，由 /run-graph 使用
    @Resource
    private BugFixGraphAgent bugFixGraphAgent;

    @Resource
    private TicketQueue ticketQueue;

    @Resource
    private VerifyService verifyService;

    // 依赖日志平台接口，不依赖具体的模拟实现
    @Resource
    private LogPlatform logPlatform;

    @Resource
    private MockDataInitializer mockDataInitializer;

    @Resource
    private AppPaths appPaths;

    @Resource
    private QuotaService quotaService;

    /**
     * 开始一次运行：领一张单子并处理到"等待人工确认"，过程事件流式推送
     */
    @GetMapping(value = "/run", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter run() {
        return stream(bugFixAgent::run);
    }

    /**
     * 开始一次运行（图版本）：走 LangGraph4j 的状态图，行为与 /run 一致
     */
    @GetMapping(value = "/run-graph", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter runGraph() {
        return stream(bugFixGraphAgent::run);
    }

    /**
     * 导出图版本的流程定义（Mermaid 源码），前端渲染成流程图
     */
    @GetMapping(value = "/graph", produces = MediaType.TEXT_PLAIN_VALUE)
    public String graph() {
        return bugFixGraphAgent.graphDiagram();
    }

    /**
     * 一次运行怎么跑：拿到本次运行编号和事件出口，返回运行结果
     */
    private interface RunAction {
        BugFixAgent.RunReport run(String runId, Consumer<BugFixAgent.FixEvent> onEvent);
    }

    /**
     * 把一次运行接成流式连接。两个入口共用这段，差别只在用哪个智能体。
     */
    private SseEmitter stream(RunAction action) {
        SseEmitter emitter = new SseEmitter(600000L);
        // 登录 + 任务额度：一次运行含多轮模型调用（docs/production/design.md §4.1）。
        // 超额发 quota_exceeded 事件后关流（EventSource 收不到 429 状态码）；智能体流程零改动
        AuthUser user = CurrentUser.require();
        if (!quotaService.tryAcquire(user.id(), user.tier(), QuotaStore.Kind.TASK)) {
            try {
                emitter.send(SseEmitter.event().name("quota_exceeded")
                        .data(QuotaService.exceededMessage(QuotaStore.Kind.TASK)));
            } catch (IOException | IllegalStateException ignored) {
                // 连接已断
            }
            emitter.complete();
            return emitter;
        }
        String runId = RunIds.next();
        CompletableFuture.runAsync(() -> {
            try {
                BugFixAgent.RunReport report = action.run(runId, event -> {
                    try {
                        emitter.send(SseEmitter.event().name("fix-event").data(event));
                    } catch (IOException e) {
                        throw new IllegalStateException("推送事件失败：客户端已断开", e);
                    }
                });
                emitter.send(SseEmitter.event().name("done").data(Map.of(
                        "runId", report.runId(),
                        "ticketId", String.valueOf(report.ticketId()),
                        "outcome", report.outcome())));
                emitter.complete();
            } catch (Exception e) {
                try {
                    emitter.send(SseEmitter.event().name("error").data(String.valueOf(e.getMessage())));
                } catch (IOException ignored) {
                    // 客户端已断开
                }
                emitter.completeWithError(e);
            }
        });
        emitter.onTimeout(emitter::complete);
        return emitter;
    }

    /**
     * 查看队列表
     */
    @GetMapping("/tickets")
    public List<FixTicket> tickets() {
        return ticketQueue.all();
    }

    /**
     * 查看一张单子
     */
    @GetMapping("/tickets/{ticketId}")
    public ResponseEntity<FixTicket> ticket(@PathVariable String ticketId) {
        FixTicket ticket = ticketQueue.get(ticketId);
        return ticket == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(ticket);
    }

    /**
     * 人工确认（流程第六步）：由人查看截图后判断是否修好；确认修好后流转单子
     */
    @PostMapping("/review")
    public FixTicket review(@RequestBody ReviewRequest request) {
        return verifyService.review(request.ticketId(), request.approved(), request.comment());
    }

    /**
     * 把模拟数据恢复到初始状态
     */
    @PostMapping("/reset")
    public Map<String, Object> reset() {
        mockDataInitializer.reset();
        return Map.of("reset", true, "tickets", ticketQueue.all().size());
    }

    /**
     * 查看验证截图
     */
    @GetMapping(value = "/screenshot", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> screenshot(@RequestParam String path) throws IOException {
        Path dir = AutofixPaths.screenshotDir(AutofixPaths.base(appPaths.tmpPath())).toAbsolutePath().normalize();
        Path file = Path.of(path).toAbsolutePath().normalize();
        if (!file.startsWith(dir) || !Files.isRegularFile(file)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(Files.readAllBytes(file));
    }

    /**
     * 查看一张单子当前对应的日志内容
     */
    @GetMapping(value = "/log/{ticketId}", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> log(@PathVariable String ticketId) throws IOException {
        LogEntry entry = logPlatform.latestEntryOf(ticketId);
        if (entry == null) {
            return ResponseEntity.notFound().build();
        }
        Path file = AutofixPaths.logDir(AutofixPaths.base(appPaths.tmpPath())).resolve(entry.getLogFile());
        if (!Files.isRegularFile(file)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok().contentType(new MediaType("text", "plain", StandardCharsets.UTF_8))
                .body(Files.readString(file, StandardCharsets.UTF_8));    }

    /**
     * 人工确认请求
     */
    public record ReviewRequest(String ticketId, boolean approved, String comment) {
    }
}
