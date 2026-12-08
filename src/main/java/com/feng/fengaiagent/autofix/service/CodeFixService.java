package com.feng.fengaiagent.autofix.service;

import com.feng.fengaiagent.autofix.scenario.ScenarioRunner;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 改代码并提交（流程第四步）
 * <p>
 * 三条规矩：
 * 1. 只能改工作区里 src/ 目录下的业务代码，校验程序 test/ 不允许修改；
 * 2. 改动尽量小：最多改 2 个文件、30 行；
 * 3. 只新建分支并提交，不推送（这里没有提供任何推送能力）。
 */
@Slf4j
public class CodeFixService {

    /** 最多允许改动的文件数 */
    public static final int MAX_FILES = 2;
    /** 最多允许改动的行数（新增 + 删除） */
    public static final int MAX_LINES = 30;

    private final ScenarioRunner scenarioRunner;

    public CodeFixService(ScenarioRunner scenarioRunner) {
        this.scenarioRunner = scenarioRunner;
    }

    /**
     * 改动检查结果
     */
    public record ChangeCheck(boolean allowed, int files, int lines, String detail) {
    }

    /**
     * 列出工作区里的源码文件
     */
    public List<String> listSourceFiles(String ticketId) {
        Path src = scenarioRunner.workspacePath(ticketId).resolve("src");
        List<String> names = new ArrayList<>();
        if (Files.isDirectory(src)) {
            try (var stream = Files.list(src)) {
                stream.filter(p -> p.toString().endsWith(".java"))
                        .map(p -> p.getFileName().toString())
                        .sorted()
                        .forEach(names::add);
            } catch (IOException e) {
                throw new UncheckedIOException("读取源码目录失败", e);
            }
        }
        return names;
    }

    /**
     * 读取工作区里的一个文本文件
     */
    public String readFile(String ticketId, String fileName) {
        Path file = resolveExistingFile(ticketId, fileName);
        if (file == null) {
            return "错误：文件不存在：" + fileName;
        }
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "错误：读取文件失败：" + e.getMessage();
        }
    }

    /**
     * 读取工作区里全部源码文件
     */
    public Map<String, String> readSourceFiles(String ticketId) {
        Map<String, String> files = new TreeMap<>();
        for (String name : listSourceFiles(ticketId)) {
            files.put("src/" + name, readFile(ticketId, "src/" + name));
        }
        return files;
    }

    /**
     * 打补丁：把文件中的一段原文替换为新内容
     *
     * @return 执行结果说明
     */
    public String applyPatch(String ticketId, String fileName, String oldText, String newText) {
        if (!fileName.startsWith("src/")) {
            return "错误：只允许修改 src/ 目录下的业务代码，不允许修改 " + fileName;
        }
        Path file = resolveExistingFile(ticketId, fileName);
        if (file == null) {
            return "错误：文件不存在：" + fileName;
        }
        if (oldText == null || oldText.isBlank()) {
            return "错误：必须提供要替换的原文";
        }
        try {
            String content = Files.readString(file, StandardCharsets.UTF_8);
            int first = content.indexOf(oldText);
            if (first < 0) {
                return "错误：在 " + fileName + " 中找不到要替换的原文，请先读取文件后原样复制";
            }
            if (content.indexOf(oldText, first + 1) >= 0) {
                return "错误：要替换的原文在 " + fileName + " 中出现了多次，请提供更长的、能唯一确定的原文";
            }
            Files.writeString(file, content.substring(0, first) + newText + content.substring(first + oldText.length()),
                    StandardCharsets.UTF_8);
            return "已修改 " + fileName;
        } catch (IOException e) {
            return "错误：写入文件失败：" + e.getMessage();
        }
    }

    /**
     * 检查改动是否符合"最小变更"的要求
     */
    public ChangeCheck checkChanges(String ticketId) {
        Path workspace = scenarioRunner.workspacePath(ticketId);
        ScenarioRunner.ProcessOutput add = scenarioRunner.exec(workspace, List.of("git", "add", "-A"));
        if (add.exitCode() != 0) {
            return new ChangeCheck(false, 0, 0, "无法检查改动（git add 失败）：" + add.output());
        }
        ScenarioRunner.ProcessOutput diff = scenarioRunner.exec(workspace,
                List.of("git", "diff", "--cached", "--numstat"));
        if (diff.exitCode() != 0) {
            return new ChangeCheck(false, 0, 0, "无法检查改动（git diff 失败）：" + diff.output());
        }
        int files = 0;
        int lines = 0;
        for (String line : diff.output().split("\n")) {
            String[] parts = line.trim().split("\t");
            if (parts.length < 3) {
                continue;
            }
            files++;
            String path = parts[2];
            if (!path.startsWith("src/")) {
                return new ChangeCheck(false, files, lines, "不允许修改 src/ 目录以外的文件：" + path);
            }
            lines += parseIntOrZero(parts[0]) + parseIntOrZero(parts[1]);
        }
        if (files == 0) {
            return new ChangeCheck(false, 0, 0, "没有任何改动");
        }
        if (files > MAX_FILES) {
            return new ChangeCheck(false, files, lines, "改动文件数 " + files + " 超过上限 " + MAX_FILES);
        }
        if (lines > MAX_LINES) {
            return new ChangeCheck(false, files, lines, "改动行数 " + lines + " 超过上限 " + MAX_LINES);
        }
        return new ChangeCheck(true, files, lines, "改动 " + files + " 个文件、" + lines + " 行，符合最小变更要求");
    }

    /**
     * 新建分支并提交改动（不推送）
     *
     * @return 提交结果说明，包含分支名和提交编号
     */
    public String commit(String ticketId, String message) {
        ChangeCheck check = checkChanges(ticketId);
        if (!check.allowed()) {
            return "错误：改动不符合要求，不能提交：" + check.detail();
        }
        Path workspace = scenarioRunner.workspacePath(ticketId);
        String branch = "fix/" + ticketId;
        // 分支已存在（例如验证未通过后再次修改）时，直接在当前分支上继续提交
        ScenarioRunner.ProcessOutput current = scenarioRunner.exec(workspace,
                List.of("git", "rev-parse", "--abbrev-ref", "HEAD"));
        if (!branch.equals(current.output().trim())) {
            ScenarioRunner.ProcessOutput checkout = scenarioRunner.exec(workspace,
                    List.of("git", "checkout", "-q", "-b", branch));
            if (checkout.exitCode() != 0) {
                return "错误：新建分支失败：" + checkout.output();
            }
        }
        String commitMessage = message == null || message.isBlank() ? "修复 " + ticketId : message;
        ScenarioRunner.ProcessOutput commit = scenarioRunner.exec(workspace,
                Arrays.asList("git", "-c", "i18n.commitEncoding=utf-8", "commit", "-q", "-m", commitMessage));
        if (commit.exitCode() != 0) {
            return "错误：提交失败：" + commit.output();
        }
        ScenarioRunner.ProcessOutput hash = scenarioRunner.exec(workspace,
                List.of("git", "rev-parse", "--short", "HEAD"));
        return "已提交到分支 " + branch + "，提交编号 " + hash.output().trim() + "（未推送）";
    }

    /**
     * 撤销工作区里尚未提交的改动
     */
    public String discardChanges(String ticketId) {
        Path workspace = scenarioRunner.workspacePath(ticketId);
        scenarioRunner.exec(workspace, List.of("git", "reset", "-q", "--hard", "HEAD"));
        scenarioRunner.exec(workspace, List.of("git", "clean", "-fdq"));
        return "已撤销未提交的改动";
    }

    private Path resolveExistingFile(String ticketId, String fileName) {
        Path workspace = scenarioRunner.workspacePath(ticketId).toAbsolutePath().normalize();
        Path file = workspace.resolve(fileName).toAbsolutePath().normalize();
        if (!file.startsWith(workspace) || !Files.isRegularFile(file)) {
            return null;
        }
        return file;
    }

    private static int parseIntOrZero(String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
