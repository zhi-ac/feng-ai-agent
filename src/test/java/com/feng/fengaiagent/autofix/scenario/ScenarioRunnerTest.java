package com.feng.fengaiagent.autofix.scenario;

import com.feng.fengaiagent.autofix.AutofixPaths;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScenarioRunnerTest {

    @TempDir
    Path base;

    private ScenarioRunner runner;

    @BeforeEach
    void setUp() {
        runner = new ScenarioRunner(base);
    }

    @Test
    void prepareWorkspaceCopiesScenarioAndInitsGit() throws Exception {
        runner.prepareWorkspace("BUG-001", ScenarioRunner.SCENARIO_COUPON);

        Path workspace = runner.workspacePath("BUG-001");
        assertTrue(Files.exists(workspace.resolve("src/OrderService.java")));
        assertTrue(Files.exists(workspace.resolve("test/Main.java")));
        assertTrue(Files.exists(workspace.resolve("README.md")));
        assertTrue(Files.isDirectory(workspace.resolve(".git")));
    }

    @Test
    void prepareWorkspaceKeepsExistingChanges() throws Exception {
        runner.prepareWorkspace("BUG-001", ScenarioRunner.SCENARIO_COUPON);
        Path source = runner.workspacePath("BUG-001").resolve("src/OrderService.java");
        Files.writeString(source, "// 被修改过的内容");

        runner.prepareWorkspace("BUG-001", ScenarioRunner.SCENARIO_COUPON);

        assertEquals("// 被修改过的内容", Files.readString(source));
    }

    @Test
    void eachTicketGetsItsOwnWorkspace() {
        runner.prepareWorkspace("BUG-001", ScenarioRunner.SCENARIO_COUPON);
        runner.prepareWorkspace("BUG-002", ScenarioRunner.SCENARIO_COUPON);

        assertFalse(runner.workspacePath("BUG-001").equals(runner.workspacePath("BUG-002")));
    }

    @Test
    void buggyCodeFailsVerificationOnWebEntry() {
        runner.prepareWorkspace("BUG-001", ScenarioRunner.SCENARIO_COUPON);

        ScenarioRunResult result = runner.run("BUG-001", "unitPrice=60;quantity=2;coupon=FULL_100_MINUS_20", true);

        assertTrue(result.compiled(), result.error());
        assertNotNull(result.result().get("pay"));
        assertFalse(result.passed());
        assertEquals(1, result.exitCode());
        assertEquals(120, result.result().get("total"));
        assertEquals(40, result.result().get("discount"));
        assertEquals(80, result.result().get("pay"));
        assertEquals(100, result.result().get("expectedPay"));
        assertEquals("web", result.result().get("entry"));
        assertTrue(result.logContent().contains("[web]"));
        assertTrue(result.logContent().contains("校验失败"));
    }

    @Test
    void apiEntryHasTheSameProblem() {
        runner.prepareWorkspace("BUG-005", ScenarioRunner.SCENARIO_COUPON);

        ScenarioRunResult result = runner.run("BUG-005", "unitPrice=20;quantity=5;coupon=FULL_100_MINUS_20;entry=api", false);

        assertFalse(result.passed());
        assertEquals("api", result.result().get("entry"));
        assertTrue(result.logContent().contains("[api]"));
        assertEquals(0, result.result().get("pay"));
    }

    @Test
    void noCouponCasePasses() {
        runner.prepareWorkspace("BUG-009", ScenarioRunner.SCENARIO_COUPON);

        ScenarioRunResult result = runner.run("BUG-009", "unitPrice=30;quantity=4;coupon=NONE", false);

        assertTrue(result.passed());
        assertEquals(120, result.result().get("pay"));
        assertEquals(0, result.result().get("discount"));
    }

    @Test
    void fixedCodePassesVerification() throws Exception {
        runner.prepareWorkspace("BUG-001", ScenarioRunner.SCENARIO_COUPON);
        Path source = runner.workspacePath("BUG-001").resolve("src/OrderService.java");
        String code = Files.readString(source);
        assertTrue(code.contains("int discount = coupon[1] * quantity;"));
        Files.writeString(source, code.replace("int discount = coupon[1] * quantity;", "int discount = coupon[1];"));

        ScenarioRunResult result = runner.run("BUG-001", "unitPrice=60;quantity=2;coupon=FULL_100_MINUS_20", true);

        assertTrue(result.compiled(), result.error());
        assertTrue(result.passed());
        assertEquals(0, result.exitCode());
        assertEquals(100, result.result().get("pay"));
        assertEquals(20, result.result().get("discount"));
        assertTrue(result.logContent().contains("校验通过"));
    }

    @Test
    void screenshotIsGeneratedAsPng() throws Exception {
        runner.prepareWorkspace("BUG-001", ScenarioRunner.SCENARIO_COUPON);

        ScenarioRunResult result = runner.run("BUG-001", "unitPrice=60;quantity=2;coupon=FULL_100_MINUS_20", true);

        assertNotNull(result.screenshotPath());
        Path screenshot = Path.of(result.screenshotPath());
        assertTrue(Files.exists(screenshot));
        byte[] bytes = Files.readAllBytes(screenshot);
        assertEquals((byte) 0x89, bytes[0]);
        assertEquals((byte) 0x50, bytes[1]);
        assertEquals((byte) 0x4E, bytes[2]);
        assertEquals((byte) 0x47, bytes[3]);
        assertTrue(screenshot.startsWith(AutofixPaths.screenshotDir(base)));
    }

    @Test
    void brokenCodeReportsCompileError() throws Exception {
        runner.prepareWorkspace("BUG-001", ScenarioRunner.SCENARIO_COUPON);
        Files.writeString(runner.workspacePath("BUG-001").resolve("src/OrderService.java"), "this is not java");

        ScenarioRunResult result = runner.run("BUG-001", "unitPrice=60;quantity=2;coupon=NONE", false);

        assertFalse(result.compiled());
        assertEquals("编译失败", result.error());
    }

    @Test
    void parseInputHandlesOrderAndWhitespace() {
        var params = ScenarioRunner.parseInput("unitPrice=60; quantity=2 ;coupon=FULL_100_MINUS_20");

        assertEquals(3, params.size());
        assertEquals("60", params.get("unitPrice"));
        assertEquals("2", params.get("quantity"));
        assertEquals("FULL_100_MINUS_20", params.get("coupon"));
    }

    @Test
    void clearWorkspacesRemovesEverything() {
        runner.prepareWorkspace("BUG-001", ScenarioRunner.SCENARIO_COUPON);

        runner.clearWorkspaces();

        assertFalse(Files.exists(runner.workspacePath("BUG-001")));
    }
}
