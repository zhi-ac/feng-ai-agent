package com.feng.fengaiagent.autofix.config;

import com.feng.fengaiagent.advisor.MyLoggerAdvisor;
import com.feng.fengaiagent.autofix.AutofixPaths;
import com.feng.fengaiagent.autofix.agent.BugFixAgent;
import com.feng.fengaiagent.autofix.mock.MockDataInitializer;
import com.feng.fengaiagent.autofix.mock.MockLogService;
import com.feng.fengaiagent.autofix.mock.MockTicketSystem;
import com.feng.fengaiagent.autofix.port.LogPlatform;
import com.feng.fengaiagent.autofix.port.TicketSystem;
import com.feng.fengaiagent.autofix.store.TicketQueue;
import com.feng.fengaiagent.autofix.scenario.ScenarioRunner;
import com.feng.fengaiagent.autofix.service.CodeFixService;
import com.feng.fengaiagent.autofix.service.EvidenceValidator;
import com.feng.fengaiagent.autofix.service.LogCollectService;
import com.feng.fengaiagent.autofix.service.TicketClaimService;
import com.feng.fengaiagent.autofix.service.VerifyService;
import com.feng.fengaiagent.shared.AppPaths;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 自动排障模块的装配：把队列表、工单系统、日志服务、场景运行器和智能体组装起来
 */
@Slf4j
@Configuration
public class AutoFixConfig {

    @Bean
    public TicketQueue ticketQueue(AppPaths appPaths) {
        return new TicketQueue(AutofixPaths.base(appPaths.tmpPath()));
    }

    @Bean
    public MockTicketSystem mockTicketSystem() {
        return new MockTicketSystem();
    }

    @Bean
    public MockLogService mockLogService(AppPaths appPaths) {
        return new MockLogService(AutofixPaths.base(appPaths.tmpPath()));
    }

    @Bean
    public ScenarioRunner scenarioRunner(AppPaths appPaths) {
        return new ScenarioRunner(AutofixPaths.base(appPaths.tmpPath()));
    }

    @Bean
    public MockDataInitializer mockDataInitializer(TicketQueue ticketQueue, MockTicketSystem mockTicketSystem,
                                                  MockLogService mockLogService, ScenarioRunner scenarioRunner) {
        return new MockDataInitializer(ticketQueue, mockTicketSystem, mockLogService, scenarioRunner);
    }

    @Bean
    public TicketClaimService ticketClaimService(TicketQueue ticketQueue, TicketSystem ticketSystem,
                                                 ScenarioRunner scenarioRunner) {
        return new TicketClaimService(ticketQueue, ticketSystem, scenarioRunner);
    }

    @Bean
    public LogCollectService logCollectService(TicketQueue ticketQueue, LogPlatform logPlatform,
                                                ScenarioRunner scenarioRunner) {
        return new LogCollectService(ticketQueue, logPlatform, scenarioRunner);
    }

    @Bean
    public EvidenceValidator evidenceValidator() {
        return new EvidenceValidator();
    }

    @Bean
    public CodeFixService codeFixService(ScenarioRunner scenarioRunner) {
        return new CodeFixService(scenarioRunner);
    }

    @Bean
    public VerifyService verifyService(TicketQueue ticketQueue, ScenarioRunner scenarioRunner) {
        return new VerifyService(ticketQueue, scenarioRunner);
    }

    @Bean
    public BugFixAgent bugFixAgent(TicketQueue ticketQueue, TicketClaimService ticketClaimService,
                                   LogCollectService logCollectService, EvidenceValidator evidenceValidator,
                                   CodeFixService codeFixService, VerifyService verifyService,
                                   ChatModel dashscopeChatModel) {
        ChatClient chatClient = ChatClient.builder(dashscopeChatModel)
                .defaultAdvisors(new MyLoggerAdvisor())
                .build();
        return new BugFixAgent(ticketQueue, ticketClaimService, logCollectService, evidenceValidator,
                codeFixService, verifyService, chatClient);
    }
}
