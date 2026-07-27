# HDB-001 Engineering Baseline

```mermaid
flowchart LR
    WEB[apps/web - Next.js] -. future HTTP/SSE .-> API[apps/server - Spring Boot]
    API --> CONTRACTS[contracts - JSON Schema/OpenAPI]
    API --> MODULES[Spring Modulith boundaries]
```

HDB-001 has no database, cache, identity provider, model provider, Query IR, SQL compiler, AST Policy,
or Query Proxy implementation. Later tasks must add those capabilities in the dependency order defined
by `HuaweiDB-Prioritized-Task-Backlog.md`.
