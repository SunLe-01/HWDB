# HuaweiDB 智能问数项目实施计划

## 1. 项目定位

HuaweiDB 是一个独立的新项目，不 Fork、不修改 DB-GPT 源码。它面向内部受控数据的智能
问数：将自然语言问题解析为经过校验的查询意图（Query IR），在语义层、组织属性与权限
策略、SQL AST 校验和统一 Query Proxy 的共同约束下执行查询，并返回可追溯的结果、图表
和口径说明。

DB-GPT 仅作为设计和可选代码复用的参考来源：可参考其对话交互、流式响应、Schema RAG、
模型适配和图表结果协议；不采用其“模型 SQL 直接执行”、正则 SQL Sanitizer 和轻量 API
Key 鉴权作为 HuaweiDB 的生产边界。

首期不对接企业统一身份系统。改为构建模拟组织属性与权限中心，并从第一天就通过稳定
接口抽象身份和策略决策，后续接入 W3 SSO/IAM 时只替换适配器。

## 2. 成功标准

首个可试用版本须同时满足以下条件：

- 用户可以用自然语言查询授权范围内的零售测试数据，得到表格、图表和指标口径。
- LLM 只输出受 JSON Schema 约束的 Query IR 候选，不能直接获得数据库凭据或执行 SQL。
- 只有 Query Proxy 能连接分析数据库；每条 SQL 必须经过 Query IR 校验、AST Policy 和
  权限改写。
- 不同组织属性的测试用户对同一问题获得不同的数据域、行级范围、列级脱敏或拒绝结果。
- 每一次请求可通过 `request_id` 追踪用户、策略版本、语义版本、Query IR、模型版本、
  AST 指纹、执行摘要和结果状态。
- 从本地模拟身份迁移至真实 IAM 时，不改变 Query IR、语义层、SQL Policy、Query Proxy
  或前端业务接口。

## 3. 实施策略

### 3.1 先做模块化单体，再按边界拆分

首期在一个仓库内构建一个可部署的 Spring Boot API 服务和一个 Web 应用，权限、语义、
IR、SQL 策略和查询代理均作为 Spring Modulith 管理的独立应用模块。模块之间只通过显式
Java 接口、领域事件和版本化 DTO/JSON 契约通信，不允许跨模块读取数据库表或共享 Secret。

这样可以快速验证问数质量和安全边界，同时避免在空项目阶段维护多个服务的部署、版本和
调用复杂度。达到试点规模后，按以下顺序拆分：Query Proxy 与 SQL Policy 首先独立，随后
拆分身份策略服务和语义目录服务。BFF/编排服务保留为应用入口。

### 3.2 首期技术选型

本项目所称“Java 技术栈”指后端、领域核心、数据访问、模型编排和查询安全链路统一使用
Java/Spring。浏览器端仍使用 TypeScript，这是 Web 前端运行环境，不引入第二套后端业务逻辑。

| 区域 | 首期方案 | 选择理由 |
| --- | --- | --- |
| Web | Next.js + TypeScript | 适合会话、SSE、图表和内部 BFF 集成 |
| Java 基线 | Java 21 LTS + Maven Wrapper | 企业长期维护、虚拟线程与统一构建基线 |
| API/BFF | Spring Boot 4.0.x + Spring MVC | 统一 REST/SSE、校验、异常处理与运维集成 |
| 模块化 | Spring Modulith + ArchUnit | 首期模块化单体，持续验证模块依赖边界 |
| 身份权限 | Spring Security + JWT + 自研 PDP | 支持本地身份模拟并预留企业 IAM 适配器 |
| 业务数据库 | PostgreSQL | 保存用户、策略、语义资产、会话和审计元数据 |
| 数据访问/迁移 | Spring Data JPA + Flyway | 元数据持久化和可审阅、可回滚的版本迁移 |
| 缓存/队列 | Redis | 会话缓存、限流、任务和短期策略缓存 |
| 向量检索 | PostgreSQL + pgvector（首期） | 减少基础设施；后续可切换专用向量数据库 |
| 分析数据源 | MySQL 8 测试库 | 先接入现有 `dbgpt_retail_analytics`，仅允许只读账号 |
| SQL AST | Apache Calcite（MySQL 方言配置） | Java 原生 AST/校验/逻辑计划能力，替代正则过滤 |
| 模型访问 | Spring AI + 自有 ModelGateway 端口 | 适配 OpenAI 兼容服务，同时隔离第三方 SDK |
| 可观测性 | Micrometer + OpenTelemetry + Logback JSON | 以 `request_id` 贯穿模型、策略和数据库执行 |
| 本地运行 | Docker Compose | 固化开发环境和依赖版本 |

模型连接配置统一命名为 `LLM_BASE_URL`、`LLM_API_KEY`、`LLM_MODEL`；真实密钥仅通过
本机环境变量或 Secret Manager 注入，禁止进入代码、文档、镜像或日志。

## 4. 目标架构与链路

```mermaid
flowchart LR
    U[浏览器] --> WEB[Next.js Web]
    WEB --> API[Spring Boot API / BFF]
    API --> AUTH[模拟身份与策略模块]
    API --> ORCH[问数编排模块]
    ORCH --> SEM[语义目录与授权 RAG]
    SEM --> LLM[模型网关适配器]
    LLM --> IR[Query IR 解析与确定性校验]
    IR --> COMP[SQL 编译器]
    COMP --> AST[SQL AST Policy / 权限改写]
    AST --> PROXY[Query Proxy]
    PROXY --> DB[(MySQL 分析库)]
    DB --> RESULT[结果验证、脱敏与图表协议]
    RESULT --> WEB
    API --> META[(PostgreSQL / pgvector)]
    API --> REDIS[(Redis)]
    API --> AUDIT[审计与观测]
    PROXY --> AUDIT
```

### 4.1 单次问数的必经步骤

1. 用户通过开发登录获得短期 JWT，Web 仅把 JWT 发送给 HuaweiDB API。
2. API 生成 `request_id`，解析 `SubjectContext`，获得组织属性和当前策略约束。
3. 语义目录先按权限过滤，再检索可见指标、维度、术语、Join Graph 与 Schema 摘要。
4. 模型根据用户问题和已过滤资产生成 Query IR 候选或澄清问题，不能输出可执行 SQL。
5. 确定性校验器检查 JSON Schema、指标、维度、时间、枚举、Join、口径版本和权限。
6. SQL 编译器只使用经验证 IR 和语义层白名单生成 MySQL SQL。
7. AST Policy 重新解析 SQL，拒绝危险操作，注入行过滤、列掩码、时间限制、`LIMIT` 与
   查询标签；Query Proxy 以只读服务账号执行。
8. 结果模块施加二次脱敏和行数限制，返回 `query_id`、口径、刷新时间、图表描述及数据。
9. 审计模块记录每个决定和摘要；任何错误都附带 `request_id`，但不向用户暴露机密信息。

## 5. 模拟组织属性与权限中心

### 5.1 边界与接口

身份模块对其他模块只暴露以下接口：

```java
public interface IdentityProvider {
    SubjectContext authenticate(Credential credential);
}

public interface PolicyDecisionPoint {
    PolicyDecision evaluate(
        SubjectContext subject,
        Action action,
        Resource resource,
        RequestContext context
    );
}
```

本期实现 `LocalIdentityProvider` 和 `LocalPolicyDecisionPoint`；未来实现
`W3IdentityProvider` / `EnterprisePolicyDecisionPoint`。问数、编译和执行模块不得直接
读取本地用户或策略表。

### 5.2 最小领域模型

| 数据对象 | 关键字段 | 用途 |
| --- | --- | --- |
| `users` | `id`、`username`、`password_hash`、`status` | 仅开发环境本地登录 |
| `organizations` | `id`、`name`、`parent_id`、`region` | 部门树和区域归属 |
| `user_organizations` | `user_id`、`organization_id`、`job_role` | 组织成员关系 |
| `subject_attributes` | `subject_id`、`key`、`value`、`version` | 项目、地域、职级、数据密级 |
| `roles` / `user_roles` | `role_code`、`user_id` | RBAC 角色分配 |
| `policies` | `effect`、`action`、`resource_pattern`、`condition`、`version` | ABAC 决策规则 |
| `data_entitlements` | `resource`、`row_filter`、`column_mask` | 表、列、行与导出限制 |
| `audit_events` | `request_id`、`event_type`、`actor_id`、`payload` | 不可变审计事件 |

首期内置三个示例用户：华东销售分析师、华南区域经理、数据管理员。策略至少演示数据域
限制、地域行过滤、联系方式列脱敏、下载禁用和管理员审计查看五种决策。

### 5.3 策略结果

`PolicyDecision` 必须返回确定性约束，而非单一布尔值：

```json
{
  "allow": true,
  "reason_code": "ALLOW_REGION_SCOPE",
  "allowed_domains": ["retail_sales"],
  "allowed_metrics": ["net_sales", "order_count"],
  "row_filters": [
    {
      "field": "store.region_code",
      "operator": "IN",
      "values": ["EAST"]
    }
  ],
  "allowed_columns": ["store.region_code", "order.net_amount"],
  "masked_columns": {"customer.phone": "last4"},
  "max_rows": 1000,
  "max_cost": 1000000,
  "can_export": false,
  "policy_version": "local-v1"
}
```

`row_filters` 是受限、版本化的策略表达式 DTO，不允许承载 SQL 片段。Java 策略模块先将
它解析为领域表达式树，再由 SQL Policy 转换为 Apache Calcite `SqlNode` 并注入最终语句。

## 6. 语义层与 Query IR

### 6.1 语义层 MVP

以 `retail_sales` 数据域建立第一版语义资产：

- 指标：销售额、订单数、客单价、退款额、毛利额、毛利率。
- 维度：日期、区域、门店、商品、品类、客户等级、订单状态。
- 资产：公式、单位、时间粒度、同义词、口径版本、负责人、刷新时间、质量状态。
- Join Graph：仅登记已验证的事实表、维表和基数；没有登记的 Join 一律不生成。
- Golden Query：覆盖聚合、筛选、TopN、趋势、同比/环比、指标歧义和越权用例。

物理 Schema 摘要可被向量化，但权威资产始终是语义目录。检索顺序为：权限过滤 ->
精确术语/指标匹配 -> 向量召回 -> 重排序 -> 作为模型上下文。

### 6.2 Query IR 契约

LLM 输出必须符合版本化 JSON Schema，例如：

```json
{
  "version": "v1",
  "domain": "retail_sales",
  "metrics": [{"id": "net_sales", "aggregation": "sum"}],
  "dimensions": [{"id": "region_name", "granularity": "region"}],
  "filters": [{"field": "region_name", "op": "=", "value": "华东"}],
  "time_range": {"type": "calendar_month", "value": "current"},
  "comparison": null,
  "sort": [{"field": "net_sales", "direction": "desc"}],
  "limit": 100,
  "semantic_version": "retail-v1"
}
```

确定性 IR 校验器必须检查：JSON Schema、字段类型、时间日历、枚举值、指标公式、可用
Join、用户授权资产、最大时间范围和最大 `limit`。任何不确定信息返回澄清动作，例如
“销售额按含税还是不含税口径？”；不允许猜测或降级为裸 SQL。

## 7. 查询安全设计

### 7.1 分层防护

| 层级 | 控制点 | 责任 |
| --- | --- | --- |
| 语义层 | 允许指标、维度、Join Graph | 降低模型理解和 SQL 生成歧义 |
| Query IR | JSON Schema 与业务规则校验 | 只接受可解释、受授权的查询意图 |
| SQL 编译 | 白名单模板与参数绑定 | 不让模型决定对象名和执行语义 |
| AST Policy | 方言解析、对象检查、AST 改写 | 防 SQL 注入、越权、危险函数与绕过 |
| Query Proxy | 只读账号、限流、超时、取消、缓存 | 形成唯一数据库执行边界 |
| 结果层 | 脱敏、行数限制、导出策略 | 防止执行结果越权扩散 |

### 7.2 AST Policy 最小规则集

- 只允许单条 `SELECT` 或经批准的 `WITH ... SELECT`；拒绝 DDL、DML、事务、授权、
  存储过程、外部文件和多语句。
- 允许的库、表、列、函数和 Join 只能来自经授权语义模型。
- 对每个事实表强制时间范围；无时间条件或时间窗超限时拒绝或要求确认。
- 强制 `LIMIT`、最大 Join 数、最大嵌套深度和成本阈值。
- 将行级规则、列级脱敏和查询标签以 AST 方式注入；重解析最终 SQL 后再执行。
- 记录原始编译 SQL、改写 SQL、AST 哈希、规则命中和拒绝原因；敏感值按审计分级掩码。

### 7.3 Query Proxy

Proxy 是唯一具备 MySQL 网络访问及只读账号 Secret 的模块。它应实施：连接池、事务
隔离、服务间鉴权、请求签名、`request_id`、速率/并发限制、执行超时、取消、最大结果
行数、结果缓存和执行指标收集。Web、模型、语义模块和 BFF 都不应能绕过 Proxy 直连数据库。

## 8. 代码仓库规划

首期目录在 `E:\Desktop\gongzuo\AISmartDBQ\HuaweiDB` 下组织如下：

```text
HuaweiDB/
  README.md
  docs/
    architecture.md
    api-contracts.md
    threat-model.md
    golden-queries.md
  apps/
    server/                      # Spring Boot 模块化单体
      pom.xml
      src/main/java/com/huaweidb/
        bootstrap/               # 应用启动与 Spring 配置
        api/                     # REST/SSE Controller 与 Filter
        identity/                # LocalIdentityProvider、PDP、策略存储
        semantic/                # 指标、维度、术语、Join Graph、检索
        queryir/                 # Schema、解析、校验、澄清
        orchestration/           # Spring AI 调用与问数状态机
        sqlpolicy/               # Apache Calcite AST 检查与改写
        queryproxy/              # 受控 JDBC/MySQL 执行器
        result/                  # 结果校验、脱敏、图表协议
        audit/                   # 事件、Trace、审计查询
        integration/             # LLM、MySQL、Redis、PostgreSQL Adapter
      src/test/java/com/huaweidb/
    web/                         # Next.js：问数、会话、澄清、结果展示
  contracts/                     # OpenAPI、JSON Schema、生成的 TypeScript 类型
  test-fixtures/                 # 脱敏种子、策略和 Golden Query 样本
  infra/
    compose/                     # Docker Compose 与本地服务配置
    migrations/                  # Flyway SQL 数据库迁移
  tests/
    integration/
    e2e/
    security/
  scripts/                       # 初始化、种子、回归与开发命令
  .env.example
  pom.xml                        # Maven 聚合与统一版本管理
  mvnw / mvnw.cmd
  .mvn/wrapper/
  pnpm-workspace.yaml
```

`contracts` 是跨端契约的唯一权威位置。Java 模块通过受控接口、Java record DTO 和领域事件
通信，不得传递 JPA Entity、`EntityManager`、JDBC Connection 或 Spring Web 请求对象；
对外契约由 OpenAPI/JSON Schema 生成 TypeScript 类型。

## 9. 分阶段实施计划

### P0：仓库与安全基线

**交付物**：Git 仓库、目录骨架、Java/Node 工程配置、Docker Compose、`.env.example`、
CI 基础检查、开发运行说明。

**工作项**：

- 初始化 Git、Java 21、Maven Wrapper、Spring Boot/Spring Modulith 和 `pnpm`/Next.js 工程，
  通过 Maven BOM 与 lockfile 锁定依赖版本。
- 以 Docker Compose 启动 PostgreSQL（含 pgvector）、Redis 和 API/Web 开发依赖。
- 建立 Flyway 迁移、Spring `@ConfigurationProperties`、Logback JSON 日志、机密扫描与
  Git pre-commit/pre-push hooks。
- 为 MySQL 测试库创建专用只读账号，配置仅从环境变量读取。
- 将当前模型服务设为 OpenAI 兼容 Adapter；只提交配置示例，不提交真实 Base URL 或密钥。

**完成门槛**：空环境可按 README 启动；代码库、Docker 镜像与日志中没有真实机密；
MySQL 服务账号无法执行 DDL/DML。

### P1：模拟身份、组织属性与策略

**交付物**：开发登录、JWT 中间件、组织/属性/角色数据迁移、策略引擎、策略管理种子和
权限审计。

**工作项**：

- 实现 `SubjectContext`、`PolicyDecision`、`IdentityProvider` 和 PDP 契约。
- 创建本地用户、组织树、用户角色、属性、策略和数据授权种子。
- 实现 `POST /auth/dev/login`、身份上下文中间件和策略判定 API。
- 实现表、列、行、指标、导出和分享五类资源的 RBAC + ABAC。
- 为每个策略拒绝返回稳定 `reason_code`，并写入审计事件。

**完成门槛**：三个示例用户对同一资源产生可重复的允许、行过滤、列掩码或拒绝决定；
业务模块不直接访问 `users`/`policies` 表。

### P2：语义目录与授权 RAG

**交付物**：`retail_sales` 语义模型、资产管理 API、Schema 摘要、权限过滤检索和 Golden
Query 初版。

**工作项**：

- 建模指标、维度、枚举、术语、口径版本、质量、刷新时间和 Join Graph。
- 导入 MySQL 物理 Schema 并建立“物理对象 <-> 语义对象”映射。
- 为指标、维度、术语与表字段构建 pgvector 索引；先按策略过滤，后执行检索。
- 创建 Golden Query 数据集及期望 IR、期望权限结果和期望口径。

**完成门槛**：对于已授权问题，检索结果只含允许资产；未授权资产不进入模型 Prompt；
Golden Query 可稳定命中正确指标和维度。

### P3：Query IR 与受控模型编排

**交付物**：版本化 JSON Schema、IR 解析器/校验器、澄清状态机、OpenAI 兼容模型 Adapter
和模型调用审计。

**工作项**：

- 固化 `QueryIR v1`，为 API、模型和测试生成契约。
- 实现“问题 -> 授权资产 -> 结构化模型输出 -> IR 校验 -> 澄清/成功”的状态机。
- 对模型输出使用严格 JSON Schema 解析、重试和错误分类；不得接受自由 SQL。
- 实现时间词、枚举、同义词与业务口径的确定性补全及冲突检测。
- 按模型、Prompt、语义版本和输入/输出摘要写入审计；默认掩码敏感数据。

**完成门槛**：非法 JSON、未知指标、非法时间范围、未授权资产和多义请求均不产生 SQL；
已确认 IR 的序列化和验证结果可重复。

### P4：SQL 编译、AST Policy 与 Query Proxy

**交付物**：IR 编译器、Apache Calcite AST 规则、权限改写器、只读 Query Proxy、执行审计和
安全回归集。

**工作项**：

- 以模板和白名单将经验证 IR 编译为参数化 MySQL SQL。
- 实现 AST 语句类型、对象、函数、Join、嵌套、时间范围、`LIMIT` 和成本策略。
- 将策略决策转为 AST 行过滤、列过滤/掩码和最大行数约束，重解析改写结果。
- 为 Proxy 加入连接池、服务间鉴权、超时、取消、并发限制、缓存和结果行数限制。
- 编写 SQL 注释、CTE、多语句、危险函数、越权对象、无时间条件和大结果集的负向测试。

**完成门槛**：没有经过 AST Policy 的 SQL 无法执行；所有执行记录含 IR 哈希、AST 哈希和
策略版本；安全负向用例全部拒绝或按策略改写。

### P5：问数体验、审计与可观测性

**交付物**：Web 聊天页、流式响应、澄清卡片、表格/图表、会话历史、审计检索和监控面板。

**工作项**：

- 实现 BFF SSE 端点及取消、错误映射、会话和 `request_id` 透传。
- 设计问数、澄清、无权限、超时、策略阻断和数据质量提示界面。
- 返回并展示数据口径、刷新时间、查询范围、脱敏状态、`query_id` 和导出许可。
- 接入 OpenTelemetry Trace、API/模型/查询延迟指标、策略拒绝率、IR 通过率与缓存命中率。
- 控制不同角色对 SQL 查看、导出、分享和审计检索的权限。

**完成门槛**：用户完成端到端问数；相同请求可由审计事件还原完整决策链；前端不包含
数据库凭据，且不发送可执行 SQL。

### P6：质量门禁与试点

**交付物**：CI 流水线、回归报告、威胁模型、运行手册、试点验收记录。

**工作项**：

- 建立单元、集成、端到端和安全测试层；模型调用使用可控桩和录制样本。
- 在 CI 中运行 Golden Query、策略矩阵、AST 负向集、依赖漏洞扫描和机密扫描。
- 完成模型超时、数据库慢查询、Redis 不可用、策略服务拒绝和审计失败的演练。
- 以只读测试库和演示用户灰度运行，收集误答、拒答、延迟与成本指标。

**完成门槛**：关键安全用例 100% 通过；试点质量、性能和可追溯性达到项目预设阈值；
具备回滚、故障定位和审计查询手册。

## 10. 关键 API 契约

| API | 方法 | 责任 |
| --- | --- | --- |
| `/auth/dev/login` | `POST` | 仅开发环境：签发短期 JWT |
| `/v1/query/conversations` | `POST` | 创建问数会话并返回会话 ID |
| `/v1/query/stream` | `POST` + SSE | 受控问数、澄清和流式结果 |
| `/v1/query/clarifications/{id}` | `POST` | 用户补充歧义条件后继续编排 |
| `/v1/query/{query_id}` | `GET` | 查看授权范围内的结果、口径和执行状态 |
| `/v1/semantic/assets` | `GET` | 读取受授权语义资产 |
| `/v1/admin/policies/evaluate` | `POST` | 管理员调试策略，必须审计 |
| `/v1/audit/events` | `GET` | 按权限检索审计摘要 |

所有对外 API 都要求 JWT 和 `X-Request-ID`（缺失时由 API 生成）。Query Proxy 仅暴露
给 API 服务网络，使用服务账户鉴权，不暴露给浏览器或公网。

## 11. 测试与验收矩阵

| 类别 | 样例 | 通过标准 |
| --- | --- | --- |
| Query IR | “华东本月销售额” | IR 使用正确指标、地区、时间范围和版本 |
| 澄清 | “销售额是多少” | 缺少时间/口径时返回澄清，不生成 SQL |
| 行级权限 | 华东分析师查询全国销售 | AST 自动注入华东过滤或明确拒绝 |
| 列级权限 | 分析师查询客户电话 | 返回掩码或拒绝，原文不进入结果/日志 |
| SQL 安全 | `WITH`、注释、多语句、DML、危险函数 | AST Policy 按规则拒绝，不依赖 Prompt |
| 查询成本 | 无日期条件的全表聚合 | 拒绝、要求缩小范围或使用预聚合 |
| 模型失效 | 无效 JSON、超时、网络错误 | 返回可恢复错误，绝不执行不完整 IR/SQL |
| 审计 | 任意成功或拒绝请求 | 可按 `request_id` 关联主体、策略、IR、AST 和结果摘要 |
| IAM 可替换 | 更换模拟身份适配器 | 问数核心测试无需修改 |

## 12. DB-GPT 参考与复用规则

| DB-GPT 能力 | HuaweiDB 策略 |
| --- | --- |
| 流式聊天、会话和图表交互 | 参考交互和结果协议，使用 HuaweiDB 自己的 BFF 和权限上下文 |
| Schema RAG/摘要 | 参考 Chunk 与检索模式；由语义层和策略先过滤再检索 |
| LLM 适配与 OpenAI 兼容调用 | 参考接口思想；实现独立模型网关 Adapter |
| AWEL/Agent 编排 | 参考显式工作流思想；首期用 HuaweiDB 状态机，不给 Agent 直连工具权限 |
| Connector/方言适配 | 仅在 Query Proxy 内参考；凭据和执行边界由 HuaweiDB 控制 |
| 自动数据库执行 | 不复用；替换为 Query IR -> 编译 -> AST Policy -> Proxy |
| 正则 Sanitizer/API Key 鉴权 | 不复用；替换为 AST 策略和模拟组织属性/权限中心 |

如果未来复制 DB-GPT 的源码或实质片段，必须保留其 MIT License 版权和许可声明，并将
引入版本、改动和安全回归记录在 `docs/third-party-notices.md`。

## 13. 开始实施后的首批任务

1. 在 `HuaweiDB` 初始化 Git、`README.md`、`.gitignore`、Maven Wrapper、根 `pom.xml` 和
   `pnpm-workspace.yaml`。
2. 创建 Docker Compose，启动 PostgreSQL + pgvector、Redis、API 和 Web 的开发环境。
3. 建立元数据迁移，落地用户、组织、属性、角色、策略、语义资产、会话和审计表。
4. 创建 MySQL `dbgpt_retail_analytics` 的专用只读账号，写入本机环境变量而非配置文件。
5. 完成 P1 的模拟身份与策略矩阵，再开始 P2 的语义目录和 Golden Query。
6. 在 P4 完成前，不提供模型生成 SQL 的自动执行能力；仅允许人工审核的演示查询。

## 14. 不可妥协的上线门槛

- 不使用 MySQL `root` 或可写账号作为应用数据源。
- 不允许浏览器、模型 Adapter 或问数编排模块直连数据库。
- 不允许 Prompt、正则或前端检查承担 SQL 安全、权限或数据脱敏职责。
- 不允许未经过授权过滤的 Schema、敏感列、结果数据进入模型上下文或普通日志。
- 不允许无 `request_id`、主体、策略版本和 AST 指纹的查询进入数据库。
- 不允许在接入真实企业身份前删除 `IdentityProvider` / PDP 抽象或把本地用户名写死到业务逻辑。
