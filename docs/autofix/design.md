# 自动排障智能体（AutoFix）

用一个带 bug 的小程序做练习场，让 AI 按固定的七步流程把 bug 修好，中间有几道关卡由程序把关，最后由人确认结果。

这个模块用模拟数据运行，不连接任何真实系统，也不会改动项目源码。

## 它解决什么问题

一般的 AI 助手是“想到哪做到哪”：步骤可能跳过，结论靠猜，还会自己宣布“修好了”。

这个模块换了一种做法：

- **步骤由程序决定**：七步的顺序写在代码里，AI 不能跳步，只负责每一步里的判断。
- **结论必须有依据**：AI 说出的原因，必须附上日志或代码里的原话，程序会逐字核对。
- **最后由人决定**：AI 把事做到“请人检查”就停下，人确认后单子才算修好。

## 流程

| 步骤 | 做什么 | 谁把关 |
|---|---|---|
| 1. 领单 | 从队列表里取一张“待处理”的单子 | 程序：防止多个运行实例抢到同一张单 |
| 2. 拿日志 | 用单子上的提取码下载日志 | 程序：提取码过期时自动重新操作一遍，拿新日志 |
| 3. 找原因 | AI 结合日志和代码说出原因 | 程序：核对依据是否真实存在，不合格就打回 |
| 4. 改代码并提交 | AI 给出修改前后的代码 | 程序：限制改动范围，只提交到独立分支，不推送 |
| 5. 验证并截图 | 把出问题的操作重新走一遍 | 程序：生成日志和结果截图 |
| 6. 人工确认 | 流程暂停 | 人：看截图，选择“确认修好”或“打回” |
| 7. 流转单子 | 把单子改成“已修复” | 程序：只有人确认后才允许 |

### 四道关卡

**1. 防止重复领单**

AI 领单时，先把单子改成“进行中”并写上本次运行的编号，然后重新读一遍，确认编号还是自己的。如果被别的运行实例抢走了，就放弃这张单，去领下一张。

没有单可领时，按顺序找备用的：

1. 从模拟的工单系统拉取新单，加到队列表里。
2. 翻以前被跳过的旧单。先在另一个入口运行一遍，能复现问题才领。

**2. 结论必须有依据**

AI 说出原因时，要按固定格式交出一份报告：原因是什么，依据有哪些。每条依据要写明来自日志还是代码、位置、原话。

程序会拿这句原话，回到日志或代码里去找。找不到就打回，让 AI 重新查，最多 3 次。日志依据和代码依据各至少要有一条。

**3. 改动要小**

- 只能改示例程序的业务代码（`src/` 目录），不能改校验程序（`test/Main.java`）。否则 AI 可以直接改掉“期望值”来通过检查。
- 最多改 2 个文件、30 行，超过就撤销修改，让 AI 重改。
- 修改只会提交到 `fix/单号` 分支，不推送。
- 验证不通过时，会再修改一轮，最多 2 轮。

**4. 人说了算**

走到第 6 步，流程停下，单子停在“待人工确认”。

- 人确认修好：单子变成“已修复”。
- 人打回：单子变成“已打回”，阶段退回“找原因”。

AI 自己无法推进单子的状态。

## 模拟场景

示例程序是一个下单金额计算的小程序，页面端和接口端各有一个入口。

**业务规则**：订单总金额达到优惠券的使用门槛时，按券面值减免一次。例如商品 60 元买 2 件，订单金额 120 元，用一张满 100 减 20 的券，实付应该是 100 元。

**bug**：优惠金额被乘以了商品数量。同样的例子，程序算出的实付是 80 元。

运行时会输出这样的日志：

```
INFO  [web] 订单总金额：60 × 2 = 120
INFO  [web] 优惠券校验：订单金额 120 达到门槛 100，优惠券可用
INFO  [web] 优惠金额：40
INFO  [web] 实付金额：120 - 40 = 80
ERROR [web] 校验失败：期望实付 100，实际实付 80
```

日志里能看出优惠金额不对，但没有写出错在哪一行，AI 需要结合代码去找。

### 初始数据

后端每次启动时，模拟数据会恢复成下面的状态：

| 单号 | 位置 | 状态 | 说明 |
|---|---|---|---|
| BUG-001 | 队列表 | 待处理 | 提取码已过期，会触发“重新操作拿新日志” |
| BUG-002 | 队列表 | 待处理 | 提取码有效 |
| BUG-003 | 工单系统 | 待处理 | 队列表没有单子时才会被拉取 |
| BUG-004 | 工单系统 | 待处理 | 同上 |
| BUG-005 | 队列表 | 已跳过 | 原因是“只在页面端出现” |
| BUG-006 | 队列表 | 已跳过 | 同上 |

六张单子对应同一个 bug，只是输入不同，表现出来的现象不同。

## 怎么运行

1. 启动后端。如果模型调用报错，可以在启动时指定模型：

   ```
   java -jar target/feng-ai-agent-0.0.1-SNAPSHOT.jar --spring.profiles.active=local --spring.ai.dashscope.chat.options.model=qwen-plus
   ```

2. 启动前端，打开 `/autofix` 页面，也可以从首页的“自动排障”卡片进入。

3. 点击“开始运行”。页面会实时显示每一步的进展，并显示当前处理的是哪张单子。

4. 单子走到“待人工确认”后，页面上会出现截图和“确认修好 / 打回”按钮。

5. 想从头演示时，点击“重置数据”。

每点一次“开始运行”，处理一张单子。

### 接口

接口前缀是 `/api/ai/autofix`。

| 方法 | 路径 | 作用 |
|---|---|---|
| GET | `/run` | 运行一次，以 SSE 实时推送进展 |
| GET | `/tickets` | 查看队列表 |
| GET | `/tickets/{ticketId}` | 查看一张单子的详情 |
| GET | `/log/{ticketId}` | 查看这张单子当前的日志 |
| GET | `/screenshot?path=` | 查看截图 |
| POST | `/review` | 人工确认，参数为 `ticketId`、`approved`、`comment` |
| POST | `/reset` | 把模拟数据恢复到初始状态 |

人工确认的请求示例：

```
curl -X POST http://localhost:8123/api/ai/autofix/review \
  -H "Content-Type: application/json" \
  -d '{"ticketId":"BUG-001","approved":true,"comment":"实付 100 元，已修好"}'
```

### 测试

需要用 JDK 21 运行：

```
JAVA_HOME=<JDK 21 路径> mvn test -Dtest='TicketQueueTest,MockLogServiceTest,MockDataInitializerTest,ScenarioRunnerTest,AutoFixFlowTest' -DfailIfNoTests=false
```

共 41 个测试，都不需要调用 AI 模型。其中 `AutoFixFlowTest` 把整个流程走了一遍，覆盖了下面这些情况：

- 多个运行实例同时领单，没有重复。
- 队列表没有单子时，依次从工单系统拉取、翻已跳过的旧单。
- 依据的原话不存在、缺少代码依据、依据指向不存在的文件时被打回。
- 改动超过上限、修改校验程序时被打回。
- 修改通过验证后，单子停在“待人工确认”。
- 没有人确认时不能流转；人打回后状态变为“已打回”。

数据初始化的测试每次都会把六张单子的程序各编译运行一遍，大约需要 80 秒。

## 新增的文件

```
src/main/java/com/feng/fengaiagent/autofix/      后端代码
  AutofixPaths.java                             数据目录约定
  agent/BugFixAgent.java                        按七步驱动流程，调用模型
  config/AutoFixConfig.java                     组件装配
  config/AutoFixDataBootstrap.java              启动时初始化模拟数据
  controller/AutoFixController.java             接口
  mock/MockDataInitializer.java                 初始数据
  mock/MockLogService.java                      日志平台接口（port/LogPlatform）的模拟实现，提取码会过期
  mock/MockTicketSystem.java                    工单系统接口（port/TicketSystem）的模拟实现
  mock/RunIds.java                              运行编号生成
  model/Evidence.java                           依据
  model/FixStage.java                           七个阶段
  model/FixTicket.java                          单子
  model/HistoryEvent.java                       操作记录
  model/LogDownloadResult.java                  下载日志的结果
  model/LogEntry.java                           一次日志签发的记录
  model/TicketStatus.java                       单子状态
  port/LogPlatform.java                         日志平台接口：签发提取码、下载日志、查询最近的日志
  port/TicketSystem.java                        工单系统接口：拉取新单子
  scenario/ScenarioRunResult.java               运行结果
  scenario/ScenarioRunner.java                 编译并运行示例程序
  scenario/ScreenshotGenerator.java            生成结果截图
  service/CodeFixService.java                  打补丁、改动限制、提交
  service/EvidenceValidator.java               核对依据
  service/LogCollectService.java              下载日志，过期时重新操作（依赖 port/LogPlatform）
  service/TicketClaimService.java             领单、防抢、兜底取单（依赖 port/TicketSystem）
  service/VerifyService.java                   验证、人工确认、流转
  store/TicketQueue.java                        队列表（JSON 文件，带文件锁）

src/main/resources/autofix/scenario/coupon/     示例程序
  README.md                                     业务规则和运行方式
  src/OrderResult.java
  src/OrderService.java                         bug 在这里
  src/ScenarioLogger.java
  test/Main.java                                校验程序，不允许修改

src/test/java/com/feng/fengaiagent/autofix/     测试
  mock/MockDataInitializerTest.java
  mock/MockLogServiceTest.java
  scenario/ScenarioRunnerTest.java
  service/AutoFixFlowTest.java
  store/TicketQueueTest.java

feng-ai-agent-frontend/src/views/AutoFix.vue     前端页面
```

另外改了两个已有的前端文件：`router/index.js` 加了 `/autofix` 路由，`Home.vue` 加了“自动排障”卡片。

### 运行时生成的数据

全部在 `tmp/autofix/` 下，已被 git 忽略：

| 路径 | 内容 |
|---|---|
| `queue.json` | 队列表 |
| `queue.lock` | 队列表的文件锁 |
| `logs/` | 每次运行产生的日志 |
| `screenshots/` | 验证截图 |
| `workspace/单号/` | 每张单子一份独立的代码副本，是独立的 git 仓库 |

## 单子的状态

```
待处理 → 进行中 → 待人工确认 → 已修复
            ↓            ↓
         处理失败       已打回
```

| 状态 | 含义 |
|---|---|
| 待处理 | 在队列中等待被领走 |
| 进行中 | 已被某个运行实例领走 |
| 待人工确认 | 修改和验证已完成，等人看截图 |
| 已修复 | 人确认通过 |
| 处理失败 | 尝试次数超限，无法继续 |
| 已打回 | 人认为没有修好 |
| 已跳过 | 以前因为“只在页面端出现”等原因被搁置 |

## 参数

| 参数 | 值 | 位置 |
|---|---|---|
| 根因分析最多尝试次数 | 3 | `BugFixAgent.MAX_ROOT_CAUSE_ATTEMPTS` |
| 每轮最多打补丁次数 | 3 | `BugFixAgent.MAX_PATCH_ATTEMPTS` |
| 验证不通过时最多修改几轮 | 2 | `BugFixAgent.MAX_FIX_ROUNDS` |
| 最多修改的文件数 | 2 | `CodeFixService.MAX_FILES` |
| 最多修改的行数 | 30 | `CodeFixService.MAX_LINES` |
| 日志提取码有效期 | 30 分钟 | `MockLogService.DEFAULT_TTL` |

## 目前的限制

- 示例程序只有三个小文件，AI 是读完整个日志和源码后直接交卷的，没有调用工具去翻文件。
- 被人打回的单子不会自动重新处理，目前需要点击“重置数据”后重新演示。
- 截图是程序根据运行结果画出来的，不是真机截图。
- 模型的返回结果是 JSON 文本，由程序解析，没有使用 Spring AI 1.0.0-M6 的结构化输出，因为该版本的这个功能会报错。

## 相关术语

| 文中的说法 | 常见的叫法 |
|---|---|
| 防止重复领单 | 任务认领、乐观锁 |
| 没有单时按顺序找备用的 | 兜底策略、降级 |
| 提取码过期后重新操作 | 问题复现 |
| 找到真正的原因 | 根因分析 |
| 结论附有可核对的原话 | 证据链、防止模型编造 |
| 限制改动范围 | 最小变更 |
| 把出问题的操作重新走一遍 | 回归验证 |
| 流程暂停，由人决定 | 人机协同、审批关卡 |
| 按固定顺序执行的多个步骤 | 智能体工作流 |
