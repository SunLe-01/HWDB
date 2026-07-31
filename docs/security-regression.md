# Golden Query、策略与安全回归

## 1. 目标与边界

HDB-070 把 HDB-011、HDB-030、HDB-040、HDB-041 和 HDB-042 的确定性安全行为固化为
发布门禁。测试不调用外部模型、真实用户数据或生产数据库，也不把 Prompt 的主观质量当作
授权依据。

回归链路分为四个可定位阶段：

| 阶段 | 受测边界 | 失败含义 |
| --- | --- | --- |
| `IR` | 录制 IR -> 结构/语义/时间/Join/权限/限制校验 | 结构化意图不能进入编译器 |
| `POLICY` | 主体 + 动作 + 资源 -> RBAC/ABAC 与数据约束 | 请求被拒绝或约束与种子策略漂移 |
| `AST` | 已验证 IR -> 白名单 SQL -> AST 权限改写/再解析 | SQL 对象、函数、参数或改写不满足安全策略 |
| `PROXY` | HMAC 请求 -> Proxy 二次校验 | 服务身份或批准查询不能跨越执行边界 |

失败断言包含 `[IR|POLICY|AST|PROXY] case-id`。JUnit XML 和控制台报告由 CI 保留 14 天。

## 2. 版本化夹具

中央夹具位于 `test-fixtures/security-regression/v1`，通过 Maven test resource 同时加载到
Server 和 Query Proxy：

- `golden-queries.v1.json`：4 个用户问题，记录主体、授权检索资产、确定性 IR、澄清/拒绝、
  策略、SQL 特征与结果展示约束；
- `policy-matrix.v1.json`：15 个角色/组织/地域/密级/动作组合，包含表列直访默认拒绝、行过滤、
  列掩码、成本、行数、导出、分享和审计；
- `ast-adversarial.v1.json`：10 个注释、多语句、CTE、UNION、危险函数、外部文件函数、额外表、
  重复别名、DML 和超大 LIMIT 样本；
- `proxy-adversarial.v1.json`：10 个服务身份、原始字节签名、重放、时间窗、AST 哈希、声明对象、
  Request ID Hint、策略版本、LIMIT 和参数序号样本；
- `suite-manifest.v1.json`：套件版本、夹具修订、阶段集合和换行规范化 SHA-256。

`SecurityRegressionFixtureIntegrityTests` 会拒绝缺失/未登记文件、哈希漂移、重复 case ID、非
确定性 Provider、非零温度、凭据形态和禁止的 SQL/凭据/结果行字段。夹具只能使用合成主体和
脱敏业务名称。

## 3. Golden Query 执行方式

`golden-queries.v1.json` 中的模型输出是 `deterministic-stub` 在固定 Prompt 版本下的录制 IR，
温度为 `0`。测试使用专用合成语义目录验证：

1. `DeterministicQueryIrValidator` 只接受授权资产；指标歧义产生结构化澄清，未授权毛利率统一
   返回 `ASSET_UNAVAILABLE`。
2. 有效 IR 由 `DeterministicQueryCompiler` 从 `sales_orders -> customers -> regions` Join
   Graph 和字段/公式白名单构造参数化 SQL。
3. `DeterministicSqlPolicyEnforcer` 注入行过滤、时间半开区间、列掩码、强制 LIMIT 和 Request
   ID Hint，并重新解析、重新核对 AST。
4. 测试断言参数类型/顺序、允许和禁止 SQL 特征、规则命中、掩码输出、行数/成本边界与哈希，
   不连接 MySQL，也不保存结果数据。

真实模型评测必须独立记录 Provider、Base URL 标识、模型、Prompt 版本、温度和日期，可用于
质量趋势但不能替代本套 CI。外部服务不可用时，确定性安全门禁仍必须完整运行。

## 4. 权限和攻击回归

权限矩阵直接使用测试 Profile 中 Flyway `metadata/V2+V3` 的实际种子策略。允许结果精确断言
原因码、行过滤字段/值、列掩码字段/类型、最大行数、最大成本、导出和分享；拒绝结果必须是
显式拒绝、ABAC 条件拒绝或默认拒绝之一。测试绑定真实 `RequestContext`，因此审计路径也不能
绕过请求关联。

AST 对抗样本按 Calcite 的最早确定性阶段锁定原因。允许样本仍必须得到强制 `LIMIT 10`；拒绝
样本精确区分 `PARSE_FAILED`、`STATEMENT_NOT_ALLOWED`、`FUNCTION_NOT_ALLOWED` 和
`OBJECT_MISMATCH`，禁止改成“抛出任意异常即可”。

Proxy 每例使用固定时钟和合成 HMAC Secret。认证测试重新签名原始请求字节；重验测试基于合法
`ExecuteApprovedQuery` 单变量变异。生产类的 package 可见固定时钟构造器没有为测试而放宽。

## 5. 执行与报告

本地专项回归：

```powershell
./scripts/security-regression.ps1
```

完整门禁：

```powershell
./scripts/verify.ps1
./scripts/dependency-audit.ps1
```

普通 Maven `verify` 会自然执行所有回归；专项脚本和 CI job 只是提供更快的安全失败定位，不能
替代主门禁。GitHub Actions 的 `security-regression` job 始终执行并以 `if: always()` 上传所有
模块的 `target/surefire-reports`。

## 6. 变更与 Review

新增或修改案例时必须：

1. 一次只改变一个安全变量，保留稳定、可读的 kebab-case case ID；
2. 先用真实确定性边界确认最早拒绝原因，禁止为了通过测试放宽成任意错误；
3. 更新对应 JSON、增加 `fixtureRevision`，重新计算换行规范化 SHA-256；
4. 运行专项回归、完整 `verify`、Secret 扫描和依赖审计；
5. 由策略/数据平台 Reviewer 检查允许用例，由安全 Reviewer 检查拒绝用例、敏感数据和绕过路径。

若契约含义不兼容，创建 `v2` 目录并保留 `v1` 的读取/迁移策略，不直接重写历史含义。真实安全
缺陷的最小复现样本应归入相应对抗库，且不得包含生产 SQL、凭据或查询结果。
