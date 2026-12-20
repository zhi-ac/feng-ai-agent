# MCP 网关 token 鉴权技术方案（平台自助发牌 + 内省校验）

> 外部 AI 客户端经 feng-mcp-gateway 使用本项目能力（首期：技术动向三只读工具）前，
> 须携带本平台发放的接入令牌（MCP Token）。用户在平台页面自助生成令牌，
> 网关在传输层拦截、转发主应用内省校验（查库），平台已有功能零改动。
> **本文档为方案，待确认后才动代码。**

- 日期：2026-12-20
- 状态：**代码已实现并离线验证**（2026-12-20 用户确认后实施：主应用 shared/mcptoken 包 + mcp_token 表 +
  前端 McpTokens.vue；网关 TokenAuthFilter 三模式 + AuthFilterConfig。主应用 shared 回归 21 例、
  网关全量 38 例全绿，前端 build 过）。真实链路冒烟（§5）留用户自测；Docker/nginx 部署项待云环境。
  实现偏差记录：TimedCache 用单参构造（5.8.37 无容量构造器），过期清理改为写时 prune()。
- 前置：`techtrend-tool-design.md`（网关三工具 + Docker 部署，待确认）；本方案是其 §3.6 决策点的落地设计
- 红线对照：主应用已有登录/配额/四业务模块**零行为变更**，全部改动为纯增量；
  网页用户继续走 Session Cookie，token 只服务外部 MCP 客户端，两套凭证平行。

---

## 1. 角色与总链路

```
① 领牌   用户登录平台 → 「MCP 接入」页生成令牌
          主应用 McpTokenController → 随机 token，SHA-256 哈希入库（关联 userId）
          明文仅生成时展示一次
② 配置   客户端 headers: Authorization: Bearer <token>
③ 拦截   网关 TokenAuthFilter（挂 /sse 与 /mcp/*）取出 Bearer
④ 内省   Filter → POST http://app:8123/api/internal/mcp-token/verify
          主应用哈希比对 mcp_token 表 + 过期/吊销判定 → {valid, userId}
⑤ 放行   valid=true 进 MCP 流程（四道闸不变）；否则 401 JSON
```

角色划分（OAuth Token Introspection / RFC 7662 的简化版）：
- **主应用 = 授权服务器**：发牌、存牌（只存哈希）、验牌、吊销。数据库只有它碰。
- **网关 = 资源服务器**：只拦请求、问一句"有效吗"，不查库、不懂表结构。
- 表结构/哈希算法/过期策略日后怎么改，网关零改动。

## 2. 主应用侧（全部新增，不改已有代码行为）

### 2.1 表（schema.sql 追加，IF NOT EXISTS 幂等，沿用现有 init 机制）

```sql
CREATE TABLE IF NOT EXISTS mcp_token (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT NOT NULL,
    name        VARCHAR(32) NOT NULL DEFAULT 'default',  -- 用户备注，如 "我的Cursor"
    token_hash  CHAR(64) UNIQUE NOT NULL,                -- SHA-256 hex，不存明文
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at  TIMESTAMPTZ,                             -- NULL = 永不过期（首期默认）
    revoked_at  TIMESTAMPTZ                              -- 非 NULL = 已吊销
);
CREATE INDEX IF NOT EXISTS idx_mcp_token_user ON mcp_token(user_id);
```

- 每用户上限 **5 个**有效令牌（防滥发；Service 层校验）。
- 吊销 = 置 revoked_at（软删，保留审计）；verify 与列表均过滤已吊销/已过期。

### 2.2 新增包 `shared/mcptoken/`（多模块共用的凭证能力，按分包规则放 shared）

| 类 | 职责 |
|---|---|
| `McpTokenStore` | 接口：insert / listByUser / revoke / findByHash（仿 UserStore 风格） |
| `JdbcMcpTokenStore` | JdbcTemplate 实现（生产默认） |
| `InMemoryMcpTokenStore` | 内存实现（`app.auth.store=memory` 时同口径兜底，开发演示） |
| `McpTokenService` | 生成（SecureRandom 32 字节 → hex 64 位）、哈希、上限校验、吊销归属校验、verify 判定 |
| `McpTokenController` | 用户端 REST（见 2.3） |
| `McpTokenVerifyController` | 内部内省接口（见 2.4） |

装配：`AuthConfig` 追加 Bean（store 按 `app.auth.store` 切换，与 userStore/quotaStore 同模式）。

### 2.3 用户端接口（登录态，走已有 Session 体系）

| 接口 | 行为 |
|---|---|
| `POST /mcp-token` | 生成令牌（body: name 可选）。返回**明文 token + 完整客户端配置 JSON**（url 取配置项 `app.mcp.public-url`），仅此一次 |
| `GET /mcp-token` | 我的令牌列表：id/name/createdAt/expiresAt/revokedAt + 明文前 8 位掩码（`8f3a9c…`），**不返回完整明文** |
| `DELETE /mcp-token/{id}` | 吊销。校验归属（只能吊销自己的），非本人 404 |

SecurityConfig：`/mcp-token/**` 落入既有 `anyRequest().authenticated()`，**无需改规则**。

### 2.4 内部内省接口（网关专用，不对公网）

`POST /internal/mcp-token/verify`，body `{"token":"<明文>"}` →
`{"valid":true,"userId":42}` 或 `{"valid":false}`。

两道防线（纵深防御）：
1. **服务间密钥**：请求头 `X-Internal-Key` 须等于配置 `app.mcp.internal-key`
   （env 注入，两端同值）；不匹配一律 401。密钥为空时该接口**拒绝所有请求**（fail-closed）。
2. **网络面**：Docker 部署下 `/internal/` 不经 nginx 暴露（nginx 只反代已有前端路由 + /api 业务路径；
   或 nginx 对 `/api/internal/` 显式 deny）。verify 逻辑本身恒定时间比较哈希。

SecurityConfig 追加一行：`requestMatchers("/internal/mcp-token/verify").permitAll()`
（放行的是 Spring Security 层，真正的门是 X-Internal-Key + 网络面；不改任何已有行）。

防爆破：verify 按来源 IP 限流（复用 `IpRateLimiter`，每分钟 60 次——网关有缓存，正常流量远低于此）。

### 2.5 前端（Vue，纯增量）

- 新页面 `views/McpTokens.vue` + 路由 `/mcp-tokens`（登录守卫沿用）：
  令牌列表、「生成」按钮、生成成功弹窗展示明文 + 一键复制完整 mcp.json 配置、吊销按钮（二次确认）。
- 入口：UserBar 下拉或主页加「MCP 接入」链接。
- 文案明示：明文只显示一次，丢了就吊销重发。

## 3. 网关侧（feng-mcp-gateway）

### 3.1 `guard/TokenAuthFilter`（Servlet Filter，不引 Spring Security）

- 装配：`FilterRegistrationBean`，urlPatterns = `/sse`、`/mcp/*`；其余路径（健康检查等）不拦。
- 逻辑：取 `Authorization: Bearer`；缺失/格式错 → 401 JSON
  `{"message":"missing token"}`；有值 → 查本地缓存，未命中调主应用 verify。
- **双模式配置**（兼容前文档位一，便于本地演示）：
  - `gateway.auth.mode: none | static | introspect`（默认 none，本地开发无感）
  - static：`gateway.auth.token` 静态串，`MessageDigest.isEqual` 常量时间比对
  - introspect：`gateway.auth.verify-url`（默认 `http://localhost:8123/api/internal/mcp-token/verify`）
    + `gateway.auth.internal-key`（env `MCP_INTERNAL_KEY`）
- 失败语义：401（token 无效）与 503（主应用不可达，**fail-closed**，body 提示稍后重试）区分开。

### 3.2 校验缓存

- hutool `TimedCache`（已有依赖，零新增）：key = token 的 SHA-256（缓存里也不放明文），
  value = userId / invalid；**TTL 60s**，容量上限 1000。
- 只缓存确定性结果（valid/invalid）；verify 网络异常**不缓存**，下次重试。
- 吊销生效延迟 ≤ 60s，可接受（文档与前端文案注明）。

### 3.3 审计日志

每次放行记一行 INFO：`tokenHash前8位 userId tool路径`——谁在用一目了然，
为后续按用户限流/计费留数据（本期不做限流）。

### 3.4 不变量

MetaTools、四道闸、SchemaValidator、12+3 个工具类**零改动**；
Filter 在 MCP 处理之前，协议层完全无感。

## 4. 配置与部署增量（相对 techtrend-tool-design.md §3）

| 位置 | 配置 |
|---|---|
| 主应用 env | `APP_MCP_INTERNAL_KEY`（随机 32 字节 hex）、`app.mcp.public-url=https://mcp.你的域名.com/sse` |
| 网关 env | `GATEWAY_AUTH_MODE=introspect`、`MCP_INTERNAL_KEY`（与主应用同值）、`GATEWAY_AUTH_VERIFY_URL=http://app:8123/api/internal/mcp-token/verify` |
| nginx | `/api/internal/` 显式 `deny all`（或子域名方案下主应用域名不反代该路径）；其余不变 |
| 密钥纪律 | 两个 key 均不入库不进镜像；`application-local.yml` 用户密钥勿删改（红线） |

Docker 内网链路：网关 → `http://app:8123`（服务名 DNS），不出公网。

## 5. 测试与验收

离线单测（`JAVA_HOME=F:/install/java/JDK-21`，`-o`）：
1. 主应用：McpTokenService 生成/哈希/上限 5/吊销归属/过期判定（memory store）；
   verify 接口 X-Internal-Key 缺失/错误 401、正确放行、限流生效。
2. 网关：TokenAuthFilter 三模式——none 直通；static 对/错/缺；
   introspect 用桩 HTTP（valid/invalid/不可达 503）+ 缓存命中不重复调用 + 异常不缓存。
3. 回归：主应用与网关现有全部离线测试零改动全绿。

链路冒烟（本机双进程，用户自测或确认后执行）：
1. 平台登录 → 生成令牌 → 复制配置。
2. MCP 客户端带 token 连 SSE → 三跳取当日简报成功。
3. 不带/带错 token → 401；平台吊销后 ≤60s 内客户端调用失败。
4. **平台已有功能回归**：网页登录、技术动向浏览、manus 跑一单——全部无感。

## 6. 分期与演进

- **本期**：introspect 模式全链路（发牌页 + 内省 + Filter + 缓存）。
- 演进（不在本期）：按 userId 的调用限流/配额；token 过期策略默认值；
  JWT 自包含验签（网关零查库，需解决吊销）；gateway 升 Spring AI 1.1 换 Streamable HTTP
  （鉴权 Filter 原样复用，传输层与鉴权解耦的收益）。

## 7. 改动量汇总

| 侧 | 新增 | 修改 |
|---|---|---|
| 主应用 | shared/mcptoken 包 6 类、schema.sql 一表、前端 1 页 1 路由 | AuthConfig 加 Bean、SecurityConfig 加 1 行 permitAll、UserBar 加链接 |
| 网关 | guard/TokenAuthFilter、装配 Bean、配置项 | application.yml 加配置（默认 none，不影响现状） |
| 部署 | 两个 env 密钥、nginx 一条 deny | 无 |