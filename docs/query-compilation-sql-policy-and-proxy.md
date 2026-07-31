# Query 编译、SQL AST Policy 与统一 Query Proxy

## 1. 范围与信任边界

HDB-040 至 HDB-042 建立从已验证 Query IR 到只读 MySQL 的确定性链路。本阶段不提供公开
问数端点；HDB-050 才负责把认证主体、语义目录、IR 校验、编译、策略批准和执行编排起来。

```mermaid
flowchart LR
    IR[VALID QueryValidationResult] --> COMPILER[白名单 QueryCompiler]
    CATALOG[授权语义目录与 Join Graph] --> COMPILER
    COMPILER --> COMPILED[CompiledQuery]
    COMPILED --> POLICY[Calcite SQL AST Policy]
    DECISION[PolicyDecision 数据约束] --> POLICY
    POLICY --> APPROVED[ApprovedSql]
    APPROVED --> GATEWAY[Server HMAC Gateway]
    GATEWAY --> PROXY[Query Proxy 重验证]
    PROXY --> JDBC[PreparedStatement]
    JDBC --> MYSQL[(MySQL 只读账号)]
```

Server 可以构造和批准 SQL，但其运行时没有 MySQL Driver，业务代码禁止依赖 `java.sql`。
只有独立 `apps/query-proxy` 进程接收 `QUERY_DATASOURCE_*`，并拥有到 MySQL 的网络和凭据。
浏览器、自然语言、模型输出和任意 SQL 均不能直接调用 Proxy。

## 2. HDB-040 白名单编译器

`DeterministicQueryCompiler` 只接受状态为 `VALID`、IR/语义/策略版本与授权上下文一致的
`QueryValidationResult`。编译过程按以下约束执行：

1. 从授权语义目录解析指标公式、维度字段和所需数据集，不接受调用者提供的表名、列名、
   函数名或 SQL 片段。
2. 使用 Join Graph 选择连接路径；行过滤引用的数据集即使不在输出字段中也必须进入计划。
3. 使用 Calcite `SqlNode` 构造聚合、分组、排序、TopN、时间粒度和同比/环比条件聚合。
4. 所有筛选值均生成 `SqlDynamicParam`，按确定顺序输出类型化参数；值不进入 SQL 文本或哈希。
5. 使用 MySQL 方言序列化并生成编译 AST SHA-256；相同规范化输入产生相同 SQL、参数顺序和
   哈希。

输出 `CompiledQuery` 同时携带 IR 哈希、语义/策略版本、引用表列、函数、成本和行数上限，
作为下一安全边界的核对基线。编译失败直接拒绝，不回退到自由 Text-to-SQL。

## 3. HDB-041 SQL AST Policy

`DeterministicSqlPolicyEnforcer` 和内部 `SqlAstAnalyzer` 封装 Calcite。业务模块不得自行解析或
拼接 SQL。批准流程固定为：解析编译 SQL -> 核对编译 AST 哈希/对象/函数/参数 -> AST 注入
策略 -> MySQL 方言序列化 -> 再解析 -> 再核对 -> 生成批准 AST 哈希。

只允许单个基础 `SELECT`。多语句、DML、DDL、CTE、UNION、子查询、未知对象、危险函数、
不连续动态参数、额外对象和 Calcite 不能解析的语法均 fail-closed；没有正则或首词回退。

策略注入包括：

- 按授权目录定位的行过滤谓词；
- 半开区间时间范围和明确时区换算；
- SELECT 与 GROUP BY 同步列掩码，避免按原值分组泄露；
- 不超过策略/IR 双重上限的强制 LIMIT；
- `HDB_REQUEST_ID` AST Hint，用于执行关联但不改变批准 AST 哈希。

审计只记录查询 ID、规则/拒绝原因和哈希，不记录 SQL、参数值或数据库凭据。

## 4. HDB-042 Query Proxy

内部契约见 `contracts/openapi/huaweidb-query-proxy-internal.v1.yaml` 和
`execute-approved-query.v1.schema.json`。Server 对序列化后的原始请求字节计算 HMAC-SHA256，
传递服务身份、签发时间和签名。Proxy 在反序列化前完成认证，并拒绝过期、超前或重放请求。

认证后 Proxy 仍不信任 Server 自报内容，而是重新执行以下校验：

- 请求/IR/批准 AST 哈希、语义模型和允许策略版本齐全且在有效期内；
- SQL 重新经 Calcite 解析为单条 SELECT，Request ID Hint 精确匹配；
- 实际表、列、函数和参数序号与契约一致；
- 实际表/函数属于部署侧固定白名单，LIMIT、超时、成本和最大行数不超过本地上限。

通过后使用 Hikari 只读连接与 `PreparedStatement` 类型化绑定。会话固定 UTC，连接池禁用多
语句并设置连接/Socket/查询超时。主体、数据域和查询指纹共同参与限流；主体并发数独立限制。
结果缓存键包含主体、域、语义/策略/IR/AST 哈希、参数摘要和掩码模式，防止跨主体或跨策略
复用。查询超时、结果超限、数据库失败均转换为稳定错误码，日志和审计不包含 SQL、参数值或
原始数据库异常。

运行中的 Statement 以 `target_request_id + query_id` 注册。服务调用方可向
`POST /internal/v1/queries/cancel` 发送独立的 `QueryCancellationRequest`，其原始字节同样
必须通过 HMAC、签发时间、有效期和重放校验。Proxy 调用 JDBC `Statement.cancel()`；原执行
线程把驱动异常稳定映射为 `QUERY_CANCELLED`，并由 try-with-resources 关闭 ResultSet、
Statement 和 Connection。执行线程在返回成功前原子关闭注册并检查取消标志，保证取消端点
成功调用与查询成功结果不会同时成立。目标已结束时幂等返回 `204`，不会把取消请求误用于
其他查询。

## 5. 配置、运行与验证

`scripts/init-local-env.ps1` 为 Server 和 Proxy 生成同一服务签名密钥，并把 MySQL 配置严格留在
`.env.query-proxy.local`。Proxy 的部署白名单必须和已发布语义目录对应；策略版本变更时同步
更新 `QUERY_PROXY_ACCEPTED_POLICY_VERSIONS`，不得使用通配配置。

```powershell
./scripts/init-local-env.ps1
$env:MYSQL_ADMIN_PASSWORD = "<local-admin-password>"
./scripts/mysql-provision-readonly.ps1
Remove-Item Env:MYSQL_ADMIN_PASSWORD
./scripts/dev-query-proxy.ps1
```

关键自动化覆盖 Golden SQL/稳定哈希、注入值参数化、同比条件聚合、行列/时间/LIMIT 改写、
多语句和危险函数拒绝、伪造 AST/额外对象拒绝、原始字节 HMAC、过期与重放、JDBC 类型绑定、
超时/超限、限流/并发、缓存隔离、取消竞态和 JDBC 资源释放。完整门禁执行：

```powershell
./scripts/verify.ps1
./scripts/dependency-audit.ps1
./scripts/mysql-verify-readonly.ps1
```

2026-07-28 验收基线为 110 个 Maven 测试（config-security 5、contracts 8、Server 77、
Query Proxy 20），Spotless、Checkstyle、SpotBugs、JaCoCo 80%、Modulith、ArchUnit、294 文件
Secret 扫描、契约漂移、TypeScript、Biome、Next.js 生产构建和 OSS Index 均通过。真实 MySQL
验证 `SELECT` 可用而 DDL/DML/GRANT 被拒绝，PostgreSQL metadata/audit 迁移含 V5 成功。

最新 Proxy JAR 在 `127.0.0.1:18081` 的运行态验证中健康为 `UP`；签名聚合查询返回
`300000`，首次为 `200/cache_hit=false`，同一权限与查询指纹再次执行为
`200/cache_hit=true`。无签名请求返回 `401 SERVICE_AUTHENTICATION_FAILED`；对已结束查询的
两个独立签名取消请求均幂等返回 `204`。

V5 只对本地策略字段引用和版本做前向补偿，不修改已应用的 V3/V4。回滚应用代码不会回滚
迁移；需要撤销时新增补偿迁移，并停止 Proxy/撤销只读账号，不能开放 Server 直连 MySQL。
