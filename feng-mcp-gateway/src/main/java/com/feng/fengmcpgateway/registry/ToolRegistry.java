package com.feng.fengmcpgateway.registry;

import cn.hutool.crypto.digest.DigestUtil;
import org.springframework.ai.tool.ToolCallback;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 真实工具注册表：外界（MCP 客户端）看不到这里的工具，只能通过元工具按需发现和调用。
 * 元工具自身不注册进来，防止 AI 递归发现元工具。
 */
public class ToolRegistry {

    /** name -> 条目，保持注册顺序 */
    private final Map<String, ToolEntry> entries = new LinkedHashMap<>();

    public void register(ToolCallback callback, String summary, String category,
                         String outputHint, String exampleArguments) {
        String name = callback.getToolDefinition().name();
        if (entries.containsKey(name)) {
            throw new IllegalArgumentException("工具名重复: " + name);
        }
        String hash = DigestUtil.sha256Hex(callback.getToolDefinition().inputSchema()).substring(0, 8);
        entries.put(name, new ToolEntry(callback, summary, category, outputHint, exampleArguments, hash));
    }

    public Optional<ToolEntry> find(String name) {
        return Optional.ofNullable(entries.get(name));
    }

    public int size() {
        return entries.size();
    }

    public List<ToolEntry> all() {
        return List.copyOf(entries.values());
    }

    /**
     * 目录检索：keyword 对 name+summary 不区分大小写包含匹配；category 精确匹配（忽略大小写）。
     * 两个条件都为空时返回全部。
     */
    public List<ToolEntry> search(String keyword, String category) {
        String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        String cat = category == null ? "" : category.trim().toLowerCase(Locale.ROOT);
        List<ToolEntry> result = new ArrayList<>();
        for (ToolEntry e : entries.values()) {
            boolean matchKw = kw.isEmpty()
                    || e.name().toLowerCase(Locale.ROOT).contains(kw)
                    || e.summary().toLowerCase(Locale.ROOT).contains(kw);
            boolean matchCat = cat.isEmpty() || e.category().toLowerCase(Locale.ROOT).equals(cat);
            if (matchKw && matchCat) {
                result.add(e);
            }
        }
        return result;
    }

    /**
     * 工具名不存在时给出最相近的候选（编辑距离升序，取前 3），引导 AI 回到 list_tools。
     */
    public List<String> suggest(String wrongName) {
        String w = wrongName == null ? "" : wrongName.toLowerCase(Locale.ROOT);
        return entries.keySet().stream()
                .sorted(Comparator.comparingInt(n -> editDistance(w, n.toLowerCase(Locale.ROOT))))
                .limit(3)
                .toList();
    }

    static int editDistance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = cur;
            cur = tmp;
        }
        return prev[b.length()];
    }
}