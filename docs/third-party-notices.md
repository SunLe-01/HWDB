# Third-Party Dependency Notes

## Spring AI 2.0.0

- **Coordinates:** `org.springframework.ai:spring-ai-starter-model-openai:2.0.0`, managed by
  `org.springframework.ai:spring-ai-bom:2.0.0`.
- **License:** Apache License 2.0.
- **Purpose:** implements the OpenAI-compatible `ChatModel` adapter behind HuaweiDB's own
  `ModelGateway` port and supplies JSON Schema response-format options.
- **Security impact:** this dependency crosses the external model boundary. Provider URL, model,
  API key, timeout, retry, concurrency, and output limits remain server-controlled. Model output is
  untrusted and must pass strict DTO parsing and HDB-030 validation.
- **Alternatives:** a direct HTTP adapter reduces dependencies but would duplicate provider request,
  response, retry, and compatibility behavior. Replacing Spring AI must preserve the `ModelGateway`
  contract and all fail-closed tests.
- **Maintenance:** the version is centrally pinned, scanned by OSS Index, and covered by structured
  output, authorization, and secret-scanning gates.

## Analytical JDBC drivers

- **Coordinates:** `io.trino:trino-jdbc:483` and
  `com.clickhouse:clickhouse-jdbc:0.9.8`.
- **License:** Apache License 2.0.
- **Purpose:** optional runtime adapters for governed Trino and ClickHouse execution. Doris uses
  the existing MySQL-compatible driver.
- **Security impact:** these drivers exist only in Query Proxy. Every route remains service-signed,
  AST-revalidated, domain/function allowlisted, cost-bounded, and connected with read-only
  credentials. A missing driver or unsupported operation fails closed.
- **Maintenance:** versions are centrally pinned and scanned by the repository dependency audit.

## Testcontainers

- **Coordinates:** `org.testcontainers:testcontainers-junit-jupiter`,
  `org.testcontainers:testcontainers-postgresql`, and `org.testcontainers:testcontainers-mysql`,
  managed by the Testcontainers BOM.
- **License:** MIT License.
- **Purpose:** creates isolated PostgreSQL/pgvector-compatible, MySQL, and Redis runtime checks in
  the Maven `e2e` profile; it is not part of the production application image.
- **Security impact:** tests use explicit synthetic credentials and container-local databases. The
  production API still has no MySQL driver or MySQL credential; the Query Proxy boundary is verified
  separately by Compose E2E and security regression.
- **Maintenance:** versions are centrally pinned, subject to dependency auditing, and exercised by
  the `container-integration` CI job.

## Lettuce Redis client

- **Coordinates:** `io.lettuce:lettuce-core`, version managed by Spring Boot dependency management.
- **License:** Apache License 2.0.
- **Purpose:** stores shared enterprise token revocation state for horizontally scaled API instances.
- **Security impact:** token IDs and subject IDs are SHA-256 namespaced before becoming Redis keys;
  values have bounded TTL and Redis failures reject enterprise authentication rather than falling
  back to instance-local state.
- **Maintenance:** covered by the Maven dependency audit and IAM revocation regression tests.

## Lettuce Redis client

- **Coordinates:** `io.lettuce:lettuce-core`, version managed by Spring Boot dependency management.
- **License:** Apache License 2.0.
- **Purpose:** stores shared enterprise token revocation state for horizontally scaled API instances.
- **Security impact:** token IDs and subject IDs are SHA-256 namespaced before becoming Redis keys;
  values have bounded TTL and Redis failures reject enterprise authentication rather than falling
  back to instance-local state.
- **Maintenance:** covered by the Maven dependency audit and IAM revocation regression tests.

本文件记录 HuaweiDB 主动引入、且处于关键运行边界的第三方依赖。完整传递依赖和许可证仍以
Maven/pnpm 锁定结果及制品 SBOM 为准。

## Apache Calcite 1.40.0

- **坐标**：`org.apache.calcite:calcite-core:1.40.0`
- **许可证**：Apache License 2.0
- **来源**：Apache Calcite 官方 Maven Central 制品；版本由根 `pom.xml` 统一锁定。
- **用途**：在 HDB-040 构造 MySQL 方言 SQL AST，在 HDB-041 解析、检查、改写和二次解析，
  在 HDB-042 Query Proxy 独立重解析和核对批准查询。
- **安全影响**：Calcite 是 SQL 结构安全边界。任何解析失败均默认拒绝；不得增加正则、首词
  或字符串检查作为回退执行路径。升级必须重跑 Golden SQL、AST 对抗、对象提取、参数序号、
  行列权限、LIMIT 和 Proxy 二次验证测试。
- **替代方案**：JSqlParser 或自研 AST 均会改变 MySQL 方言行为和安全证明范围；更换需按新
  安全边界重新评审，不能仅按 API 兼容升级。
- **维护**：通过 Maven 依赖锁定、Sonatype OSS Index 和仓库安全扫描持续检查。发现高风险
  漏洞时优先升级到兼容修复版本，并以回归测试证明序列化及拒绝行为未弱化。

本项目未复制 DB-GPT 源码；当前仅参考其领域拆分和产品流程思想，因此没有新增需要归属的
DB-GPT 源文件或修改片段。
