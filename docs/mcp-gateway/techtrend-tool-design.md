# mcp-gateway 接入技术动向工具 + Docker 同机部署方案

> 把主工程"每日技术动向"的只读能力接入渐进式网关，作为对外提供 MCP 服务的第一个真实业务工具；
> 并给出云服务器上 Docker 同机部署（主应用 + 网关 + Nginx）的完整方案。
> **本文档为方案，待确认后才动代码。**

- 日期：2026-12-20
- 状态：**§2 网关改动已实现并验证**（2026-12-20 用户确认后实施：TechTrendTool 三工具 + 注册 + 配置 +
  TechTrendToolTest 6 例；网关全量 38 测试全绿，token 降幅 15 工具规模 75.6%）。
  §3 Docker 部署待用户云环境就绪后实施。升级主应用后续再做，本方案不依赖升级。
- 关联：一期 `design.md`、二期桥接 `phase2-design.md`（本方案是二期的轻量替代路径，不冲突可并存）
- 后续（2026-12-22）：TechTrendTool 新增第 4 个只读工具 `techTrendTopics`（主题配置），
  并新增 AutoFix/健康桥接与玩具工具清理，当前工具总数 17、降幅 74.4%、45 测试全绿。
  本节的"15 工具 / 75.6% / 38 测试"是一期的历史实测记录，保留原样；现状与降幅微降的原因见 `platform-tools-design.md`。

---

## 1. 背景与决策记录

- 需求：项目上线后对外提供 MCP，让外部 AI 客户端获取每日技术动向。
- 工具范围（用户已定）：**今日简报 + 按日期归档 + 本周综述**，全部只读、不触发生成、不花钱
  （对齐主应用"匿名不能触发模型调用"口径：techtrend GET 本就 permitAll，缓存未生成返 204）。
- 路线演进（2026-12-20 讨论结论）：
  1. 主应用内嵌 MCP server：受 Spring AI 1.0.0-M6 限制只有老 SSE 传输，且升级是跨模块大手术 → **搁置**；
  2. 新建独立 techtrend-mcp-server：可行但多一个模块 → 被"复用 gateway"取代；
  3. **在 feng-mcp-gateway 上加三个真实工具（本方案）**：gateway 是独立 Boot 3.5.14 模块，
     主应用零改动；后续可单独升 gateway 到 Spring AI 1.1+（无 advisor/ChatMemory 历史包袱）。
- 协议现状（调研于 2026-12-20）：老 HTTP+SSE 传输自协议 2025-03-26 起废弃，现行标准 Streamable HTTP
  （Spring AI 1.1+ 支持，`spring-ai-starter-mcp-server-webmvc` + `protocol: STREAMABLE`，端点 `/mcp`）。
  gateway 当前 M6 = 老 SSE：Cherry Studio / Cursor / Cline 等桌面客户端均可连；
  只收 Streamable HTTP 的新平台暂接不了，留待 gateway 单独升级解决，与主应用升级解耦。

## 2. 网关侧改动（约 1 个新类 + 3 处小改，不加依赖）

沿用一期装配惯例："写工具类 → realToolCallbacks 加一项 → register 加一行注册元数据"。

| 改动 | 内容 |
|---|---|
| 新建 `tools/TechTrendTool.java` | 仿 `ImageSearchTool` 的 hutool HTTP 风格，构造注入 baseUrl；三个 `@Tool` 方法（见下表） |
| `GatewayConfig.realToolCallbacks` | 加 `new TechTrendTool(techtrendBaseUrl)` |
| `GatewayConfig.register` | switch 加三个 case（摘要/分类 `tech`/示例）；`MetaTools.list_tools` 的 category 描述补 `tech` |
| `application.yml` | `gateway.techtrend-base-url: ${TECHTREND_BASE_URL:http://localhost:8123/api}`（Docker 部署用环境变量覆盖为容器名地址） |
| 测试 | 仿 `BuiltinToolsTest` 补离线单测：204 / 404 / 日期非法 / 正常 JSON 四分支（HTTP 层可注入桩）；现有 12 工具测试零改动 |

三个工具（名字进注册表，对外仍只见 4 个元工具）：

| 工具名 | 上游接口 | 边界语义 |
|---|---|---|
| `techDigestToday` | `GET {base}/ai/tech-trend/today` | 204 → 结构化提示"今日简报尚未生成，请打开技术动向页面触发"；不触发生成 |
| `techDigestByDate` | `GET {base}/ai/tech-trend/archive/{date}` | 日期先本地校验（yyyy-MM-dd）；404 → "该日无归档"；400 → 参数错误引导 |
| `techDigestWeekly` | `GET {base}/ai/tech-trend/weekly` | 204 → "本周数据不足或尚未生成"（主应用 MIN_DAYS 语义） |

- 网络异常统一抛带说明的异常 → 走一期闸④"错误即引导"链路（结构化错误 + nextStep）。
- 超时 10s（上游读缓存是本地文件 IO，正常毫秒级）。
- **不变量**：MetaTools 四道闸、SchemaValidator、help 兜底零改动；主应用零改动。

### 取舍说明

gateway 是渐进式加载架构：客户端 `tools/list` 只见 4 个元工具，拿简报要走
`list_tools → get_tool_schema → invoke_tool` 三跳。轻量客户端多两次模型往返，
但这正是网关的设计卖点，且技术动向成为第一个真实业务工具（此前 12 个全是自包含演示工具）。
后续升级 gateway 到 1.1 时，可顺便把这三个工具**直接暴露**（不走注册表），两种模式并存。

## 3. Docker 同机部署方案（云服务器）

### 3.1 拓扑

```
互联网
  │ 443 (HTTPS)
  ▼
nginx 容器（唯一对公网暴露端口的容器）
  ├── /            → 前端静态文件（Vue build 产物，nginx 直接托管）
  ├── /api/        → app:8123        （主应用，context-path=/api）
  └── /mcp-gw/     → gateway:8128    （网关 SSE，需特殊反代配置，见 3.4）
        │
        ▼  docker 内网（compose 默认 bridge 网络，容器名即 DNS）
  ┌─────────────────────────────────────────────┐
  │ app 容器 (feng-ai-agent:8123)                │
  │   └── 卷: /app/tmp（简报/归档/周报 JSON、    │
  │        PDF、用户文件——必须持久化）           │
  │ gateway 容器 (feng-mcp-gateway:8128)         │
  │   └── TechTrendTool → http://app:8123/api    │
  │   └── 卷: /app/tmp（readTextFile 工具用）    │
  └─────────────────────────────────────────────┘
        │
        ▼
  PostgreSQL（云数据库或同机容器，主应用已配 106.52.112.246）
```

要点：
- **app / gateway 端口不映射到宿主机**（compose 里不写 `ports`，只 `expose`），公网只进 nginx。
  网关调主应用走内网 `http://app:8123/api`，不出公网、无延迟、不依赖域名解析。
- 网关**不需要连数据库**，它只读主应用的 HTTP 接口。
- 前端 build 产物放 nginx 容器（或挂载目录），与 `/api` 同域 → Session Cookie 天然可用
  （production/design.md 的同域部署口径不变）。

### 3.2 compose 骨架（示意，实施时再落文件）

```yaml
services:
  app:
    build: .                      # 现有 Dockerfile
    expose: ["8123"]
    environment:
      SPRING_PROFILES_ACTIVE: prod          # 现有 Dockerfile CMD 写死 local，须改（见 3.5）
      # 密钥经 env_file 注入，不入库
    env_file: [.env.prod]
    volumes:
      - app-tmp:/app/tmp
    restart: unless-stopped
  gateway:
    build: ./feng-mcp-gateway     # 需新增 Dockerfile（见 3.5）
    expose: ["8128"]
    environment:
      TECHTREND_BASE_URL: http://app:8123/api
    volumes:
      - gateway-tmp:/app/tmp
    restart: unless-stopped
  nginx:
    image: nginx:stable
    ports: ["80:80", "443:443"]
    volumes:
      - ./deploy/nginx.conf:/etc/nginx/conf.d/default.conf:ro
      - ./feng-ai-agent-frontend/dist:/usr/share/nginx/html:ro
      - ./deploy/certs:/etc/nginx/certs:ro
    depends_on: [app, gateway]
    restart: unless-stopped
volumes:
  app-tmp:
  gateway-tmp:
```

### 3.3 服务间地址规则（易错点）

| 场景 | 地址 |
|---|---|
| 本机开发（非容器） | `http://localhost:8123/api`（默认值） |
| Docker 同机 | `http://app:8123/api`（compose 服务名即 DNS；**不能写 localhost**，容器内 localhost 是自己） |
| 跨机部署 | `http://内网IP:8123/api`，且主应用端口须对内网开放、对公网关闭 |

### 3.4 nginx 反代（SSE 是关键）

```nginx
# 主应用：REST + manus/loveapp 的 SSE
location /api/ {
    proxy_pass http://app:8123;
    proxy_http_version 1.1;
    proxy_set_header Connection "";
    proxy_buffering off;              # SSE 必须
    proxy_read_timeout 3600s;         # 长连接别被 60s 默认值掐断
    proxy_set_header Host $host;
    proxy_set_header X-Real-IP $remote_addr;
}

# 网关：MCP 老 SSE 传输 = GET /sse 长连接 + POST /mcp/message?sessionId=...
# 对外挂 /mcp-gw/ 前缀时，M6 的 message 端点路径是服务端生成的绝对路径，
# 前缀剥离会导致客户端 POST 到错误地址 —— 两种解法：
#   a) 独立子域名 mcp.你的域名.com 整站反代到 gateway（推荐，零路径改写）
#   b) 同域名下用 /sse 与 /mcp/ 两个 location 原样透传（不加前缀）
location /sse {
    proxy_pass http://gateway:8128;
    proxy_http_version 1.1;
    proxy_set_header Connection "";
    proxy_buffering off;
    proxy_cache off;
    proxy_read_timeout 3600s;
    chunked_transfer_encoding on;
}
location /mcp/ {
    proxy_pass http://gateway:8128;
    proxy_http_version 1.1;
    proxy_set_header Connection "";
    proxy_buffering off;
}
```

⚠️ **不要给网关加路径前缀再 strip**：M6 SSE 传输在 `endpoint` 事件里下发的是
`/mcp/message?sessionId=...` 这样的绝对路径，客户端会拿它拼公网域名直接 POST；
前缀改写会让第二跳 404。子域名方案（a）最干净。

### 3.5 现有 Dockerfile 的问题（实施时一并处理）

1. 主应用 Dockerfile `CMD` 写死 `--spring.profiles.active=local`：生产应走 `prod`
   （沙箱开启、终端工具关闭），改为环境变量注入，不在镜像里带 local 密钥。
2. `application-local.yml` 用户密钥**不得 COPY 进镜像**（.dockerignore 排除），
   生产密钥经 `env_file` / 云厂商密钥管理注入。
3. gateway 缺 Dockerfile：仿主应用写一个（eclipse-temurin:21-jre 即可，
   它不需要 git/字体那些 AutoFix 依赖），`EXPOSE 8128`。
4. 简报/归档在 `tmp/` 下：**app-tmp 卷必须持久化**，否则容器重建后归档全丢、
   周报聚合天数不足。gateway 的 tmp 卷只服务 readTextFile，可选。

### 3.6 安全口径与 token 校验设计（2026-12-20 补充）

- 三个 techtrend 工具只读缓存、无模型调用 → 匿名开放无费用敞口，与主应用 GET permitAll 口径一致。
- 网关其余 12 个工具里 `readTextFile` 限 tmp 目录、`searchImage` 烧 Pexels 配额：
  公网开放前评估是否加 token 校验，或首期只在内网/演示环境开放。**上线前需用户拍板。**
- 二期桥接（manus 写工具出门）不在本方案范围，其"没有 token 就不开门"约束继续有效。

**token 校验具体设计（若拍板启用）：**

- 实现：`guard/TokenAuthFilter`（Servlet Filter，约 50 行）+ `FilterRegistrationBean` 装配，
  urlPatterns 只挂 `/sse` 与 `/mcp/*`；不引 Spring Security，MetaTools/四道闸/工具类零改动。
- 校验：`Authorization: Bearer <token>` 请求头，`MessageDigest.isEqual` 常量时间比较；
  失败返回 401 JSON `{"message":"invalid or missing token"}`。
- 配置：`gateway.auth.token: ${GATEWAY_AUTH_TOKEN:}`——**空 = 不启用**（本地开发无感），
  部署经环境变量注入，token 不进仓库；轮换 = 改环境变量重启网关。
- 客户端：Cursor `mcp.json` 的 `headers` 字段 / Cherry Studio MCP 设置的请求头栏；
  header 随每次请求发送，`/sse` 与后续每个 `POST /mcp/message` 均被同一 Filter 验到，无状态。
- **已知限制（首期不做）**：只能 URL 传 token（`/sse?token=xxx`）的客户端不支持——
  M6 下发的 message 端点不带自定义参数，第二跳 POST 会丢 token；兼容需"会话绑定"
  （嗅探 endpoint 事件记 sessionId 白名单），代码量翻倍且碰传输层，真有需求再补。
- 前提：必须 HTTPS（明文下 token 裸奔）。
- 测试：离线单测 4 例——无 token 401 / 错 token 401 / 对 token 放行 / 配置为空不启用。

**决策更新（2026-12-20）**：用户选定"平台自助发牌 + 数据库存牌 + 网关内省校验"路线（档位三），
完整技术方案见 **`token-auth-design.md`**（待确认）。本节 static 方案保留为网关 Filter 的
`static` 模式（本地演示用）；生产走 `introspect` 模式。平台已有功能零改动（纯增量）。

## 4. 外部客户端接入方式（部署完成后写进 README）

- Cherry Studio / Cline：添加 MCP 服务器 → 类型 SSE → URL `https://mcp.你的域名.com/sse`
- Cursor `mcp.json`：
  ```json
  { "mcpServers": { "feng-mcp-gateway": { "url": "https://mcp.你的域名.com/sse" } } }
  ```
- 连上后问"今天有什么 AI 技术动向？"→ 模型走三跳元工具拿到简报 JSON（每条一句重点 + 原文链接）。
- 限制如实告知：老 SSE 传输，只收 Streamable HTTP 的平台暂不支持（待 gateway 升级）。

## 5. 验收（实施时执行）

1. 离线单测：TechTrendTool 四分支 + 现有网关测试全绿（`JAVA_HOME=F:/install/java/JDK-21`，`-o`）。
2. 本机双进程冒烟：主应用 8123 + 网关 8128，MCP 客户端（或脚本）走
   `list_tools(keyword="tech") → get_tool_schema → invoke_tool` 拿到当日简报。
3. 204 语义：删掉当日缓存文件（tmp 下）再调，应返回"尚未生成"提示而非报错。
4. Docker 冒烟（用户云环境）：compose up 后公网 URL 连通 SSE、三跳取简报；
   容器重建后归档仍在（卷验证）。