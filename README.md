# HuaweiDB

HuaweiDB is a Java-based internal intelligent data-query platform. The project uses deterministic
Query IR, semantic governance, policy-aware SQL AST validation, and a controlled Query Proxy.

HDB-001 provides only the engineering baseline: a Spring Boot/Spring Modulith server, a Next.js Web
shell, shared contracts, Maven/pnpm quality tooling, Git hooks, and CI. Identity, databases, models,
Query IR, SQL compilation, and query execution are deliberately deferred to their backlog tasks.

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

## Run

Server:

```powershell
./scripts/dev-server.ps1
```

Web:

```powershell
./scripts/dev-web.ps1
```

- Web: `http://localhost:3000`
- Server status: `http://127.0.0.1:8080/api/v1/status`
- Server health: `http://127.0.0.1:8080/healthz`

## Verify

```powershell
./scripts/verify.ps1
./scripts/dependency-audit.ps1
```

`verify.ps1` runs the local secret scan, Maven tests/static analysis/module-boundary checks, Web
format/lint/type checks, and the production Web build. Dependency auditing is separate because it
requires current external vulnerability data.

## Repository Structure

```text
apps/server/       Spring Boot modular-monolith server
apps/web/          Next.js internal query workspace
contracts/         Versioned cross-application contracts
config/            Static-analysis configuration
infra/             Compose and migration boundaries for later tasks
scripts/           Reproducible local commands and Git hooks
test-fixtures/     Synthetic test data only
tests/             Cross-application integration, E2E, and security tests
```

Read these documents before implementation:

- `HuaweiDB-Project-Implementation-Plan.md`
- `HuaweiDB-Prioritized-Task-Backlog.md`
- `HuaweiDB-Codex-Engineering-and-Behavior-Standards.md`
