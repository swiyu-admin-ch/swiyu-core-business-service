# Saferpay OpenAPI spec

`saferpay-openapi-spec.json` is the vendor **Saferpay 1.55** spec with exactly one change: all 27 path keys
`/Payment/Payment/v1/...` were rewritten to `/Payment/v1/...`. Nothing else was modified.

**Why:** the generated client combines `ApiClient.basePath` (`payment.saferpay.base-url`, e.g.
`https://test.saferpay.com/api`) with the path key. With the vendor key every call would become
`.../api/Payment/Payment/v1/...` and fail with `404`. The spec's own `servers[0].url` is not used.

**Refreshing for 1.56:**

1. Download the vendor JSON and keep a pristine copy, e.g. `vendor-saferpay-1.56.json`.
2. Rewrite the duplicated segment:
   ```shell
   jq '.paths |= with_entries(.key |= sub("^/Payment/Payment/v1/"; "/Payment/v1/"))' \
     vendor-saferpay-1.56.json > specs/saferpay-openapi-spec.json
   ```
   Equivalent: `sed 's#"/Payment/Payment/v1/#"/Payment/v1/#g' vendor-saferpay-1.56.json > specs/saferpay-openapi-spec.json`
3. Verify no doubled segment remains (must print `0`):
   ```shell
   grep -c '"/Payment/Payment/v1/' specs/saferpay-openapi-spec.json
   ```
4. Diff against the pristine vendor file: only the path keys should differ. Check `info.version`, review new or
   removed endpoints, and update `apisToGenerate`/`modelsToGenerate` in `swiyu-core-business-service-app/pom.xml`
   if needed.
5. Regenerate and run `DefaultSaferpayClientTest`, which asserts the resulting `/api/Payment/v1/...` URLs.

`skipValidateSpec` in the pom is unrelated: the vendor declares `customerId` twice on some Management endpoints,
which is why validation is skipped; those endpoints are not generated.
