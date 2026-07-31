# 本地身份、组织属性与策略决策

## 1. 边界

HDB-010/011 在单体内按 Spring Modulith 划分为 `identity`、`policy`、`audit` 和 `api`
边界。问数、语义、SQL 编译和 Query Proxy 后续只能依赖 `IdentityProvider`、
`SubjectContextAccessor` 和 `PolicyDecisionPoint`，不得读取身份或策略表。

- JWT 只携带 `sub`、`jti` 和 `token_version` 等令牌状态，不携带可信角色、组织或地域。
- 每个受保护请求都从元数据库重新解析用户状态、组织、角色、属性和授权版本。
- 浏览器提交的 `user_id`、角色、组织、地域、密级或未知 JSON 字段会被拒绝，不能成为
  授权依据。
- PDP 默认拒绝。策略、属性或审计不可用时不降级为允许。
- 策略表不保存 SQL、SpEL、MVEL 或脚本，只保存受约束枚举和结构化字段。

## 2. 本地用户与密码

Flyway 只写入三个合成用户的非敏感身份、组织和属性，`password_hash` 初始为空。开发启动
时，应用从 ignored 环境文件读取随机密码并用 BCrypt cost 12 初始化哈希；迁移、源码、
镜像和日志均不包含密码或固定哈希。

| 用户名 | 组织 | 角色 | 地域 | 密级 |
| --- | --- | --- | --- | --- |
| `east_sales_analyst` | 华东销售部 | `SALES_ANALYST` | `EAST` | `INTERNAL` |
| `south_region_manager` | 华南销售部 | `REGION_MANAGER` | `SOUTH` | `CONFIDENTIAL` |
| `data_admin` | 数据治理部 | `DATA_ADMIN` | `GLOBAL` | `RESTRICTED` |

初始化或升级已有本地配置：

```powershell
./scripts/init-local-env.ps1
```

脚本不会覆盖已有 Secret。旧配置缺少身份变量时，只会完整性检查后追加三组随机密码，
终端不打印值。需要登录时将指定密码直接复制到剪贴板：

```powershell
./scripts/copy-local-identity-password.ps1 -User east_sales_analyst
```

若要重置本地种子密码，必须同时重建仅供开发使用的元数据库，避免环境 Secret 与已持久化
哈希失配：先执行 `./scripts/dev-down.ps1 -RemoveVolumes`，删除三份 ignored
`.env.*.local`，再运行 `./scripts/init-local-env.ps1` 和 `./scripts/dev-up.ps1`。该流程会删除
全部本地 PostgreSQL/Redis 开发数据，不能用于共享或正式环境。

## 3. 认证 API

登录请求示例中的密码应来自剪贴板，不写入脚本、Shell 历史或仓库：

```http
POST /auth/dev/login
Content-Type: application/json

{"contract_version":"1.0","username":"east_sales_analyst","password":"<clipboard>"}
```

| 端点 | 鉴权 | 作用 |
| --- | --- | --- |
| `POST /auth/dev/login` | 公开，仅 dev/test 启用 | 校验 BCrypt，签发 token pair |
| `POST /api/v1/auth/refresh` | refresh token | 单次轮换 access/refresh token |
| `POST /api/v1/auth/logout` | Bearer + refresh token | 撤销 refresh token 并提升 token version |
| `GET /api/v1/identity/me` | Bearer | 返回服务器解析的 `SubjectContext` |
| `POST /api/v1/policies/evaluate` | Bearer | 为当前主体评估动作和资源 |

Access token 固定使用 HS256，验证 `typ=at+jwt`、issuer、audience、时间窗口和算法白名单，
默认 15 分钟有效。Refresh token 是 256 位随机不透明值，数据库仅保存 SHA-256；默认 7 天
有效且每次使用后轮换。已轮换 token 再次出现视为重放，系统撤销该主体的 token family 并
提升 token version，使已签发 access token 一并失效。

## 4. PDP 与数据约束

资源名必须属于 `domain:*`、`metric:*`、`dimension:*`、`table:*`、`column:*`，实际请求
不能包含通配符。动作固定为 `QUERY`、`EXPORT`、`SHARE`、`AUDIT`。PDP 顺序固定：

1. 找不到活动策略集时默认拒绝。
2. RBAC 匹配角色、动作和资源；任一显式 `DENY` 优先，无 `ALLOW` 默认拒绝。
3. ABAC 只执行 `EQUALS`、`CLEARANCE_AT_LEAST` 等代码内枚举运算；未知密级拒绝。
4. 合并结构化约束并输出 `PolicyDecision.data_constraints`。

约束冲突规则不可由配置更改：

- 行过滤条件全部保留，由后续 SQL AST Policy 使用 `AND` 组合。
- 同一列掩码按 `LAST4 < HASH < REDACT` 取最严格规则。
- `max_rows`、`max_cost` 取最小值。
- 导出和分享只要 RBAC/ABAC 或任一约束禁止即为禁止。
- 行过滤只包含 `field_id`、`EQ/IN` 和值列表，不承载 SQL 片段。

当前种子策略效果：销售分析师只能查询华东数据、手机号全量遮盖、最多 1000 行且不能
导出/分享；区域经理只能访问华南数据、手机号仅保留末四位、最多 5000 行、可导出但
不能分享；数据管理员可查询各数据域及审计治理域，但客户手机号仍执行 HASH 掩码。

## 5. 缓存、失效与审计

PDP 使用有界 Caffeine 本机缓存，默认最大 10000 项、TTL 5 分钟。键包含主体 ID、
`authorization_version`、组织、角色/属性指纹、策略版本、动作和资源。角色、组织、属性
变更必须与 `authorization_version` 同事务提升；下一请求从数据库解析新版本后不会命中
旧项。策略发布必须生成新 `policy_version`。管理流程还可调用 `invalidateSubject` 或
`invalidateAll` 主动清理。PDP 决策缓存仍是单实例 Caffeine；跨实例一致性依靠每次身份
解析得到的 `authorization_version` 和不可复用的旧缓存键，而不是主动广播。Query Proxy
的结果缓存也在实例内，并额外包含完整授权范围哈希、引擎、语义/策略版本、IR/AST、参数
和掩码。

认证成功/失败、access token 接受/拒绝、授权允许/拒绝、策略版本、稳定 reason code、
行过滤数、掩码数和缓存命中均写入独立 `audit` 数据库。审计写入采用参数绑定和独立短连接
池，不记录密码、JWT、refresh token、原始 SQL或客户端自报属性。认证或策略审计写入失败
时请求失败，不返回未审计的成功结果。

## 6. 企业 IAM 适配器

HDB-081 已提供 `LOCAL`、`OIDC`、`DUAL` 三种 Provider 模式。企业访问令牌只接受 RS256，
固定校验 issuer、audience、JWK Set、`typ`、时间偏差和最大生命周期。外部 subject 增加固定
前缀；角色必须经过白名单映射；组织、region、clearance、`authorization_version` 和
`token_version` 必须来自显式声明。缺失声明、未知角色、未知 issuer 或 Redis 撤销状态不可用
均默认拒绝。

撤销状态存放在共享 Redis。token `jti` 先做 SHA-256 再作为有界 TTL key；主体最低
`token_version` 只允许单调增加。`DATA_ADMIN` 可调用
`POST /api/v1/identity/revocations`，审计只记录是否撤销 token 和版本下限，不记录 `jti`。

`DUAL` 只用于迁移已有本地会话，必须配置 `IAM_DUAL_MODE_DEADLINE`，且本地密码登录保持
关闭。截止时间后本地 JWT、refresh 和 logout 都拒绝；运行中的实例也在每次 JWT 路由时
检查截止时间。切换到 `OIDC` 后，PDP、Query IR、AST Policy 和 Proxy 不发生业务改动。
详细配置和灰度流程见 `multi-engine-cost-and-enterprise-iam.md`。
