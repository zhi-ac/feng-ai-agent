# 网关业务桥接工具（AutoFix / 技术动向主题 / 平台健康）设计方案

> 让 MCP 网关的工具目录反映项目自身业务，而不只是通用小工具：
> 外部 AI 客户端经网关三跳可调到 AutoFix 排障工单、技术动向主题配置、平台健康状态。
> 全部只读、匿名放行、不触发模型调用、不扣配额，主应用零改动。

- 日期：2026-12-22
- 状态：**代码完成**。网关离线单测 45 个全绿（新增 9 个）；真实链路冒烟待用户自测（§6）
- 前置：`design.md`（一期机制）、`techtrend-tool-design.md`（只读桥接范式）、`token-auth-design.md`（传输层鉴权）
- 同批决策：删除 3 个与项目无关的玩具工具（`randomGenerator`/`unitConvert`/`cronExplain`）

---

## 1. 问题

一期为了验证渐进式机制，注册表里放了 12 个自包含通用工具（计算器、随机数、单位换算、cron 解释……）。
它们放在任何项目里都成立，**与 feng-ai-agent 的业务无关**，导致网关更像"机制演示"而不是"项目能力出口"。

目标：工具目录里的东西要**长在这个项目上**——哪怕功能简单，只要是平台自身的真实数据与领域即可。

## 2. 边界（不做什么）

1. **只读**：延续 2026-12-20 的拍板（`user-context-design.md` 搁置），不引入 Bearer 身份透传、
   不做写操作、不做 scope/confirm 闸。所有新工具都是 GET。
2. **主应用零改动**：只调 SecurityConfig 里已 `permitAll` 的匿名只读接口，不新增端点、不动业务代码。
3. **不烧钱**：不触发任何模型调用（AutoFix 的 `/run`、技术动向的 `regenerate` 这类扣额度的接口一律不桥接）。
4. **不桥接二进制**：`/ai/autofix/screenshot` 返回 PNG，对 AI 文本工具无意义，不接。

## 3. 工具清单

| 工具名 | 上游（主应用，context-path `/api`） | 分类 | 说明 |
|---|---|---|---|
| `autofixTickets` | GET `/ai/autofix/tickets` | autofix | 排障工单列表（单号/标题/状态/阶段/根因） |
| `autofixTicketDetail` | GET `/ai/autofix/tickets/{id}` | autofix | 单张工单详情（描述/根因/依据/历史/人工确认态） |
| `autofixFlowGraph` | GET `/ai/autofix/graph` | autofix | LangGraph4j 状态图的 Mermaid 源码 |
| `techTrendTopics` | GET `/ai/tech-trend/topics` | tech | 技术动向生效主题 + 推荐主题 |
| `platformHealth` | GET `/health` | ops | 平台是否在线，附响应与延迟 |

工具总数：12 内置 − 3 玩具 + 5 新增 = **17**（其中桥接主应用真实业务的 8 个：技术动向 4 + AutoFix 3 + 健康 1）。

## 4. 实现要点

### 4.1 沿用只读桥接范式

`AppBridgeTool` 与 `TechTrendTool` 同一模式，**零新机制**：

- `HttpGet` 函数式接口 + `Reply(status, body)` record 做 HTTP 抽象，单测注桩，不依赖真实主应用；
- 状态语义统一：`200` 原样返回 body；`204/404` 转结构化提示 `{available:false, message:...}`；
  其余状态与网络异常抛 `IllegalStateException`，由元工具闸④包成 `TOOL_EXECUTION_ERROR` + nextStep；
- `baseUrl` 容忍尾部斜杠；未配置时抛带配置项名的错误，不静默失败。

### 4.2 工单号白名单（路径拼接防护）

`autofixTicketDetail` 的参数直接拼进 URL，因此先过正则 `[A-Za-z0-9_-]{1,64}`，
不合法直接 `IllegalArgumentException`（不发请求）。挡掉 `../secret`、`BUG 001`、编码绕过等输入。
这是本批工具唯一的入参拼接点，其余工具都是固定路径。

### 4.3 配置项与回退

新增 `gateway.app-base-url`（可选）。**未配置时在 GatewayConfig 里回退到 `gateway.techtrend-base-url`**——
两者本来就是同一个主应用，避免 local/prod 两个 profile 都要多写一行、也避免环境变量不同步导致半通。
只有业务接口部署在不同主机时才需要显式设置。`application.yml` 里以注释形式给出示例。

### 4.4 元工具与四道闸：零改动

新增分类 `autofix`/`ops` 只是注册元数据里的字符串，
唯一触及 MetaTools 的是 `list_tools` 的 `category` 参数描述补上这两个值（提示词层面，非逻辑）。
注册表、SchemaValidator、help 兜底、schemaHash 全部原样生效。

## 5. 删除的玩具工具

| 工具 | 删除理由 |
|---|---|
| `randomGenerator` | 随机数/UUID/掷骰子，模型自己就能编，与项目无关 |
| `unitConvert` | 单位换算，同上，纯凑 schema 复杂度 |
| `cronExplain` | 与平台业务无关联；技术动向的定时任务不对外暴露 cron 配置 |

保留的通用工具（时间/计算/文本/哈希/文件/搜图）继续承担"schema 复杂度样本 + 省 token 度量基数"的作用。
同步删除 `BuiltinToolsTest` 中对应的 3 个用例；`GatewayConfig` 注册 case 与 import 一并清理。

## 6. 验收

| 项 | 测法 | 结果 |
|---|---|---|
| 离线单测 | `AppBridgeToolTest`（8 例：200/404 提示/工单号非法四种/URL 拼接/健康包装/500 与不可达/未配置）+ `TechTrendToolTest` 补 topics 1 例 | 全绿 |
| 注册完整性 | `TokenBaselineTest#registryContainsBusinessBridgeTools`：17 个工具全部装配元数据、5 个新工具在册、3 个玩具已移除、`category=autofix` 命中 3 个 | 全绿 |
| token 度量 | 同口径（4 字符≈1 token）全量 17 工具 vs 4 元工具 | **74.4%**（1840 → 471 token） |
| 回归 | 网关全部单测 | 45 个全绿，`JAVA_HOME=F:/install/java/JDK-21 mvn -o test` |

### 6.1 为什么工具变多、降幅反而从 75.6% 微降到 74.4%

这是个反直觉但可解释的结果，如实记录（临时度量后已删除量具，数据可复算）：

| 规模 | 全量 chars | 全量 tokens | 元工具 tokens | 降幅 |
|---|---|---|---|---|
| 15 工具（改动前） | 7665 | 1916 | 471 | 75.4%（历史记录 75.6%，元工具描述微调后差 0.2pp） |
| 17 工具（改动后） | 7362 | 1840 | 471 | 74.4% |

原因：**降幅取决于 schema 体积，不取决于工具个数**。

- 删掉的 3 个玩具工具恰好是"大 schema"：`randomGenerator` 860 chars（多参 + 枚举）、
  `unitConvert` 702 chars（3 参 + 双枚举）、`cronExplain` 438 chars，合计 **2000 chars ≈ 500 token**；
- 加上的 5 个桥接工具是"小 schema"：多为无参或单参，合计 **1697 chars ≈ 424 token**；
- 一进一出，全量分母反而**小了 303 chars**，而元工具约 471 token 是固定成本，
  占比自然升高，降幅微降 1pp。

结论与取舍：**没有为了好看的指标保留玩具工具**。这批改动的目标是"工具反映项目业务"，
不是"把降幅刷高"。真要拉高降幅，正确做法是继续接入 schema 复杂的真实业务工具
（如带多参过滤的工单查询），而不是留着重参枚举的通用小工具凑分母。

> 面试口径提示：若被问到"为什么工具多了收益反而降了"，这组数据就是答案——
> 省 token 的收益来自"避免把用不到的大 schema 塞进上下文"，与工具数量非单调关系。

**待用户自测（真实链路）**

前置：主应用起在 8123，网关起在 8128（`gateway.auth.mode=none` 或用平台令牌）。

| 测法 | 预期 |
|---|---|
| MCP 客户端三跳问"平台上有哪些待修复的 bug" | `list_tools(category=autofix)` → `get_tool_schema(autofixTickets)` → `invoke_tool`，返回真实工单 JSON |
| 追问"BUG-001 的根因是什么" | 直接 `invoke_tool(autofixTicketDetail, {"ticketId":"BUG-001"})`，返回含 rootCause/evidence 的详情 |
| 故意传单号 `../etc` | 返回 `TOOL_EXECUTION_ERROR`，message 含"工单号非法"，未发出 HTTP 请求 |
| 传不存在的单号 `BUG-999` | 返回 `available=false` + 引导先查列表 |
| 问"平台还活着吗" | `platformHealth` 返回 `up=true` 与 latencyMs；停掉主应用后返回"主应用不可达" |
| 问"技术动向都关注哪些主题" | `techTrendTopics` 返回生效主题与推荐主题 |

## 7. 客观边界

1. **数据是演示数据**：AutoFix 工单来自 `mock/` 模拟数据初始化，内容真实存在但非生产事故；
   桥接的价值在"链路真实"，不在"数据有业务重量"。
2. **匿名可见**：这些接口在主应用侧本就 permitAll，网关不额外收敛权限；
   若未来工单含敏感信息，应先改主应用的鉴权口径，而不是在网关侧加过滤。
3. **两跳网络延迟**：客户端→网关→主应用，比本地工具慢；这是"网关对外、内部直调"分工的既有代价（见 `design.md` §7）。
4. **无热更新**：新增工具仍需改 `GatewayConfig` 并重启，`design.md` §8 的展望不变。
