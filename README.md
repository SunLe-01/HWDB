# HuaweiDB

HuaweiDB is a Java-based internal intelligent data-query platform. The project uses deterministic
Query IR, semantic governance, policy-aware SQL AST validation, and a controlled Query Proxy.

HDB-001 through HDB-004 provide the engineering, configuration, local infrastructure, and shared
contract/request-correlation baseline. HDB-010/011 add local identity and deterministic RBAC/ABAC;
HDB-020/030 add an authorized semantic catalog, Join Graph, and deterministic Query IR validation.
HDB-040/041/042 add deterministic SQL compilation, Calcite AST policy enforcement, and the isolated
Query Proxy. HDB-070 locks Golden Query, permission, AST, and Proxy behavior into deterministic
security regression. HDB-021/031 add allowlisted Schema synchronization, authorization-first
retrieval, and Spring AI structured Query IR generation. HDB-050/051 add the controlled query state
machine, subject-isolated BFF/SSE boundary, and the interactive Web query workspace. HDB-060 adds
correlated audit evidence, OpenTelemetry/Micrometer signals, audit retention, and protected audit
search; HDB-071 adds Testcontainers, deterministic Compose E2E, load validation, and fault drills.
HDB-080 adds signed multi-engine routing, dialect-aware Proxy execution, authorization-isolated
semantic result caching, cost/rate/concurrency admission, and governance metrics. HDB-081 adds
RS256 enterprise OIDC, explicit claim mapping, shared token revocation, and deadline-bounded dual
provider migration.

## Technology Baseline

- Java 21 LTS
- Spring Boot 4.0.7 and Spring Modulith 2.0.7
- Spring AI 2.0.0 with an OpenAI-compatible `ChatModel`
- Maven Wrapper 3.9.16
- Next.js 16.2.12, React 19.2.4, TypeScript, and pnpm 11.17.0
- Spotless, Checkstyle, SpotBugs, JaCoCo, ArchUnit, Biome, and Sonatype OSS Index

## Prerequisites

- Git 2.40+
- JDK 21, or a local JDK under `.tools/jdk-21/<distribution>`
- Node.js 24 and Corepack
- PowerShell 7 or Windows PowerShell 5.1 for local scripts
- Docker Desktop with Compose v2, or Docker Engine in `Ubuntu-24.04` WSL2
- MySQL 8 with the existing `dbgpt_retail_analytics` test database

The repository includes Maven Wrapper; a system Maven installation is not required. Local tools and
all `.env` files are ignored by Git.

## Install

```powershell
corepack pnpm install --frozen-lockfile
git config core.hooksPath .githooks
./scripts/mvnw.ps1 -q test
```

After the lockfile exists, `./scripts/bootstrap.ps1` performs the same baseline installation and hook
configuration.

## First Local Start

Generate ignored, process-specific local configuration files:

```powershell
./scripts/init-local-env.ps1
```

Provision and verify the dedicated MySQL account. Set `MYSQL_ADMIN_PASSWORD` only for this command,
or omit it and enter the password through the secure prompt:

```powershell
$env:MYSQL_ADMIN_PASSWORD = "<local-admin-password>"
./scripts/mysql-provision-readonly.ps1
Remove-Item Env:MYSQL_ADMIN_PASSWORD
```

Start PostgreSQL, Redis, run both Flyway migrations, and start API/Web:

```powershell
./scripts/dev-up.ps1
```

Run the isolated Query Proxy in a second terminal:

```powershell
./scripts/dev-query-proxy.ps1
```

- Web: `http://127.0.0.1:3000`
- Server status: `http://127.0.0.1:8080/api/v1/status`
- Server health: `http://127.0.0.1:8080/actuator/health`
- Query Proxy health: `http://127.0.0.1:8081/actuator/health`

Stop Compose services with `./scripts/dev-down.ps1`. Passing `-RemoveVolumes` also removes local
PostgreSQL and Redis data and should only be used for an intentional reset.

In WSL mode, `dev-up.ps1` keeps the selected distribution active with a project-owned PID under
`.tools`; `dev-down.ps1` removes that keepalive. If host ports `5432` or `6379` are already occupied,
override `POSTGRES_PORT`/`REDIS_PORT` and the matching URLs only in the ignored local environment
files.

The generated model URL/key are nonfunctional local placeholders. Replace them only in the ignored
`.env.server.local` and `.env.compose.local` files before using structured IR generation.

## Verify

```powershell
./scripts/verify.ps1
./scripts/security-regression.ps1
./scripts/dependency-audit.ps1
```

`verify.ps1` runs the local secret scan, Maven tests/static analysis/module-boundary checks, Web
format/lint/tests/type checks, generated-contract drift and TypeScript checks, and the production Web
build.
Dependency auditing is separate because it requires current external vulnerability data.
`security-regression.ps1` runs the focused, version-locked IR, policy, AST, and Proxy suite; ordinary
Maven `verify` still executes the same tests as part of the main release gate.

For Docker-backed integration, deterministic E2E, the declared load baseline, and failure recovery
validation, see `docs/observability-and-e2e.md`. The executable entry points are:

```powershell
./scripts/mvnw.ps1 -q -Pe2e -pl tests/integration -am verify
./scripts/e2e.ps1 -KeepRunning
./scripts/load-test.ps1
./scripts/fault-drill.ps1
```

The API returns validated `X-Request-ID` and `X-Trace-ID` headers on every request. Versioned status
responses include the same request ID. API failures use `application/problem+json` with stable error
codes and sanitized details. See `docs/shared-contracts-and-request-context.md` for generation,
compatibility, propagation, and error-handling rules.

Local development authentication now resolves organization, roles, region, and clearance on the
server before evaluating deterministic RBAC/ABAC constraints. See `docs/identity-and-policy.md` for
the synthetic users, clipboard-only password flow, token lifecycle, policy semantics, and cache
invalidation rules.

Authenticated clients can read their authorization-filtered semantic snapshot at
`GET /api/v1/semantic/catalog?version=retail-sales-v1` and validate a typed candidate at
`POST /api/v1/query-ir/validate`. See `docs/semantic-catalog-and-query-ir.md` for the versioned
catalog, formula AST, Join Graph, deterministic validation order, clarification states, stable hash,
and audit behavior.

Data administrators can synchronize the allowlisted physical Schema at
`POST /api/v1/schema/synchronize?version=retail-sales-v1`. Authenticated users can generate a
strictly structured and deterministically validated candidate at `POST /api/v1/query-ir/generate`.
This endpoint does not execute SQL. See `docs/schema-rag-and-model-gateway.md` for authorization,
retrieval, model configuration, failure, and audit behavior.

Validated IR can now be compiled from semantic whitelists, rewritten through Calcite AST policy, and
sent over the HMAC-authenticated internal Query Proxy contract. See
`docs/query-compilation-sql-policy-and-proxy.md` for the trust boundaries,
deterministic transformations, deployment allowlists, execution controls, and verification commands.

Authenticated users can submit a natural-language question at `POST /api/v1/queries`, follow its
authorized event stream, answer server-issued clarification, cancel execution, inspect typed
table/chart results, and export only after a fresh backend policy decision. The Web at
`http://127.0.0.1:3000` provides the complete workflow. See
`docs/query-orchestration-and-web.md` for state transitions, SSE replay, idempotency, cancellation,
token storage, result rendering, export controls, and current persistence boundaries.

For a single end-to-end view from browser submission through authorized RAG, model-generated Query
IR, deterministic validation, whitelist compilation, SQL AST policy, Query Proxy, read-only MySQL,
SSE results, audit evidence, and failure diagnosis, see `docs/end-to-end-query-flow.md`.

Golden Query, permission-matrix, AST attack, and Proxy boundary fixtures are versioned under
`test-fixtures/security-regression`. See `docs/security-regression.md` for deterministic model
recordings, suite integrity, failure-stage reporting, fixture review, and CI artifact retention.

Audit events are correlated by `request_id` and `trace_id`, are retained in an independent PostgreSQL
schema, and can only be searched through the policy-protected API. Prometheus is restricted to
`DATA_ADMIN`. See `docs/observability-and-e2e.md` for the event boundaries, metrics, configured
timeouts, E2E reports, and incident recovery procedure.

Multi-engine deployment and enterprise identity migration are documented in
`docs/multi-engine-cost-and-enterprise-iam.md`. That guide defines engine-specific allowlists,
versioned pre-aggregation, cache and cost semantics, OIDC claims, revocation, and DUAL cutover.

MySQL read-only enforcement can be replayed independently:

```powershell
./scripts/mysql-verify-readonly.ps1
```

## Repository Structure

```text
apps/server/        Spring Boot modular-monolith API and PostgreSQL metadata adapter
apps/query-proxy/   Isolated multi-engine/Hikari process; the only module with analytical drivers
apps/web/           Next.js internal query workspace
libs/config-security/ Secret-safe configuration and structured JSON logging
contracts/          Versioned cross-application contracts
config/             Static-analysis configuration
infra/              Compose, PostgreSQL initialization, MySQL authorization manifests
scripts/            Reproducible local, migration, permission, and Git hook commands
test-fixtures/      Synthetic test data only
tests/              Cross-application integration, E2E, and security tests
```

See `docs/configuration-and-local-infrastructure.md` for environment boundaries, migration behavior,
failure modes, and rollback steps.

Read these documents before implementation:

- `HuaweiDB-Project-Implementation-Plan.md`
- `HuaweiDB-Prioritized-Task-Backlog.md`
- `HuaweiDB-Codex-Engineering-and-Behavior-Standards.md`
