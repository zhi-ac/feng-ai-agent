# 渐进式加载 MCP Server（mcp-gateway）设计方案

> 对外只暴露 4 个元工具，真实工具藏在服务端注册表里，AI 按需"发现 → 取参 → 调用"。
> 这是应用层 Facade（门面）模式，不是 MCP 协议原生能力——协议本身没有 defer_loading。

- 日期：2026-12-15
- 状态：**代码完成**。离线单测 25 个全绿；协议级冒烟通过（tools/list 恰好 4 个元工具、invoke_tool 三跳链路真实执行成功）。真实模型三跳自测待用户进行（见 §6）
- 后续演进：`techtrend-tool-design.md`（技术动向只读桥接）、`token-auth-design.md`（传输层鉴权）、`phase2-design.md`（manus 桥接，待确认）、`platform-tools-design.md`（AutoFix/健康业务桥接 + 玩具工具清理，2026-12-22）

---

## 1. 问题

标准 MCP Server 把全部工具通过 `tools/list` 暴露，客户端会把**每个工具的完整 JSON Schema 注入模型上下文**。工具一多（几十个），还没开始干活，上下文就被工具定义吃掉一大块，且大部分工具本轮根本用不到。

目标：基线上下文只放 4 个元工具的定义，真实工具的 schema 只在 AI 确定要用时才加载。

## 2. 关键术语

| 术语 | 通俗解释 |
|---|---|
| 渐进式披露（progressive disclosure） | 信息分层给：先给目录，选中了再给详情，要用时再给全文 |
| 元工具（meta-tool） | 不干活、专门用来"找到并操作其他工具"的工具 |
| Facade（门面）模式 | 对外只开 4 扇门，门后是一整个工具仓库 |
| JSON Schema | 描述"参数长什么样"的标准格式，MCP 规定用它声明工具入参（默认 2020-12 版） |
| ToolCallback | Spring AI 对"一个可调用工具"的抽象，自带 definition（名称/描述/inputSchema）和 call 方法 |
| schema 哈希 | 对工具 schema 算的指纹，变了说明工具升级了，客户端缓存要失效 |
| 错误即引导 | 调用失败时不报裸错，而是告诉 AI 下一步该调哪个元工具 |
| SSE / stdio | MCP 的两种传输：HTTP 长连接推送 / 标准输入输出（本地进程） |

一手依据：MCP 规范 2025-11-25 tools 章节（inputSchema/outputSchema/annotations/isError/listChanged）；Anthropic Tool Search Tool 文档（defer_loading、热工具不延迟、以延迟换上下文）。注意本项目 starter 为 1.0.0-M6，对应旧版协议修订，**outputSchema、annotations 等新版字段可能不被 starter 支持**，降级为放进工具返回文本，不硬凑协议字段。

## 3. 总体架构

新建独立 Maven 子模块 `feng-mcp-gateway`（与 `feng-image-search-mcp-server` 平级，互不影响）：

```
feng-mcp-gateway/
├── pom.xml                     # Boot 3.5 + JDK21 + spring-ai-mcp-server-webmvc-starter 1.0.0-M6 + victools jsonschema-generator + networknt json-schema-validator
└── src/main/java/com/feng/fengmcpgateway/
    ├── FengMcpGatewayApplication.java   # 注册 4 个元工具为 ToolCallbackProvider（对外仅此 4 个）
    ├── meta/MetaTools.java              # 4 个 @Tool 方法：list_tools / get_tool_schema / invoke_tool / help
    ├── registry/ToolRegistry.java       # 真实工具注册表：name → ToolCallback + 分类标签 + 示例
    ├── registry/ToolEntry.java          # 条目：definition、example、schemaHash、失败计数
    ├── guard/SchemaValidator.java       # invoke 前按 inputSchema 校验 arguments
    └── tools/                           # 首批内置工具（自包含，见 §5）
```

- 端口 `8128`（8127 已被图片搜索占用），profile 双传输：`sse`（默认）/ `stdio`，照搬现有模块的成熟做法。
- 注册表启动时用 `ToolCallbacks.from(...)` 收集内置工具；**元工具自己不进注册表**（防止 AI 递归发现元工具）。
- 内核（registry/guard/meta）不依赖 Web 层，可离线单测——沿用 manus 模块的架构约定。

## 4. 四个元工具契约

### 4.1 `list_tools(keyword?, category?)` —— 目录页
- 返回：`[{name, summary(一句话中文), category}]`，**不含 schema**，单条 ≤50 token。
- keyword 对 name+summary 做不区分大小写的包含匹配；无匹配时返回空列表 + 提示"可调用 help 查看用法"。
- 工具总数 ≤30 时一次全返回；预留 cursor 分页参数但首版不实现（边界见 §7）。

### 4.2 `get_tool_schema(name)` —— 详情页
- 返回：完整 `inputSchema`（直接取 `ToolDefinition.inputSchema()`，victools 生成，零手写）+ `outputHint`（一句话说明返回什么）+ 1 个可照抄的 `invoke_tool` 调用示例 + `schemaHash`（schema 字符串的 SHA-256 前 8 位）。
- name 不存在：返回结构化错误 + 最相近的 3 个候选名（编辑距离），引导回 list_tools。

### 4.3 `invoke_tool(name, arguments)` —— 执行
执行前依次过四道闸，任何一道失败都返回**结构化错误 + nextStep 指引**，不抛裸异常：

| 闸 | 失败返回 | nextStep |
|---|---|---|
| 白名单：name 必须在注册表 | `UNKNOWN_TOOL` + 候选名 | `list_tools` |
| schema 校验：networknt validator 按 inputSchema 校验 arguments | `INVALID_ARGUMENTS` + 逐字段错误（缺哪个/类型错哪） | `get_tool_schema` |
| 未取参直调：该会话从未 get 过此工具 schema | 不拦截，但在结果里附 `hint: 建议先 get_tool_schema`（软引导，不添堵） | — |
| 执行异常 | `TOOL_EXECUTION_ERROR` + 摘要（截断 500 字） | 连续失败 2 次 → 附 help 摘要 |

- 成功：返回真实工具的原始结果文本（不二次包装，token 最省）。
- 失败计数按"会话"记：MCP 无会话概念，用 MCP 请求的 sessionId（SSE 连接维度）做 key，内存 Map + 上限淘汰；stdio 单进程即单会话。

### 4.4 `help()` —— 说明书
- 返回：三跳调用流程图（文字版）+ 4 个元工具各一行用法 + 1 个端到端示例。
- **默认不主动出现**：不在 list_tools 结果里推荐；只有两种触发——AI 主动调用，或 invoke 连续失败 2 次 / list 无匹配时由服务端在错误响应里附带 help 摘要（服务端兜底，不赌 AI 自觉）。

### 系统提示词配套（写在 README，供接入方复制）
> 你面对一个渐进式工具服务：先 list_tools 找工具，再 get_tool_schema 取参数，最后 invoke_tool 执行。同一会话内已取过 schema 且 hash 未变的工具可直接 invoke。迷路时调 help。

## 5. 首批内置工具（12 个，已确认，自包含、不动主工程）

> **2026-12-22 更新**：本节是一期的历史记录，保留原样。其中 `unitConvert`/`randomGenerator`/`cronExplain`
> 三个与项目业务无关的玩具工具已删除，并新增 5 个桥接主应用真实业务的只读工具，当前工具总数 17。
> 变更详情见 `platform-tools-design.md`。

刻意覆盖"无参 / 单参 / 多参 / 枚举"四种 schema 复杂度，参数越复杂全量暴露越亏，渐进式优势越明显。

| # | 工具 | 功能 | 参数复杂度 | 依赖 |
|---|---|---|---|---|
| 1 | `currentTime` | 当前时间，支持时区/格式 | 无参~可选参 | 无 |
| 2 | `calculator` | 数学表达式求值（四则/幂/括号） | 单参 | 无（自写递归下降解析） |
| 3 | `unitConvert` | 长度/重量/温度/数据大小换算 | 3 参 | 无 |
| 4 | `randomGenerator` | 随机数/随机字符串/UUID/掷骰子 | 多参+枚举 | 无 |
| 5 | `textStats` | 字符/词/行数、中文占比 | 单参（长文本） | 无 |
| 6 | `textTransform` | 大小写/去空白/反转/截取 | 双参+枚举 | 无 |
| 7 | `hashAndEncode` | MD5/SHA-256/Base64 编解码 | 双参+枚举 | hutool |
| 8 | `jsonFormat` | JSON 格式化/压缩/校验（报错带位置） | 双参+枚举 | hutool |
| 9 | `dateCalculate` | 日期加减、两日期差、星期几 | 多参 | 无 |
| 10 | `cronExplain` | cron 表达式翻译成中文 | 单参 | 无（限标准 5/6 位） |
| 11 | `readTextFile` | 只读 `tmp/` 下文本，路径穿越防护 | 单参 | 无 |
| 12 | `searchImage` | Pexels 关键词搜图 | 单参 | 复用已有 Pexels 密钥 |

1~10 零网络零密钥，离线单测全覆盖；`searchImage` 密钥放 `application-local.yml`（不入库）。

**不做**：首期不桥接主工程 manus 的 8 个工具（terminal/PDF 等）。跨工程暴露终端命令是安全敞口，且要引主工程依赖，违背"严禁破坏已完成部分"。留作二期，方案见 §8。

## 6. 验收与度量

| 指标 | 测法 | 目标 |
|---|---|---|
| 基线上下文 token | 按 4 字符≈1 token 估算（标注口径），分别算"全量暴露 12 个真实工具定义" vs "4 个元工具定义" | 实测 **71.4%**（1634 → 467 token）。原目标 ≥80% 在 12 工具规模达不到：元工具定义约 467 token 是固定成本，约 20 个工具时才摊薄到 80%。门槛如实调整为 ≥70%，不为凑指标注水 |
| 端到端往返 | 数一次典型任务的 MCP 调用次数 | 冷启动 3 跳，热调用 1 跳 |
| 兜底成功率 | 离线单测：跳过 schema 直调错参 / 未知工具名 / 连续失败 | 100% 返回结构化引导，0 裸异常 |
| 离线单测 | registry 匹配、schema 校验、错误引导、help 触发、路径防护 | 全绿（`JAVA_HOME=F:/install/java/JDK-21`，`-o` 优先） |

**已验证（2026-12-15）**

- 离线单测 25 个全绿：元工具 13（三跳流程/四道闸/错误引导/help 兜底/失败计数清零）、内置工具 10、token 度量 2。
- 协议级冒烟（curl 直连 SSE，不走模型）：`initialize` → `tools/list` 返回**恰好 4 个元工具**（list_tools/get_tool_schema/invoke_tool/help），12 个真实工具协议面不可见；`tools/call invoke_tool(calculator, "(1+2)*3^2")` 返回 27，且因跳过取参步骤附带软引导 hint——闸门行为与设计一致。
- 实现中踩的坑（已修）：hutool `JSONUtil.parse` 对 JSON 字符串字面量不解引号，unquote 改为手动反转义；`@Tool` 需显式 `name` 才能对外呈现 snake_case 元工具名。

**待用户自测（真实模型链路）**

| 测法 | 预期 |
|---|---|
| 启动网关（`JAVA_HOME=F:/install/java/JDK-21 mvn spring-boot:run`，默认 SSE 8128），主工程 application.yml 放开 MCP client SSE 配置并把 url 改为 `http://localhost:8128`，走 `LoveApp.doChatWithMcp` 问"帮我算 (1+2)*3^2" | 模型先调 list_tools，再 get_tool_schema，最后 invoke_tool，答案 27 |
| 问"现在几点" | 三跳后 currentTime 返回当前时间 |
| 故意让模型缺参调用（或观察 INVALID_ARGUMENTS 场景） | 返回结构化错误 + nextStep，模型按引导补调 get_tool_schema 后成功 |

**已知限制**：会话状态首版为单进程共享默认会话（多 SSE 连接不隔离失败计数）；searchImage 需在 `application-local.yml` 配 `gateway.pexels-api-key`，未配时该工具返回配置提示，其余 11 个不受影响。

## 7. 客观边界（如实告知，不藏）

1. **延迟代价**：冷启动多 2 轮往返。工具 <10 个时省下的 token 可能不抵延迟损失——本模块定位是"工具规模大时的网关"，首批 12 个工具用真实 schema 度量收益。
2. **AI 跳步靠不住提示词**：约束全在服务端闸门兜底（§4.3），提示词只是加速器。
3. **协议限制**：M6 starter 对应旧协议修订，不支持的字段一律降级到返回文本；不追新协议版本，避免与主工程 M6 客户端冲突。
4. **schema 缓存一致性**：首版工具静态注册，schemaHash 只是预留；工具热更新 + listChanged 通知留二期。
5. **安全**：invoke 白名单天然挡住"调元工具之外的任意方法"；arguments 只作为 JSON 传给 ToolCallback，不拼接命令、不反序列化为任意类。

## 8. 二期展望（本期不做）

- 桥接主工程工具：**已细化为独立方案 `phase2-design.md`（待确认）**——主工程 MCP server profile（白名单 6 工具 + token 鉴权 + 默认关闭），网关 BridgeToolSource 把上游工具包成 RemoteToolCallback 注册，MetaTools 零改动。
- 工具热更新 + `notifications/tools/list_changed`；schemaHash 驱动的客户端缓存。
- list_tools 语义检索（关键词匹配升级为向量/BM25），对齐 Anthropic tool_search 的 bm25 变体思路。