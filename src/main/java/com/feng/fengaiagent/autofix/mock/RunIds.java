package com.feng.fengaiagent.autofix.mock;

import java.util.UUID;

/**
 * 运行编号生成器：每次运行修复流程都有一个唯一编号，用来标记"这张单是谁领走的"
 */
public final class RunIds {

    private RunIds() {
    }

    public static String next() {
        return "run-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }
}
