# HuaweiDB

HuaweiDB is a Java-based internal intelligent data-query platform. The project uses deterministic
Query IR, semantic governance, policy-aware SQL AST validation, and a controlled Query Proxy.

HDB-001 through HDB-004 provide the engineering, configuration, local infrastructure, and shared
contract/request-correlation baseline.
Identity, organization policy, model calls, Query IR, SQL compilation, and query execution remain
disabled until their backlog tasks are complete.

## Technology Baseline

- Java 21 LTS
- Spring Boot 4.0.7 and Spring Modulith 2.0.7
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
`.env.server.local` and `.env.compose.local` files when HDB-031 introduces the model adapter.

## Verify

```powershell
./scripts/verify.ps1
./scripts/dependency-audit.ps1
```

`verify.ps1` runs the local secret scan, Maven tests/static analysis/module-boundary checks, Web
format/lint/type checks, generated-contract drift and TypeScript checks, and the production Web build.
Dependency auditing is separate because it requires current external vulnerability data.

The API returns validated `X-Request-ID` and `X-Trace-ID` headers on every request. Versioned status
responses include the same request ID. API failures use `application/problem+json` with stable error
codes and sanitized details. See `docs/shared-contracts-and-request-context.md` for generation,
compatibility, propagation, and error-handling rules.

MySQL read-only enforcement can be replayed independently:

```powershell
./scripts/mysql-verify-readonly.ps1
```

## Repository Structure

```text
apps/server/        Spring Boot modular-monolith API and PostgreSQL metadata adapter
apps/query-proxy/   Isolated MySQL/Hikari process; the only module with the MySQL driver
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
