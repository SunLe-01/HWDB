# HDB-001 to HDB-004 Baseline

```mermaid
flowchart LR
    WEB[apps/web - Next.js] --> API[apps/server - Spring Boot]
    WEB --> TSCONTRACTS[generated TypeScript contracts]
    API --> JAVACONTRACTS[shared Java record contracts]
    TSCONTRACTS --> SCHEMA[versioned JSON Schema authority]
    JAVACONTRACTS --> SCHEMA
    OPENAPI[OpenAPI 3.1] --> SCHEMA
    API --> MODULES[Spring Modulith boundaries]
    API --> PG[(PostgreSQL metadata)]
    API --> REDIS[(Redis)]
    API --> RAG[Authorized Schema Retriever]
    RAG --> MODEL[Spring AI ChatModel]
    MODEL --> IR[Structured Query IR Validation]
    API --> COMPILER[Query IR whitelist compiler]
    COMPILER --> POLICY[Calcite AST policy]
    POLICY -->|HMAC approved query| PROXY[apps/query-proxy]
    PROXY --> MYSQL[(MySQL/Doris read-only)]
    PROXY --> TRINO[(Trino read-only)]
    PROXY --> CLICKHOUSE[(ClickHouse read-only)]
    IAM[Enterprise OIDC/JWK Set] --> API
    API --> REVOCATION[(Redis revocation state)]
    WEB -->|Natural language + bearer token| BFF[Query BFF and SSE]
    BFF --> FLOW[Controlled query state machine]
    FLOW --> RAG
    FLOW --> COMPILER
    FLOW --> POLICY
    FLOW -->|Only approved execution| PROXY
```

The API classpath contains PostgreSQL/JPA/Flyway but no MySQL driver or direct JDBC application code.
Only Query Proxy receives `QUERY_DATASOURCE_*` values and owns a read-only Hikari pool. HDB-030
through HDB-042 establish validated IR, semantic-whitelist SQL compilation, Calcite AST Policy,
service authentication, independent Proxy revalidation, and bounded execution. HDB-050/051 now
connect these capabilities through one explicit state machine and subject-isolated browser boundary.

HDB-021/031 add a second HMAC-only Proxy operation for allowlisted `DatabaseMetaData` inspection.
Server maps fingerprinted physical assets to published semantic datasets/fields, applies semantic
PDP filtering before retrieval, and sends only bounded authorized chunks to Spring AI. The model
must return the Query IR JSON Schema and every candidate is rechecked by HDB-030; this path cannot
call query execution directly.

Every HTTP request first crosses `RequestContextWebFilter`. The filter validates or creates a request
ID, continues a valid W3C trace ID or creates one, then binds the immutable context to ThreadLocal,
MDC, and OpenTelemetry Context for the dispatcher call. A `finally`-equivalent scope close restores
all prior values. `GlobalExceptionHandler` converts expected and unexpected failures to the versioned
ProblemDetail contract without returning exception messages, SQL, credentials, or stack traces.

The compiler accepts only a `VALID` Query IR and authorized semantic snapshot. AST Policy compares
the compiled tree with the declared objects, injects row/time/mask/LIMIT rules, then reparses and
rehashes the result. Server signs the exact serialized `ExecuteApprovedQuery` bytes. Query Proxy
authenticates before deserialization and independently checks policy version, lifetime, AST hash,
objects, functions, parameters, limits, and deployment allowlists before using a typed prepared
statement. See `query-compilation-sql-policy-and-proxy.md` for the detailed flow.

`QueryOrchestrationService` is the only browser-query application service. It binds idempotency to a
subject and request fingerprint, emits monotonically sequenced snapshots, reloads the authorized
semantic catalog before compilation, and propagates execution cancellation to Query Proxy. Web uses
same-origin Next.js rewrites and an Authorization-bearing `fetch` stream with `Last-Event-ID` replay.
Session history and event rings are currently bounded in-process state; see
`query-orchestration-and-web.md` for lifecycle, Web, and persistence details.

## HDB-060 and HDB-071 Operations

The audit module persists append-only, request-correlated evidence in its own PostgreSQL schema and
pool. It observes authentication, authorization, retrieval, model, IR, SQL policy, execution,
orchestration, result access, and export. Unsafe audit attributes, including SQL, prompts, and
credentials, are rejected before storage. Audit persistence is fail-closed; the API cannot start
without the audit database and does not intentionally complete controlled work without evidence.
Retention is scheduled and failure leaves existing evidence unchanged.

Micrometer and OpenTelemetry consume the same request context. Prometheus is a `DATA_ADMIN` endpoint,
while audit search is a PDP-controlled `AUDIT` action. The API-to-Proxy transport reserves a one-second
response grace beyond the database query budget so the Proxy can return an authenticated `504` and the
state machine records `QUERY_TIMEOUT` accurately.

The E2E Compose overlay runs PostgreSQL/pgvector, Redis, MySQL, a deterministic model stub, Query
Proxy, API, and Web. API is excluded from the analytics network and Query Proxy is not host-published.
Testcontainers checks the individual infrastructure services; E2E, load, and fault-drill scripts
exercise the complete boundary and write local reports under `.logs/hdb071/`. See
`observability-and-e2e.md` for metrics, operator commands, and recovery procedure.

## HDB-080 and HDB-081 Evolution

Server selects an engine from a server-owned domain route and signs `engine_id`, authorization scope,
logical estimated cost, and all prior AST evidence. Query Proxy resolves that route through
`QueryEngineRegistry`, rechecks domain/table/function/cost capability, serializes the approved Calcite
tree with the selected dialect, and executes through an engine-specific read-only pool. Schema
inspection resolves the signed data-source ID through the same registry. Result-cache keys include
subject, authorization scope, engine, semantic/policy versions, IR/AST, parameters, limits, and masks;
cache hits are rate-limited but do not consume analytical scan-cost budget.

Enterprise identity terminates at the existing resource-server boundary. OIDC tokens are restricted
to RS256, fixed issuer/audience/JWK Set, accepted `typ`, bounded lifetime, and explicit organization,
role, attribute, authorization-version, and token-version mappings. Revocation state is shared in
Redis with hashed token IDs. `LOCAL`, `OIDC`, and deadline-bounded `DUAL` modes all produce the same
`SubjectContext`, so Policy, IR, compiler, AST Policy, Proxy, and Web have no provider-specific path.
See `multi-engine-cost-and-enterprise-iam.md` for configuration and rollout constraints.
