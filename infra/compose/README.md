# Local Infrastructure

`compose.yml` is the HDB-003 development stack for pgvector PostgreSQL, Redis, API, and Web. Published
ports bind to `127.0.0.1`, and all containers run as named or numeric non-root users. The internal
`metadata` network isolates data traffic; `loopback` enables host-only database port publishing, and
`frontend` carries Web/API traffic plus the API's outbound model calls. The API receives
metadata/audit/Redis settings but no MySQL URL, user, or password.

Use `scripts/dev-up.ps1` and `scripts/dev-down.ps1`; do not invoke this manifest as a production
deployment. Production must use a Secret Manager and must not mount or import `.env.*.local` files.
