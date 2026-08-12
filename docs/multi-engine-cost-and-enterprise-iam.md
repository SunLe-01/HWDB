# 多引擎、成本治理与企业 IAM

## 1. 信任边界

浏览器不能选择数据源或提交 SQL。Server 依据数据域选择 `engine_id`，将授权范围哈希、
引擎、语义/策略版本、IR/AST 哈希、对象、参数、行数和逻辑成本写入
`ExecuteApprovedQuery`，再对精确 JSON 字节做 HMAC。Query Proxy 在反序列化前验证服务
签名，随后独立验证引擎能力和 SQL AST。API 进程不持有分析库凭据。

## 2. 引擎注册与路由

Query Proxy 支持 `MYSQL`、`DORIS`、`TRINO`、`CLICKHOUSE`。每个引擎必须声明唯一
`engine-id`、唯一 `data-source-id`、支持的数据域、表/函数白名单、只读凭据、连接/查询
超时、池大小、行数上限、单查询成本和每分钟成本。示例部署覆盖配置：

```yaml
huaweidb:
  query-proxy:
    default-engine-id: mysql-primary
    engines:
      - engine-id: mysql-primary
        type: MYSQL
        data-source-id: mysql-retail-ro
        datasource-url: jdbc:mysql://mysql:3306/retail
        datasource-username: query_readonly
        datasource-password: ${MYSQL_QUERY_PASSWORD}
        supported-domains: [retail_sales]
        allowed-tables: [retail.sales_orders, retail.sales_order_items]
        allowed-functions: [COUNT, SUM, AVG]
        connection-timeout: 5s
        query-timeout: 30s
        maximum-pool-size: 4
        maximum-rows: 10000
        maximum-cost: 1000000
        maximum-cost-per-minute: 10000000
      - engine-id: trino-primary
        type: TRINO
        data-source-id: trino-retail-ro
        datasource-url: jdbc:trino://trino:8443/retail
        datasource-username: query_readonly
        datasource-password: ${TRINO_QUERY_PASSWORD}
        supported-domains: [retail_sales]
        allowed-tables: [retail.sales_orders, retail.sales_order_items]
        allowed-functions: [COUNT, SUM, AVG]
        connection-timeout: 5s
        query-timeout: 30s
        maximum-pool-size: 4
        maximum-rows: 10000
        maximum-cost: 1000000
        maximum-cost-per-minute: 10000000
```

Server 的 `huaweidb.query-proxy.domain-engine-routes` 必须只指向 Proxy 已注册引擎。未知引擎、
越域路由、超出引擎表/函数白名单或成本上限均以稳定错误码拒绝。Doris 使用 MySQL 兼容
驱动/方言；Trino 和 ClickHouse 使用各自 JDBC 驱动与 Calcite 方言。

方言转换不等于函数语义等价。每个引擎使用独立函数白名单，只有 Golden Query 在真实目标
版本上验证过的函数才能启用。新增函数、升级引擎或 JDBC 驱动时，必须比较列类型、NULL、
时区、整数/小数、排序、聚合和 LIMIT 结果。

## 3. 预聚合与缓存

预聚合不能在 Proxy 中透明替换表名或字符串改写 SQL。应在语义目录中把物化视图/聚合表
注册为新的受治理 dataset，声明粒度、指标、维度、Join Graph 和物理表映射，发布新的
`semantic_model_version`，再由确定性编译器生成 SQL。该路径继续经过 PDP、IR 校验、AST
Policy、Proxy 对象白名单和审计，回滚时恢复旧语义版本。

实例内语义结果缓存键包含主体、授权范围哈希、域、引擎、语义版本、策略版本、IR 哈希、
规范 AST 指纹、参数、最大行数和掩码输出。`query_id` 不进入键，因此等价请求可复用；返回
时内层/外层 `query_id` 都重绑定为当前查询。授权、策略、语义、引擎或脱敏变化必然隔离。
缓存命中仍计入 QPM 和主体并发，但不扣分析引擎扫描成本。

## 4. 成本、排队和指标

准入顺序固定为：QPM -> 主体并发排队 -> 缓存查询 -> 执行成本预留 -> JDBC 执行。排队超时
不会扣成本，缓存命中不会扣成本。成本是 Server 从确定性 Query IR 得到的逻辑估算值，
Proxy 同时执行签名上限、全局上限、引擎上限和每主体/引擎分钟窗口检查。它不是数据库账单；
生产校准应将 `estimated_cost` 与引擎返回的 scanned rows/bytes 对比后版本化调整模型。

Grafana 面板位于 `infra/grafana/dashboards/query-governance.json`。指标按 `engine_id` 观察
延迟、结果行数、扫描行数、缓存命中和逻辑成本。禁止加入 subject、SQL、参数或 token 等
高基数/敏感标签。

## 5. OIDC 配置

`IDENTITY_PROVIDER_MODE=OIDC` 时必须设置 `DEVELOPMENT_SESSION_ENABLED=false`，并提供：

```dotenv
IAM_OIDC_ISSUER=https://iam.example.invalid
IAM_OIDC_JWK_SET_URI=https://iam.example.invalid/.well-known/jwks.json
IAM_OIDC_AUDIENCE=huaweidb-api
IAM_OIDC_SUBJECT_PREFIX=corp-
IAM_OIDC_SUBJECT_CLAIM=sub
IAM_OIDC_ORGANIZATION_CLAIM=organization_id
IAM_OIDC_ROLES_CLAIM=roles
IAM_OIDC_AUTHORIZATION_VERSION_CLAIM=authorization_version
IAM_OIDC_TOKEN_VERSION_CLAIM=token_version
IAM_OIDC_REGION_CLAIM=region
IAM_OIDC_CLEARANCE_CLAIM=clearance
IAM_OIDC_MAXIMUM_TOKEN_LIFETIME=15m
IAM_OIDC_ACCEPTED_TOKEN_TYPES=at+jwt,JWT
```

角色映射和属性 claim 映射应在环境专用 Spring 配置中显式维护。外部角色未映射时整个身份
拒绝，不得把任意 IAM group 直接当作 HuaweiDB 角色。`authorization_version` 在组织、角色、
属性变化时必须提升；`token_version` 在主体级撤销时必须提升。JWK 轮换由 Nimbus JWK Set
缓存处理，IAM 必须保留旧 key 至已签发短期 token 过期。

## 6. 撤销、灰度与回滚

`POST /api/v1/identity/revocations` 仅允许 `DATA_ADMIN`。请求可提交 token `jti` 及过期时间，
也可提交主体最低 token version。Redis 不可用时 OIDC 校验默认拒绝，不回退到本机缓存。

迁移顺序：

1. 在隔离环境验证 issuer/audience/JWK、角色/属性映射和本地身份等价策略矩阵。
2. 设为 `DUAL`、关闭开发角色会话，并设置短期 `IAM_DUAL_MODE_DEADLINE`。
3. 观察认证拒绝、策略决策、撤销延迟和问数 Golden Query；不扩大角色映射。
4. 截止前切到 `OIDC`，撤销残余本地 refresh family，保留配置与审计证据。
5. 只有在截止前且确认企业 IAM 故障时才能回滚 `LOCAL`；回滚不得放宽策略或数据约束。

截止后运行中的实例拒绝本地 JWT，refresh/logout 也不能延长本地会话；过期 DUAL 配置在
启动时失败。SAML 身份源应由企业身份网关转换为同一受约束 OIDC token，不在业务服务中
引入第二套 assertion 解析和授权语义。

## 7. 验证

```powershell
./scripts/mvnw.ps1 -q -pl 'apps/server,apps/query-proxy' -am test
./scripts/security-regression.ps1
./scripts/verify.ps1
./scripts/dependency-audit.ps1
```

真实 Trino/ClickHouse/Doris 的兼容性必须在对应版本的隔离环境执行 Golden Query；仓库中的
H2/Mock 单元测试只能证明路由、方言序列化、白名单和失败关闭，不能替代真实引擎验收。
