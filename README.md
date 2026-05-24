# Feng AI Agent

基于 Spring AI 构建的 AI 智能体应用，集成多模型调用、RAG 知识库问答、工具调用、MCP 服务和自主规划 Agent，提供完整的全栈解决方案。

## 项目架构

```
feng-ai-agent/
├── feng-ai-agent/                          # 后端主项目（Spring Boot）
│   ├── src/main/java/com/feng/fengaiagent/
│   │   ├── agent/                          # 自主规划智能体（Manus）
│   │   ├── app/                            # 业务应用层（恋爱大师）
│   │   ├── advisor/                        # 自定义 Advisor（日志、Re2 推理增强）
│   │   ├── chatmemory/                     # 对话记忆持久化
│   │   ├── config/                         # 全局配置
│   │   ├── controller/                     # API 接口层
│   │   ├── demo/                           # 多种 AI 调用方式示例
│   │   ├── rag/                            # RAG 检索增强生成
│   │   └── tools/                          # 工具集
│   └── src/main/resources/
│       └── document/                       # RAG 知识库文档
├── feng-ai-agent-frontend/                  # 前端项目（Vue 3 + Vite）
└── feng-image-search-mcp-server/           # MCP Server（图片搜索）
```

## 核心功能

### 1. AI 恋爱大师（LoveApp）

一个专注于恋爱心理领域的 AI 专家应用，支持以下对话模式：

| 模式 | 说明 |
|------|------|
| 基础对话 | 支持多轮对话记忆（内存/文件持久化） |
| 流式对话 | SSE 流式输出，实时响应 |
| 结构化输出 | 生成恋爱报告（标题 + 建议列表） |
| RAG 知识库 | 基于向量检索增强的恋爱知识问答 |
| 工具调用 | 网页搜索、文件读写、PDF 生成等 |
| MCP 服务 | 调用外部 MCP 服务（图片搜索等） |

### 2. FengManus 超级智能体

自主规划型 AI Agent，采用 ReAct（Reasoning + Acting）模式：

- **状态机驱动**：IDLE → RUNNING → FINISHED / ERROR
- **自主规划**：最多 20 步自主思考与行动循环
- **工具调用**：自动选择合适的工具组合完成任务
- **流式输出**：每步执行结果实时推送（SSE）

### 3. RAG 知识库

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

### 4. 工具集

| 工具 | 说明 |
|------|------|
| WebSearchTool | 网页搜索（SearchAPI + 百度引擎） |
| WebScrapingTool | 网页内容抓取（Jsoup） |
| FileOperationTool | 文件读写操作 |
| ResourceDownloadTool | 资源下载 |
| TerminalOperationTool | 终端命令执行 |
| PDFGenerationTool | PDF 生成（iTextPDF，支持中文字体） |
| TerminateTool | Agent 终止信号 |

### 5. MCP 服务集成

- **MCP Client**：支持 SSE 和 Stdio 两种模式连接外部 MCP Server
- **图片搜索 MCP Server**：独立微服务，基于 Pexels API 提供图片搜索能力
- **高德地图 MCP Server**：通过 npx 集成高德地图服务

## 技术栈

### 后端

| 技术 | 版本 | 说明 |
|------|------|------|
| Java | 21 | JDK 21 |
| Spring Boot | 3.4.4 | 基础框架 |
| Spring AI | 1.0.0-M6 | AI 能力集成 |
| Spring AI Alibaba | 1.0.0-M6.1 | 阿里云 DashScope 集成 |
| LangChain4J | 1.0.0-beta2 | 备用 AI 调用框架 |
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
| `/ai/love_app/chat/sync` | GET | 同步调用恋爱大师 |
| `/ai/love_app/chat/sse` | GET | SSE Flux 流式调用 |
| `/ai/love_app/chat/server_sent_event` | GET | ServerSentEvent 流式调用 |
| `/ai/love_app/chat/sse_emitter` | GET | SseEmitter 流式调用（3 分钟超时） |
| `/ai/manus/chat` | GET | Manus 超级智能体流式调用（5 分钟超时） |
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

### 4. 启动 MCP Server（可选）

```bash
# 编译 MCP Server
cd feng-image-search-mcp-server
mvn clean package -DskipTests

# SSE 模式启动（默认）
java -jar target/feng-image-search-mcp-server-0.0.1-SNAPSHOT.jar

# Stdio 模式启动
java -Dspring.ai.mcp.server.stdio=true \
     -Dspring.main.web-application-type=none \
     -jar target/feng-image-search-mcp-server-0.0.1-SNAPSHOT.jar
```

MCP Server 端口：`8127`

## Docker 部署

后端已提供 Dockerfile，支持容器化部署：

```bash
# 构建镜像
docker build -t feng-ai-agent .

# 运行容器
docker run -p 8123:8123 feng-ai-agent
```

## 项目亮点

- **多模型支持**：集成 Spring AI Alibaba（DashScope）和 Ollama 本地模型
- **完整的 Agent 框架**：BaseAgent → ReActAgent → ToolCallAgent → FengManus 四层继承体系
- **多种 RAG 策略**：内存向量库、PgVector、阿里云知识库，支持查询重写和元信息过滤
- **MCP 协议集成**：支持 SSE 和 Stdio 两种 MCP 通信模式
- **流式输出**：多种 SSE 实现方式（Flux / ServerSentEvent / SseEmitter）
- **对话记忆持久化**：支持内存和文件（Kryo 序列化）两种方式
- **Re2 推理增强**：自定义 Advisor 提升大模型推理能力
- **结构化输出**：支持 AI 响应直接映射为 Java Record

## License

MIT
