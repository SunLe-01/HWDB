# Test Fixtures

All fixtures in this directory are synthetic. Real users, customer data, production SQL,
credentials, tokens, prompts, and query results must never be committed here.

## Security Regression

`security-regression/v1` is the HDB-070 release-gate suite:

- `suite-manifest.v1.json` registers every fixture and its line-ending-normalized SHA-256;
- `golden-queries.v1.json` records deterministic Query IR and expected downstream behavior;
- `policy-matrix.v1.json` covers RBAC/ABAC, action, resource, row, column, and limit decisions;
- `ast-adversarial.v1.json` contains one-variable Calcite AST attacks;
- `proxy-adversarial.v1.json` contains service-authentication and re-verification attacks.

Run `scripts/security-regression.ps1` after changing any fixture. Increment `fixtureRevision` and
update the manifest hash in the same review. See `docs/security-regression.md` for the versioning,
model-isolation, failure-classification, and security-review rules.
