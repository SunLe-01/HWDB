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
    API -. future approved query .-> PROXY[apps/query-proxy]
    PROXY --> MYSQL[(MySQL read-only)]
```

The API classpath contains PostgreSQL/JPA/Flyway but no MySQL driver or direct JDBC application code.
Only Query Proxy receives `QUERY_DATASOURCE_*` values and owns a read-only Hikari pool. HDB-003 does
not expose a query endpoint: HDB-030 through HDB-042 must establish validated IR, SQL compilation,
AST Policy, service authentication, and execution controls before any analytical query is accepted.

Every HTTP request first crosses `RequestContextWebFilter`. The filter validates or creates a request
ID, continues a valid W3C trace ID or creates one, then binds the immutable context to ThreadLocal,
MDC, and OpenTelemetry Context for the dispatcher call. A `finally`-equivalent scope close restores
all prior values. `GlobalExceptionHandler` converts expected and unexpected failures to the versioned
ProblemDetail contract without returning exception messages, SQL, credentials, or stack traces.
