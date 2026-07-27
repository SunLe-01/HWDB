# HuaweiDB Codex 编码与行为规范

## 1. 目的与适用范围

本规范约束 Codex 及参与 HuaweiDB 的自动化编码代理在参考
[HuaweiDB-Prioritized-Task-Backlog.md](HuaweiDB-Prioritized-Task-Backlog.md) 实现代码时的
行为。目标是保证每次变更都维护以下不可破坏的边界：

- 模型只生成 Query IR 候选，不能直接执行 SQL 或持有数据库凭据。
- 只有 Query Proxy 能连接分析数据库；所有执行 SQL 必须经 AST Policy。
- 权限由 `SubjectContext` 和 PDP 决定，浏览器、Prompt、模型输出或前端角色字段均不是
  可信来源。
- 语义层是指标、维度和 Join 的权威来源；Schema/RAG 只能辅助检索。
- 任何数据、日志、缓存、导出和模型上下文都受相同的授权与脱敏规则约束。

本规范与仓库中的 `AGENTS.md`、用户要求和系统/开发者指令共同适用；发生冲突时按更高
优先级指令执行。

## 2. 实施前的强制流程

1. 阅读任务清单中目标任务、依赖、验收条件、可复用范围和专项 Review 要点。
2. 检查当前工作区、`git status`、已有文档、配置、测试和未提交用户改动；不撤销或覆盖
   无关改动。
3. 对结构性问题优先使用项目配置的 CodeGraph；若索引未初始化，遵守 `AGENTS.md` 的流程，
   不自行假设符号/调用链。
4. 为本次改动明确输入、输出、失败行为、权限边界、迁移影响和可验证的验收命令。
5. 先改契约与测试，再实现领域逻辑；API、数据库迁移和前端消费方必须同步更新。
6. 只在任务边界内修改。发现紧急安全问题时可最小范围修复并说明原因；其他重构单独建项。

开始写代码前，Codex 必须说明将修改的模块、风险控制点和计划执行的测试。复杂任务应将
子项状态持续同步为 `TODO`、`IN_PROGRESS`、`BLOCKED`、`IN_REVIEW` 或 `DONE`。

## 3. 架构与依赖规则

### 3.1 领域边界

| 模块 | 可以依赖 | 禁止依赖 |
| --- | --- | --- |
| `api` / BFF | 契约、编排服务、身份中间件 | ORM 表、数据库驱动、AST 库细节 |
| `identity` | 契约、身份/策略存储端口 | 浏览器传入角色、查询执行器 |
| `semantic` | 契约、语义存储、授权上下文 | 未过滤的 Schema/RAG 结果、数据库直连执行 |
| `queryir` | 契约、语义只读接口、PDP | LLM SDK、SQL 字符串执行 |
| `orchestration` | LLM 端口、检索端口、IR 服务 | MySQL 驱动、绕过 Policy 的 SQL API |
| `sqlpolicy` | CompiledQuery、PolicyDecision、SQL AST | HTTP 请求对象、数据库凭据 |
| `queryproxy` | 已批准查询、数据库端口、审计端口 | 浏览器请求、原始自然语言、模型输出 |
| `result` | QueryResult、PolicyDecision | 未受控数据库游标、前端权限判断 |
| `integration` | 明确端口的 Adapter | 业务授权决策 |

禁止为了“快速实现”跨过模块边界。跨模块调用必须使用版本化 DTO、端口接口或内部服务
接口，不能传递 JPA Entity、`EntityManager`、JDBC Connection、原始
`HttpServletRequest`、可变 `Map` 或 Secret。

### 3.2 依赖方向

- 领域模块依赖 `contracts` 与自身公开 API，不能反向依赖 Controller/Web；Spring Modulith
  和 ArchUnit 测试必须持续验证该边界。
- Adapter 依赖领域端口，领域逻辑不依赖 Spring MVC、Spring Data JPA、Redis、Spring AI、
  Apache Calcite 或特定数据库实现。
- 前端仅依赖公开 OpenAPI/TypeScript 契约，不能复制后端策略和 SQL 规则。
- 新增第三方依赖必须说明用途、许可证、维护状态、安全影响、替代方案和锁定版本。

### 3.3 DB-GPT 参考规则

- 先参考思路和公开接口，再判断是否真的需要复制代码；默认优先独立实现。
- 可参考：模型适配抽象、Schema 摘要/RAG、流式会话、图表结果协议、显式编排。
- 禁止复用：模型 SQL 直连执行、正则 Sanitizer、首词 SQL 黑名单、API Key 代替组织权限。
- 复制 DB-GPT 实质源码时，保留 MIT 版权/许可，记录来源 Commit、文件路径、改动原因、
  风险和回归测试于 `docs/third-party-notices.md`。

## 4. Java、Spring 与数据库编码规范

### 4.1 Java

- 基线使用 Java 21 LTS。公共 API、端口、DTO 和异常契约必须有明确类型；不得以裸
  `Map<String, Object>` 代替领域模型。
- 边界 DTO 优先使用 Java `record`、不可变集合、Jackson 和 Jakarta Bean Validation；JPA
  Entity 只存在于持久化 Adapter，不得跨模块或直接作为 API 响应。
- 领域逻辑使用小型服务、值对象和纯函数，依赖通过构造器注入；禁止字段注入、静态 Service
  Locator、全局 `ApplicationContext` 或在领域对象中读取 Spring 配置。
- 错误使用项目定义的错误码和异常层级；禁止空 `catch`、只打印堆栈后继续、返回模糊
  `null` 掩盖安全失败，谨慎使用 `Optional` 表达真正可缺失的返回值。
- 只为复杂的规则、策略合并或 AST 变换写简短解释性注释；不添加重复代码含义的注释。
- 格式和静态质量以 Maven Wrapper、Spotless、Checkstyle、SpotBugs、ArchUnit 和编译器警告
  为准；不得用宽泛 `@SuppressWarnings`、排除规则或降低插件严格度绕过问题，除非在 PR
  中限定范围、说明原因并经评审批准。
- 包名使用 `com.huaweidb.<module>`；类型使用 PascalCase，方法/字段使用 camelCase，常量
  使用 UPPER_SNAKE_CASE。接口命名表达业务能力，不使用无意义的 `I` 前缀。
- 并发与异步必须显式传播 `RequestContext`、SecurityContext 和 Trace；禁止无界线程池。
  Java 21 虚拟线程只用于适合的阻塞 I/O，不能掩盖连接池、限流或取消设计。

### 4.2 Spring Boot 与 BFF

- `@RestController` 只负责认证后上下文获取、参数校验、调用 Application Service、
  SSE/HTTP 响应和错误映射；业务规则不放在 Controller、Filter 或配置类。
- 所有受保护接口必须经过 Spring Security Filter Chain，并从已验证 Authentication 构造
  `SubjectContext`；禁止接收
  `user_id`、`role`、`region` 等客户端字段作为授权依据。
- 每个请求必须具有 `request_id`；在响应、结构化日志、审计和下游服务头中一致传递。
- 使用明确的 Java record 请求/响应 DTO、状态码、Spring `ProblemDetail` 和 OpenAPI 描述；
  禁止返回内部堆栈、连接串、原始 SQL、完整模型 Prompt 或未脱敏异常。
- SSE 使用 Spring MVC `SseEmitter` 或经批准的等价实现；事件必须定义类型、序号和终止
  状态，断开、取消、重试和重复请求不得导致重复查询。
- 配置使用 `@ConfigurationProperties` + Bean Validation；禁止在业务类散用 `@Value`。

### 4.3 数据库、迁移与缓存

- PostgreSQL 仅用于 HuaweiDB 元数据、策略、会话和审计；MySQL 分析库只能经 Query Proxy
  使用只读账号访问。
- 所有结构变更使用 Flyway 迁移；迁移必须考虑升级、补偿/回滚、数据量、锁表影响和索引，
  Hibernate DDL 模式必须为 `validate` 或关闭，不能自动更新 Schema。
- 使用参数绑定；标识符只能由语义层/白名单确定。不得用字符串拼接拼装用户值或模型值。
- Spring Data JPA 只用于 PostgreSQL 元数据 Adapter；Query Proxy 使用受控 JDBC/HikariCP。
  不在方法内创建连接池，不跨请求复用事务，不把 JPA Entity 传给其他模块。
- 缓存键必须包含主体或其授权范围、数据域、语义版本、策略版本、IR 哈希和脱敏模式；
  权限或策略变更时必须失效。
- 种子数据、测试夹具和 SQL 示例使用脱敏/合成数据；不得提交真实用户、真实客户信息或
  真实密码。

## 5. Query IR、模型和 SQL 的不可破坏规则

### 5.1 Query IR

- LLM 输出、HTTP 输入和持久化 IR 都必须经 `QueryIR vN` JSON Schema、Jackson 严格反序列化
  和 Bean Validation；禁止使用自由 JSON、`JsonNode` 或裸 `Map` 直接驱动编译器。
- 校验顺序固定为：结构 -> 语义 -> 类型/枚举 -> 时间 -> Join -> 权限 -> 限制 -> 规范化。
- 出现歧义、未授权资产、未知字段或超出范围时返回澄清/拒绝；不得猜测默认指标、时间或
  数据域。
- Query IR 变更采用显式版本，旧版本读取和迁移策略必须记录；不得静默改变历史结果含义。

### 5.2 模型调用

- 模型 Adapter 只获得授权后的最小问题上下文和语义资产；禁止传入全量 Schema、未授权
  表列、数据库密码、JWT、会话 Cookie 或未脱敏结果。
- Spring AI 只能存在于 `integration/model` Adapter 内，领域模块通过自有 `ModelGateway`
  端口调用，禁止让 `ChatModel`、Prompt SDK 类型穿透领域边界。
- 强制结构化 JSON Schema 输出；解析失败、超时、限流和 Provider 错误必须 fail-closed，
  不得回退到自由 SQL 或非受控工具调用。
- 模型 URL、模型名、Key、超时、重试、并发和温度只能来自受控配置；调用日志记录摘要、
  哈希、模型/Prompt 版本和用量，不记录机密明文。
- Prompt 是质量控制，不是安全控制。任何 Prompt 指令都不能替代 PDP、IR 校验、AST Policy
  或 Proxy。

### 5.3 SQL 编译、AST Policy 与 Query Proxy

- 编译器只接受已验证 IR，且只从语义层白名单选择表、列、函数、Join 和表达式；模型/用户
  提供的 SQL 和标识符永不进入编译器。
- AST Policy 必须解析编译 SQL，检查对象和语义，再以 AST 方式注入行/列规则、时间范围和
  `LIMIT`，然后使用 Apache Calcite 重新解析最终 SQL。正则、字符串包含判断和首词检查
  不可作为安全边界。
- 只允许单条 `SELECT` 或明确批准的 CTE `SELECT`；DML、DDL、事务、权限命令、存储过程、
  外部文件操作、危险函数和未声明方言必须默认拒绝。
- Query Proxy 是唯一拥有 MySQL 连接配置和网络访问权限的模块。它只接受服务间认证的
  已批准查询，且必须重验 IR/AST/策略关联信息。
- 每次执行都要求超时、最大行数、取消、限流、审计和错误脱敏。无 `request_id`、IR 哈希、
  AST 哈希或策略版本的查询一律拒绝。

## 6. 前端编码规范

- 使用 TypeScript 严格模式、生成的 API 类型和显式 loading/error/empty/denied 状态。
- 浏览器不保存数据库凭据、模型 API Key、服务间 Secret 或可执行 SQL；令牌存储和刷新遵循
  BFF 的安全方案，不能为了调试写入 localStorage 的长期明文。
- 只渲染后端经过授权的结果；显示 SQL、导出、分享、审计查看均以服务器授权结果为准。
- 所有 Markdown、富文本、图表标签、错误消息和模型文本视为不可信输入，按框架推荐方式
  转义/净化，禁止危险 HTML 注入。
- 使用稳定的组件尺寸、可访问语义、键盘操作和移动端布局；不把安全/权限说明藏在前端逻辑。
- SSE 重连使用事件 ID 或幂等键，避免断线后重复提交问数并造成重复执行。

## 7. 测试与验证规范

### 7.1 必测层级

| 变更类型 | 至少必须新增/运行的测试 |
| --- | --- |
| 纯领域规则 | JUnit 5 + AssertJ 单元测试，含正常、边界、拒绝路径 |
| 模块边界 | Spring Modulith ApplicationModules + ArchUnit 依赖测试 |
| API/契约 | MockMvc、契约测试、错误码和 ProblemDetail 测试 |
| 数据库迁移 | Flyway + Testcontainers 空库升级、已有数据升级、补偿/兼容验证 |
| 身份/策略 | 权限矩阵、默认拒绝、缓存失效、越权测试 |
| 语义/IR | Golden Query、歧义澄清、版本兼容、授权过滤 |
| SQL/Proxy | Calcite AST 对抗样本、参数化、行列权限、超时/取消/结果限制 |
| 模型 | WireMock/模型桩、Schema 解析、超时/无效 JSON、Prompt 最小化 |
| Web | 组件状态、API Mock、E2E 权限与 SSE 重连 |

### 7.2 执行要求

- 修改安全边界时，先写能复现缺陷或绕过的测试，再实现修复，并将样本纳入长期回归。
- 真实模型评测和网络依赖测试与确定性 CI 分离；CI 不能因外部服务波动而无证据通过。
- Java 测试方法使用描述场景和预期的 camelCase，例如
  `injectsRegionFilterForAliasedTable()`；复杂场景可用 `@DisplayName` 补充业务语义。
- 不允许只断言 HTTP 200、模型返回非空或 UI 快照存在；测试必须断言策略、IR、AST、SQL
  特征、数据可见范围或稳定错误码。
- 测试失败时先定位并修复根因，不得删除测试、放宽断言或标记跳过来获得绿色结果。

## 8. 变更、Review 与 Git 行为规范

### 8.1 修改规则

- 手工修改使用 `apply_patch`；格式化和经过确认的机械性生成可用工具执行。
- 不使用破坏性 Git 命令，不回滚用户或其他任务的改动，不修改无关文件来消除测试问题。
- 提交应小而内聚：一个任务或可独立回滚的子任务一个提交；迁移、代码、测试和文档保持
  同步。禁止为了“顺手清理”进行跨模块大重构。
- 代码改动后重新读取 diff，确认无无关格式化、生成文件、凭据或调试日志；不要假设工具
  成功而省略验证。

### 8.2 PR 描述必须包含

```text
任务：HDB-xxx
范围：修改的模块与不修改的边界
设计：关键契约、权限/数据流、兼容性或迁移说明
安全：新增/维持的控制点，威胁与失败行为
测试：执行命令、通过结果、未运行项目及原因
回滚：回滚代码/迁移/配置的具体方案
Review 请求：领域评审与安全专项评审点
```

### 8.3 高风险改动的附加规则

下列改动必须标注为高风险并进行专项 Review：身份认证、PDP、策略 DSL、JWT、数据库
连接、SQL AST、Query Proxy、模型上下文、数据脱敏、导出、审计、缓存隔离、迁移和网络
边界。专项 Review 必须逐项检查本规范第 5 节的不可破坏规则。

## 9. Codex 行为规范

- 先阅读现有实现和任务依赖，再作最小可验证改动；不凭记忆猜测文件、符号或框架行为。
- 对结构性探索优先使用 CodeGraph；文本/配置搜索使用 `rg`；避免重复、大范围、无目的的
  全仓读取。
- 在每次实质编辑前，用简短中文说明编辑内容及原因；完成后报告文件、验证命令、结果和
  未覆盖风险。
- 遇到需求与安全门槛冲突时，说明冲突并优先维持安全边界；不通过隐藏开关、调低校验或
  允许直连来“临时跑通”。
- 遇到无法从代码或文档确认的产品口径，采用明确澄清状态或记录假设；不得把不确定性写死
  为权限、指标公式或 SQL。
- 保持 UTF-8/ASCII 的现有项目约定；代码标识符、配置键、错误码使用英语，面向内部用户的
  文案和文档使用简体中文。
- 不输出、复述或写入真实凭据。用户提供的 Secret 仅能用于受控环境变量配置，报告中使用
  名称或掩码表示。
- 任何安全测试、迁移、实际数据库操作或外部模型调用失败都必须明确报告；禁止声称未执行
  的验证已经通过。
- 完成任务不等于结束：必须检查验收标准、更新任务状态、更新文档并列出后续被阻塞项。

## 10. 完成定义

一个任务只有同时满足以下条件才能标记 `DONE`：

1. 任务清单中的实现步骤与验收条件有可复核证据。
2. 架构边界、不可破坏安全规则和数据最小化要求未被削弱。
3. 所需代码、迁移、配置示例、契约、测试和文档已同步提交。
4. 自动检查和相关测试通过；无法运行的项目已明确原因、影响和补偿措施。
5. 已完成自检和所需专项 Review，遗留风险被记录并有明确后续任务。
