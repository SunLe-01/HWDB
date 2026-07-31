# 配置、Secret 与本地基础设施

## 1. 进程配置边界

| 文件 | 注入进程 | 允许内容 | 禁止内容 |
| --- | --- | --- | --- |
| `.env.server.local` | API | PostgreSQL、Redis、LLM、JWT、服务密钥、Proxy 地址 | MySQL URL、账号、密码 |
| `.env.query-proxy.local` | Query Proxy | MySQL 只读连接、服务密钥 | LLM、JWT、元数据/审计数据库密码 |
| `.env.compose.local` | Docker Compose CLI | 开发栈变量替换 | 生产 Secret、真实客户数据 |

三个文件由 `scripts/init-local-env.ps1` 一次生成，全部被 Git 忽略。脚本在文件不完整时拒绝
覆盖，避免部分重新生成导致服务密钥或数据库密码不一致。Java 进程不自动扫描 `.env`，由
对应启动脚本显式加载允许的文件，因此 API 进程不会继承 Query Proxy 的 MySQL 凭据。

已有三份文件缺少 HDB-010 本地身份变量时，初始化脚本只在完整性检查通过后追加三组随机
种子密码，不覆盖其他 Secret，也不在终端打印密码。用户、剪贴板读取和重置流程见
`docs/identity-and-policy.md`。

## 2. 启动校验与日志

- API 使用 `HuaweiDbProperties`，Query Proxy 使用 `QueryProxyProperties`；二者均使用
  `@ConfigurationProperties`、Bean Validation 和额外安全策略校验。
- Secret 至少满足长度、弱口令和字符多样性要求；配置对象的 `toString()` 与 Jackson JSON
  序列化只输出 `[REDACTED]`。
- PostgreSQL、Redis、LLM 和服务地址限定允许的协议，连接/读取超时具有上下界。staging
  Profile 要求 HTTPS Query Proxy 地址并拒绝任何非明确 `false` 的调试配置。
- `RedactingJsonEncoder` 输出单行 JSON，只允许 `request_id`、`trace_id`、`subject_id` 三个
  MDC 字段，并掩码 Authorization、Cookie、API Key、密码、Token、JDBC 密码、邮箱和手机号。
- Actuator 只暴露 `health`、`info`；健康详情不回显数据库或配置内部信息。

Server 通过 `QUERY_PROXY_ENDPOINT`、`QUERY_PROXY_SERVICE_IDENTITY` 和
`QUERY_PROXY_REQUEST_TTL` 配置内部调用。Server 与 Proxy 共享 `SERVICE_SIGNING_KEY`，但
只有 Proxy 获得 MySQL 密码。每个请求对原始 JSON 字节签名，Proxy 通过
`QUERY_PROXY_TRUSTED_SERVICE_IDENTITY`、时间窗和重放缓存验证，不接受浏览器认证。

## 3. PostgreSQL、Redis 与迁移

`scripts/dev-up.ps1` 执行以下固定顺序：

1. 启动 pgvector PostgreSQL 和 Redis，等待 PostgreSQL 健康。
2. 使用数据库所有者账号分别对 `huaweidb_metadata` 和 `huaweidb_audit` 执行 Flyway。
3. 构建并启动 API/Web，等待其健康端点。

脚本优先使用 Windows Docker；若不可用，则使用 `HUAWEIDB_WSL_DISTRO` 指定的 WSL2
发行版，默认值为 `Ubuntu-24.04`。WSL 模式只把仓库所在本地磁盘路径转换为 `/mnt/<drive>`，
不会复制 Secret 或生成第二套 Compose 配置。`dev-up.ps1` 会启动隐藏的项目专属 keepalive，
防止短命 `wsl.exe` 调用结束后 WSL 挂起 Docker；PID 只写入被忽略的 `.tools`，并由
`dev-down.ps1` 精确停止。

`metadata` 是 PostgreSQL/Redis/API 的内部通信网络；PostgreSQL 和 Redis 同时接入专用
`loopback` bridge，使 Docker 能把端口发布到宿主 `127.0.0.1`。`frontend` 只连接 API/Web，
用于本机端口发布及 API 访问模型端点。全部端口仍显式绑定回环地址，不接受局域网连接。
若默认 PostgreSQL `5432` 或 Redis `6379` 已被占用，只在被忽略的本地环境文件中同步修改
`POSTGRES_PORT`/`REDIS_PORT` 与对应 URL，不要修改容器内部的标准端口。

PostgreSQL 初始化两个非超级用户角色，默认撤销 `public` Schema 创建权限。Hibernate
`ddl-auto` 固定为 `validate`。Redis 关闭默认用户并使用 ACL 账号，移除危险命令类别。

## 4. MySQL 最小权限

`infra/mysql/authorized-objects.txt` 是 HDB-003 的授权白名单。创建脚本只对清单中的 16 个
现有表逐表授予 `SELECT`，账号限制为 `huaweidb_query_ro@127.0.0.1`，并限制最大连接数。
验证脚本要求：

- `SELECT COUNT(*) FROM sales_orders` 成功；
- Grant 只包含 `USAGE` 和清单对象的 `SELECT`；
- 零行 INSERT/UPDATE/DELETE、临时表 DDL 和 GRANT 全部被 MySQL 拒绝。

Query Proxy 的 Hikari 池同时设置 `readOnly=true`、禁用多语句、启用服务端预编译并限制连接
数和 Socket 超时。数据库权限是最终安全边界，连接池只读标记不是授权替代品。

HDB-042 还要求部署侧显式配置 `QUERY_PROXY_ALLOWED_TABLES`、
`QUERY_PROXY_ALLOWED_FUNCTIONS` 和 `QUERY_PROXY_ACCEPTED_POLICY_VERSIONS`。这些值是独立于
请求内容的本地白名单，必须随已发布语义目录/策略迁移同步更新，禁止设置通配符。连接、查询、
签名、请求寿命、缓存、池大小、行数、成本、速率和主体并发上限均由 `.env.example` 中对应的
`QUERY_DATASOURCE_*`/`QUERY_PROXY_*` 变量控制。`scripts/init-local-env.ps1` 可幂等补齐新增的
非 Secret 变量，不覆盖已有本地 Secret。

内部执行契约独立发布于 `contracts/openapi/huaweidb-query-proxy-internal.v1.yaml`，不混入面向
浏览器的 `huaweidb-api.v1.yaml`。详细重验证和缓存隔离规则见
`docs/query-compilation-sql-policy-and-proxy.md`。

## 5. 失败、回滚与重置

- 配置缺失、Profile 不匹配、弱 Secret、非法协议或超时范围错误会阻止进程启动。
- 迁移失败时 API 不应启动；修复迁移后重新执行 `scripts/db-migrate.ps1`，不得使用 Hibernate
  自动更新或手工改 Flyway 历史表绕过。
- 回滚应用代码不会自动回滚数据库。当前 V1 只创建独立基线 Schema/表；开发环境可通过
  `scripts/dev-down.ps1 -RemoveVolumes` 明确重置，生产迁移必须新增补偿版本。
- 撤销 MySQL 接入时，以管理员执行
  `DROP USER 'huaweidb_query_ro'@'127.0.0.1'`；不要修改或删除分析库业务表。
- Docker 不可用时，Compose/PostgreSQL/Redis/Flyway 容器验收视为未执行，不能用 H2 单测
  替代。MySQL 权限验证和 Java 确定性测试仍可独立执行。
