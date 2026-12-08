package com.feng.fengaiagent.autofix.scenario;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.feng.fengaiagent.autofix.AutofixPaths;
import com.feng.fengaiagent.autofix.model.FixTicket;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 场景运行器：负责"把出问题的操作再走一遍"
 * <p>
 * 每张单子有一个独立的代码工作区（workspace/单号），是从同一份示例程序复制出来的独立 git 仓库。
 * 运行器在工作区里编译并运行示例程序，产出日志和验证截图。
 */
@Slf4j
public class ScenarioRunner {

    /** 优惠券金额计算场景 */
    public static final String SCENARIO_COUPON = "coupon";

    /** 示例程序包含的文件（相对于场景目录） */
    private static final Map<String, List<String>> SCENARIO_FILES = Map.of(
            SCENARIO_COUPON, List.of(
                    "src/OrderService.java",
                    "src/OrderResult.java",
                    "src/ScenarioLogger.java",
                    "test/Main.java",
                    "README.md"
            )
    );

    private static final String SCENARIO_RESOURCE_ROOT = "/autofix/scenario/";

    private final Path baseDir;
    private final ObjectMapper mapper = new ObjectMapper();

    public ScenarioRunner(Path baseDir) {
        this.baseDir = baseDir.toAbsolutePath();
    }

    /**
     * 单子的代码工作区路径
     */
    public Path workspacePath(String ticketId) {
        return AutofixPaths.workspace(baseDir).resolve(ticketId);
    }

    /**
     * 准备工作区：从示例程序复制一份独立的代码副本，并初始化为 git 仓库
     * <p>
     * 如果工作区已经存在，则不做任何改动，保留已有的修改。
     */
    public synchronized void prepareWorkspace(String ticketId, String scenarioId) {
        Path workspace = workspacePath(ticketId);
        if (Files.isDirectory(workspace.resolve("src"))) {
            return;
        }
        try {
            for (String file : SCENARIO_FILES.getOrDefault(scenarioId, List.of())) {
                Path target = workspace.resolve(file);
                Files.createDirectories(target.getParent());
                try (InputStream in = ScenarioRunner.class.getResourceAsStream(SCENARIO_RESOURCE_ROOT + scenarioId + "/" + file)) {
                    if (in == null) {
                        throw new IllegalStateException("示例程序文件不存在：" + scenarioId + "/" + file);
                    }
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            // 以点开头的文件在打包时容易被漏掉，这里直接写出
            Files.writeString(workspace.resolve(".gitignore"), "out/\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("准备工作区失败：" + workspace, e);
        }
        initGit(workspace);
    }

    /**
     * 清空全部工作区
     */
    public synchronized void clearWorkspaces() {
        Path root = AutofixPaths.workspace(baseDir);
        if (!Files.isDirectory(root)) {
            return;
        }
        try (var stream = Files.list(root)) {
            for (Path dir : stream.toList()) {
                deleteRecursively(dir);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("清空工作区失败", e);
        }
    }

    /**
     * 清空全部截图
     */
    public synchronized void clearScreenshots() {
        Path root = AutofixPaths.screenshotDir(baseDir);
        if (!Files.isDirectory(root)) {
            return;
        }
        try (var stream = Files.list(root)) {
            for (Path file : stream.toList()) {
                Files.deleteIfExists(file);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("清空截图失败", e);
        }
    }

    /**
     * 在单子的工作区里，按复现输入把问题场景运行一遍
     *
     * @param ticketId      单号
     * @param reproInput    复现输入，格式：unitPrice=60;quantity=2;coupon=FULL_100_MINUS_20
     * @param withScreenshot 是否生成验证截图
     */
    public synchronized ScenarioRunResult run(String ticketId, String reproInput, boolean withScreenshot) {
        Path workspace = workspacePath(ticketId);
        if (!Files.isDirectory(workspace.resolve("src"))) {
            return new ScenarioRunResult(ticketId, null, false, -1, false, "", Map.of(), null,
                    "工作区不存在：" + workspace);
        }
        Map<String, String> params = parseInput(reproInput);
        String entry = params.getOrDefault("entry", "web");

        // 1. 编译
        List<String> compileCommand = new ArrayList<>();
        compileCommand.add(jdkTool("javac").toString());
        compileCommand.add("-encoding");
        compileCommand.add("UTF-8");
        compileCommand.add("-d");
        compileCommand.add("out");
        try (var stream = Files.list(workspace.resolve("src"))) {
            for (Path source : stream.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
                compileCommand.add(source.toString());
            }
        } catch (IOException e) {
            return new ScenarioRunResult(ticketId, entry, false, -1, false, "", Map.of(), null, "读取源码失败：" + e.getMessage());
        }
        compileCommand.add(workspace.resolve("test").resolve("Main.java").toString());
        ProcessOutput compileOutput = exec(workspace, compileCommand);
        if (compileOutput.exitCode != 0) {
            return new ScenarioRunResult(ticketId, entry, false, compileOutput.exitCode, false,
                    compileOutput.output, Map.of(), null, "编译失败");
        }

        // 2. 运行
        List<String> runCommand = new ArrayList<>();
        runCommand.add(jdkTool("java").toString());
        runCommand.add("-Dfile.encoding=UTF-8");
        runCommand.add("-Dstdout.encoding=UTF-8");
        runCommand.add("-cp");
        runCommand.add("out");
        runCommand.add("Main");
        for (Map.Entry<String, String> param : params.entrySet()) {
            runCommand.add(param.getKey() + "=" + param.getValue());
        }
        ProcessOutput runOutput = exec(workspace, runCommand);

        // 3. 解析输出：最后一行 RESULT 是结果数据，其余是日志
        String logContent = runOutput.output;
        Map<String, Object> result = new LinkedHashMap<>();
        int resultIndex = runOutput.output.lastIndexOf("RESULT {");
        if (resultIndex >= 0) {
            String json = runOutput.output.substring(resultIndex + "RESULT ".length()).trim();
            logContent = runOutput.output.substring(0, resultIndex).trim();
            try {
                result = mapper.readValue(json, new TypeReference<Map<String, Object>>() {
                });
            } catch (IOException e) {
                return new ScenarioRunResult(ticketId, entry, true, runOutput.exitCode, false, logContent,
                        Map.of(), null, "解析结果数据失败：" + e.getMessage());
            }
        } else {
            return new ScenarioRunResult(ticketId, entry, true, runOutput.exitCode, false, logContent,
                    Map.of(), null, "运行结果中没有找到结果数据");
        }
        boolean passed = Boolean.TRUE.equals(result.get("passed"));
        result.put("entry", entry);

        // 4. 截图
        String screenshotPath = null;
        if (withScreenshot) {
            try {
                Path screenshot = ScreenshotGenerator.draw(screenshotFile(ticketId), ticketId, result);
                screenshotPath = screenshot.toString();
            } catch (IOException e) {
                log.warn("生成截图失败：{}", e.getMessage());
            }
        }
        return new ScenarioRunResult(ticketId, entry, true, runOutput.exitCode, passed, logContent, result,
                screenshotPath, null);
    }

    /**
     * 运行一遍问题场景并返回日志内容（用于给单子签发初始日志）
     */
    public String produceLog(FixTicket ticket) {
        prepareWorkspace(ticket.getId(), ticket.getScenarioId());
        Map<String, String> params = parseInput(ticket.getReproInput());
        params.putIfAbsent("entry", ticket.getEntry());
        ScenarioRunResult result = run(ticket.getId(), joinInput(params), false);
        return result.logContent();
    }

    /**
     * 解析复现输入：unitPrice=60;quantity=2;coupon=FULL_100_MINUS_20
     */
    public static Map<String, String> parseInput(String reproInput) {
        Map<String, String> params = new LinkedHashMap<>();
        if (reproInput == null) {
            return params;
        }
        for (String part : reproInput.split(";")) {
            int index = part.indexOf('=');
            if (index > 0) {
                params.put(part.substring(0, index).trim(), part.substring(index + 1).trim());
            }
        }
        return params;
    }

    /**
     * 把复现输入里的入口改成指定入口（web 或 api）
     */
    public static String withEntry(String reproInput, String entry) {
        Map<String, String> params = parseInput(reproInput);
        params.put("entry", entry);
        return joinInput(params);
    }

    private static String joinInput(Map<String, String> params) {
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<String, String> param : params.entrySet()) {
            if (builder.length() > 0) {
                builder.append(';');
            }
            builder.append(param.getKey()).append('=').append(param.getValue());
        }
        return builder.toString();
    }

    private Path screenshotFile(String ticketId) {
        String name = ticketId + "-" + System.currentTimeMillis() + ".png";
        return AutofixPaths.screenshotDir(baseDir).resolve(name);
    }

    /**
     * 当前 JDK 里的工具路径（javac / java）
     */
    private static Path jdkTool(String tool) {
        Path bin = Path.of(System.getProperty("java.home"), "bin");
        Path withExe = bin.resolve(tool + ".exe");
        return Files.exists(withExe) ? withExe : bin.resolve(tool);
    }

    public record ProcessOutput(int exitCode, String output) {
    }

    /**
     * 在工作区里执行一条命令，返回退出码和输出
     */
    public ProcessOutput exec(Path workspace, List<String> command) {
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.directory(workspace.toFile());
            builder.redirectErrorStream(true);
            Process process = builder.start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return new ProcessOutput(-1, output + "\n运行超时");
            }
            return new ProcessOutput(process.exitValue(), output);
        } catch (IOException e) {
            return new ProcessOutput(-1, "启动进程失败：" + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ProcessOutput(-1, "运行被中断");
        }
    }

    private void initGit(Path workspace) {
        if (exec(workspace, List.of("git", "init", "-q")).exitCode != 0
                || exec(workspace, List.of("git", "add", "-A")).exitCode != 0) {
            log.warn("工作区 {} 初始化 git 失败，跳过版本管理", workspace);
            return;
        }
        ProcessOutput commit = exec(workspace, List.of("git", "commit", "-q", "-m", "初始版本"));
        if (commit.exitCode != 0) {
            log.warn("工作区 {} 初始提交失败：{}", workspace, commit.output.trim());
        }
    }

    private static void deleteRecursively(Path path) throws IOException {
        if (Files.isDirectory(path)) {
            try (var stream = Files.list(path)) {
                for (Path child : stream.toList()) {
                    deleteRecursively(child);
                }
            }
        }
        // git 的对象文件在 Windows 上是只读的，删除前先恢复可写
        path.toFile().setWritable(true);
        Files.deleteIfExists(path);
    }
}
