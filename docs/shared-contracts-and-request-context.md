# Shared Contracts, Errors, and Request Context

## Scope

HDB-004 establishes the versioned communication boundary used by later identity, semantic, policy,
model, compiler, proxy, Web, and audit tasks. It does not implement those domain capabilities and it
does not make Query IR executable.

## Contract Authority

`contracts/jsonschema/*.v1.schema.json` is the structural authority. The v1 set defines:

- `RequestContext`
- `SubjectContext`
- `PolicyDecision`
- `QueryIR`
- `QueryResult`
- `AuditEvent`
- `StatusResponse`
- `ApiProblemDetail`

`contracts/openapi/huaweidb-api.v1.yaml` references those files instead of copying response shapes.
`contracts/java` supplies immutable Java records. Lists are defensive immutable snapshots and Java
validation annotations mirror required fields and bounds. TypeScript definitions under
`contracts/typescript/generated` are generated and must not be edited directly.

After an approved Schema edit, run:

```powershell
corepack pnpm contracts:generate
corepack pnpm contracts:check
corepack pnpm typecheck:contracts
./scripts/mvnw.ps1 -q -pl contracts/java test
```

`contracts/compatibility/v1-baseline.json` freezes the published v1 fields, required set, enum values,
and `contract_version`. Existing fields or enum members cannot be deleted, and no required field can
be added to v1. A breaking change requires a new versioned Schema and baseline.

The Query IR contract is intentionally minimal. Deterministic semantic validation belongs to HDB-030,
SQL generation to HDB-040, SQL AST policy to HDB-041, and execution to HDB-042.

## Request Flow

```mermaid
sequenceDiagram
    participant C as HTTP caller
    participant F as RequestContextWebFilter
    participant M as Spring MVC
    participant H as Controller or advice

    C->>F: request + optional X-Request-ID/traceparent
    F->>F: validate or generate request_id and trace_id
    F->>F: bind ThreadLocal + MDC + OpenTelemetry Context
    F->>M: dispatch
    M->>H: invoke endpoint
    H-->>M: DTO or ProblemDetail
    M-->>F: HTTP response
    F->>F: restore/clear all context in scope close
    F-->>C: X-Request-ID + X-Trace-ID + body
```

Accepted request IDs match `^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$`. Missing or invalid values are
replaced and are never reflected. A valid lowercase W3C `traceparent` continues its non-zero 32-digit
trace ID; otherwise the server generates 128 random bits. The filter never creates an HTTP session.
Until HDB-010, HTTP callers are recorded as `ANONYMOUS_HTTP`; browser-supplied roles or organization
attributes are not trusted.

The filter instance is owned by a `FilterRegistrationBean` rather than registered as a component.
This keeps Spring Modulith observability proxies away from the Servlet filter lifecycle while the
injectable `RequestContextAccessor` is marked as infrastructure so its OpenTelemetry Scope is not
wrapped by a shorter-lived module-entry proxy.

## Error Boundary

API failures use RFC 9457 `ProblemDetail` and `application/problem+json`. Required extensions are:

- `contract_version`
- `error_code`
- `request_id`
- `trace_id`
- `timestamp`

Published error codes cover authentication, authorization, semantic ambiguity, invalid Query IR,
SQL policy rejection, query timeout, data-source failure, model failure, request validation, missing
resources, and unexpected internal failures. `ApiException` maps known failures to explicit status
codes. Validation exceptions map to `REQUEST_VALIDATION_FAILED`; unknown exceptions map to
`INTERNAL_ERROR`.

Response details come from a fixed safe-message table. Raw exception messages, SQL, JDBC URLs,
credentials, and stack traces are not serialized. Unknown-failure logs record request ID and exception
type only; the structured logger still applies the repository redaction policy.

## Verification and Review

Automated coverage verifies:

- Schema draft, IDs, closed objects, version markers, and v1 compatibility baseline
- Java JSON property names and stable error enums against Schema
- OpenAPI references resolve to published Schema files
- Java collection DTOs are immutable snapshots
- request ID propagation/replacement and W3C trace propagation
- response body/header/MDC/OpenTelemetry identifier consistency
- nested context restoration and request-end cleanup
- stable known-error/status mappings, validation errors, and unknown-error response redaction
- full Spring context startup and Spring Modulith boundaries

Run `./scripts/verify.ps1` before review. Rollback is code-only: revert the HDB-004 application,
contract, build, and documentation changes. HDB-004 adds no database migration or persisted state.
