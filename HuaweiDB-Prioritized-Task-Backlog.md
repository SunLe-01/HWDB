# HuaweiDB 优先级任务清单与评审方案

## 1. 使用方式

本清单是 [HuaweiDB-Project-Implementation-Plan.md](HuaweiDB-Project-Implementation-Plan.md)
的可执行拆分。每次实现只选择一个任务或同一任务内可独立验证的子项；完成后更新任务
状态、测试证据和关联 PR。禁止以完成 UI、模型连通或“能生成 SQL”替代 P0 安全门槛。

### 优先级定义

| 级别 | 含义 | 发布约束 |
| --- | --- | --- |
| P0 | 安全、正确性或工程基线门槛 | 任一未完成时，不得开放自动查询 |
| P1 | MVP 可用性与可运营性 | P0 完成后进入试用所必需 |
| P2 | 规模化、体验优化或未来集成 | 不阻塞受控测试库试点 |

### 全局完成标准

除任务专属验收外，每项任务均需满足：

- 有明确输入、输出、失败行为和权限边界；跨模块数据使用 DTO/契约而非 ORM 实体。
- 有对应的单元测试；改动接口、数据库、权限、SQL 或模型行为时补充集成测试。
- Maven 编译、Spotless/Checkstyle、SpotBugs、ArchUnit、测试、机密扫描和依赖检查通过；
  失败不得被静默忽略。
- 无真实密钥、密码、令牌、个人数据或未脱敏查询结果进入仓库、测试夹具或普通日志。
- 文档、迁移、环境变量示例和 API 契约与实现同步更新。

### 通用 Code Review 流程

1. **作者自检**：逐项核对验收条件，审阅完整 diff，运行对应测试，附测试命令和结果。
2. **领域评审**：检查模块职责、契约兼容性、失败路径、并发/事务、可观测性和数据迁移。
3. **安全评审**：涉及身份、权限、模型输入、SQL、数据源、日志、导出或 Secret 的改动，
   必须检查越权、注入、数据泄露、默认允许和绕过路径。
4. **合并门禁**：CI 通过、迁移可回滚、无 P0 未决问题；高风险任务至少需要一名
   安全/数据平台评审者确认。

## 2. 优先级总览

| 顺序 | ID | 优先级 | 任务 | 依赖 | 状态 |
| --- | --- | --- | --- | --- | --- |
| 1 | HDB-001 | P0 | 仓库、工具链与本地基线 | 无 | DONE |
| 2 | HDB-002 | P0 | 配置、Secret 与环境隔离 | HDB-001 | DONE |
| 3 | HDB-003 | P0 | 本地基础设施与只读数据源 | HDB-001、HDB-002 | DONE |
| 4 | HDB-004 | P0 | 共享契约、错误模型与请求上下文 | HDB-001 | DONE |
| 5 | HDB-010 | P0 | 模拟身份与组织属性 | HDB-002、HDB-003、HDB-004 | TODO |
| 6 | HDB-011 | P0 | RBAC/ABAC 策略决策与数据约束 | HDB-010 | TODO |
| 7 | HDB-020 | P0 | 语义目录与 Join Graph | HDB-003、HDB-004 | TODO |
| 8 | HDB-021 | P1 | Schema 导入与授权 RAG | HDB-011、HDB-020 | TODO |
| 9 | HDB-030 | P0 | Query IR 契约与确定性校验器 | HDB-011、HDB-020 | TODO |
| 10 | HDB-031 | P1 | 模型网关与结构化 IR 生成 | HDB-004、HDB-021、HDB-030 | TODO |
| 11 | HDB-040 | P0 | Query IR 到 SQL 的白名单编译器 | HDB-020、HDB-030 | TODO |
| 12 | HDB-041 | P0 | SQL AST Policy 与权限改写 | HDB-011、HDB-040 | TODO |
| 13 | HDB-042 | P0 | 统一 Query Proxy | HDB-003、HDB-041 | TODO |
| 14 | HDB-050 | P1 | 受控问数编排与 BFF/SSE | HDB-030、HDB-031、HDB-042 | TODO |
| 15 | HDB-051 | P1 | Web 问数、澄清与结果展示 | HDB-004、HDB-050 | TODO |
| 16 | HDB-060 | P1 | 审计、追踪与运营指标 | HDB-004、HDB-010、HDB-042、HDB-050 | TODO |
| 17 | HDB-070 | P0 | Golden Query、策略与安全回归 | HDB-011、HDB-030、HDB-041、HDB-042 | TODO |
| 18 | HDB-071 | P1 | 集成、端到端、压测与故障演练 | HDB-050、HDB-051、HDB-060、HDB-070 | TODO |
| 19 | HDB-080 | P2 | 多引擎、缓存与成本治理 | HDB-042、HDB-060、HDB-071 | TODO |
| 20 | HDB-081 | P2 | 真实 IAM/SSO 适配器 | HDB-010、HDB-011 | TODO |

## 3. P0 基础任务

### HDB-001：仓库、工具链与本地基线

**目标**：把空目录初始化为可重复构建、测试和提交的 HuaweiDB 单仓项目。

**实现步骤**：

1. 初始化 Git，创建 `apps/server`、`apps/web`、`contracts`、`infra`、`tests`、
   `docs` 和 `scripts` 目录；不要复制 DB-GPT 的仓库结构。
2. 以 Java 21 LTS、Maven Wrapper、Spring Boot 4.0.x 和 Spring Modulith 2.0.x 初始化后端，建立根
   `pom.xml` 与 `apps/server` 模块；配置 Spotless、Checkstyle、SpotBugs、ArchUnit、JUnit 5、
   AssertJ、Mockito 和 Spring Boot Test。
   启动前验证 `java -version`/Maven Toolchains 确实使用 JDK 21；不得用 JDK 17 编译后宣称
   Java 21 基线已通过。
3. 初始化 pnpm 工作区、Next.js 和 TypeScript 严格模式；前端技术栈不承担后端权限或 SQL
   安全逻辑。
4. 添加 `.gitignore`、`.editorconfig`、`.env.example`、`README.md`、贡献说明和本清单。
5. 配置 Git pre-commit/pre-push hooks：Spotless/Checkstyle、前端格式化/lint/typecheck、
   机密扫描和基础依赖检查；Hook 脚本只调用 Maven Wrapper 与 pnpm，不依赖额外脚本运行时。
6. 配置 CI：Maven 编译/测试/架构测试、前端检查、契约校验、机密扫描和依赖漏洞扫描；
   先以最小 health endpoint/UI 验证流水线，不接模型和数据库。

**验收与测试**：全新克隆后可安装依赖、启动空 API/Web、运行静态检查和测试；CI 在无
业务代码时即为绿色。

**可参考/复用**：仅参考 DB-GPT 的领域拆分、流式交互和配置思想；Java 工程使用 Spring
Modulith/ArchUnit 建立自己的模块边界，不复制其原仓库包结构或启动行为。后续若复制任何
实质源码，需保留 MIT 许可证。

**Review 要点**：检查目录是否按领域边界而非按数据库表拆分；Maven Wrapper 及校验文件
是否提交；`maven.compiler.release`/Toolchains 是否强制 Java 21；Spring Boot/Modulith 版本
是否统一由 BOM 管理；ArchUnit/Modulith 测试是否真实验证边界；默认配置是否安全；CI 是否
实际执行而非仅定义空 job。

**实施记录（2026-07-27，状态：DONE）**：

- 仓库与目录：已在 `main` 分支初始化 Git，并建立 `apps/server`、`apps/web`、`contracts`、
  `infra`、`tests`、`docs`、`scripts`、`config` 和 `test-fixtures` 边界；未复制 DB-GPT 的
  Python 包结构或启动行为。
- Java 基线：本地验证使用 JDK `21.0.11`、Maven Wrapper `3.9.16`、Spring Boot `4.0.7`
  和 Spring Modulith `2.0.7`。根 `pom.xml` 同时通过 `maven.compiler.release=21` 和 Maven
  Enforcer 的 `[21,22)` 规则阻止错误 JDK；Modulith/ArchUnit 测试验证当前模块边界。
- Web 基线：已建立 pnpm `11.17.0` 工作区和 Next.js `16.2.12`、React `19.2.4`、TypeScript
  严格模式应用；Biome 负责格式化与 lint，浏览器端不包含权限、SQL 校验或数据库连接逻辑。
- 工程门禁：已配置 Spotless、Checkstyle、SpotBugs、JaCoCo 80% 覆盖率门槛、JUnit、
  MockMvc、契约测试、Git hooks、GitHub Actions、Dependabot、机密扫描和依赖漏洞审计。
- 验收证据：`./scripts/verify.ps1`、`./scripts/dependency-audit.ps1` 和
  `./scripts/pre-commit.ps1` 均通过；Sonatype OSS Index 与 `pnpm audit --audit-level high`
  均未发现已知漏洞，忽略目录未进入 Git 跟踪。
- 运行验证：API `http://127.0.0.1:8080/api/v1/status` 返回服务状态 JSON，
  `http://127.0.0.1:8080/healthz` 返回健康状态，Web `http://127.0.0.1:3000` 返回 HTTP 200；
  服务仅绑定本机回环地址，`/actuator/modulith` 未暴露。
- 范围边界：本任务未接入数据库、身份、组织权限、模型、Query IR、SQL 编译或查询执行；
  这些能力继续由 HDB-002 及后续任务实现和验收。

### HDB-002：配置、Secret 与环境隔离

**目标**：使所有运行环境显式、可验证且不泄露机密。

**实现步骤**：

1. 使用 Spring Boot `@ConfigurationProperties` + Jakarta Bean Validation 建立类型安全配置，
   按 `dev`、`test`、`staging` Profile 分环境加载；禁止业务代码直接散读环境变量。
2. 定义 `DATABASE_URL`、`REDIS_URL`、`LLM_BASE_URL`、`LLM_API_KEY`、`LLM_MODEL`、
   JWT 签名密钥、服务间密钥和审计存储配置；`.env.example` 只保留占位符。
3. 启动时校验必填配置、地址协议、超时、生产调试开关和弱密钥；错误信息不得回显机密。
4. 使用 Logback JSON Encoder/MDC 实现结构化日志与脱敏器，覆盖 Authorization、Cookie、
   API Key、数据库 URL、手机号、邮箱和
   已声明的敏感字段。
5. 在测试中用临时环境变量和假 Secret 注入，禁止依赖开发机的真实配置。

**验收与测试**：缺失或弱配置启动失败；任何配置对象、异常和日志的序列化均不出现真实
密钥；测试环境可独立运行。

**可参考/复用**：可借鉴 DB-GPT 的 TOML 配置分层，但 HuaweiDB 只保存 Secret 引用或
环境变量，不在数据源元数据中持久化高权限密码。

**Review 要点**：重点搜索密钥硬编码、日志参数/`toString()`/Jackson 序列化泄露、Actuator
或调试端点默认开放，以及测试绕过配置校验的路径。

**实施记录（2026-07-27，状态：DONE）**：

- 类型安全配置：API 与 Query Proxy 分别使用 `HuaweiDbProperties`、`QueryProxyProperties`，
  通过 Bean Validation、`SecretPolicy` 和 `RuntimeProfileGuard` 校验必填项、协议、超时、
  环境/Profile 一致性、弱密钥和 staging 调试开关。
- Secret 隔离：`.env.server.local`、`.env.query-proxy.local`、`.env.compose.local` 由脚本一次性
  生成且被 Git 忽略；API/Compose 不接收 `QUERY_DATASOURCE_*`，测试只使用独立假 Secret。
- 日志安全：`SecretValue` 的字符串/Jackson 表达固定为 `[REDACTED]`；JSON Encoder 只允许
  安全 MDC 字段，并对认证头、Cookie、API Key、数据库密码、Token、邮箱和手机号脱敏。
- 验收证据：缺失配置、弱 Secret、staging 调试、配置序列化和日志泄露回归测试均通过；
  `scripts/verify.ps1` 的 Secret 扫描覆盖 115 个受控文件，未发现已声明机密或本地配置文件。

### HDB-003：本地基础设施与只读数据源

**目标**：提供一致的开发依赖，并使 MySQL 成为受控的只读数据源。

**实现步骤**：

1. 编写 Docker Compose，启动 PostgreSQL + pgvector、Redis、API 和 Web；为每个服务
   使用独立网络、健康检查、持久卷和最小端口暴露。
2. 配置 Flyway，创建元数据数据库和审计数据库的初始迁移，不将业务元数据写入 MySQL；
   Spring/Hibernate 必须设置为 `validate`，不得自动建表或更新生产 Schema。
3. 为 `dbgpt_retail_analytics` 创建独立最小权限账号，只授予授权表/视图上的 `SELECT`；
   通过数据库端查询验证其没有 DDL/DML/权限管理能力。
4. API 进程不读取 MySQL 密码；仅 Query Proxy 模块/服务读取它。开发期通过配置和网络
   规则阻断其他模块的数据库访问。
5. 提供 `scripts/dev-up`、`scripts/dev-down`、`scripts/db-migrate` 和健康检查命令。

**验收与测试**：一次命令可启动依赖；迁移可从空 PostgreSQL 执行；只读 MySQL 账号无法
写入；非 Proxy 集成测试尝试直连时失败。

**可参考/复用**：可参考 DB-GPT 的 RDBMS 方言、超时和连接器实现思路；Java 侧使用
HikariCP/JDBC Adapter 并限制在 Query Proxy 模块，不得复用数据库直连为应用默认行为。

**Review 要点**：检查端口不无条件绑定 `0.0.0.0`、容器未以 root 运行、生产配置不挂载
开发 `.env`、MySQL 授权范围精确到库/表或视图。

**实施记录（2026-07-27，状态：DONE）**：

- 本地栈：Compose 已运行 pgvector PostgreSQL、Redis、API 和 Web，均使用非 root 用户、
  健康检查、持久卷及 `127.0.0.1` 端口；`metadata` 为内部网络，`loopback` 只负责宿主回环
  发布，`frontend` 承载 Web/API 和模型端点出站访问。
- WSL 兼容：容器封装优先使用 Windows Docker，否则自动使用 `Ubuntu-24.04` WSL Docker；
  WSL 模式由项目 PID keepalive 保持 daemon 存活，`dev-down.ps1` 精确终止该项目进程。
- 元数据迁移：空卷初始化独立 metadata/audit 数据库与非超级用户角色，两套 Flyway
  `V1` history 均为成功；Hibernate 固定 `ddl-auto=validate`，应用启动时不修改 Schema。
- 数据源边界：MySQL Driver/Hikari 只存在于独立 `apps/query-proxy` 进程；Server 测试证明
  无 MySQL Driver、无应用 JDBC 依赖且 Compose API 环境不含 MySQL 凭据。
- 最小权限：`huaweidb_query_ro@127.0.0.1` 仅对 16 个清单对象拥有 `SELECT`；实测查询成功，
  INSERT、UPDATE、DELETE、临时 DDL 和 GRANT 均失败，Query Proxy 只监听 `127.0.0.1:8081`。
- 验收证据：`dev-up.ps1` 从迁移到四服务健康检查完整通过；metadata/audit Flyway history、
  PostgreSQL 角色、Redis ACL、API/Web/Query Proxy 健康端点均已运行验证；`verify.ps1` 和
  `dependency-audit.ps1` 通过且无已知依赖漏洞。

### HDB-004：共享契约、错误模型与请求上下文

**目标**：让模块间通信和失败行为从第一版就可追踪、可演进。

**实现步骤**：

1. 在 `contracts` 定义 OpenAPI、JSON Schema、TypeScript 类型和 Java record DTO 的
   生成/校验策略；以契约文件为跨端权威来源。
2. 定义 `RequestContext`：`request_id`、`trace_id`、调用方、语言、时间、会话 ID；定义
   `SubjectContext`、`PolicyDecision`、`QueryIR`、`QueryResult` 和 `AuditEvent` 的最小字段。
3. 建立稳定错误码：认证失败、权限拒绝、语义歧义、IR 无效、SQL Policy 拒绝、查询超时、
   数据源异常和模型异常。
4. 在 Spring `OncePerRequestFilter` 中生成/透传 `X-Request-ID`，写入 MDC、OpenTelemetry
   Context 和统一 `ProblemDetail` 错误响应。
5. 为每个契约编写向后兼容测试，版本字段一旦发布不得无说明删除或改变语义。

**验收与测试**：API 错误可机器解析；同一请求的日志/审计/响应含相同 `request_id`；
Java 与 TypeScript 契约测试一致。

**可参考/复用**：可参考 DB-GPT 的聊天与图表输出字段设计，尤其“文本 + SQL/查询 +
数据 + 展示类型”的表达方式；HuaweiDB 必须增加策略、脱敏和版本字段。

**Review 要点**：禁止把内部异常、堆栈、SQL、凭据直接返回浏览器；检查契约不依赖内部
ORM 对象；所有新增端点使用统一错误模型。

**实施记录（2026-07-27，状态：DONE）**：

- 契约权威源：建立 8 份 JSON Schema Draft 2020-12 v1 契约，OpenAPI 3.1 通过外部引用复用
  相同 Schema；`contracts/java` 提供不可变 Java record，TypeScript 由
  `json-schema-to-typescript` 固定版本生成，不复制维护跨端 DTO。
- 兼容性：`contracts/compatibility/v1-baseline.json` 固化已发布字段、必填集合、稳定枚举和
  `contract_version`；测试禁止删除 v1 字段/枚举、添加 v1 必填字段或造成 Java/Schema/
  OpenAPI 漂移。Query IR 仅提供最小结构，不提前实现 HDB-030 校验或 SQL 能力。
- 请求上下文：最高优先级 Filter 校验或生成 `X-Request-ID`，从合法 W3C `traceparent`
  传播 32 位 trace ID，否则使用安全随机值；上下文同步写入 ThreadLocal、MDC 和
  OpenTelemetry Context，并在请求结束或异常路径恢复/清理。Filter 通过基础设施注册对象
  接入，避免 Spring Modulith 可观测代理破坏 Servlet Filter 生命周期。
- 错误边界：发布 11 个稳定错误码，以 Spring `ProblemDetail` 返回
  `application/problem+json`；已知错误、参数校验、资源不存在和未知异常均有显式映射，
  响应只使用固定安全描述，不返回异常消息、SQL、JDBC URL、凭据或堆栈。
- 测试与门禁：覆盖合法/缺失/恶意/重复 request ID、W3C trace 传播、响应头/body/MDC/OTel
  一致性、嵌套上下文恢复、未知异常脱敏、所有错误状态、契约不可变快照和真实随机端口
  Tomcat 启动；CI、pre-commit 和 `verify.ps1` 均执行契约漂移与 TypeScript 编译检查。
- 验收证据：`scripts/verify.ps1`、`scripts/dependency-audit.ps1`、`git diff --check` 通过，
  无已知依赖漏洞；Compose API 镜像从新增共享模块成功构建，API/Web/Query Proxy 均健康。
  实测状态接口传播相同 request/trace ID、恶意 ID 被替换，未知路径返回版本化 404
  ProblemDetail；本任务无数据库迁移或持久化状态。

## 4. P0 身份、权限与语义任务

### HDB-010：模拟身份与组织属性

**目标**：完成可替换的本地开发认证和组织属性解析。

**实现步骤**：

1. 建立用户、组织、成员关系、角色和主体属性的数据库迁移与种子数据。
2. 实现 `IdentityProvider` 协议和 `LocalIdentityProvider`；开发登录使用密码哈希校验、
   短期 JWT、刷新/失效机制和令牌版本。
3. 将 JWT 解析限制在 API 中间件，构造不可变 `SubjectContext`，下游不得信任浏览器传入
   的部门、角色、地域或数据密级。
4. 添加华东销售分析师、华南区域经理、数据管理员三组用户，并提供开发文档中的安全
   种子密码流程，不把密码写死在仓库。
5. 定义 `W3IdentityProvider` 的占位契约和契约测试，证明替换提供者不改变调用方。

**验收与测试**：无令牌、篡改令牌、过期令牌、禁用用户和令牌版本失效均被拒绝；同一用户
的 `SubjectContext` 包含稳定组织与属性；API 不接受客户端自报身份属性。

**可参考/复用**：DB-GPT 的 API Key 检查只能用于理解 API 入口，不能复用为身份体系；
HuaweiDB 必须使用 JWT、组织属性和审计事件。

**Review 要点**：检查密码是否用强哈希、JWT 是否设 `exp`/`aud`/签名算法白名单、
刷新令牌是否可撤销、身份对象是否避免由请求 JSON 直接构造。

### HDB-011：RBAC/ABAC 策略决策与数据约束

**目标**：将组织属性转化为可执行的资源权限与数据约束。

**实现步骤**：

1. 定义资源命名：`domain:*`、`metric:*`、`dimension:*`、`table:*`、`column:*`、
   `action:query/export/share/audit`，避免用散落字符串表示权限。
2. 实现 `PolicyDecisionPoint.evaluate()`，按“默认拒绝 -> RBAC 基础授权 -> ABAC 条件 ->
   数据约束合并”的固定顺序决策。
3. 定义受限的策略表达式 DSL/AST；不执行数据库中存储的 SpEL、MVEL、脚本引擎代码或
   原始 SQL。
4. 输出 `allowed_domains`、可见资产、行过滤 AST、列掩码规则、最大行数、成本阈值、
   导出/分享许可与策略版本。
5. 对策略结果实现缓存和失效；用户状态、角色、组织和策略变更必须使缓存失效。
6. 记录每个允许、拒绝、掩码和约束合并的审计事件及稳定 `reason_code`。

**验收与测试**：测试矩阵覆盖角色、地域、密级、导出动作和默认拒绝；规则冲突时采用
明确的拒绝优先语义；不会产生直接可执行的用户拼接 SQL。

**可参考/复用**：DB-GPT 没有等价企业 PDP，不能直接复用。可参考其资源/工具的注册思路，
但策略必须独立实现。

**Review 要点**：重点审查默认允许、策略短路、缓存失效、条件解析注入、行过滤跨表别名
错误以及“管理员”角色的最小化范围。

### HDB-020：语义目录与 Join Graph

**目标**：建立物理数据库之上的受治理指标与查询关系模型。

**实现步骤**：

1. 建立数据域、数据集、物理对象映射、指标、维度、枚举、术语、口径版本、质量/刷新
   状态和负责人等实体与迁移。
2. 为 `retail_sales` 导入第一批指标：销售额、订单数、客单价、退款额、毛利额、毛利率；
   每个指标明确聚合表达式、单位、默认时间语义和可用维度。
3. 定义事实表/维表、主外键、基数和允许 Join；将 Join Graph 作为编译器唯一来源。
4. 为语义资产配置密级和数据域，调用 PDP 过滤后才对模型或检索器可见。
5. 新增语义版本与发布状态；运行中的查询固定引用版本，禁止编辑后隐式改变历史结果。

**验收与测试**：每个 Golden Query 均能定位到版本化指标、维度与 Join 路径；未知或停用
资产失败；未授权资产不进入返回对象。

**可参考/复用**：借鉴 DB-GPT 的数据库摘要和表/列注释抽取思想；不把表注释视为指标口径
的权威来源。

**Review 要点**：检查公式是否具备测试、Join 基数是否声明、时间口径是否明确、版本变更
是否不可变、授权过滤是否发生在检索之前。

## 5. P0 Query IR 与安全执行任务

### HDB-030：Query IR 契约与确定性校验器

**目标**：用确定性的中间表示替代“自然语言直接生成 SQL”。

**实现步骤**：

1. 在 `contracts` 定义版本化 `QueryIR v1` JSON Schema，包含数据域、指标、维度、
   过滤、时间范围、比较、排序、TopN、口径版本、置信度和澄清状态。
2. 使用 Java record、Jackson 和 Jakarta Validation 建立不可变 DTO，并实现 JSON Schema
   与 Java/TypeScript 的契约测试。
3. 实现确定性校验流水线：结构校验 -> 语义资产存在性 -> 类型/枚举 -> 时间日历 ->
   Join Graph -> PDP 授权 -> 限制值 -> 规范化。
4. 将无法确定的问题转为显式 `ClarificationRequest`：缺失时间、同义指标冲突、多个数据域、
   未确定口径等；不得默认选择或生成 SQL。
5. 记录候选 IR、规范化 IR、拒绝原因和用户确认结果，作为回归与审计证据。

**验收与测试**：非法 Schema、未知字段、未经授权指标、无效时间、超大 `limit`、不允许
Join 和歧义口径均被拦截或要求澄清；相同规范化输入产生相同 IR 哈希。

**可参考/复用**：可参考 DB-GPT Prompt 对 Schema 和结构化输出的约束，但 HuaweiDB 只接受
独立 Schema 校验后的 IR，绝不接收 Prompt 中的“请只读”等自然语言约束作为安全证明。

**Review 要点**：检查校验顺序是否先授权后暴露错误细节；禁止自由 `dict` 穿透领域层；
规范化是否稳定、时间计算是否具有时区和月初/月末测试。

### HDB-040：Query IR 到 SQL 的白名单编译器

**目标**：从受验证的语义查询计划生成确定、参数化的 MySQL SQL。

**实现步骤**：

1. 定义不可变 Java `QueryPlan` record/value object，将 IR 映射为已解析的指标表达式、维度
   列、过滤表达式、Join 路径和参数绑定；编译器输入不接收自然语言、浏览器 SQL 或模型 SQL。
2. 从语义版本加载允许表、列、表达式和 Join 模板；所有标识符由白名单枚举选择。
3. 使用 Apache Calcite `SqlNode`/受控 Builder 构造查询 AST，以动态参数节点表达值条件，
   应用标准日期/时区规则，再按 MySQL 方言生成稳定 SQL 及 JDBC 参数列表；禁止拼接 SQL。
4. 为聚合、分组、排序、TopN、时间范围、同比/环比等建立显式模板与单元测试。
5. 输出 `CompiledQuery`：SQL、绑定参数、语义版本、IR 哈希、引用对象和预期成本元数据；
   不直接连接数据库。

**验收与测试**：Golden IR 生成确定 SQL；参数值不被字符串拼接；编译器无法引用未登记
对象；编译 SQL 可被 MySQL 方言 AST 成功解析。

**可参考/复用**：DB-GPT 的方言 Prompt 可辅助了解 MySQL 表达方式，但编译器必须从语义
模型驱动，不可复用 Text-to-SQL 的自由生成路径。

**Review 要点**：重点检查标识符白名单、Calcite 节点来源、JDBC 参数绑定、空列表/NULL/
时区边界、聚合与非聚合列一致性、跨域 Join，以及是否存在绕过 AST Builder 的字符串模板。

### HDB-041：SQL AST Policy 与权限改写

**目标**：对编译 SQL 建立执行前最后一道确定性安全边界。

**实现步骤**：

1. 使用 Apache Calcite 配置 MySQL 方言，封装 `SqlParser`、`SqlNode` Visitor/Validator、
   对象提取、AST 变换、重新序列化与再解析流程，禁止业务模块直接调用 Calcite。
   Calcite 无法完整解析的语法必须默认拒绝，不允许回退到正则或直接执行。
2. 实现单语句 `SELECT`/允许 CTE 检查，拒绝 DML、DDL、事务、权限、存储过程、外部文件、
   多语句、危险函数和不支持语法。
3. 将 AST 引用的库/表/列/函数/Join 与 `CompiledQuery`、语义资产和 `PolicyDecision`
   逐项对照；任何额外对象都拒绝。
4. 将行过滤策略 AST、列遮蔽表达式、强制 `LIMIT`、时间范围和带 `request_id` 的查询标签
   通过 AST 注入；改写后重新解析、重新校验和生成 AST 哈希。
5. 实现规则命中、拒绝原因、改写前后哈希和敏感值掩码的审计事件。
6. 构建针对注释、CTE、嵌套子查询、别名、UNION、函数、编码、空白和多语句的攻击样本库。

**验收与测试**：任意绕过样本都无法导致超出策略的执行；行级约束在嵌套/别名查询中正确
应用；改写后的 AST 仍只含允许对象；失败默认拒绝。

**可参考/复用**：DB-GPT 编辑器 `sanitize_sql()` 和 Agent SQL 工具仅可作为反例/测试样本
来源：它们基于正则或首词限制，不能作为实现基础。

**Review 要点**：需要安全专项 Review。检查 parser 方言、CTE/别名对象解析、策略注入的
优先级、重复 `LIMIT`、谓词逻辑括号、函数白名单、失败回退和改写后二次解析。

### HDB-042：统一 Query Proxy

**目标**：使 Proxy 成为唯一可连接 MySQL 的受控执行入口。

**实现步骤**：

1. 定义内部 `ExecuteApprovedQuery` 契约，要求 `request_id`、IR 哈希、AST 哈希、策略版本、
   服务间身份、SQL、绑定参数、超时和最大行数；拒绝浏览器和任意 SQL 请求。
2. 将 MySQL 连接、只读 Secret、连接池、事务策略和执行超时封装在 Proxy；应用其他模块不
   导入数据库驱动。
3. 执行前重验证服务签名、策略版本、AST 哈希和 SQL 解析结果；执行时设置数据库超时，
   获取受限行数并支持取消。
4. 实现按主体、数据域和查询指纹的限流/并发控制、短期缓存与缓存失效键。
5. 返回受控结果集及扫描/耗时/行数摘要，禁止在错误中暴露数据库拓扑或原始异常。
6. 写入不可变执行审计，记录连接数据源标识而非凭据。

**验收与测试**：Proxy 是唯一能读取 MySQL URL 的模块；伪造 AST 哈希、缺少服务身份、
超时、结果超限和数据库错误得到安全失败；取消可释放连接。

**可参考/复用**：可参考 DB-GPT ConnectorManager 和 `query_ex()` 的方言超时策略；
不得在问数 Scene 或模型工具中调用类似 `run_to_df()` 的直连执行方法。

**Review 要点**：需要数据平台与安全专项 Review。检查网络边界、服务间身份、只读账号、
池泄露、超时可否中断、结果流式缓冲、缓存是否按权限隔离以及错误脱敏。

### HDB-070：Golden Query、策略与安全回归

**目标**：把正确性和安全性变成可重复的发布门禁。

**实现步骤**：

1. 创建版本化 Golden Query：用户问题、主体、预期检索资产、预期 IR、澄清、策略结果、
   SQL 特征和结果断言。
2. 创建权限矩阵，覆盖角色、组织、地域、密级、表/列/行、导出和审计动作。
3. 创建 AST 对抗样本库，覆盖多语句、注释、CTE、UNION、函数、外部读写、别名和大扫描。
4. 分离模型非确定性测试：对模型使用录制输出或桩验证契约；真实模型评测单独记录版本和
   温度，不作为唯一 CI 依据。
5. 在 CI 中执行单元、集成和安全回归，输出可读报告和失败样例定位。

**验收与测试**：任何 P0 模块改动都会触发相关回归；权限和安全负向用例全部通过；失败
报告能定位到 IR、策略、AST 或 Proxy 阶段。

**可参考/复用**：参考 DB-GPT 数据库问答样例的提问形式，但期望结果必须由 HuaweiDB
语义与权限规则重新定义。

**Review 要点**：检查夹具是否包含真实敏感数据、是否只断言“模型文本看似正确”、是否有
越权反例和回归版本锁定，防止通过修改预期值掩盖回归。

## 6. P1 应用与运营任务

### HDB-021：Schema 导入与授权 RAG

**目标**：从 MySQL 获取受控物理 Schema，并为语义理解提供权限过滤后的检索能力。

**实现步骤**：导入表/列/索引/注释并建立增量同步指纹；与语义对象映射；按 PDP 过滤资产
后进行精确匹配、向量检索和重排序；限制进入 Prompt 的 Chunk 数和字段；记录召回版本。

**验收与测试**：Schema 变更可增量发现；未授权表列不被嵌入 Prompt；检索可解释并包含
语义版本。

**可参考/复用**：可参考 `DBSummaryClient`、`RdbmsSummary`、`DBSchemaRetriever` 的
摘要/Chunk 思路；不复用“未授权 Schema 全量进 Prompt”的行为。

**Review 要点**：检查先授权后检索、向量索引删除/变更同步、Chunk 是否含敏感注释、召回
失败是否降级为受控澄清。

### HDB-031：模型网关与结构化 IR 生成

**目标**：以可审计的 OpenAI 兼容 Adapter 调用模型，并只接收结构化 Query IR。

**实现步骤**：封装模型 Provider、模型/Prompt 版本、超时、重试、并发和用量；将授权
语义资产与用户问题构造为最小 Prompt；使用 JSON Schema/工具调用解析输出；异常时返回
澄清或系统错误，不回退自由 SQL；实施输入输出分级脱敏和摘要审计。

**验收与测试**：可使用桩和真实兼容服务；任何模型文本都必须通过 HDB-030 校验；模型
超时/JSON 无效不触发 Proxy。

**可参考/复用**：参考 DB-GPT `DefaultLLMClient`、`WorkerManager` 和 OpenAI 兼容客户端
的接口模式；Java 侧通过自有 `ModelGateway` 端口封装 Spring AI `ChatModel`，HuaweiDB 不
记录完整未脱敏 messages/payload。

**Review 要点**：检查 token/超时上限、重试幂等性、日志脱敏、Prompt 中是否含未授权资产、
JSON 解析是否 fail-closed、模型名称/URL 是否只来自受控配置。

### HDB-050：受控问数编排与 BFF/SSE

**目标**：把身份、检索、模型、IR、Policy、Proxy 和结果统一成可取消的问数状态机。

**实现步骤**：使用 Spring Application Service/显式状态机实现会话、幂等键和请求状态；
按固定顺序调用 PDP、检索、模型、IR 校验、编译、AST Policy、Proxy 和结果模块；通过
Spring MVC `SseEmitter` 发送阶段事件和最终结果；支持用户澄清与取消；统一映射内部错误码；
不在 Controller/BFF 中复制 SQL 安全逻辑。

**验收与测试**：成功、澄清、拒绝、超时、取消和模型异常均具有确定状态；同一请求不会
重复执行；SSE 断开不泄漏后台查询。

**可参考/复用**：可参考 DB-GPT `BaseChat`、Conversation 和 AWEL 的生命周期/SSE 思路；
不要直接复用 `ChatWithDbAutoExecute`。

**Review 要点**：检查状态机转移、取消传播、会话授权、幂等、事件顺序、异常传播以及是否
存在绕过 AST/Proxy 的分支。

### HDB-051：Web 问数、澄清与结果展示

**目标**：提供受控、可解释的内部问数体验。

**实现步骤**：实现开发登录、会话页、问题输入、SSE 消费、澄清卡片、表格/图表、错误
状态、会话历史和权限受限状态；展示 `query_id`、口径、时间范围、刷新时间、脱敏标记和
导出权限；导出必须由后端二次授权；前端只调用 BFF。

**验收与测试**：前端不保存数据库/模型 Secret，不直接发送 SQL；不同角色看到正确的
按钮、数据和遮蔽状态；移动端与桌面端均能完成基本问数流。

**可参考/复用**：参考 DB-GPT `web/pages/chat`、`web/components/chat/db-editor.tsx` 的
对话、SQL/图表展示体验；重新实现组件以符合 HuaweiDB API 和权限模型。

**Review 要点**：检查 XSS、Markdown/图表数据渲染、令牌存储、错误回显、下载链接授权、
长文本布局和 SSE 重连造成的重复执行。

### HDB-060：审计、追踪与运营指标

**目标**：建立可定位、可审计、可衡量的运行证据。

**实现步骤**：定义事件 Schema；在认证、策略、检索、模型、IR、AST、Proxy、结果和导出
阶段发出事件；接入 Micrometer Observation/OpenTelemetry；记录延迟、IR 通过率、拒绝率、扫描量、行数、缓存、
模型用量；建立按权限查询的审计 API 和告警阈值。

**验收与测试**：任一 `request_id` 可关联完整链路；无权用户不能浏览其他用户审计；
审计故障采取明确的 fail-open/fail-closed 策略并被监控。

**可参考/复用**：可参考 DB-GPT Trace/会话记录的调试价值；HuaweiDB 需要独立审计 schema、
数据保留和访问控制。

**Review 要点**：检查敏感字段掩码、事件顺序、日志基数、采样策略、审计写入失败、时钟
一致性和审计表的访问权限。

### HDB-071：集成、端到端、压测与故障演练

**目标**：用接近实际的运行方式验证系统门槛。

**实现步骤**：使用 Testcontainers + Compose 运行 PostgreSQL、Redis、MySQL 与完整链路；
使用三类用户和 Golden Query 做 E2E；
压测 BFF、模型桩和 Proxy；演练模型超时、慢查询、Redis 故障、策略拒绝、审计不可用；
输出恢复/回滚手册。

**验收与测试**：达到项目定义的 P95、错误率和并发目标；故障时无越权执行、无连接泄露、
无敏感错误回显；恢复后审计连续可解释。

**可参考/复用**：可参考 DB-GPT 本地启动与测试样例的开发体验，不复制其默认开放网络配置。

**Review 要点**：检查压测数据隔离、超时取消真实性、资源清理、灾难演练是否覆盖安全服务
故障和验收阈值是否量化。

## 7. P2 演进任务

### HDB-080：多引擎、缓存与成本治理

**目标**：在安全边界稳定后接入更多分析引擎和规模控制能力。

**实现步骤**：定义引擎能力描述与路由规则；为 Trino/ClickHouse/Doris 等实现 Proxy 适配器；
扩展 Apache Calcite 方言配置与验证规则；增加预聚合、语义缓存、扫描成本预算、排队/配额
和查询治理面板。

**验收与测试**：同一 Query IR 在允许的引擎上有一致语义；路由不绕过 Policy；缓存按主体、
权限、语义版本和策略版本隔离。

**可参考/复用**：可参考 DB-GPT ConnectorManager 的注册模式，不复用其直连管理方式。

**Review 要点**：检查跨引擎语义差异、AST 方言覆盖、缓存隔离、成本统计可信度和降级路线。

### HDB-081：真实 IAM/SSO 适配器

**目标**：替换本地开发身份而不影响问数核心。

**实现步骤**：实现企业 OIDC/SAML/令牌验证适配器；映射外部组织/角色/属性到
`SubjectContext`；接入企业 PDP 或同步策略；迁移用户会话；灰度切换并保留回退窗口。

**验收与测试**：同一身份在本地/企业 Provider 下获得等价策略决策；令牌撤销、组织变更
和属性更新及时生效；问数、IR、AST、Proxy 模块零业务改动。

**可参考/复用**：不复用 DB-GPT API Key 鉴权；只保留其 API 层鉴权位置作为结构参考。

**Review 要点**：需要身份平台专项评审，检查 issuer/audience、JWK 轮换、时钟偏差、属性
映射、降级行为、审计主体一致性和回退是否会扩大权限。

## 8. 任务依赖与发布门禁

```mermaid
flowchart TD
    A[HDB-001/002/003/004 基线] --> B[HDB-010 身份]
    B --> C[HDB-011 策略]
    A --> D[HDB-020 语义目录]
    C --> E[HDB-030 Query IR]
    D --> E
    D --> F[HDB-040 SQL 编译]
    E --> F
    C --> G[HDB-041 AST Policy]
    F --> G
    G --> H[HDB-042 Query Proxy]
    C --> I[HDB-021 授权 RAG]
    E --> J[HDB-031 模型]
    I --> J
    H --> K[HDB-050 编排/BFF]
    J --> K
    K --> L[HDB-051 Web]
    H --> M[HDB-070 安全回归]
    L --> N[HDB-071 试点演练]
    M --> N
```

**自动查询发布门槛**：HDB-001 至 HDB-004、HDB-010、HDB-011、HDB-020、HDB-030、
HDB-040 至 HDB-042、HDB-070 必须完成并通过评审。HDB-031/HDB-050/HDB-051 可在模型
桩和人工审核模式下并行开发，但不能使真实模型绕过这些门槛。

## 9. 每周执行与状态记录

- 每周只选择一个 P0 主线阶段，避免同时修改策略、编译器、Proxy 和 UI 导致无法定位回归。
- 每个任务建立 issue，记录负责人、子任务、决策、风险、测试命令、审计样本和 PR 链接。
- 状态只允许 `TODO`、`IN_PROGRESS`、`BLOCKED`、`IN_REVIEW`、`DONE`；`DONE` 必须附验收
  证据，不以代码提交代替验收。
- 出现 P0 安全回归时，暂停后续功能合并，先修复、增加回归样本并完成专项 Review。
