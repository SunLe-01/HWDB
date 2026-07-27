# HDB-001 to HDB-003 Baseline

```mermaid
flowchart LR
    WEB[apps/web - Next.js] --> API[apps/server - Spring Boot]
    API --> CONTRACTS[contracts - JSON Schema/OpenAPI]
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
