# mcp-gateway 二期：桥接主工程工具（统一能力出口）

> 一期验证了渐进式机制（12 个自包含工具）；二期把主工程 manus 的真实能力选择性接入网关，
> 让"渐进式网关"从演示组件长成整个项目对外的统一工具出口。
> **本文档为方案，待确认后才动代码。**

- 日期：2026-12-15
- 前置：一期已完成（见 `design.md`），25 个离线单测全绿，协议冒烟通过
- 状态：**方案待确认**

---

## 1. 目标与故事线

一期回答"机制可行吗"，二期回答"它对真实项目有用吗"。完成后形成一条完整演进线：

> 发现工具全量暴露吃上下文 → 自研渐进式网关（Facade + 四道闸）→ 把项目能力统一收口到网关 → 任意 MCP 客户端（含外部 AI）按需使用本项目能力。

主工程超级智能体内部链路**不变**：它继续用本地 `allTools` 直调（进程内调用没必要绕网关三跳）。网关服务的是**跨进程/对外**场景。

## 2. 架构

```
外部 MCP 客户端（Claude/Cursor/其他智能体）
        │ tools/list 只见 4 个元工具
        ▼
feng-mcp-gateway (8128)
  ├── ToolRegistry（一期，本地 12 工具）
  └── BridgeToolSource（二期新增）
        │ MCP client (SSE)，聚合上游 tools/list
        │ 每个上游工具包成 RemoteToolCallback（实现 ToolCallback）
        ▼
主工程 feng-ai-agent (8080)
  └── MCP server profile（二期新增，默认关闭）
        └── 只注册白名单内的 manus 工具
```

关键设计：**桥接工具伪装成本地工具**。`RemoteToolCallback` 实现 Spring AI 的 `ToolCallback` 接口：
- `getToolDefinition()`：name 加上游前缀（如 `manus_searchWeb`），description/inputSchema 直接取上游 `tools/list` 返回的定义——一期的 schema 复用、schemaHash、校验闸**全部原样生效，MetaTools 一行不改**；
- `call(arguments)`：转发为对上游的 `tools/call`，解包 content 文本返回。

这就是开闭原则的兑现：一期把注册表抽象成 `ToolCallback`，二期新增来源不改内核。

## 3. 主工程侧改动（最小侵入，默认关闭）

| 改动 | 内容 |
|---|---|
| 新增依赖 | `spring-ai-mcp-server-webmvc-spring-boot-starter` 1.0.0-M6（与现有 client starter 同版本，无冲突） |
| 新增配置类 | `manus/mcp/ManusMcpServerConfig`，`@Profile("mcp-server")` + `@ConditionalOnProperty(gateway.bridge.enabled)` 双保险 |
| 注册内容 | 从现有 `allTools` Bean 里**按白名单过滤**后包成 `ToolCallbackProvider`，不新建工具、不改工具类 |
| application.yml | 追加注释掉的 `mcp-server` profile 示例，默认不激活 |

**白名单（6 个，出门的）**：`searchWeb`、`scrapeWebPage`、`readFile`、`writeFile`、`generatePDF`、`downloadResource`

**黑名单（绝不出门）**：
- `executeTerminalCommand`：对外暴露终端 = 把机器交给任意客户端
- `doTerminate`：智能体内部控制流工具，对外无意义

**写操作的风险如实标注**：`writeFile`/`generatePDF`/`downloadResource` 会写主工程 `tmp/`。一期已有路径穿越防护，但"任意客户端可写文件"仍是敞口，所以：
- 桥接 profile 默认关闭，用户显式开启才算同意暴露；
- 二期给这三个工具加可选的简单鉴权（SSE 连接校验 header token，配置项 `gateway.bridge.token`，为空则拒绝启动桥接）——**没有 token 就不开门**。

## 4. 网关侧改动

| 改动 | 内容 |
|---|---|
| 新增依赖 | `spring-ai-mcp-client-spring-boot-starter` 1.0.0-M6（主工程已用同版本，成熟） |
| `BridgeToolSource` | 启动时连上游 `tools/list`，逐个包成 `RemoteToolCallback` 注册进 ToolRegistry；category 统一为 `manus`，summary 取上游 description 首句 |
| 重名策略 | 上游工具名一律加 `manus_` 前缀（对齐 MCP 规范对聚合重名的建议：按 server 前缀消歧） |
| 降级 | 上游连不上：网关**正常启动**，只含本地 12 工具，日志 warn；不重试轰炸。上游恢复后需重启网关或调管理端点刷新（首版选重启，简单诚实） |
| 超时 | 桥接 call 设 30s 超时（scrapeWebPage 上游本身 15s），超时走一期闸④的结构化错误 |
| 配置 | `gateway.bridge.enabled=false`（默认）、`gateway.bridge.url`、`gateway.bridge.token` |

**不变量**：MetaTools、SchemaValidator、四道闸、help 兜底全部零改动；元工具依旧不进注册表。

## 5. 会话与失败计数

一期已知限制（单进程共享默认会话）在二期**顺带修**：BridgeToolSource 引入连接维度后，把 SessionState 的 key 从 `"default"` 换成 MCP sessionId（SSE 连接 id），失败计数按连接隔离。这是二期唯一动 MetaTools 的点，单独一个 commit，配单测。

## 6. 验收

| 项 | 测法 | 预期 |
|---|---|---|
| 离线单测 | RemoteToolCallback 用 mock MCP client：定义透传、call 转发、超时/上游错误走结构化失败 | 全绿 |
| 白名单过滤 | 主工程侧单测：provider 里不含 terminal/terminate | 恰好 6 个 |
| 无 token 拒启 | bridge.enabled=true 且 token 为空 | 启动失败并给出明确提示 |
| 降级 | 上游未启动时启动网关 | 正常起，12 本地工具可用，warn 日志 |
| 协议冒烟 | curl 三跳调 `manus_searchWeb` | 真实搜索结果返回 |
| token 度量 | 18 工具（12 本地 + 6 桥接）全量 vs 4 元工具 | 预期降幅 ~79%（1634+~1100 → 467），如实记录 |
| 回归 | 主工程现有测试 + 网关一期 25 个单测 | 全绿，默认配置下行为与一期完全一致 |

真实模型链路（外部客户端连 8128 调 manus 工具）交用户自测，测法写进文档。

## 7. 边界与不做

1. **不做工具热更新/listChanged**：上游工具静态白名单，变更需重启，三期再说。
2. **不做双向桥接**：网关不把本地 12 工具反向暴露给主工程（主工程要用直接依赖即可，绕网络无意义）。
3. **不做多上游聚合**：首版只桥接主工程一个上游；架构上 BridgeToolSource 可多实例，但配置与鉴权先按单上游做。
4. **延迟如实告知**：桥接工具一次调用 = 客户端→网关→主工程两跳网络 + 三跳发现，冷启动成本高于本地工具；这正是"网关适合对外、内部直调"分工的依据。
5. **密钥**：searchWeb 的 search-api key 留在主工程，网关不接触——桥接的安全收益之一：密钥不过网。

## 8. 实施顺序（确认后执行）

1. 主工程：依赖 + ManusMcpServerConfig（白名单 + token 校验）+ 单测
2. 网关：依赖 + RemoteToolCallback + BridgeToolSource + 降级 + 单测
3. 会话隔离小改 + 单测
4. 协议冒烟 + token 度量 + 回归
5. 文档收尾（design.md 链接本文档、更新验证章节）+ 日志