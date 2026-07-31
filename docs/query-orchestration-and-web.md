# Controlled Query Orchestration and Web

HDB-050 and HDB-051 expose the first browser-facing analytical query workflow. The browser submits
natural language only. It cannot submit SQL, roles, database credentials, model credentials, policy
decisions, or execution limits.

## End-to-end flow

```mermaid
sequenceDiagram
    participant Web as Next.js Web
    participant BFF as Spring MVC BFF
    participant Flow as QueryOrchestrationService
    participant Model as Authorized RAG + Model Gateway
    participant IR as Query IR Validator
    participant Compiler as Whitelist Compiler
    participant AST as SQL AST Policy
    participant Proxy as Query Proxy
    participant MySQL as MySQL read-only

    Web->>BFF: POST /api/v1/queries (question + idempotency key)
    BFF->>Flow: trusted SubjectContext + RequestContext
    Flow-->>Web: 202 SUBMITTED
    Web->>BFF: GET /events with Authorization and Last-Event-ID
    Flow->>Model: bounded authorized schema context + question
    Model->>IR: structured Query IR candidate
    IR-->>Flow: VALID / CLARIFICATION_REQUIRED / REJECTED
    Flow->>Compiler: VALID IR + reloaded authorized catalog
    Compiler->>AST: compiled query plan
    AST-->>Flow: approved SQL object + policy hash
    Flow->>Proxy: HMAC-signed approved request
    Proxy->>MySQL: typed prepared read-only query
    MySQL-->>Proxy: bounded rows
    Proxy-->>Flow: approved result
    Flow-->>Web: ordered SSE snapshots and terminal result
```

There is no execution branch from the model response or Controller. A result can only be produced by
`QueryExecutionGateway` after deterministic IR validation, semantic whitelist compilation, and AST
policy enforcement.

## State machine

The successful order is fixed:

```text
SUBMITTED -> GENERATING_IR -> COMPILING -> APPLYING_POLICY -> EXECUTING -> COMPLETED
```

`GENERATING_IR` may instead enter `CLARIFICATION_REQUIRED` or `REJECTED`. A complete clarification
answer returns the same session to `SUBMITTED` and starts a new bounded pass. `CANCELLED` and `FAILED`
are reachable from non-terminal processing states. `REJECTED`, `COMPLETED`, `CANCELLED`, and `FAILED`
are terminal session states.

Every state snapshot has a monotonically increasing sequence. The orchestration service keeps a
bounded event ring per session. SSE clients pass `Last-Event-ID` and receive only later events. A
`CLARIFICATION_REQUIRED` event ends the current SSE round so the browser can collect an answer, even
though the session can subsequently resume.

## Browser-facing API

| Method | Path | Purpose |
| --- | --- | --- |
| `POST` | `/api/v1/queries` | Idempotent natural-language submission |
| `GET` | `/api/v1/queries` | Current-subject query history |
| `GET` | `/api/v1/queries/{queryId}` | Current subject-owned snapshot |
| `POST` | `/api/v1/queries/{queryId}/clarifications` | Answer every server-issued clarification |
| `POST` | `/api/v1/queries/{queryId}/cancel` | Cancel and propagate to Query Proxy when executing |
| `GET` | `/api/v1/queries/{queryId}/events` | Authorized SSE stream and sequence replay |
| `GET` | `/api/v1/queries/{queryId}/export` | Reauthorize and return formula-safe CSV |

Controllers resolve `SubjectContext` and `RequestContext` from trusted server accessors. Query IDs
owned by another subject are reported as `RESOURCE_NOT_FOUND`, not as an authorization oracle.

## Idempotency and cancellation

A submission idempotency key is scoped to the authenticated subject and bound to a SHA-256 request
fingerprint. Reusing the key with the same request returns the existing session; binding it to a
different question fails with `IDEMPOTENCY_CONFLICT`. Clarification keys have the same conflict
behavior and only exact server-issued clarification IDs are accepted.

An explicit cancellation interrupts the orchestration future. If the session has reached
`EXECUTING`, Server sends an independently HMAC-signed cancellation request to Query Proxy using the
original execution request ID. A non-terminal SSE disconnect also requests cancellation, preventing
an abandoned browser stream from leaking a background query.

## Result and export controls

The Web renders typed result cells as React text and never uses raw HTML or Markdown. It renders at
most 200 table rows and 12 finite numeric chart points at once. Masked columns and masked output IDs
remain visible as protection metadata. SQL is not present in the browser contract or UI.

The initial result contains `export_allowed` for presentation only. The export endpoint is the
security boundary: it reevaluates `EXPORT` against the current subject and policy version on every
download. CSV cells beginning with `=`, `+`, `-`, or `@` receive a leading apostrophe before RFC-style
quoting to neutralize spreadsheet formula injection.

## Web authentication and transport

Development login uses `/auth/dev/login`. Access and refresh tokens are held in React memory and
`sessionStorage`; they are not placed in persistent `localStorage`. Passwords are never persisted.
Concurrent `401` responses share one refresh operation so rotating refresh tokens cannot race.

The browser calls same-origin `/api` and `/auth` paths. Next.js rewrites them to
`HUAWEIDB_API_ORIGIN`, avoiding a permissive CORS policy. SSE uses `fetch` plus `ReadableStream`, not
`EventSource`, because the request must carry an Authorization header. Reconnection sends the last
processed sequence and never submits the natural-language request again.

Safe Web configuration:

```text
HUAWEIDB_API_ORIGIN=http://127.0.0.1:8080
NEXT_PUBLIC_SEMANTIC_MODEL_VERSION=retail-sales-v1
```

Neither value may contain a credential. `NEXT_PUBLIC_API_BASE_URL` remains a compatibility fallback
for older local builds, but the browser always uses same-origin paths in this implementation.

## Verification

Focused backend tests:

```powershell
./scripts/mvnw.ps1 -q -pl apps/server -am `
  "-Dtest=DefaultQueryOrchestrationServiceTests,QueryOrchestrationControllerTests,QueryOrchestrationPropertiesTests,HttpQueryExecutionGatewayTests" `
  "-Dsurefire.failIfNoSpecifiedTests=false" test
```

Web and repository gates:

```powershell
corepack pnpm test:web
corepack pnpm lint:web
corepack pnpm typecheck:web
corepack pnpm build:web
./scripts/verify.ps1
```

The Web tests cover chunked SSE parsing, event validation, numeric chart projection, and render
limits. Backend tests cover fixed state order, idempotency, clarification, model failure,
cancellation propagation, subject isolation, export reauthorization, CSV injection protection,
trusted BFF context, event replay, and bounded configuration.

## Current boundaries

- Query sessions, idempotency bindings, subscribers, and event rings are bounded in-process memory.
  They do not survive Server restart and are not shared across replicas.
- HDB-060 still owns complete cross-stage observations, operational metrics, and durable audit
  browsing. Existing audit records cover the decisive model, execution, and export operations.
- HDB-071 still owns full Compose/Testcontainers E2E, load testing, disconnect fault injection, and
  recovery drills.
- The Web supplies controlled table, bar, and line presentations. It does not execute arbitrary
  chart specifications or user-provided scripts.
