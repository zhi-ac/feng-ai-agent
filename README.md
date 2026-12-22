# Feng AI Agent

基于 Spring AI 的工程化 AI 智能体实践，围绕两条主线构建：

1. **自动排障智能体 + MCP 网关**：偏工程化的主力模块——流程由程序把关、AI 负责判断的自动排障（AutoFix），以及用门面模式实现工具渐进式披露的 MCP 网关（feng-mcp-gateway）。
2. **每日技术动向（TechTrend）**：轻量 AI 应用——每天自动聚合 AI 与开源领域动态，生成带真实原文链接的技术简报与 AI 周报。

另有 ReAct 自主规划智能体（FengManus）承担技术调研与复杂任务执行，以及对话应用的高可用治理层（缓存 / 准入 / 降级）。

> **线上体验地址：** 待补充
>
> <!-- 填好地址后删掉上面这行，改成：**线上体验地址：** [https://你的域名](https://你的域名) -->

## 运行截图

> 截图建议放在 `docs/images/` 目录。放好后取消下方注释，或把表格里的“待补充”换成图片。

| 页面 | 路由 | 说明 | 截图 |
|---|---|---|---|
| 首页 | `/` | 核心应用入口 | 待补充 |
| 自动排障 | `/autofix` | 七步流程实时进展、流程图、人工确认 | 待补充 |
| AI 超级智能体 | `/manus` | ReAct 自主规划，执行轨迹实时展示 | 待补充 |
| 技术动向 | `/tech-trend` | 当日简报、归档、AI 周报、主题设置 | 待补充 |

<!-- 取消注释后生效
![首页](docs/images/home.png)
![自动排障](docs/images/autofix.png)
![AI 超级智能体](docs/images/manus.png)
![技术动向](docs/images/tech-trend.png)
-->

## 项目架构

```
feng-ai-agent/
├── src/main/java/com/feng/fengaiagent/     # 后端主项目（Spring Boot，按业务分包）
│   ├── autofix/                            # 自动排障智能体（流程编排 + 程序关卡）
│   ├── manus/                              # 自主规划智能体（ReAct 内核 + 工具集）
│   ├── techtrend/                          # 每日技术动向（抓取 → 筛选 → 校验 → 简报/周报）
│   ├── loveapp/                            # 对话应用与高可用治理（缓存/准入/降级）
│   ├── advisor/                            # 自定义 Advisor（日志、Re2 推理增强）
│   ├── chatmemory/                         # 对话记忆持久化
│   ├── shared/                             # 跨模块共享组件
│   └── config/                             # 全局配置
├── feng-mcp-gateway/                        # MCP 网关（元工具 + 渐进式披露，端口 8128）
├── feng-image-search-mcp-server/           # MCP Server（图片搜索，端口 8127）
└── feng-ai-agent-frontend/                  # 前端项目（Vue 3 + Vite）
```

## 核心功能

### 1. 自动排障智能体（AutoFix）

AI 按固定的七步流程定位并修复 bug，中间有四道关卡由程序把关，最后由人确认结果。页面入口：`/autofix`。

**解决的问题**：一般的 AI 助手“想到哪做到哪”——步骤可能跳过，结论靠猜，还会自己宣布“修好了”。这个模块换了一种做法：**流程由程序决定，AI 只负责每一步里的判断**。模块用模拟数据运行，不连接任何真实系统，也不会改动项目源码。

```mermaid
flowchart TD
    START(["点击开始运行，处理一张单子"]) --> CLAIM["1. 领单 TicketClaimService"]
    CLAIM -->|"关卡一：防重复领单<br/>写入运行编号后复读确认，被抢走则换下一张"| LOG["2. 拿日志 LogCollectService"]
    LOG -->|"提取码过期则重新签发再下载"| CAUSE["3. 找原因：AI 结合日志与代码给出结论"]
    CAUSE -->|"关卡二：证据链核对<br/>每条依据的原话必须能在日志或代码里找到"| EV{"依据合格？"}
    EV -->|"不合格，最多 3 次"| CAUSE
    EV -->|"合格"| PATCH["4. 改代码并提交 CodeFixService"]
    PATCH -->|"关卡三：最小变更<br/>最多 2 个文件 30 行，只提交到 fix 分支不推送"| LIMIT{"改动超限？"}
    LIMIT -->|"超限，撤销后重改"| PATCH
    LIMIT -->|"合规"| VERIFY["5. 验证并截图<br/>重新执行出问题的操作"]
    VERIFY -->|"验证不过，最多 2 轮"| PATCH
    VERIFY -->|"通过"| HUMAN["6. 人工确认（人机协同）"]
    HUMAN -->|"确认修好"| DONE["7. 单子流转为已修复"]
    HUMAN -->|"打回"| CAUSE

    subgraph EXT["外部系统：业务代码只依赖接口（端口与适配器）"]
        P1["LogPlatform 接口"] --- IMPL1["模拟日志平台（提取码会过期）"]
        P2["TicketSystem 接口"] --- IMPL2["模拟工单系统"]
    end
    LOG -.-> P1
    CLAIM -.-> P2
```

- **四道关卡由程序把关**：防重复领单（任务认领）、结论必须有可核对的原话（防止模型编造）、限制改动范围（最小变更）、最后由人决定（审批关卡）。AI 自己无法把单子推进到“已修复”。
- **同一套流程有两种写法**：原版 `BugFixAgent` 把流程写在代码里；图版 `BugFixGraphAgent` 用 LangGraph4j 画成状态图，重试是图上的回边，流程可以导出成 Mermaid 在页面上展示。
- **业务代码不直接依赖模拟系统**：领单和取日志只依赖 `port/` 下的接口，模拟系统只是接口的一种实现，换成真实系统时业务代码不用改。

详细设计见 [`docs/autofix/design.md`](docs/autofix/design.md)。

### 2. MCP 网关（feng-mcp-gateway）

对外只暴露 4 个元工具，真实工具藏在服务端注册表里，AI 按“发现 → 取参 → 调用”按需加载。这是一个独立模块，端口 `8128`。

**解决的问题**：标准 MCP 服务会把全部工具的完整定义注入模型上下文，工具一多，还没开始干活，上下文就被工具定义占掉一大块。MCP 协议本身没有“延迟加载”能力，这个模块在应用层用门面模式（Facade）实现了渐进式披露。

```mermaid
flowchart LR
    CLIENT["AI 模型 / 任意 MCP 客户端"]

    subgraph GW["feng-mcp-gateway（端口 8128）"]
        META["对外只暴露 4 个元工具<br/>list_tools · get_tool_schema · invoke_tool · help"]
        GATE["invoke_tool 四道闸<br/>白名单 → 参数校验 → 引导提示 → 异常兜底"]
        REG["ToolRegistry 注册表<br/>真实工具的完整定义只存在这里"]
        TOOLS["17 个真实工具<br/>AutoFix 排障工单 · 技术动向简报与主题 · 平台健康<br/>计算器 · 时间 · 哈希编码 · JSON 格式化 · 搜图等"]
    end

    CLIENT -->|"① list_tools 找工具<br/>只返回名称和一句话说明"| META
    META -->|"目录（不含参数定义）"| CLIENT
    CLIENT -->|"② get_tool_schema 取参数定义"| META
    META -->|"参数定义 + 调用示例"| CLIENT
    CLIENT -->|"③ invoke_tool 执行"| META
    META --> GATE --> REG --> TOOLS
    TOOLS -->|"原样返回结果"| CLIENT
    GATE -->|"失败：结构化错误 + 下一步指引"| CLIENT
```

- **三跳调用**：先找工具，再取参数定义，最后执行。按 17 个工具的规模实测，基线上下文从 1840 token 降到 471 token，减少 74.4%。
- **错误即引导**：调用失败时不抛裸异常，而是返回结构化错误并附上“下一步该调哪个元工具”；连续失败两次时，服务端主动附上 `help` 摘要。
- **参数定义零手写**：直接复用 Spring AI 的 `ToolDefinition`，注册表和校验闸门用的是同一份定义。
- **接的是本项目自己的能力**：17 个工具里有 8 个桥接主应用的真实只读接口（AutoFix 工单列表/详情/流程图、技术动向简报与主题配置、平台健康），外部 AI 客户端因此能直接查这个平台的业务数据，而不只是用一批通用小工具。桥接是纯 HTTP + 零主应用改动，新增一个业务工具只需“一个工具类 + 两行注册”。

详细设计见 [`docs/mcp-gateway/design.md`](docs/mcp-gateway/design.md) 与 [`docs/mcp-gateway/platform-tools-design.md`](docs/mcp-gateway/platform-tools-design.md)。

### 3. 每日技术动向（TechTrend）

每天自动生成一份 AI 与开源领域的技术简报，每条有一句中文重点和可点击的原文链接。页面入口：`/tech-trend`。

**解决的问题**：技术信息每天铺天盖地，靠人工刷网站既费时间又抓不住重点。整个链路的设计原则是**不让模型有编造的机会**。

```mermaid
flowchart LR
    subgraph SRC["信息源"]
        S1["InfoQ"]
        S2["OpenAI 新闻"]
        S3["Hacker News"]
        S4["dev.to"]
    end

    SRC -->|"抓取，单个源失败只降级不拖垮整体"| COLLECT["CandidateCollector<br/>只保留 24 小时内的条目并编号"]
    COLLECT -->|"候选条目"| SELECT["DigestService<br/>模型调用一次：取舍 · 合并 · 排序"]
    TOPICS["关注主题 topics.json<br/>页面上可增删"] --> SELECT
    SELECT --> VALID["DigestValidator<br/>校验输出，按编号回填真实链接"]
    VALID -->|"通过"| FILE[("当日简报<br/>每天一个文件")]
    VALID -->|"不通过"| FAIL["本次失败，不写文件<br/>等待手动重新生成"]
    FILE --> PAGE["技术动向页面<br/>标签 + 一句重点 + 原文链接"]
    FILE -->|"最近 7 天的日报"| WEEKLY["WeeklyService<br/>AI 周报：跨天合并与归纳"]
    WEEKLY --> PAGE
```

- **重点来自原文**：InfoQ 的订阅源只有标题，模块会打开文章页取它自带的摘要作为材料，并要求模型不得超出材料。
- **链接由程序回填**：模型只输出候选编号，程序按编号填入真实抓到的原文地址，所以简报里的链接一定是真实的。
- **校验不通过就不写文件**：模型夹带解释文字、编造编号、标签跑偏，任何一条不满足都判为本次失败。
- **一天只生成一次**：当天第一次打开时生成，之后直接读取。
- **效果用数字说话**：建了一套人工标注的评测集（59 条候选），量化查准率和查全率。
- **周报是分层摘要**：先由日报筛选，再对日报的产物做二次归纳（map-reduce）。

详细设计见 [`docs/techtrend/design.md`](docs/techtrend/design.md)。

### 4. FengManus 超级智能体

自主规划型 AI Agent，采用 ReAct（Reasoning + Acting）模式，面向技术调研与复杂任务执行：

- **状态机驱动**：IDLE → RUNNING → FINISHED / ERROR
- **自主规划**：最多 20 步自主思考与行动循环
- **工具调用**：自动选择合适的工具组合完成任务
- **流式输出**：每步执行结果实时推送（SSE）

### 5. 对话应用高可用治理

对话类 AI 应用放到真实流量下会遇到三件事：贵（同一个问题被反复问）、挤（高峰期请求堆积）、脆（模型超时或限流时直接报错）。这一层在基础对话能力（多轮记忆、SSE 流式、结构化输出、RAG、工具调用、MCP）外面加了治理，每一层都有明确的判断依据。

```mermaid
flowchart LR
    UI["前端对话页面<br/>输入防抖 · 携带用户级别 tier"] --> CTRL["对话 Controller"]
    CTRL --> GATE{"准入层 AdmissionGate<br/>FIFO 排队 + 并发闸（同时最多 4 个）"}

    OM["过载监测 OverloadMonitor<br/>CPU 或排队延迟超阈值"] -.->|"抬高准入线"| GATE
    GATE -->|"过载：低级别请求被拒"| BUSY["busy 事件<br/>提示稍后再试"]
    GATE -->|"放行"| CACHE{"首问缓存 AnswerCacheAdvisor<br/>该会话第一问且缓存命中？"}

    CACHE -->|"命中"| REPLAY["缓存回放<br/>切片 + 延迟，体验与流式一致"]
    CACHE -->|"未命中"| MODEL["主模型 qwen-max<br/>多轮记忆 + RAG 知识库 + 工具调用"]

    MODEL -->|"正常完成"| SAVE["答案写入缓存<br/>本轮问答写入对话记忆"]
    MODEL -->|"异常或首字超时"| FB["降级 FallbackHandler<br/>① 缓存答案 ② 小模型 qwen-turbo"]

    REPLAY --> SSE["SSE 流式返回"]
    SAVE --> SSE
    FB -->|"degraded 事件"| SSE
    BUSY --> SSE
```

- **缓存按上下文状态分流**：同一句话在不同会话里答案不同，所以只缓存“会话里的第一问”，多轮对话直接透传，既不串答案，又把缓存用在重复率最高的地方。
- **过载时丢低级别、保付费链路**：请求分 `free` / `paid` 两级，CPU 或排队延迟超阈值时，低级别请求直接拒绝，高级别照常排队。
- **降级不换配置**：主模型失败时先查缓存，再切小模型；小模型在请求级别指定，不影响其他模块。

### 6. RAG 知识库

支持多种向量存储和检索策略：

| 存储方式 | 说明 |
|----------|------|
| SimpleVectorStore | 基于内存的向量存储（开发调试） |
| PgVector | 基于 PostgreSQL 的持久化向量存储 |
| DashScope 云知识库 | 阿里云 DashScope 知识库服务 |

检索增强特性：
- 查询重写（Query Rewrite）
- 上下文查询增强（Contextual Query Augmenter）
- 文档元信息过滤（按状态标签筛选）
- 相似度阈值控制
- AI 关键词元信息增强
- Token 级别文档切分

### 7. 工具集

| 工具 | 说明 |
|------|------|
| WebSearchTool | 网页搜索（SearchAPI + 百度引擎） |
| WebScrapingTool | 网页内容抓取（Jsoup） |
| FileOperationTool | 文件读写操作 |
| ResourceDownloadTool | 资源下载 |
| TerminalOperationTool | 终端命令执行 |
| PDFGenerationTool | PDF 生成（iTextPDF，支持中文字体） |
| TerminateTool | Agent 终止信号 |

### 8. MCP 服务集成

- **MCP Client**：支持 SSE 和 Stdio 两种模式连接外部 MCP Server
- **图片搜索 MCP Server**：独立微服务，基于 Pexels API 提供图片搜索能力
- **MCP 网关**：见上文第 2 节，工具渐进式披露

## 技术栈

### 后端

| 技术 | 版本 | 说明 |
|------|------|------|
| Java | 21 | JDK 21 |
| Spring Boot | 3.4.4 | 基础框架 |
| Spring AI | 1.0.0-M6 | AI 能力集成 |
| Spring AI Alibaba | 1.0.0-M6.1 | 阿里云 DashScope 集成 |
| LangChain4J | 1.0.0-beta2 | 备用 AI 调用框架 |
| LangGraph4j | - | 排障流程状态图编排 |
| PgVector | - | 向量数据库 |
| iTextPDF | 9.1.0 | PDF 生成 |
| Hutool | 5.8.37 | 工具类库 |
| Knife4j | 4.4.0 | API 文档 |
| Kryo | 5.6.2 | 对话记忆序列化 |

### 前端

| 技术 | 版本 | 说明 |
|------|------|------|
| Vue | 3.5.13 | 前端框架 |
| Vite | 6.0.7 | 构建工具 |
| Vue Router | 4.5.0 | 路由管理 |
| Axios | 1.7.9 | HTTP 客户端 |

### AI 模型

| 模型 | 说明 |
|------|------|
| Qwen-Plus | 阿里云通义千问（主模型） |
| Gemma3:1b | Ollama 本地模型（备用） |

## API 接口

后端服务端口：`8123`，上下文路径：`/api`

| 接口 | 方法 | 说明 |
|------|------|------|
| `/ai/manus/chat` | GET | Manus 超级智能体流式调用（5 分钟超时） |
| `/ai/autofix/**` | - | 自动排障：运行、进展流、人工确认 |
| `/ai/tech-trend/**` | - | 技术动向：当日简报、归档、周报、主题 |
| `/health` | GET | 健康检查 |

API 文档：`http://localhost:8123/api/swagger-ui.html`

## 快速开始

### 环境要求

- JDK 21+
- Maven 3.9+
- Node.js 18+（前端开发）
- PostgreSQL + PgVector 扩展（RAG 向量存储）
- 阿里云 DashScope API Key
- SearchAPI Key（网页搜索工具）

### 1. 配置环境变量

在 `src/main/resources/application-local.yml` 中配置以下信息：

```yaml
spring:
  ai:
    dashscope:
      api-key: your-dashscope-api-key
  datasource:
    url: jdbc:postgresql://localhost:5432/feng_ai_agent
    username: your-username
    password: your-password

search-api:
  api-key: your-searchapi-key
```

### 2. 启动后端

```bash
# 编译打包
mvn clean package -DskipTests

# 运行
java -jar target/feng-ai-agent-0.0.1-SNAPSHOT.jar --spring.profiles.active=local
```

### 3. 启动前端

```bash
cd feng-ai-agent-frontend

# 安装依赖
npm install

# 开发模式启动
npm run dev
```

前端访问地址：`http://localhost:5173`

### 4. 启动 MCP Server / 网关（可选）

```bash
# 图片搜索 MCP Server（SSE 模式，端口 8127）
cd feng-image-search-mcp-server
mvn clean package -DskipTests
java -jar target/feng-image-search-mcp-server-0.0.1-SNAPSHOT.jar

# MCP 网关（端口 8128）
cd feng-mcp-gateway
mvn clean package -DskipTests
java -jar target/*.jar
```

## Docker 部署

前后端各一个镜像，可部署到腾讯云 CloudBase 云托管（同环境两个服务，前端 nginx 走内网域名反代后端）。

```bash
# 后端：先打包，把 jar 拷到根目录（Dockerfile 从根目录 COPY）
mvn clean package -DskipTests
cp target/feng-ai-agent-0.0.1-SNAPSHOT.jar .
docker build -t feng-ai-agent .
# DASHSCOPE_API_KEY 必须注入（prod 配置无默认值，缺失会启动失败）
docker run -p 8123:8123 -e DASHSCOPE_API_KEY=你的key feng-ai-agent

# 前端：在 feng-ai-agent-frontend 目录构建（多阶段：node 构建 + nginx 托管）
cd feng-ai-agent-frontend
docker build -t feng-ai-agent-frontend .
docker run -p 80:80 feng-ai-agent-frontend
```

云托管部署要点：
- 后端服务开启「内网访问」（服务设置 → 网络访问），拿到内网域名；前端 `nginx.conf` 的
  `proxy_pass` 指向 `http://<后端内网域名>:8123/api/`。先部署后端、再部署前端
  （nginx 启动时解析上游域名，后端未就绪会导致前端容器起不来）。
- 环境变量在云托管「服务设置 → 环境变量」配置：`DASHSCOPE_API_KEY` 必填；
  `MCP_PUBLIC_URL`、`MCP_INTERNAL_KEY` 按需覆盖。
- 用户设置/简报等落盘数据在容器内 `/app/data`、`/app/tmp`，容器重建会丢；
  需要持久化时挂持久卷并用 `APP_DATA_DIR`/`APP_TMP_DIR` 覆盖目录（见 application.yml 注释）。

## 项目亮点

- **流程可控的排障智能体**：程序编排七步流程 + 四道校验关卡 + 人工确认，AI 无法自宣“修好了”；命令式与 LangGraph4j 状态图双实现
- **MCP 工具渐进式披露**：4 个元工具 + 服务端注册表，基线上下文实测降低 71.4%，错误返回自带下一步引导
- **可验证的内容聚合**：模型只输出编号、程序回填真实链接，校验不通过不落盘；人工标注评测集量化查准/查全
- **完整的 Agent 框架**：BaseAgent → ReActAgent → ToolCallAgent → FengManus 四层继承体系
- **对话链路高可用**：首问缓存、准入排队、过载保护、双级降级
- **多种 RAG 策略**：内存向量库、PgVector、阿里云知识库，支持查询重写和元信息过滤
- **MCP 协议集成**：支持 SSE 和 Stdio 两种 MCP 通信模式
- **流式输出**：多种 SSE 实现方式（Flux / ServerSentEvent / SseEmitter）

## License

MIT