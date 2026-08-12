# 语义目录、Join Graph 与 Query IR 校验

## 1. 范围与安全边界

HDB-020/030 在 `apps/server` 内新增 `semantic` 与 `queryir` 两个 Spring Modulith 模块，并在
`contracts` 发布跨端 v1 契约。本阶段解决“允许问什么”和“候选意图是否确定、合法、已授权”，
不生成 SQL、不连接 MySQL、不调用模型，也不执行查询。

- `semantic` 只读取 PostgreSQL `metadata` schema 中已发布的目录快照。
- `queryir` 只接受强类型 `QueryIr`，输出确定的三态 `QueryValidationResult`。
- 模型、浏览器和检索器只能看到已按主体授权裁剪的目录，不能读取原始目录。
- 未知资产和未授权资产统一表现为 `ASSET_UNAVAILABLE`，避免通过错误差异探测资产。
- SQL 白名单编译、Calcite AST Policy 和 Query Proxy 执行分别由 HDB-040/041/042 实现。

```mermaid
flowchart LR
    A[Bearer Token] --> B[SubjectContext]
    C[QueryIr candidate] --> D[QueryIrValidator]
    B --> E[SemanticCatalogService]
    F[(metadata PostgreSQL)] --> E
    G[PolicyDecisionPoint] --> E
    E --> H[AuthorizedSemanticCatalog]
    H --> D
    D --> I{Validation status}
    I -->|VALID| J[Normalized IR + SHA-256]
    I -->|CLARIFICATION_REQUIRED| K[ClarificationRequest]
    I -->|REJECTED| L[Stable reason code]
    D --> M[(audit PostgreSQL)]
```

## 2. 版本化语义目录

Flyway `metadata/V4__create_semantic_catalog.sql` 建立以下受治理对象：

| 对象 | 作用 |
| --- | --- |
| `semantic_domains` | 数据域、负责人、密级和状态 |
| `semantic_model_versions` | 目录版本、语义版本和发布状态 |
| `semantic_datasets` / `semantic_fields` | 逻辑数据集到物理 catalog/schema/object/field 的映射 |
| `semantic_metrics` | 指标类型、聚合、单位、默认时间维度、密级和公式根节点 |
| `semantic_metric_formula_nodes` | 受限、结构化的指标公式 AST |
| `semantic_dimensions` / `semantic_enum_*` | 维度、时间语义和受控枚举 |
| `semantic_metric_dimensions` | 指标允许使用的维度 |
| `semantic_metric_datasets` | 计算指标必须访问的数据集闭包 |
| `semantic_terms` | 指向已登记资产的业务术语 |
| `semantic_joins` | 数据集间允许的字段连接与基数 |

首个快照为 `retail-sales-v1` / `1.0.0` / `PUBLISHED`，包含销售额、订单数、客单价、
退款额、毛利额和毛利率六个指标，以及 5 个维度和 7 条 Join。发布后的版本及其子表由
数据库触发器禁止 `UPDATE`/`DELETE`；新口径必须发布新版本，不能原地改变历史查询含义。
V4 已应用到本地 PostgreSQL，后续结构增强必须新建 V5，不得修改 V4 checksum。

### 2.1 指标公式 AST

公式只允许 `FIELD`、`METRIC`、`CONSTANT`、`AGGREGATE`、`ADD`、`SUBTRACT`、
`MULTIPLY` 和 `DIVIDE` 节点。`MetricFormulaValidator` 在目录对外可见前验证：

1. 节点字段与节点类型的形状完全匹配。
2. 根节点存在，子节点引用完整，且所有节点均能从根到达。
3. 单指标公式图无环。
4. 跨指标引用必须存在，且指标依赖图无环。

公式不是自由 SQL、脚本或表达式字符串。后续 HDB-040 只能把这些已验证节点编译为白名单
SQL AST。

## 3. 授权目录裁剪

`SemanticCatalogService.loadAuthorizedCatalog()` 的顺序固定如下：

1. 按 `semantic_model_version` 读取 `PUBLISHED` 快照；缺失时失败关闭。
2. 验证全量指标公式图；无效目录不对外提供。
3. 对 `domain:*` 执行 PDP，并比较主体 `data_clearance` 与数据域密级。
4. 按密级筛选数据集；指标所依赖的所有数据集都必须可见。
5. 分别对每个 `metric:*` 和 `dimension:*` 执行 PDP，且策略版本必须与数据域决策一致。
6. 从指标中移除不可见维度及不可见默认时间维度。
7. 按可见资产闭包裁剪枚举、术语、数据集和 Join。

任何阶段失败均不返回部分原始对象。授权过滤发生在 Query IR 的资产存在性检查之前，所以
调用者无法根据目录内容、公式、术语、Join 或错误码区分“从未存在”和“存在但未授权”。

目录接口为：

```http
GET /api/v1/semantic/catalog?version=retail-sales-v1
Authorization: Bearer <access-token>
```

响应使用 `Cache-Control: no-store`。分析师只会看到 INTERNAL 资产；更高密级主体仍需同时
通过相应资源的 PDP，密级本身不构成授权。

## 4. Join Graph

`JoinGraph` 只使用已授权目录中的 `semantic_joins`，不根据数据库外键、表名或模型建议临时
推导 Join。构造时会拒绝引用不可见数据集的边；求解时对数据集和边稳定排序，并使用 BFS
选择可复现的最短路径。

- 单数据集查询返回空 Join 路径。
- 任一数据集未知或不可见时返回无路径。
- 多数据集不连通时返回无路径，校验器输出 `JOIN_PATH_UNAVAILABLE`。
- 基数随 Join 契约传递，为后续 SQL 编译和成本/放大风险检查提供依据。

## 5. Query IR v1

权威契约位于 `contracts/jsonschema/query-ir.v1.schema.json`，并同步到 Java record、OpenAPI、
兼容性基线和生成的 TypeScript 类型。v1 在原有字段上增加可选的：

- `domain_ids`
- `time_range`
- `comparison`
- `sorts`
- `top_n`
- `confidence`
- `clarification_state`
- `ambiguities`

旧的 8 参数 Java 构造器仍保留兼容行为。契约不携带 SQL、物理表名、数据库连接信息或任意
JSON 对象。

## 6. 确定性校验流水线

`DeterministicQueryIrValidator` 按固定顺序执行：

1. Bean Validation、版本、空值、重复资产和集合上限检查。
2. 加载授权目录；先建立可见边界，再检查候选资产。
3. 校验数据域、语义版本和显式歧义，必要时返回澄清。
4. 检查指标、维度及“指标可用维度”关系。
5. 检查过滤字段、操作符、参数数量、类型和枚举值。
6. 检查时间字段、时区、起止关系以及周/月/季度/年的完整日历边界。
7. 检查比较、排序和 TopN 约束。
8. 通过授权后的 Join Graph 验证所需数据集连通性。
9. 应用 PDP `max_rows`，禁止候选 `limit` 放大权限。
10. 稳定排序和规范化类型值，序列化后计算 SHA-256 IR 哈希。

同一语义输入即使指标、维度、过滤或排序的提交顺序不同，也会得到相同规范化 IR 和 64 位
小写十六进制哈希。无效类型、时区或数字解析均失败关闭。

## 7. 三态结果与审计

`POST /api/v1/query-ir/validate` 返回：

| 状态 | 含义 | 典型 reason code |
| --- | --- | --- |
| `VALID` | 可进入后续确定性 SQL 编译 | `IR_VALID` |
| `CLARIFICATION_REQUIRED` | 信息不足或存在显式歧义，不猜测默认值 | `TIME_RANGE_REQUIRED`、`DOMAIN_REQUIRED`、`MULTIPLE_DOMAINS` |
| `REJECTED` | 结构、授权、类型、时间、Join 或限制不合法 | `ASSET_UNAVAILABLE`、`FILTER_TYPE_INVALID`、`TIME_RANGE_INVALID`、`JOIN_PATH_UNAVAILABLE`、`LIMIT_EXCEEDS_POLICY` |

审计事件只记录候选 IR 哈希、规范化 IR 哈希、结果、语义版本、策略版本和 reason code；不记录
自然语言问题、过滤值、完整 IR、SQL 或目录中不可见的资产。候选无效时也使用可复现哈希关联
审计链路。

## 8. 测试与运行边界

- 单元测试覆盖目录裁剪、公式节点/指标依赖环、稳定 Join、三态校验、时间/枚举/权限和稳定哈希。
- 契约测试覆盖 JSON Schema、Java、OpenAPI、兼容基线和 TypeScript 生成漂移。
- `application-test.yml` 将 H2 Flyway target 固定为 V3，因为 H2 不支持 V4 的 PostgreSQL
  `plpgsql` 不可变触发器；该差异由测试锁定。
- V4 必须在真实 PostgreSQL 上验收。已验证空库迁移、发布快照、策略 `local-v2`、6 个指标、
  7 条 Join、发布对象不可变触发器、目录权限差异、IR 三态、稳定哈希和审计事件。

常规门禁：

```powershell
./scripts/verify.ps1
./scripts/dependency-audit.ps1
./scripts/scan-secrets.ps1 -AllFiles
```

本地黑盒验收需要先运行 `./scripts/dev-up.ps1`，再通过开发角色会话取得短期 access token。不得把
密码或 token 写入文档、脚本、测试夹具或 shell 历史。
