# Shared Contracts

`contracts` is the only cross-application contract authority.

- `jsonschema/` contains versioned JSON Schemas.
- OpenAPI and generated TypeScript contracts will be introduced by HDB-004.

The HDB-001 backend test suite verifies that every committed JSON Schema is valid JSON and declares
the required draft, identifier, and root object type.
