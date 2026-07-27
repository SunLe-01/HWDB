# Shared Contracts

`contracts` is the only cross-application contract authority.

- `jsonschema/` contains strict, versioned JSON Schemas and is authoritative for DTO shapes.
- `openapi/` defines HTTP operations and references the same JSON Schemas.
- `java/` contains immutable Java records that are tested against the Schema property names.
- `typescript/generated/` is generated from JSON Schema by `scripts/generate-contracts.mjs`.
- `compatibility/` freezes every published v1 property, required field, and stable enum value.

Run `pnpm contracts:generate` after an approved Schema change. CI runs `pnpm contracts:check` and
`pnpm typecheck:contracts`; Java tests reject removal of published properties/enum values, addition of
required v1 fields, version removal, or drift between Java record JSON names and the Schemas. Breaking
changes require a new versioned Schema and an explicit compatibility baseline; never edit v1 semantics
in place.
