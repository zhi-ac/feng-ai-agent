# loveapp 问答服务高可用治理方案

> 状态：**已实现**（2026-12-16，四步全部落地；10 个纯单测通过，未调真实模型。压测数据待补）
> 实现与方案的差异：①降级流末尾用 `[[degraded:xxx]]` 内部标记，由 Controller 翻译成 SSE degraded 事件；②首 token 超时用 Flux.timeout 三参重载（首元素计时、后续 Flux.never()）；③/cpu 采集用 com.sun.management.OperatingSystemMXBean.getCpuLoad()（JDK14+），整机口径，容器环境需换 cgroup 指标。
> 一句话目标：慢→流式（已有）；贵→首问缓存；峰→FIFO 排队 + 数值准入线；扛不住→按 CPU/排队延迟抬准入线丢低级别；降级→缓存答案或小模型；上游→前端+准入双层拦截。

## 1. 范围与不变量

只动 loveapp 模块 + 前端 LoveChat.vue。以下**不许破坏**：

- `/chat/sync`、`/chat/sse`、`/chat/server_sent_event`、`/chat/sse_emitter` 四个现有接口的行为（新增治理是"包一层"，不是改语义）。
- `MessageChatMemoryAdvisor` 多轮记忆、RAG 问答、结构化报告、工具/MCP 调用等现有能力。
- manus 内核、autofix、techtrend 一概不动。
- 新增代码全部放 `com.feng.fengaiagent.loveapp.guard` 包（业务分包规范；仅 loveapp 用，不进 shared）。

## 2. 总体链路

```
前端(防抖/禁重复提交/带tier)
  → AdmissionGate 准入层(付费/免费两级队列 + Semaphore并发闸 + CPU/排队延迟过载判断)
    → LoveApp.doChatByStream
      → AnswerCacheAdvisor(advisor链, order最高优先)
          首问且命中 → 缓存答案切片回放成 Flux（不调模型）
          未命中 → 模型调用(主 qwen-max)
                     失败/超时/过载降级 → 缓存兜底 → 小模型 qwen-turbo
      → MessageChatMemoryAdvisor(原样保留)
  → SSE 流式返回(原样保留)
```

## 3. 缓存设计（核心决策：按上下文状态分流）

### 3.1 为什么不能只按问题缓存

模型真实输入 = 系统提示词 + 最近10轮历史 + 本次问题。同一问题在不同 chatId 下答案不同，
key 只用 message 会跨会话串答案（正确性事故）。而 key 拼全量历史则每轮都变，命中率趋近零。

### 3.2 分流规则

| 请求类型 | 判定 | 缓存策略 |
|---|---|---|
| 首问（该 chatId 无历史） | `ChatMemory.get(chatId)` 为空 | key = hash(规范化后的问题)，可缓存、可命中 |
| 多轮（有历史） | 历史非空 | 透传不缓存（本期不做） |

- 首问重复率最高（FAQ 式问题），把缓存火力集中在最安全、命中率最高的一段。
- 判定放在 `AnswerCacheAdvisor.before`：从 advisor 上下文取 `CHAT_MEMORY_CONVERSATION_ID_KEY`，查 ChatMemory。
  注意 advisor 顺序：Cache 的 order 必须**先于** MemoryAdvisor 执行读取（此时历史尚未拼入），且命中回放时**仍要把本轮问答写回 ChatMemory**，否则第二轮上下文断裂。
- 问题规范化：trim + 全角转半角 + 连续空白折叠，再 SHA-256。不做同义改写（避免引入额外模型调用，违背省钱初衷）。

### 3.3 存储与淘汰

- 本期用进程内 `LinkedHashMap`(accessOrder) + 容量上限做 LRU，synchronized 包装；不引 Caffeine，零新依赖。
- value：完整答案文本 + 写入时间。TTL 24h（恋爱建议时效性弱，可配置）。
- 上限 1000 条，超限淘汰最久未访问；重启即丢，可接受（缓存可丢弃，同 techtrend 周报思路）。
- 演进方向（本期不做）：语义缓存——问题 embedding 与缓存问题算余弦相似度，>0.95 命中；loveapp 已有 VectorStore 基础设施。

### 3.4 流式回放（缓存命中的体验一致性）

命中后把整段答案按 ~20 字符切片，`Flux.fromIterable(chunks).delayElements(30ms)` 回放，
前端 EventSource 无感知，不用为缓存写第二套渲染。术语：**缓存回放的流式伪装**。

### 3.5 写缓存时机

只缓存"首问 + 模型正常完成"的答案。用 `MessageAggregator`（MyLoggerAdvisor 同款用法）聚合流式分片，
流正常 complete 才写入；中途出错/客户端断开不写，防止缓存半截答案。

## 4. 准入层：FIFO 排队 + 数值准入线 + 过载丢弃

### 4.1 数值准入线

- 请求带 `tier` 参数（`paid` / `free`，缺省 free）。本期无真实计费，tier 由前端开关模拟，文档注明是机制演示。
- 级别数值化：FREE=0、PAID=1（可扩 VIP=2 等）。准入线 `admissionLevel()`：正常 0（全员可入队），过载抬到 1（仅 level>=1 可入）；判定统一为 `tier.level() < admissionLevel()` → 拒。
- FIFO 队列：`LinkedBlockingQueue`（先来先服务）+ `Semaphore(maxConcurrent=4)` 控同时在跑的模型调用数。
- 请求先入队，许可释放时按入队顺序取下一个；排队即"等许可"，不占模型并发。未做 aging，持续过载下低级别被拒是设计意图（Load Shedding）。

### 4.2 过载判断（两个信号，任一超阈即过载）

| 信号 | 采集 | 默认阈值 |
|---|---|---|
| CPU | `OperatingSystemMXBean.getSystemCpuLoad()`，后台每秒采样滑动平均 | > 0.85 |
| 排队延迟 | 请求入队时间戳，出队时算等待时长；取最近窗口 P90 | > 3s |

- **过载时的动作**：准入线 0→1，新来的 free（level 0）请求直接拒（HTTP 429 + 明确文案"当前繁忙，请稍后再试"），paid（level 1）照常排队。
  已在队列里的 free 请求出队时若准入线仍为 1 → 同样拒掉（入口判一次，派发时再判一次）。保住付费链路，而不是整体打挂。
- 拒绝走 SSE 场景的兼容处理：`/chat/sse` 返回 Flux 时以一条 `event: busy` + 错误文案结束流（EventSource 收不到 429 状态码，必须用事件通知前端）；sync 接口正常返回 429。
- 阈值全部进 `application.yml`（`loveapp.guard.*`），带默认值，可关（enabled=false 时整层旁路，行为回到现状）。

### 4.3 与 SSE 的衔接

`/chat/sse` 改为：先过准入（同步快速判定，拒绝立即返回错误流）→ 拿到许可后订阅 `doChatByStream` →
流终止（complete/error/cancel）时释放许可。`SseEmitter` 版接口同样包装，onTimeout/onError 里释放，防止许可泄漏。

## 5. 降级设计

触发条件（任一）：主模型调用抛异常 / 首 token 超时（默认 15s，可配）/ 准入层判定过载且该请求为 paid 必须给结果。

降级顺序：

1. **查缓存兜底**：同问题若有历史缓存答案（含多轮场景下"同 chatId 同问题"的旧答案），直接回放，响应头/事件标注 `degraded: cache`。
2. **切小模型**：用 `DashScopeChatOptions.builder().withModel("qwen-turbo")` 在**请求级**覆盖模型（同一个 ChatClient/ChatModel bean，不动全局配置，不影响 manus/autofix 用的 qwen-max）。流式调用，事件标注 `degraded: small-model`。
3. 小模型也失败 → 返回固定兜底文案 + `fail` 语义，正常结束流。

实现位置：`LoveApp` 内新增 `doChatByStreamGuarded()` 包装原方法（原方法保留不动），降级逻辑集中在 guard 包的 `FallbackHandler`。
流式中途失败的处理：已发出的分片无法撤回，追加一条 `event: degraded` 说明后续内容由小模型续写或任务终止，前端提示用户。

## 6. 上游拦截（前端 LoveChat.vue）

现状：已有 `loading` 期间禁用发送按钮（禁重复提交已具备）。补两点：

1. 输入防抖：回车发送加 300ms 防抖，防止连击。
2. 处理 `busy` / `degraded` 事件：busy → 显示"当前繁忙"提示并恢复输入；degraded → 消息角标提示"降级回答"。
3. 发送时带 `tier` 参数（页面上加一个"模拟付费用户"开关，默认 free）。

## 7. 新增/修改文件清单

| 文件 | 动作 | 内容 |
|---|---|---|
| `loveapp/guard/AnswerCacheAdvisor.java` | 新增 | CallAroundAdvisor + StreamAroundAdvisor，首问判定/命中回放/聚合写缓存 |
| `loveapp/guard/AnswerCacheStore.java` | 新增 | LRU + TTL，进程内 |
| `loveapp/guard/AdmissionGate.java` | 新增 | 优先级队列 + Semaphore + 过载判定 + 429/busy |
| `loveapp/guard/OverloadMonitor.java` | 新增 | CPU 采样 + 排队延迟窗口统计 |
| `loveapp/guard/FallbackHandler.java` | 新增 | 缓存兜底 → qwen-turbo 请求级切换 → 固定文案 |
| `loveapp/guard/GuardProperties.java` | 新增 | `loveapp.guard.*` 配置绑定，enabled 总开关 |
| `loveapp/LoveApp.java` | 修改 | 构造器 advisor 链加 AnswerCacheAdvisor；新增 doChatByStreamGuarded（原方法不动） |
| `loveapp/controller/LoveAppController.java` | 修改 | sse/sync 接口包准入层；新增 busy/degraded 事件 |
| `application.yml` | 修改 | 追加 loveapp.guard 配置段（不动现有密钥） |
| `feng-ai-agent-frontend/src/views/LoveChat.vue` | 修改 | 防抖、tier 开关、busy/degraded 处理 |

## 8. 实施顺序（每步可独立验证，做完一步再下一步）

1. **缓存**：AnswerCacheStore + AnswerCacheAdvisor + 接入 advisor 链。验证：同 chatId 首问两次，第二次秒回且日志显示未调模型；换 chatId 同问题也命中；多轮第二问不命中且记忆正常。
2. **准入 + 过载**：AdmissionGate + OverloadMonitor + Controller 包装。验证：并发打满 4 个许可后第 5 个排队；模拟高 CPU/长排队时 free 被拒、paid 通过。
3. **降级**：FallbackHandler。验证：把主模型名临时改错触发异常 → 观察缓存兜底/小模型接管；恢复配置。
4. **前端**：防抖 + tier + 事件处理。验证：连点不重复发；busy/degraded 有提示。

验证原则（省 token）：每步只做与改动直接相关的最小验证；并发/过载用脚本模拟（JMeter 或简单 curl 并发），数据自造并注明是压测数据，不编线上数据。