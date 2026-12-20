# 真实用户上线：认证、配额、工具沙箱与持久化技术方案

> 状态：**已确认（2026-12-20），实施中**。范围与优先级由用户 2026-12-19 圈定。
> 本文档不含任何密钥；连接信息一律引用 `application-local.yml`。
>
> 用户确认结果：①数据库已换新地址并实测连通（PG 16.16，vector 扩展已装，空库，有建表权限）；
> ②额度按默认值（free 50 对话/10 任务每天，paid 500/100）；③开放注册，新账号一律 free；
> ④**游客可看只读内容**（技术动向浏览、AutoFix 工单/流程图/截图/日志），触发模型调用的动作才要登录；
> ⑤paid 授予＝直接改库（交付时给 UPDATE SQL），不做管理员机制；⑥沙箱 local 默认关、prod 默认开。

## 1. 范围

| 做 | 不做（用户自理或暂缓） |
|---|---|
| P0：认证与授权、服务端配额与限流、工具沙箱 | CORS 收紧、密钥外置、内容审核（用户自理） |
| P1：复用现有 PostgreSQL 做持久化（连通性见 §2） | 域名/HTTPS、README 截图、RAG 真实数据、可观测性等低优先级项 |

硬性约束（沿用项目红线）：不破坏已完成的治理层/Manus 内核/AutoFix/TechTrend 行为；
`manus/agent` 内核不得依赖 Web 层；新增工具遵循 `ToolResultPresenter` + `ManusConfig` Bean 约定；
业务代码按包归位，多模块共用才进 `shared`。

## 2. 前置事实：数据库连通性实测（2026-12-19）

**结论：当前不通，且大概率不是网络抖动，而是地址本身不可公网解析。**

实测过程：
1. 用项目同款 JDBC 驱动（postgresql 42.7.5）直连 `application-local.yml` 里的 RDS 地址
   → `UnknownHostException`（域名解析失败，还没走到账号密码/白名单那一步）。
2. 本机默认 DNS 与公共 DNS（223.5.5.5 / 114.114.114.114）对该域名均返回 **NXDOMAIN**（域名不存在），
   对照域名 www.baidu.com 解析正常 → 不是本机断网。
3. 代码侧佐证：`PgVectorVectorStoreConfig` 的 `@Configuration` 被注释停用，主链路 RAG 走内存
   `SimpleVectorStore`；除停用的配置外全仓库无任何 JdbcTemplate/DataSource 使用点。
   即当前运行的应用**从未真正依赖这个库**，"以前是通的"无法从代码得到佐证。

阿里云 RDS 的 `rwlb` 读写分离地址常见两种情况：仅内网（VPC）可解析的私网地址；或实例已释放/地址变更。
两种都表现为公网 NXDOMAIN。**需要用户在阿里云控制台确认**（见 §8 待决问题）。

方案按两种情况都成立来设计：
- 库可用 → 按 §6 建表启用；
- 库不可用/暂不处理 → 认证与配额有**内存实现兜底**（单机够用），持久化实现留接口，库通了切换配置即可。

## 3. 认证与授权（P0-1）

### 3.1 现状

- 后端零鉴权：无 spring-security 依赖，所有接口任何人可调。
- `chatId` / `conversationId` 由前端生成/传入（`LoveChat.vue` 用 uuid、Manus 首问不带 id），
  服务端不校验归属 → 拿到别人的 id 就能读别人的对话。
- `tier` 是前端 query 参数（`paidTier` 开关），可随意伪造，治理层的"保付费丢免费"形同虚设。

### 3.2 选型

**Spring Security + Session（Cookie），不引入 JWT。** 理由：
- 前后端同域部署（Nginx 反代），HttpOnly Cookie 天然防 XSS 偷 token；
- 浏览器 `EventSource`（三个聊天页都在用）**不能自定义请求头**，JWT 放 header 就得把
  EventSource 全部改造成 fetch 流，改动面大；Cookie 由浏览器自动携带，EventSource 零改造；
- Session 撤销/踢人只需删服务端记录，JWT 反而要额外做黑名单。
- 依赖仅 `spring-boot-starter-security`（BCrypt 自带），不加 JWT 库。

### 3.3 后端设计

新增 `shared/auth` 包（认证是全站共用能力，符合 shared 约定）：

| 类 | 职责 |
|---|---|
| `AuthController` | `POST /auth/register`、`POST /auth/login`、`POST /auth/logout`、`GET /auth/me` |
| `AuthService` | 注册（BCrypt 存密码）、登录校验、当前用户查询 |
| `UserAccount` / `UserStore` | 用户模型与存储接口；两个实现：`JdbcUserStore`（PG）/ `InMemoryUserStore`（兜底，重启丢账号，仅开发用） |
| `SecurityConfig` | 过滤链与放行规则；`application.yml` 加 `app.auth.store: jdbc|memory` 切换 |
| `CurrentUser` | 从 SecurityContext 取 userId/tier 的小工具，控制器统一用它，不再信前端参数 |

规则（2026-12-20 用户确认：只读游客可看）：
- 匿名放行：`/auth/register`、`/auth/login`、`/health`；
  **只读 GET**：`/ai/tech-trend/today|archive|weekly|topics`、
  `/ai/autofix/tickets|graph|screenshot|log`（浏览不花钱）；
- 其余全部要求登录：所有 chat/generate/run/regenerate/review/reset、topics 的 PUT、manus 文件下载。
  Swagger/Knife4j 生产关闭（`springdoc.api-docs.enabled=false` 走 prod 配置，属用户自理的密钥/环境项，这里只留开关说明）。
- 未登录访问 API 返回 401 JSON（不重定向登录页，前端好处理）。
- 用户名 3~20 位字母数字下划线，密码 ≥8 位；注册即普通用户 `tier=free`。
- `tier` 存在用户表里，**服务端读取**。管理员账号（你）手动置 `paid`。
- Spring Security 默认给所有 POST/PUT 开 CSRF，而前端是 axios + EventSource 无 CSRF token：
  对 `/api/**` 关闭 CSRF（同站 Cookie + 收紧 CORS 由你处理，风险可控），登录接口防爆破用 §4 的限流覆盖。
- Session 存内存（单机阶段够用）；多实例时再换 Spring Session JDBC，表结构届时加，不在本期。

### 3.4 会话归属隔离（关键改动）

原则：**外部 id 一律加用户命名空间，存储层 key 变成 `userId:原id`**，前端协议不变。

- LoveApp 四个接口：控制器把 `chatId` 换成 `userId + ":" + chatId` 再进 LoveApp/治理层。
  记忆 key、首问缓存 key 全部随之隔离，`AnswerCacheAdvisor`/`FallbackHandler` 不用改逻辑。
  缓存命中率语义不变（同一用户重复首问仍命中）。
- Manus：`conversationStore.create()` 改为 `create(userId)` 记录属主；请求带来的 `conversationId`
  先校验属主，不匹配按新会话处理（现有"过期重建"路径，前端已兼容）。存储仍内存（见 §6 范围说明）。
- Manus 文件下载：产物目录按用户分（§5），下载接口校验路径在**当前用户目录**内，
  复用现有 `resolveInsideFileRoot` 防穿越逻辑，只换根目录。

### 3.5 前端设计

- 新增 `Login.vue`（登录/注册二合一）+ 路由守卫：未登录跳 `/login`；`request.js` 加
  `withCredentials: true` 与 401 拦截跳登录。
- `LoveChat.vue`：**移除 tier 开关**，改显示服务端返回的当前用户级别（`/auth/me`）。
- 顶栏加用户名 + 退出。EventSource 同域自动带 Cookie，开发环境跨端口需
  `withCredentials: true`（EventSource 第二参数）+ 后端 CORS 允许来源（CORS 你自理，方案里只标注依赖）。
- `Home.vue` 各入口不变，守卫统一拦。

## 4. 服务端配额与限流（P0-2）

新增 `shared/quota` 包，一个拦截点管住所有烧钱入口。

### 4.1 计量点

| 入口 | 每次请求计 | 说明 |
|---|---|---|
| loveapp 四个 chat 接口 | 1 次对话 | 缓存命中回放也计（防刷缓存探测），但可配 `count-cache-hit=false` |
| manus `/chat` | 1 次任务 | 一次任务最多 20 步，成本远高于单轮对话，单独更低额度 |
| reflection `/generate` | 1 次对话 | 结构化报告 |
| autofix `/run`、`/run-graph` | 1 次任务 | 含多轮模型调用 |
| techtrend 两个 `regenerate` | 1 次任务 | 全局每天本就一次，配额主要防手动刷 |
| `/auth/login`、`/auth/register` | 按 IP 限流 | 防爆破/批量注册：每 IP 每分钟 ≤5 次（内存滑动窗口） |

### 4.2 额度与实现

- 默认（`application.yml` 可调）：`free` 对话 50 次/天、任务 10 次/天；`paid` 对话 500、任务 100。
  按自然日（服务器时区）重置。
- 存储：`QuotaStore` 接口 + `JdbcQuotaStore`（PG，`INSERT ... ON CONFLICT DO UPDATE` 原子自增，
  多实例安全）+ `InMemoryQuotaStore`（ConcurrentHashMap，兜底）。与 UserStore 同一个开关切换。
- 判定时机：**进模型之前**扣减；SSE 接口超额时发 `quota_exceeded` 事件后关流
  （沿用 busy 事件的套路——EventSource 收不到 HTTP 状态码）；同步接口返回 429 JSON。
- 与现有治理层的关系：配额在**准入闸之前**判（先问"你今天还有没有额度"，再排队），
  `AdmissionGate` 的 tier 入参改从 `CurrentUser` 取，其余逻辑一字不动。
- 前端：监听 `quota_exceeded` 事件显示"今日额度已用完"；`/auth/me` 返回剩余次数供页面展示。

## 5. 工具沙箱（P0-3）

现状风险（已核实代码）：
- `TerminalOperationTool`：`cmd.exe /c 任意命令`，无过滤无超时——公网等于开放服务器 shell；
- `FileOperationTool`：`FILE_DIR + "/" + fileName` 直接拼接，`../` 可穿越出目录读写任意文件；
- `ResourceDownloadTool`：同样拼接可穿越 + 无 URL 限制（SSRF：可打内网/云元数据地址）、无大小限制；
- `LoveApp.doChatWithTools` 注入了同一份 `allTools`（LoveApp.java:222），**恋爱大师也能调终端**，须一并治理。

### 5.1 分层策略（配置开关 `manus.sandbox.enabled`，prod 默认 true，local 默认 false 保持你现有开发体验）

| 工具 | 沙箱开启时 |
|---|---|
| Terminal | **从工具列表移除**（不注册 Bean 进 allTools）。不做黑名单过滤——绕过的花样远比拦得住的多。需要演示终端能力时 local 关闭沙箱即可 |
| FileOperation | 保留但重写路径处理：文件名白名单校验（禁 `/ \ ..`），根目录改为 `tmp/users/{userId}/file`；读写前 normalize + startsWith 双保险（复用下载接口已验证的套路） |
| ResourceDownload | 同上按用户分目录；URL 仅 http/https、禁 IP 直连内网段（127/10/172.16-31/192.168/169.254）与 localhost；下载上限 20MB、超时 30s |
| PDFGeneration | 输出目录同样按用户分 |
| WebSearch / WebScraping | 保留（只读外网，风险可接受）；Scraping 已有 15s 超时与 2 万字截断，不动 |

### 5.2 userId 怎么进工具（不违反内核红线）

工具是单例 Bean，请求是并发的，不能把 userId 存工具字段。采用 **`ToolContext` 传递**：
Spring AI 的 `ChatClient.toolContext(Map)` 会随工具调用传入 `ToolCallback.call(input, toolContext)`。
- Manus：`ToolCallAgent` 调模型处已有 chatOptions/prompt 组装点，加一个 `toolContext` 字段（纯 Map，
  不依赖 Web 层），`ManusController` 创建实例后 `setToolContext(Map.of("userId", ...))`；
- LoveApp：`doChatWithTools` 的请求 spec 加 `.toolContext(...)`，userId 由控制器传入；
- 工具方法签名加 `ToolContext` 参数（Spring AI 自动注入，模型看不到该参数），从中取 userId 定目录；
  取不到（local 无沙箱）回落共享 tmp 目录，行为与现在一致。
- 下载接口按 `tmp/users/{userId}` 校验归属；旧文件（无用户目录）沙箱模式下不可下载，可接受。

Docker 整容器隔离（跑不可信代码的终极方案）本期不做：移除终端 + 目录牢笼后，剩余工具没有任意代码执行面，容器级沙箱收益有限、运维成本高。

## 6. P1：PostgreSQL 持久化

**可以用现在配置的这个库**——它是标准阿里云 RDS PG，项目已带 `spring-boot-starter-jdbc` + 驱动，
不需要引 JPA/MyBatis，JdbcTemplate 足够（就三张表）。**但当前连不通（§2），先决问题在你那边**。

### 6.1 本期入库的（认证/配额的地基）

```sql
CREATE TABLE IF NOT EXISTS user_account (
    id            BIGSERIAL PRIMARY KEY,
    username      VARCHAR(32) UNIQUE NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    tier          VARCHAR(10) NOT NULL DEFAULT 'free',
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS quota_usage (
    user_id    BIGINT NOT NULL,
    usage_date DATE   NOT NULL,
    kind       VARCHAR(16) NOT NULL,          -- chat / task
    used       INT    NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, usage_date, kind)
);
```

建表方式：`schema.sql`（`spring.sql.init.mode=always` + `IF NOT EXISTS`，幂等），不引 Flyway（表少，杀鸡不用牛刀）。

### 6.2 本期不入库、留接口的

- **对话记忆**（loveapp InMemoryChatMemory / manus ConversationStore）：M6 无官方 JDBC ChatMemory，
  自写序列化入库工作量大且碰治理层（首问判定依赖记忆），风险违背"不破坏已完成部分"。
  本期只做**归属隔离**（§3.4），持久化列为下一期；单机重启丢对话的现状不变。
- **topics.json / 简报**：维持文件方案（12-13 已定），上线挂持久化卷即可（`app.data-dir` 注释已预留）。
- **RAG 向量**：`PgVectorVectorStoreConfig` 保持停用；等库连通确认 + RAG 真实数据那一期再启用（需 pgvector 扩展，届时实测 `CREATE EXTENSION` 权限）。

### 6.3 库确认后的连通验证（一条命令的事）

用户拿到可达地址后，跑一次 JDBC 探测（临时脚本放 tmp/，验后删）确认：连接、账号权限、
`CREATE TABLE` 权限；顺带查 `pg_extension` 看有没有 vector，为下一期 RAG 铺路。

## 7. 实施顺序（确认后逐步做，不每步打断）

1. **地基**：`shared/auth` + `shared/quota`（接口 + 内存实现）+ SecurityConfig + 登录页/守卫 →
   无库也能全链路跑通（memory 模式）。
2. **隔离**：chatId/conversationId 命名空间 + tier 服务端化 + 前端去 tier 开关。
3. **沙箱**：工具路径牢笼 + ToolContext 传 userId + 终端开关移除 + LoveApp 工具链同步治理。
4. **落库**：JdbcUserStore/JdbcQuotaStore + schema.sql（**依赖 §8 数据库问题的答复**，不通则此步挂起，前三步照常交付）。
5. 统一最小验证：新增逻辑离线单测（quota 原子性/路径穿越/归属校验）+ `contextLoads` + 前端 build；
   真实登录/对话链路留你自测（会给测法与预期）。

## 8. 待你决定的问题

1. **数据库**（阻塞第 4 步，不阻塞前三步）：去阿里云控制台看这个 RDS 实例——
   a) 实例还在且是私网地址 → 开公网地址 + 白名单加你的 IP，把新地址给我；
   b) 实例已释放/不想用 → 换库（本地 PG 或新购），或先用 memory 模式上线单机版。
2. **额度数值**：free 50 对话/10 任务每天、paid 500/100，是我拍的，可改。
3. **注册开放程度**：方案默认开放注册（任何人可注册 free 账号）。若只想给少数人体验，可改邀请码注册（加一个配置项即可），说一声就加。

## 9. 明确不做

CORS、密钥外置、内容审核/备案（用户自理）；JWT/多实例 Session；对话记忆入库；Docker 级沙箱；
微服务拆分；可观测性/CI/CD（低优先级暂缓）。治理层、Manus 内核状态机、AutoFix 流程、TechTrend 链路逻辑零改动。

## 10. 交付与自测（2026-12-20 实施完成）

### 10.1 验证结果

- 离线单测：新增 ToolSandbox / SandboxedFileTools / QuotaService / IpRateLimiter / AuthService /
  scopedChatId 测试 + ConversationStore 归属用例，连同受签名变化影响的既有测试共 14 个类全部通过。
- `contextLoads` 通过（jdbc 模式，完整装配 + Security 链 + 建表）；前端 `npm run build` 通过。
- 目标库实测：`user_account`、`quota_usage` 两张表已由 schema.sql 幂等建出。
- 实施中的两处补充（不改既有行为）：
  - AutoFix `/run`、`/run-graph` 补上登录 + 任务额度（§4.1 计量点，智能体流程零改动）；
  - Security 过滤器链加 CORS 放行（与既有 CorsConfig 同口径）：Security 在 MVC 之前，
    不加这层则开发环境跨端口带 Cookie 的预检会被 401 拦掉。收紧来源仍归部署侧。
  - 提供空 UserDetailsService Bean 关掉 Boot 默认随机密码（登录走 AuthService，不用它）。
- 自测阶段修复的三个问题（均已补离线回归测试）：
  - 首次登录 500：`JdbcQuotaStore.used` 对新用户当天无记录时 `queryForObject` 抛空结果异常，
    改 `COALESCE((子查询),0)` 恒返一行；
  - Manus 工具调用报 `No ToolCallback found`：act() 新建的 options 丢了工具回调
    （原实现依赖 think() 对共享 options 的副作用），补 `withFunctionCallbacks(availableTools)`；
  - 登录用户工具执行报 `ToolContext is not supported`：M6 框架要求收到非空 ToolContext 的
    工具方法必须声明 ToolContext 形参——四个未改工具补齐签名；同时 M6 会把该参数当必填项
    写进 inputSchema 暴露给模型，新增 `ManusToolCallbacks` 在注册出口统一剔除。
    **今后新增工具：方法声明 `ToolContext toolContext` 形参（用不到也声明），注册走 `ManusToolCallbacks.from`。**

### 10.2 paid 授予（直接改库）

```sql
UPDATE user_account SET tier = 'paid' WHERE username = '你的用户名';
-- 改完让该用户退出重登（tier 在登录时写入 Session）
```

### 10.3 自测清单（真实链路，测法与预期）

| # | 操作 | 预期 |
|---|---|---|
| 1 | 未登录访问 `/love` `/manus` `/reflection` | 跳登录页，登录后回跳原页面 |
| 2 | 未登录浏览 `/tech-trend` `/autofix` | 已生成的简报/工单/流程图/截图正常显示；今日简报未生成时显示登录引导，不触发生成 |
| 3 | 注册（用户名 3~20 位字母数字下划线、密码 8~64 位） | 注册即登录，右上角显示用户名 + 免费标签 + 剩余次数 |
| 4 | 重复注册同名 / 错密码登录 / 1 分钟内连试 6 次 | 分别 409 / 401「用户名或密码错误」/ 429「尝试太频繁」 |
| 5 | 恋爱大师连续对话 | 流式正常；右上角对话剩余次数递减；「模拟付费」开关已移除 |
| 6 | 两个账号用同一 chatId 对话 | 互相看不到对方的上下文（服务端加了 userId 命名空间） |
| 7 | Manus 跑一个生成文件的任务，下载文件 | 正常；local（沙箱关）文件在 `tmp/file` 等共享目录 |
| 8 | 用账号 B 改 URL 下载账号 A 的 Manus 文件（沙箱开时） | 404（下载根目录按 `tmp/users/{userId}` 收窄） |
| 9 | prod 模式（`manus.sandbox.enabled=true`）让智能体执行命令/写 `../x.txt`/下载 `http://169.254.169.254/...` | 终端工具不存在；文件名被拒；内网地址被拒。文件落 `tmp/users/{id}/` |
| 10 | 把额度调小（如 free-chat-per-day: 2）后连发 3 条 | 第 3 条收到「今日对话额度已用完」；同步接口 429 |
| 11 | 退出登录 | 回首页变游客；受保护接口 401 |
| 12 | 执行 §10.2 SQL 后重登 | 标签变「付费」，额度上限变 500/100 |

### 10.4 上线注意

- prod 覆盖项在 `application-prod.yml`（沙箱开）；启动加 `--spring.profiles.active=prod`。
- 数据库口令仍在 `application-local.yml`（密钥外置用户自理）；prod 需自备数据源配置。
- 同域部署（Nginx 反代）时 Cookie 天然可用；跨域部署需收紧 CORS 且 Cookie 需 SameSite=None+Secure（本期不做）。