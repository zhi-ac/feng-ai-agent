# 代码架构重构技术方案

> 把三个业务模块（AI 超级智能体、自动排障、技术动向）的代码按业务归包，并让智能体内核不再依赖 Web 层。所有对外接口、请求参数和流式事件保持不变，前端不用改。

- 日期：2026-12-13
- 状态：已实施。2026-12-13 在分支 `refactor/package-by-feature` 上按第 9 节的 8 个步骤完成，每一步单独提交；编译、离线测试和应用上下文启动检查都通过。页面上的手测还没有做（见第 13 节）
- 依据：对 `src/main/java` 全部包的 import 关系、各 Controller、配置文件和前端接口调用的阅读，以及三份设计文档

---

## 1. 结论

| 事项 | 结论 |
|---|---|
| 做法 | 按业务归包，加上依赖倒置。不拆 Maven 多模块 |
| 改动规模 | 移动约 38 个文件（含测试，只改包名和 import），新增 8 个类和 1 个测试类，修改约 20 个类的内部代码 |
| 对外影响 | 接口路径、参数、流式事件名和字段都不变。只有一处表现会变好，见第 7 节 |
| 风险 | 主要是包移动时漏改引用。每一步都单独提交并验证，出问题可以只回退一步 |
| 需要你做的 | 每个步骤完成后重启后端，在页面上做一次手测（第 9 节列了测法和预期） |

---

## 2. 已确认的决定

2026-12-13 用户决定“按建议来”，具体如下。

| # | 事项 | 决定 | 理由 |
|---|---|---|---|
| 1 | 是否拆 Maven 多模块 | 不拆 | 单人学习项目，约 90 个类。拆分后构建、测试、部署全部重做，收益低 |
| 2 | `demo/` 下的调用示例 | 不动。它已经是独立的包，没有页面用到，不需要移动 | 移动或删除没有收益 |
| 3 | `FileBasedChatMemory`、`ReReadingAdvisor` | 保留，原地不动 | 两个类目前只在注释里被引用，不影响运行。是否删除以后再定 |
| 4 | `Dockerfile` 的启动配置 | 这次不改 | 改用生产配置需要先补全 `application-prod.yml`（目前是空文件），本地密钥文件不动 |
| 5 | autofix 是否引入接口层 | 做，放在最后 | 引入后模拟的日志服务和工单系统可以替换，符合“端口与适配器” |

以下三项按默认处理，用户没有提出异议：

- 恋爱大师和反思生成器保留，归入 `loveapp` 包。前端 `/love` 和 `/reflection` 页面仍在使用。
- 恋爱大师有 3 个接口前端没有调用（`chat/sync`、`chat/server_sent_event`、`chat/sse_emitter`），按“不删功能”保留。
- 所有接口路径、参数、流式事件名和字段不变，前端不改。

---

## 3. 现状问题

| # | 问题 | 证据（文件：行号） | 严重度 |
|---|---|---|---|
| 1 | 智能体内核直接创建和操作 `SseEmitter` | `agent/BaseAgent.java:17`、`:136-139`、`:149-222` | 高 |
| 2 | 旧代码按技术分层分包，新模块按业务分包，两种风格并存 | 顶层的 `agent/`、`tools/`、`rag/`、`app/` 对照 `autofix/`、`techtrend/` | 高 |
| 3 | 新增一个工具要改两处，归一化靠解析另一个类写出的英文字符串 | `tools/ToolRegistration.java:20-26`、`agent/ToolResultFormatter.java:40-48` | 中 |
| 4 | 工具在配置类里手动 `new`，绕开了 Spring 的注入 | `tools/ToolRegistration.java:20-26` | 中 |
| 5 | `DigestService` 同时标了 `@Service`，又在配置类里用 `@Bean` 创建 | `techtrend/service/DigestService.java:27`、`techtrend/config/TechTrendConfig.java:44-47` | 中 |
| 6 | autofix 的业务代码直接依赖 mock 包，没有接口 | `autofix/service/TicketClaimService.java:6-7`、`LogCollectService.java:6-7`、`autofix/controller/AutoFixController.java:47-51` | 中 |
| 7 | 临时目录写死在静态常量里，数据目录却可以配置 | `constant/FileConstant.java:11`、`application.yml` 的 `app.data-dir` | 中 |
| 8 | 接口文档只扫描 `controller` 包，另外两个模块的接口不在文档里 | `application.yml:49` | 低 |
| 9 | `AiController` 混装三个功能；流式事件名取自 Java 类名 | `controller/AiController.java:24`、`:48-140`、`:119` | 低 |

补充说明：

- 按包之间的 import 关系检查，没有发现包级别的循环依赖，三个业务模块之间也互不依赖。
- 第 5 条的判断是推测：按 Spring 的装配规则，同名时配置类里的 `@Bean` 会覆盖扫描到的 `@Service`，所以 `@Service` 实际不起作用。去掉它不会改变运行结果，实施时以“应用能正常启动”来确认。
- 表中除了第 5 条，其余都是读代码直接看到的事实。本方案没有运行编译和测试。

---

## 4. 目标结构

```
com.feng.fengaiagent
├── FengAiAgentApplication.java        不动
├── shared/                           新增：跨模块共用的东西
│   └── AppPaths.java                 新增：临时目录和数据目录，替代 constant/FileConstant
├── advisor/                          不动，作为共享包（MyLoggerAdvisor 被 4 处使用）
├── config/                           不动（CorsConfig）
├── controller/                       只剩 HealthController，不动
├── manus/                            AI 超级智能体
│   ├── ManusConfig.java              由 tools/ToolRegistration 改造
│   ├── agent/                        内核：BaseAgent、ReActAgent、ToolCallAgent、FengManus
│   │                                 及 context/、event/、model/ 三个子包
│   ├── tool/                         7 个工具、ToolResultFormatter、新接口 ToolResultPresenter
│   └── web/                          ManusController（新）、ManusFileController
├── loveapp/                          AI 恋爱大师、反思生成器
│   ├── LoveApp.java、ReflectionApp.java
│   ├── rag/                          原 rag/，子包 uitls 改名为 utils
│   └── web/                          LoveAppController（新）、ReflectionController（新）
├── autofix/                          结构不变，新增 port/ 和 store/
│   ├── port/                         新增：TicketSystem、LogPlatform 两个接口
│   ├── store/                        新增：TicketQueue 从 mock/ 移到这里
│   └── 其余子包不动
├── techtrend/                        结构不变
├── chatmemory/                       不动（FileBasedChatMemory，已停用）
└── demo/                             不动
```

分包规则只有两条，以后新增代码按这两条判断放哪里：

1. 属于某个业务功能的代码，放进该功能的包（`manus`、`loveapp`、`autofix`、`techtrend`）。
2. 两个以上模块都要用的代码，放进顶层的共享包（`advisor`、`shared`、`config`）。

---

## 5. 关键设计

### 5.1 内核不再依赖 Web 层

**现状**：`BaseAgent` 有两个 `runStream` 方法，内部创建 `SseEmitter`，直接向它发送消息，并登记超时和完成回调。内核因此必须引入 Spring Web 的类。

**改法**：内核只保留两种运行方式，都不认识 `SseEmitter`。

| 方法 | 作用 | 和现状的关系 |
|---|---|---|
| `run(String)` | 同步运行，返回整段文字结果 | 不变 |
| `runAsync(String)` | 异步运行，过程中通过事件监听器报告进展，结束时报告完成或出错 | 替代原来的两个 `runStream` 方法 |

`runAsync` 返回一个 `CompletableFuture`，任务结束时它才结束。控制器在这个任务结束时关闭流式连接。

`SseEmitter` 的创建、发送、超时处理全部移到 `ManusController`。控制器把内核发出的事件转成带名字的流式事件，事件名在控制器里明确写出来（见 5.5）。

**顺带消除重复**：现在 `run` 和 `runStream` 各写了一遍同样的执行循环。改后抽出一个私有的循环方法，两个运行方式共用。

**行为差异**：只有一处，见第 7 节。

### 5.2 工具自带结果说明

**现状**：工具返回给模型的是一段英文，例如 `File written successfully to: 路径`。`ToolResultFormatter` 再按工具名分支，靠匹配这段英文的前缀判断是否成功、文件保存在哪里。写出这段英文的地方和解析它的地方不在同一个类里，任何一边改了一个字，成功就会被显示成失败。

**改法**：

1. 新增接口 `ToolResultPresenter`，只有一个方法：`present(参数, 原始返回)`，返回这条结果给用户看的说明。
2. 每个工具类实现这个接口，把“判断自己的返回是否成功、生成中文说明”的代码从 `ToolResultFormatter` 搬进对应的工具类。
3. `ToolResultFormatter` 改为按工具名分发：收到一条结果，找到对应的工具，调用它的 `present`。它只保留两种工具都用得上的处理（把 JSON 字符串还原成原始文字、过长的内容截断、工具出错时的兜底）。
4. 工具改为在 `ManusConfig` 里用 `@Bean` 创建，需要的内容通过构造方法传入（搜索接口的密钥、临时目录）。

**需要说明的一点**：解析英文前缀这件事仍然存在，但写和解析现在在同一个类里，改一边时能立刻看到另一边。

**新增一个工具要改几处**：写一个工具类，在 `ManusConfig` 加一个 `@Bean` 方法。工具名由 Spring AI 从方法的 `@Tool` 注解里读出来，不需要在别处再写一遍。

**对模型的影响**：工具返回给模型的文字完全不变，模型看到的内容和现在一样。

### 5.3 目录统一

**现状**：`FileConstant.FILE_SAVE_DIR` 是一个静态常量，写死为“项目目录/tmp”。技术动向的数据目录却可以通过 `app.data-dir` 配置。两套做法并存。

**改法**：新增 `AppPaths`，提供两个目录，都可以配置，不配置时的默认值和现在完全一样。

| 目录 | 配置项 | 默认值 | 放什么 |
|---|---|---|---|
| 临时目录 | `app.tmp-dir` | `${user.dir}/tmp` | 可以丢弃、能重新生成的文件（PDF、下载、截图、简报、示例代码） |
| 数据目录 | `app.data-dir` | `${user.dir}/data` | 丢了无法恢复的用户设置（关注的主题） |

`FileConstant` 在所有引用都改完后删除。工具里拼接路径的方式保持不变，返回给模型的路径文字和现在一致。

### 5.4 装配方式

**现状**：三种方式并存。有的类用 `@Component` 让 Spring 扫描，有的在模块的配置类里用 `@Bean` 创建，工具则是在配置类里手动 `new`。

**改法**：定一条规则，同一模块内只用一种。

| 情况 | 方式 | 涉及的类 |
|---|---|---|
| 普通的服务类 | 模块配置类里用 `@Bean` 创建，需要的依赖通过方法参数传入 | `manus` 的工具和格式化器、`autofix` 和 `techtrend` 现有的类 |
| 没有状态、创建方式本来就简单的应用类 | 保持 `@Component` 加构造方法注入，不改 | `LoveApp`、`ReflectionApp`、`CandidateCollector` |
| 每次请求都需要一个新实例的类 | `@Component` 加 `@Scope("prototype")`，由控制器按需获取 | `FengManus` |

其他改动：

- 取消工具的手动 `new`（见 5.2）。
- 去掉 `DigestService` 上多余的 `@Service`。

### 5.5 拆分 Controller

`AiController` 里的接口按功能拆到三个新类，拆完后 `AiController` 删除。

| 新类 | 接口（前缀之后的部分） | 请求方式 |
|---|---|---|
| `manus.web.ManusController` | `/api/ai/manus/chat` | GET（流式） |
| `loveapp.web.LoveAppController` | `/api/ai/love_app/chat/sync` | GET |
| | `/api/ai/love_app/chat/sse` | GET（流式） |
| | `/api/ai/love_app/chat/server_sent_event` | GET（流式） |
| | `/api/ai/love_app/chat/sse_emitter` | GET（流式） |
| `loveapp.web.ReflectionController` | `/api/ai/reflection/generate` | POST |

`ManusController` 里用一段固定的对应关系，把内核的四种事件翻译成前端监听的四个事件名：想法对应 `thought`，工具结果对应 `tool`，完成对应 `finish`，出错对应 `fail`。这段对应关系写死在控制器里，以后给内核的类改名不会影响前端。

### 5.6 autofix 引入接口

**现状**：自动排障的业务代码（领单、取日志、验证的三个服务，以及控制器）直接使用 mock 包里的类。模拟的日志服务和工单系统没有接口，想换成真实系统时必须改业务代码。另外，`TicketQueue` 是实际在用的单子存储，放在 mock 包里名不副实。

**改法**：

1. 新增 `port` 包，放两个接口，描述业务代码需要外部系统提供的能力。

   | 接口 | 代表的外部系统 | 方法 |
   |---|---|---|
   | `TicketSystem` | 工单系统 | `pullTickets` |
   | `LogPlatform` | 日志平台 | `issue`、`download`、`latestEntryOf` |

2. `MockTicketSystem` 和 `MockLogService` 分别实现这两个接口。它们的名字和所在包不变，含义变成“这两个接口的模拟实现”。
3. 领单、取日志两个服务和控制器改为依赖接口，不再依赖 mock 包里的类。
4. `TicketQueue` 移到 `store` 包。
5. `MockLogService` 里的内部类 `LogEntry` 移到 `model` 包，成为独立的类，这样接口的方法才能用它作为返回类型。

**保持不变**：

- 七步流程、证据核对、改动上限、人工确认这些业务规则完全不动。
- 控制器的“重置数据”接口仍然直接使用 `MockDataInitializer`。这个接口本身就是为演示准备的，换成真实系统后它也会跟着换掉。

### 5.7 配置

| 配置项 | 改动 |
|---|---|
| `app.tmp-dir` | 新增，默认 `${user.dir}/tmp` |
| `app.data-dir` | 已有，不变 |
| `manus.compressor-model` | 新增，默认 `qwen-turbo`，对应 `FengManus.java:54` 里写死的压缩模型名 |
| `springdoc.group-configs[].packages-to-scan` | 从 `com.feng.fengaiagent.controller` 改为 `com.feng.fengaiagent` |

---

## 6. 接口保持不变的保证

前端实际调用的接口如下，重构后路径、参数、返回内容都不变。

| 页面 | 接口 |
|---|---|
| 超级智能体 `/manus` | `GET /api/ai/manus/chat`（流式，事件 `thought`、`tool`、`finish`、`fail`）、`GET /api/ai/manus/files/download` |
| 恋爱大师 `/love` | `GET /api/ai/love_app/chat/sse`（流式） |
| 反思 `/reflection` | `POST /api/ai/reflection/generate` |
| 自动排障 `/autofix` | `/api/ai/autofix` 下的 `run`、`tickets`、`tickets/{id}`、`log/{id}`、`screenshot`、`review`、`reset` |
| 技术动向 `/tech-trend` | `/api/ai/tech-trend` 下的 `today`、`today/regenerate`、`topics`（GET 和 PUT） |

流式事件的字段（想法的 `text`，工具结果的中文名称、是否成功、一句说明、详情、文件，完成事件的结论、原因、步数，出错事件的 `message`）都不变。

---

## 7. 与现状不同的地方

只有下面两处，其余行为不变。

| # | 场景 | 现在 | 重构后 |
|---|---|---|---|
| 1 | 请求参数不合法（空消息），或者执行循环之外出错 | 内核发送一条没有名字的流式消息。前端只监听带名字的事件，收不到这条消息，页面显示“连接中断，任务没有完成” | 内核发出 `fail` 事件，页面显示真实的出错原因 |
| 2 | 工具类的单元测试 | 测试会把文件写进项目真实的 `tmp/` 目录 | 测试使用临时目录，不再碰项目的 `tmp/` |

第 1 处是修正，不是接口变化。前端不用改。

---

## 8. 与上一轮评审的不同之处

写这份方案时又读了工具类、事件定义和前端接收流式事件的代码，下面四处与上一轮的说法不同。

| # | 上一轮的说法 | 现在的说法 | 原因 |
|---|---|---|---|
| 1 | `demo/` 的示例“移到单独的演示包” | 不动 | 它已经在独立的 `demo/` 包里 |
| 2 | 归一化“不再解析英文前缀” | 仍然解析，但写和解析放到同一个类里 | 工具返回给模型的文字不能变，否则会影响模型的判断，所以前缀还在，只能把两处代码合到一处 |
| 3 | “模型配置移到配置文件” | 只把压缩模型名改成配置项 | 超级智能体的内核里有一个阿里云专用的选项（`ToolCallAgent.java:50-52`），它负责让模型能调用工具，去掉它需要换一套调用方式，风险大，这次不动。技术动向的模型名是设计文档里明确记录的决定，也不动 |
| 4 | 没有提到 | 新增一个内核的离线测试 | 执行循环会改动，需要一个不调用真实模型也能跑的测试来确认 |

---

## 9. 分步实施计划

每一步单独提交。每一步的验证都分两部分：我做的编译和离线测试，以及你重启后端后在页面上做的手测。任何一步的手测不通过，只回退这一步。

离线测试的运行方式（需要 JDK 21）：

```
JAVA_HOME=F:/install/java/JDK-21 mvn -o test -Dtest='测试类名,用逗号分隔' -DfailIfNoTests=false
```

如果因为本地仓库缺少测试插件而失败，去掉 `-o` 重试。

| 步骤 | 内容 | 验证 | 手测 |
|---|---|---|---|
| 1 | 新建分支 `refactor/package-by-feature` | 编译通过 | 无 |
| 2 | 超级智能体归包，只移动位置，不改代码逻辑：`agent/` 下的 10 个类移到 `manus/agent/`，`tools/` 下的 8 个类移到 `manus/tool/`（其中 `ToolRegistration` 在第 5 步改造成 `ManusConfig`），`ManusFileController` 移到 `manus/web/`。新建 `ManusController`，把超级智能体的接口从 `AiController` 移过去。接口文档扫描范围改为整个项目。测试同步移动 | 编译；`ToolResultFormatterTest`、`ManusFileControllerTest` | 在 `/manus` 页面发一个“生成 PDF”的任务：先出现工具卡片，最后出现结论卡片，点下载能拿到文件 |
| 3 | 恋爱大师归包，只移动位置：`app/` 下的 2 个类移到 `loveapp/`，`rag/` 移到 `loveapp/rag/`，子包 `uitls` 改名为 `utils`。新建 `LoveAppController` 和 `ReflectionController`，接口从 `AiController` 移过去，然后删除 `AiController`。测试同步移动 | 编译 | 在 `/love` 页面发一条消息并收到回复；在 `/reflection` 页面生成一次反思 |
| 4 | 内核去掉对 Web 层的依赖（5.1）。`ManusController` 明确写定事件名（5.5）。新增离线测试，覆盖正常结束和出错两条路径 | 编译；`ToolResultFormatterTest`、`ManusFileControllerTest`、新增的内核测试；检查 `manus/agent/` 下没有对 Spring Web 的引用 | 在 `/manus` 页面发三类任务：需要工具的、直接文字回答的、让它抓取网页的。分别应出现工具卡片加结论、只有结论卡片、抓取的工具卡片 |
| 5 | 工具自带结果说明（5.2）。工具改为在 `ManusConfig` 里创建 | 编译；`ToolResultFormatterTest`（原有断言不变，只改创建方式）和 `manus/tool/` 下的测试 | 在 `/manus` 页面分别让它写入文件、搜索关键词、执行命令。工具卡片上成功和失败的标记应显示正确 |
| 6 | 目录统一（5.3）。新增 `AppPaths`，新增配置项 `app.tmp-dir` 和 `manus.compressor-model`，删除 `FileConstant`。去掉 `DigestService` 上多余的 `@Service` | 编译；`ToolResultFormatterTest`、`ManusFileControllerTest`、技术动向的离线测试 | 在 `/manus` 页面生成一个 PDF 并下载；在 `/tech-trend` 页面点“重新生成”；打开接口文档页面，确认三个模块的接口都在 |
| 7 | autofix 引入接口（5.6） | 编译；autofix 的五个测试类（文档记录共 41 个用例，约 80 秒） | 在 `/autofix` 页面点“开始运行”，单子应走到“待人工确认”，然后点“确认修好” |
| 8 | 同步三份设计文档里的文件路径表，补充本次重构的记录 | 文档内不再有旧路径 | 无 |

第 6 步的手测里，接口文档的地址是 `http://localhost:8123/api/swagger-ui.html`（推测，以实际能打开的地址为准）。

---

## 10. 风险和应对

| 风险 | 应对 |
|---|---|
| 移动文件时漏改引用，导致编译失败 | 每一步移动后先编译。编译错误会直接指出漏改的位置 |
| 包移动后，按名字注入的依赖找不到 | 检查过按名字注入的两处：`LoveApp` 里的 `allTools`（`LoveApp.java:165`）和 `loveAppVectorStore`、`loveAppRagCloudAdvisor`（`:119`、`:122`）。它们对应的创建方法名都保持不变 |
| 第 5 步依赖的 Spring AI 方法在 1.0.0-M6 这个版本里可能不存在 | 编译时确认。如果不存在，改为在接口里增加一个返回工具名的方法，效果相同 |
| 内核的执行循环改动后，流式事件的顺序或内容变化 | 新增的离线测试检查事件的顺序；你在页面上手测四种事件 |
| autofix 的测试需要编译并运行示例程序，耗时较长 | 放在最后一步单独验证 |
| 离线测试不能证明真实模型链路正常 | 每一步都安排了页面手测。`YuManusTest` 会调用真实模型，需要时可以单独运行它 |

---

## 11. 这次不做

- 不拆 Maven 多模块。
- 不改前端。
- 不改任何接口的路径、参数、返回结构和流式事件名。
- 不改 `test/Main.java`，不动 `application-local.yml`。
- 不升级 Spring AI 版本，不更换模型，不更换模型厂商。
- 不改业务规则：七步流程、证据核对、改动上限、人工确认、单源降级、简报校验。
- 不改 `Dockerfile`。
- 不删除 `FileBasedChatMemory`、`ReReadingAdvisor` 和 `demo/`。
- 不引入新的框架或依赖，包括检查包依赖关系的工具（例如 ArchUnit）。内核不再依赖 Web 这一点，用搜索 import 来确认。
- 不处理行为上的已知问题，只记录：`FengManus.java:54` 使用的 qwen-turbo，按 `docs/tech-trend/design.md` §11.2 的记录，在当前账号被限流。压缩摘要的调用可能一直失败，这一点没有实测。第 6 步把它改成配置项后，可以不改代码就换成别的模型。

---

## 12. 相关术语

| 文中的说法 | 常见的叫法 | 解释 |
|---|---|---|
| 按业务分包 | Package by Feature | 按功能划分包，每个包包含这个功能需要的所有代码 |
| 依赖倒置 | Dependency Inversion | 核心代码不依赖外围细节，改为外围细节依赖核心 |
| 六边形架构 | Hexagonal Architecture | 把业务逻辑放在中间，界面、数据库、外部系统都放在外围，通过接口连接 |
| 端口 | Port | 业务逻辑对外提出的要求，用接口表示 |
| 适配器 | Adapter | 满足端口要求的具体实现，例如模拟的日志服务 |
| 开闭原则 | Open-Closed Principle | 新增功能时，增加新代码即可，不修改已有代码 |
| 原型作用域 | Prototype Scope | Spring 每次索取都新建一个对象，而不是共用一个 |
| 事件监听器 | Event Listener | 事情发生时被通知的对象 |

---

## 13. 实施记录（2026-12-13）

分支 `refactor/package-by-feature`，每个步骤一次提交，可以单独回退：

| 提交 | 对应步骤 |
|---|---|
| `docs: 新增代码架构重构技术方案` | 方案文档 |
| `refactor(manus): 超级智能体按业务归包到 manus，新增 ManusController` | 第 2 步 |
| `refactor(loveapp): 恋爱大师与反思生成器按业务归包到 loveapp，拆分 Controller` | 第 3 步 |
| `refactor(manus): 智能体内核不再依赖 Web 层` | 第 4 步 |
| `refactor(manus): 工具自带结果说明，工具改为在配置类里创建` | 第 5 步 |
| `refactor: 统一应用目录，新增 shared/AppPaths` | 第 6 步 |
| `refactor(autofix): 引入接口层，业务代码不再直接依赖模拟系统` | 第 7 步 |
| 文档同步 | 第 8 步 |

第 1 步只是新建分支，没有单独提交。

### 13.1 验证结果

| 检查 | 结果 |
|---|---|
| 编译 | 通过 |
| 超级智能体的离线测试（`BaseAgentRunTest` 8 个、`ToolResultFormatterTest` 9 个、`ManusFileControllerTest` 3 个、`ManusControllerTest` 1 个、工具类测试 4 个） | 25 个全部通过 |
| 技术动向的离线测试（本次运行了 `DigestServiceTest`、`DigestValidatorTest`、`TopicStoreTest`、`CandidateCollectorTest`、`InfoQSourceTest`、`OpenAiSourceTest` 六个类） | 54 个全部通过 |
| 自动排障的五个测试类 | 41 个全部通过 |
| 应用上下文能否启动（`FengAiAgentApplicationTests`） | 通过。第 6 步和第 7 步各跑了一次，因为这两步改了 Spring 的装配方式 |
| `manus/agent/` 下是否还有对 Spring Web 的引用 | 没有 |
| 页面手测（第 9 节每一步的手测项） | 还没有做，需要重启后端后在页面上验证 |

### 13.2 和方案不一样的地方

| # | 方案里的说法 | 实际做法 | 原因 |
|---|---|---|---|
| 1 | `ToolResultPresenter` 只有一个方法 `present(参数, 原始返回)` | 方法有三个参数，多一个工具方法名 | `FileOperationTool` 一个类里有读取和写入两个工具方法，判断方式不同，需要知道是哪一个 |
| 2 | 内核只有 `run` 和 `runAsync` 两种运行方式 | 多加了一个 `stop()` 方法，请求停止运行 | 原来的实现在连接超时或断开时会把智能体的状态改掉，让它停下。内核不认识连接后，需要由控制器调用 `stop()` 来保留这个行为，否则用户关掉页面后智能体还会继续调用模型 |
| 3 | `run(String)` 不变 | 行为不变，但参数不合法时抛出的异常文字从英文改成了中文，异常类型改为 `IllegalArgumentException` | 出错文字要原样通过 `fail` 事件显示在页面上。没有代码依赖原来的英文文字 |
| 4 | 工具类的单元测试改用临时目录 | 同时去掉了 `FileOperationToolTest`、`PDFGenerationToolTest` 上的 `@SpringBootTest` | 这两个测试不使用任何 Spring 管理的对象，启动整个应用没有意义。`FileOperationToolTest` 改成写入后再读回并比较内容，`PDFGenerationToolTest` 改为断言生成成功 |
| 5 | 第 5 步的 Spring AI 方法需要编译时确认 | `ToolCallbacks.from(工具对象)` 和 `getToolDefinition().name()` 在当前版本都存在 | 不需要在接口里增加返回工具名的方法 |
| 6 | 没有提到 `mock/RunIds` | 保留在 mock 包 | 它是生成运行编号的工具类，不是外部系统的模拟，这次没有移动 |

### 13.3 重启后端之前要做的事

移动和删除类之后，`target/classes` 里还留着旧包的 class 文件。旧类和新类同时存在时，Spring 会因为两个同名的 Bean 启动失败。实施过程中已经执行过 `mvn clean`；如果之后在开发工具里启动失败并提示 Bean 重名，先执行一次重新构建（Build → Rebuild Project）或 `mvn clean`。
