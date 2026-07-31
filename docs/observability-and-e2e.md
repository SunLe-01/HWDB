# Observability and Operational Validation

## Scope and Trust Boundaries

HuaweiDB records a correlated, append-only audit event for authentication, authorization, Schema
retrieval, model invocation, Query IR validation, SQL policy, query execution, orchestration, result
access, and export. Every event carries the current `request_id` and `trace_id`; query-stage events
also carry the query identifier and bounded evidence such as policy version, hashes, duration, row
count, scan count, cache status, and model token counts where applicable.

Audit evidence never contains raw SQL, prompts, credentials, cookies, access tokens, API keys, or
control characters. `AuditRecord` rejects unsafe attribute names before persistence. The PostgreSQL
audit schema is separate from metadata, uses its own pool and Flyway migrations, and retains data
for `AUDIT_RETENTION` (default `180d`). `AuditRetentionJob` runs at `AUDIT_CLEANUP_INTERVAL`
(default `24h`) and leaves evidence unchanged if cleanup fails.

Audit initialization and audit writes are fail-closed: the API cannot start without the audit
database, and an audit-write exception is not silently ignored. This is deliberate because a query
without required evidence is outside the controlled execution contract. The fault drill verifies
this startup behavior and post-recovery evidence continuity.

## Access and Search

`GET /api/v1/audit/events` is protected by the PDP action `AUDIT` on `domain:governance`; local
policy grants it to `DATA_ADMIN` only. The endpoint accepts bounded filters for `request_id`,
`actor_id`, `event_type`, `outcome`, and an ISO-8601 time interval. It uses a base64url keyset cursor
ordered by `(occurred_at, event_id)` and allows page sizes from 1 to 100. Responses are
`Cache-Control: no-store`; every successful audit search is itself audited as `RESULT_ACCESS`.

The Prometheus endpoint is `GET /actuator/prometheus` and also requires `DATA_ADMIN`. Health stays
unauthenticated so the container runtime can decide whether the API is ready, but it exposes no
details.

## Metrics and Tracing

Micrometer exposes the following operational signals:

- `huaweidb.audit.events`, `huaweidb.audit.write.failures`, and
  `huaweidb.audit.retention.deleted` for audit persistence and retention.
- `huaweidb.policy.decisions` and `huaweidb.ir.validations` for authorization and IR outcomes.
- `huaweidb.model.tokens` and `huaweidb.model.duration` for model usage.
- `huaweidb.query.rows`, `huaweidb.query.scanned.rows`, `huaweidb.query.execution.duration`, and
  `huaweidb.query.execution.cache` for API-side execution evidence.
- `huaweidb.query.proxy.duration`, `huaweidb.query.proxy.rows`, and
  `huaweidb.query.proxy.scanned.rows` for the isolated execution boundary.
- `huaweidb.slo.query.p95.target`, `huaweidb.slo.maximum.error.rate`, and
  `huaweidb.slo.concurrency.target` for the declared local validation targets.

Tracing is enabled by `OBSERVABILITY_TRACING_ENABLED` and sampled by
`OBSERVABILITY_TRACE_SAMPLING_PROBABILITY` (default `0.1`). `RequestContextWebFilter` bridges the
validated request and trace identifiers into MDC and OpenTelemetry Context. Low-cardinality metric
labels are limited to enum outcomes and declared states; query IDs, subject IDs, SQL, prompts, and
other unbounded values are audit fields rather than metric labels.

## Model and Proxy Timeout Rules

The OpenAI-compatible client receives explicit connect, read, write, and total request bounds from
`LLM_CONNECT_TIMEOUT` and `LLM_READ_TIMEOUT`. SDK retries are disabled, while `ModelGateway`
performs the bounded `LLM_MAXIMUM_RETRIES` retry loop. A model timeout or invalid response therefore
fails the query state machine as `FAILED` with `MODEL_ERROR`; it cannot leave a session indefinitely
in `GENERATING_IR` or produce SQL.

Query Proxy applies the authorized database timeout and returns a controlled `504` for
`QUERY_TIMEOUT`. The API waits one fixed second beyond that database execution budget only to
receive the authenticated Proxy response; it does not expand the SQL execution budget. This
preserves the `QUERY_TIMEOUT` error classification instead of misreporting a local transport race as
a generic data-source failure.

## Integration and E2E Commands

Run the Docker-backed infrastructure test when Docker is available:

```powershell
./scripts/mvnw.ps1 -q -Pe2e -pl tests/integration -am verify
```

The deterministic E2E stack uses PostgreSQL/pgvector, Redis, MySQL, the model stub, Query Proxy,
API, and Web. The API has no `analytics` network membership and Query Proxy publishes no host port,
so MySQL remains reachable only through the service-authenticated Proxy.

```powershell
# Builds images, starts the isolated stack, verifies three synthetic roles, and keeps it running.
./scripts/e2e.ps1 -KeepRunning

# Requires the E2E stack to be running. Reports are written to .logs/hdb071/.
./scripts/load-test.ps1

# Runs its own E2E baseline, then verifies controlled failures and recovery.
./scripts/fault-drill.ps1
```

`e2e.ps1` verifies completed queries for `SALES_ANALYST`, `REGION_MANAGER`, and `DATA_ADMIN`,
correlated lifecycle evidence, and audit-search denial for the analyst. `load-test.ps1` records
request count, concurrency, P95, error rate, and terminal states in `load-report.json`. The default
baseline is 18 requests at concurrency 6, P95 no greater than 5000 ms, and error rate no greater
than 0.01.

`fault-drill.ps1` verifies model timeout, MySQL slow query, audit-search policy denial, Redis
outage without authorization bypass, API startup failure when the audit database is unavailable,
and a recovered query with audit evidence. Its reports are `e2e-report.json`, `load-report.json`,
and `fault-drill-report.json` under `.logs/hdb071/`; they are local artifacts and are not source of
truth for production evidence.

## Incident Response

1. Start with the API `request_id` or `query_id`; search authorized audit events and correlate by
   `trace_id`.
2. Check query state, policy decision, IR validation, AST hash, Proxy execution outcome, and the
   matching Prometheus counters before changing configuration.
3. For a model fault, restore the provider or model stub, then submit a new idempotency key. Never
   retry a partially failed session by bypassing IR validation or Query Proxy.
4. For a Proxy/MySQL timeout, inspect the controlled `QUERY_TIMEOUT` event and database health;
   adjust only approved timeout/capacity configuration after the root cause is understood.
5. For an audit database outage, keep the API unavailable, restore the audit store, run the health
   check, submit a controlled query, and confirm the new audit trail before reopening access.
