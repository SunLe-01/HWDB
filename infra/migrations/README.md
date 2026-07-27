# Database Migrations

Flyway migrations are stored in the Server classpath:

- `apps/server/src/main/resources/db/migration/metadata`
- `apps/server/src/main/resources/db/migration/audit`

`scripts/db-migrate.ps1` applies both locations to separate PostgreSQL databases. Server startup also
validates and migrates metadata only; Hibernate remains `validate` and never creates or updates a
schema. MySQL analytical tables are outside Flyway ownership and are never mutated by HuaweiDB.
