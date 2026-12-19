# 准入层小改：优先队列 → 数值准入线（可执行方案）

> 交给执行 agent 的任务书。范围刻意收小：**不做 aging、不做 level2 分级、不做 mode 开关回退**。
> 原则：只改下面列出的文件，其余一律不动；不破坏已完成的缓存/降级/流式链路。

## 1. 目标与语义

现状：`AdmissionGate` 用 `PriorityBlockingQueue`（付费插队）+ 过载时拒免费。
改为：**平时所有请求 FIFO 公平排队；过载时把"准入线"从 0 抬到 1，级别低于线的请求在入口直接拒**。

- 级别数值化：`FREE = 0`，`PAID = 1`（数值越大优先级越高，未来可扩 VIP=2 等）。
- 准入线 `admissionLevel`：正常 = 0（人人可入队）；`monitor.isOverloaded()` 为 true = 1（只放行 level >= 1）。
- 判定统一为一条规则：`tier.level() < admissionLevel()` → 拒绝。入口判一次，出队派发时再判一次（排队期间可能刚过载）。
- 队列改 `LinkedBlockingQueue`（FIFO），删掉 `compareTo`。队列内不再有优先级，也就不存在队内饿死；持续过载时免费被拒是**设计意图**（Load Shedding），不是 bug。
- 复用现有 `OverloadMonitor.isOverloaded()`（CPU > 0.85 或排队 P90 > 3s），**OverloadMonitor、GuardProperties、Controller、前端全部不改**。`Tier.of(String)` 签名不变，Controller 无感。

## 2. 改动清单（共 2 个代码文件）

### 2.1 `src/main/java/com/feng/fengaiagent/loveapp/guard/AdmissionGate.java`

按顺序做以下 6 处修改：

**(a) import**：删 `java.util.concurrent.PriorityBlockingQueue`，加 `java.util.concurrent.LinkedBlockingQueue`。

**(b) Tier 枚举加数值级别**（保留枚举名和 `of()`，外部调用不受影响）：

```java
public enum Tier {
    FREE(0), PAID(1);

    private final int level;

    Tier(int level) {
        this.level = level;
    }

    /** 数值越大优先级越高；准入线以下被拒 */
    public int level() {
        return level;
    }

    public static Tier of(String value) {
        return "paid".equalsIgnoreCase(value) ? PAID : FREE;
    }
}
```

**(c) Waiter 去掉排序**：删 `implements Comparable<Waiter>` 和整个 `compareTo` 方法。其余字段（`tier`、`enqueuedAt`、`cancelled`、`granted`、`abandoned`）全部保留——`enqueuedAt` 仍用于上报排队延迟。

**(d) 队列字段换类型**：

```java
private final LinkedBlockingQueue<Waiter> queue = new LinkedBlockingQueue<>();
```

**(e) 新增准入线方法 + 替换两处判定**：

```java
/** 当前准入线：正常 0（全员可排），过载抬到 1（仅 level>=1 可入） */
public int admissionLevel() {
    return monitor.isOverloaded() ? 1 : 0;
}
```

- `admit()` 里第 116 行附近的 `if (tier == Tier.FREE && monitor.isOverloaded())` 改为
  `if (tier.level() < admissionLevel())`，日志文案可加 `admissionLevel={}`，其余拒绝逻辑（rejectedCount、Rejected("系统繁忙，请稍后再试")）不动。
- `dispatchLoop()` 里第 167 行附近的 `if (waiter.tier == Tier.FREE && monitor.isOverloaded())` 改为
  `if (waiter.tier.level() < admissionLevel())`，`waiter.cancelled.set(true)` 及后续流程不动。

**(f) 类 javadoc 更新**：把"优先级排队（付费先过）"的描述改为"FIFO 排队 + 数值准入线：平时全员公平排队，过载时准入线抬到 1，级别不足的请求入口拒绝（Load Shedding），并发闸语义不变"。注明：未做 aging，持续过载下低级别请求被拒是预期行为。

**不许动的部分**：`Permit`（CAS 幂等 close）、`Admission` sealed 接口、`MAX_WAIT_MILLIS=30s` 超时拒绝、abandoned/cancelled 竞态处理、`slots` 信号量、`withAdmission`、`start/stop`、监控观察方法。`dispatchLoop` 的 peek → acquire → poll 结构保留（对 LinkedBlockingQueue 同样成立）。

### 2.2 `src/test/java/com/feng/fengaiagent/loveapp/guard/AdmissionGateTest.java`

- **改 1 个**：`付费优先_同级FIFO`（105~152 行）改名 `全员FIFO_入队顺序即出队顺序`，提交顺序 free1 → free2 → paid 不变，断言改为：

```java
Assertions.assertEquals(List.of("free1", "free2", "paid"), order, "FIFO：按入队顺序出队");
```

- **加 1 个**（验证准入线本身）：

```java
@Test
void 准入线_正常为0_过载抬到1() {
    Assertions.assertEquals(0, gate.admissionLevel());
    monitor.recordQueueDelay(properties.getQueueDelayThresholdMillis() + 1000);
    Assertions.assertEquals(1, gate.admissionLevel());
}
```

- 其余测试（并发闸、过载拒免费保付费、幂等 close、治理关闭直通）**保持不变且必须继续全绿**——它们正好验证语义兼容。

## 3. 明确不做（防执行 agent 扩权）

- 不做 aging / 等待时间补偿。
- 不做 level2 等多级阈值，不改 `OverloadMonitor`、`GuardProperties`、`application.yml`。
- 不加 mode 开关；不新建类/文件（除本方案涉及的修改）。
- 不改 Controller、LoveApp、FallbackHandler、缓存 Advisor、前端。
- 不造压测数据。

## 4. 验证（最小化，只做这两步）

```bash
JAVA_HOME=F:/install/java/JDK-21 mvn -o test-compile
JAVA_HOME=F:/install/java/JDK-21 mvn -o test -Dtest=AdmissionGateTest
```

（若本地仓库缺依赖再去掉 `-o`。）通过标准：编译零错误，AdmissionGateTest 6 个测试全绿。不启动应用、不调真实模型。

## 5. 收尾

- 若 `docs/loveapp/design.md`中有"优先队列/付费插队"表述，同步改为"数值准入线 + FIFO"口径（只改相关句子，不重写文档）。
- 向 `.workbuddy/memory/` 当天日志追加一条变更记录（append-only）。

## 6. 验收口径（一句话）

平时先来先服务；过载时准入线 0→1，免费（level 0）入口即拒、付费（level 1）照常 FIFO 排队；在途并发仍 ≤ maxConcurrent，许可生命周期与幂等语义不变。
