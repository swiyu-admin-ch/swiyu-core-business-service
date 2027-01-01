# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres
to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## 4.30.18

### Changed

- Upgrade ch.admin.bit.jeap:jeap-spring-boot-parent from 44.3.0 to 44.6.1

### Fixed

- Override commons-codec:commons-codec to 1.23.0 to remediate SNYK-JAVA-COMMONSCODEC-22391319 (high)

### Removed

- Remove the obsolete org.apache.httpcomponents.client5:httpclient5 dependency override from the POM now managed by the parent

## 4.30.17

### Added

- DevOps endpoint `DELETE /api/v1/internal/devops/status/status-list-entries/{statusRegistryEntryId}`
  to hard delete a status list, removing its stored metadata and its status list registry data; requires
  the `status` `delete` permission and is idempotent. It is disabled by default and must be enabled with
  the `FEATURE_DEVOPS_STATUSLIST_DELETE` feature flag (disabled returns 404 without deleting anything).
- DevOps endpoint `GET /api/v1/internal/devops/status/status-list-entries/{statusRegistryEntryId}`
  to read the management metadata and, if present, the status list registry metadata of a status list; requires
  the `status` `read` permission and returns 404 for an unknown status list entry.
- DevOps endpoint `GET /api/v1/internal/devops/status/status-list-entries` to read a page of status list entries
  with their management metadata and, if present, their status list registry metadata; requires the `status`
  `read` permission and supports `page`, `size` and `sort` parameters.

## 4.30.16

### Fixed

- Override org.apache.httpcomponents.client5:httpclient5 to 5.6.6 to remediate SNYK-JAVA-ORGAPACHEHTTPCOMPONENTSCLIENT5-24872700 and SNYK-JAVA-ORGAPACHEHTTPCOMPONENTSCLIENT5-24872755 (critical)

## 4.30.15

### Fixed

- The status list entry metadata backfill now skips entries whose stored status list VC is missing or whose status list
  VC `kid` does not resolve to a supported DID, logs warnings including validation error details, and no longer hard
  deletes or audits those entries. A non-DID `iss` claim is no longer checked.

## 4.30.14

### Changed

- Upgrade ch.admin.bit.jeap:jeap-spring-boot-parent from 44.1.0 to 44.3.0

## 4.30.13

### Fixed

- The status list entry metadata backfill now hard deletes status list entries whose stored status list VC is missing
  or whose `iss` claim is not a supported DID, and logs the parse or validation error details when a stored status list
  VC cannot be parsed or validated.

## 4.30.12

### Changed

- Upgrade ch.admin.bit.jeap:jeap-spring-boot-parent from 42.9.0 to 44.1.0
- Keep the commons-codec 1.23.0 override: the parent (44.1.0) still manages 1.22.1

## 4.30.11

### Fixed

- Resolve the Sonar findings of the status list metadata and DID log resolution changes, and of the pre-existing
  `UnprovisionedPartnerCleanupJobIT` assertion warning.

## 4.30.10

### Added

- Store the issuance time and issuer identifier-entry UUID of an uploaded status list on the status list entry (the
  issuer is written once on the first accepted upload), and add a scheduled job that backfills this metadata for status
  lists uploaded before this change.
- Add the `EIDARTFE_7688_STATUS_WRITE_OPTIMIZATION` feature flag, disabled by default. Enable it only after the metadata
  backfill job has completed.

### Fixed

- Validate status list uploads without loading the previously stored status list when the status write optimization
  flag is enabled, using the stored issuance time and issuer identifier-entry UUID instead and failing closed when this
  metadata is missing.
- Resolve DID logs for proof-of-possession validation from the local identifier registry database instead of the
  external DID resolver, removing the DID resolver client and the maximum DID log size limit.

## 4.30.9

### Fixed

- Update the suspended demo partner DID log in the demo data so the demo data import validates it.

## 4.30.8

### Added

- A job removes business partners that never finished their registration once a grace period after their creation is
  over (7 days by default, `app.jobs.unprovisioned-partner-cleanup.grace-period`). A partner with a settled order or a
  pending or succeeded payment is kept, as is a partner locked against hard delete; an unpaid order and its payments
  are removed with the partner. A failure is retried on the next run.

### Changed

- The job that expires timed-out trust submissions no longer clears the security context after its run; each run has
  its own virtual thread.

## 4.29.4

### Fixed

- Resolve the Sonar findings of the expiry of unpaid orders, the payment receipt and the demo payments.

## 4.29.3

### Added

- An unpaid trust registration order expires when its trust onboarding submission times out, in the same job run. A
  paid order and an additional DID order never expire, and a payment for an expired order is not delivered.
- A trust registration is ordered and paid only for a complete trust onboarding submission that has not timed out:
  placing the order and starting its payment run the same checks as the submission, which still runs them as well.
  Starting the payment for a timed-out submission is refused with `400`.
- The payment receipt labels the business partner as the paying party instead of the payee.

### Changed

- The payment receipt names the product with its description from the product catalog, as configured and in every
  language, instead of a translated name.
- A failing external system (e.g. Saferpay, PAMS) is reported to the caller as `502 Bad Gateway`, or as
  `503 Service Unavailable` when it is unreachable, and logged as an error. Its own status, e.g. a `401`, is no
  longer passed on.
- All demo orders are settled and provisioned with a successful demo payment, as their partners are already
  provisioned. Existing environments keep their data.

### Fixed

- The local Saferpay mock reports the amount the payment was initialized with instead of a fixed amount.
- The service portal link in local mails points to the locally running portal.

## 4.28.5

### Fixed

- Document the deprecated trust onboarding submit endpoint and keep its remaining tests free of Sonar findings.

## 4.28.4

### Added

- Resubmit a trust onboarding submission after an information request without a new order. A submission that was
  never submitted is refused with the error code `submission_not_a_resubmission`.

### Deprecated

- The trust onboarding submit endpoint. The first submission is sent when its order is settled; resubmissions use the
  new resubmit endpoint.

## 4.27.5

### Added

- Filter the internal identifier search by one or more statuses, so the available DID slots of a partner
  (`NOT_INITIALIZED` entries) can be counted. Without a status the search still returns only initialized entries.

## 4.26.11

### Changed

- Run Surefire and Failsafe in two forked JVMs by default, overridable with `-Dtest.forkCount=<n>`, and drop the
  obsolete Surefire parallel configuration, cutting the full Maven test cycle by about 17 %
- Run Checkstyle and Spotless checks in the `bit-profile` Maven profile (activated by the build pipeline with
  `-Pbit-profile`) instead of on every local build
- Skip OpenAPI code generation when the specification is unchanged
- Bind the test server port and GreenMail SMTP port dynamically instead of reusing fixed ports 1235 and 3025, so tests
  can run concurrently in the pipeline

## 4.26.10

### Fixed

- Compare email attachments by their content instead of by array reference, and handle a business partner without a
  contact explicitly when sending the payment receipt.

## 4.26.9

### Added

- Send a confirmation with a PDF receipt in the contact person's correspondence language after successful payment.
  The email worker generates the attachment when it processes the outbox command. The attachment uses the same
  language fallback as the receipt download, and an email command that cannot be sent is reported as permanent.

## 4.25.11

### Fixed

- Store the `SUSPENDED` status of a `TiBusinessPartnerIdentityUpdatedEvent` instead of failing on it, so a partner
  suspended by TMS becomes suspended in CBS.

## 4.25.10

### Fixed

- Run the demo data PAMS sync inside a transaction so lazy business partner proxies resolve without a `LazyInitializationException`.

## 4.25.9

### Fixed

- Resolve Sonar findings in the order payment settlement tests: one throwing call per assertion lambda and no
  redundant `toString()` on a string.

## 4.25.8

### Added

- Settle a payable order when its successful payment is reported and publish the order-settled event for background
  provisioning. Route payments that cannot settle an order to manual review through the error handling service.

### Changed

- Use the payment ID as the idempotence ID for every payment-succeeded event.

## 4.24.12

### Fixed

- Resolve Sonar finding in `TrustOnboardingServiceTest`: rename the local `mockRepository` variable to `submissionRepository` so it no longer hides the field.

## 4.24.11
 
### Added

- Support for Suspended state of the Business Partner

## 4.24.13

### Fixed

- Fix Prometheus endpoint authentication property names to match Vault secret keys (MONITORING_BASIC_AUTH_USERNAME/PASSWORD instead of PROMETHEUS_USER/PASSWORD) [EID-5692]

## 4.24.10

### Fixed

- Resolve Sonar findings in the order payment code and tests: Jackson 3 `asString` instead of the deprecated `asText`,
  one throwing call per assertion lambda, no unused `throws` clauses, and an explicit suppression where tests still
  cover the deprecated payment initiate path.

## 4.24.9

### Added

- Start or resume a Saferpay payment from its order. A failed attempt can be retried on the same order after its outcome
  is confirmed. A successful attempt prevents another charge while the order is awaiting settlement.
- Expose the Saferpay redirect URL on payments that can still be continued.
- Default prices for all products: CHF 150 for the base registration and an additional DID slot, CHF 350 for the
  trust registration.

### Changed

- Reconcile forgotten payment attempts with a default 90-day lookback and keep uncertain outcomes open for resolution.

### Deprecated

- The payment initiate service path without an order, together with its endpoint.

## 4.23.14

### Added

- DevOps endpoint `DELETE /api/v1/internal/devops/status/delete-all-by/business-partner/{businessPartnerId}` to delete
  all unused (never uploaded) status lists of a business partner created before a given timestamp; requires the
  `status` `delete` permission
- Daily scheduled job deleting unused status lists older than 30 days
- API error code `delete_failed` when a status list cannot be deleted, e.g. because it was already uploaded

### Changed

- Audit trigger resolution centralized in `AuditSupport`, supporting user tokens and the system user used by jobs
- Tests for deleting old, unused status lists, including the published deletion audit events

## 4.23.13 

### Fixed

- Override tools.jackson.core:jackson-core and jackson-databind to 3.3.1 to remediate SNYK-JAVA-TOOLSJACKSONCORE-24426172 (high)
- Override com.fasterxml.jackson.core:jackson-core and jackson-databind to 2.23.1 to remediate SNYK-JAVA-COMFASTERXMLJACKSONCORE-24426171 (high)

## 4.23.12

### Changed

- fixed missing uid in demo data setup
- Upgraded to jeap 4.23.12-SNAPSHOT

## 4.23.11

### Changed

- Upgrade ch.admin.bit.jeap:jeap-spring-boot-parent from 42.7.0 to 42.8.0

### Fixed

- Upgrade org.glassfish.jaxb:jaxb-runtime, jaxb-core and txw2 from 4.0.9 to 4.0.10 to remediate SNYK-JAVA-ORGGLASSFISHJAXB-20883142 (CVE-2026-92877) and drop the Snyk ignore

## 4.23.10

### Changed

- setting missing UID in demo data partners

## 4.23.9

### Added

- Settled orders are provisioned in the background, once, by consuming `TiOrderSettledEvent`: a base registration
  provisions the business partner with its first DID slot, an additional DID creates a DID slot, a trust registration
  submits its trust onboarding submission for the first time. When the DID limit was reached or the submission can no
  longer be submitted, nothing is provisioned and the message goes to the error handling service for a manual follow-up
- `submissionCount` on the trust onboarding submission; submissions submitted before count as submitted once. A temporary
  database default keeps inserts compatible with previous CBS releases during rollout.

### Changed

- The product offer tells a trust resubmission by the submission count instead of `submittedAt`

## 4.22.10

### Added

- Add extension for /ping endpoint to have 'x-auth-type' none

## 4.22.9

### Changed

- Upgrade ch.admin.bit.jeap:jeap-spring-boot-parent from 42.6.1 to 42.7.0

## 4.22.8

### Changed

- Tests only: parameterize the accepted did:webvh schema test cases to clear the Sonar finding java:S5976
- Verify Ed25519 proofs of possession with Nimbus' Tink backed verifier. This adds `com.google.crypto.tink:tink`
  1.23.0, the version Nimbus 10.10 declares for it, as a dependency of the service

## 4.22.7

### Fixed

- Accept the `alg` member in the `publicKeyJwk` of a did:webvh log entry, so DIDs generated with DIDToolbox 2.3.1 or
  newer, which write `"alg": "Ed25519"` for OKP keys, can be uploaded to the identifier registry again
- Verify proofs of possession signed with an Ed25519 key, whose JOSE header carries `alg: Ed25519` instead of `EdDSA`

## 4.22.6

### Changed

- Restructure DID deactivation flow to accommodate changed behavior in DIDToolbox

## 4.22.5

### Changed

- Trust onboarding submission read the partner type of the submission from the business partner type when null

## 4.22.4

### Changed

- Upgrade ch.admin.bit.jeap:jeap-spring-boot-parent from 42.6.0 to 42.6.1
- Remove the obsolete classgraph override: querydsl 7.8 now manages classgraph 6.0.3, which no longer
  triggers SNYK-JAVA-IOGITHUBCLASSGRAPH-23787338, -23787339 and -23787340

## 4.22.3

### Fixed

- Document the deprecated V2 business partner creation endpoint in Javadoc.
- Remove deprecated V2 service calls from integration tests and cover legacy creation through the V2 HTTP endpoint.

## 4.22.2

### Changed

- Resolve active-partner guard IDs through SpEL for path parameters and request bodies, after authorization
- Query provisioning directly through BusinessPartnerService; unknown partners are not provisioned
- Separate V2 and V3 partner creation with explicit entity factories and version-specific defaults
- Replace the order-placement advisory lock with unique database indexes and controller conflict handling

## 4.22.0

### Added

- `POST /api/v3/internal/management/business-partners/` creates a business partner that is not provisioned yet and has
  no DID slot
- `provisioned` on the business partner and on the partner list
- Active-partner guard: while a business partner is not provisioned, every write is refused with 403
  `partner_not_provisioned`, except ordering and paying its base registration; reads stay open

### Deprecated

- `POST /api/v2/internal/management/business-partners/`, which creates an active partner; use the V3 endpoint

## 4.21.9

### Fixed

- Add ch.admin.bit.jeap:jeap-spring-boot-db-rhos-starter to evict pooled PostgreSQL connections that became
  read-only after a failover or switchover (SQLSTATE `25006`)
- upgraded to jeap-spring-boot-parent 42.6.0

## 4.21.8

### Changed

- Upgrade org.xhtmlrenderer:flying-saucer-pdf-openpdf from 9.1.22 to 9.2.2: it pulls in openpdf 1.3.30 instead of
  1.3.11, which no longer depends on com.github.albfernandez:juniversalchardet (GPL-3.0, LGPL-3.0, MPL-1.1 license
  finding)

## 4.21.7

### Changed

- Re-create the Snyk ignore for SNYK-JAVA-ORGGLASSFISHJAXB-20883142 (CVE-2026-92877, XXE in jaxb-core); 4.0.9 is still
  the latest release and no fix is published, re-verified on 2026-12-08

## 4.21.6

### Changed

- Upgrade the container base image from bit-base-images-docker-hosted.nexus.bit.admin.ch/bit/eclipse-temurin:
  25-jre-ubi9-minimal
  to bit-base-images-docker-hosted.nexus.bit.admin.ch/bit/eclipse-temurin:25-jre-ubi10-minimal

## 4.21.5

### Changed

- Upgrade ch.admin.bit.jeap:jeap-spring-boot-parent from 42.2.0 to 42.3.0
- Remove the stale jaxb-core Snyk ignore SNYK-JAVA-ORGGLASSFISHJAXB-20883142, which no longer matches any
  finding (the dependency tree no longer contains jaxb-core)
- Retain the commons-codec 1.23.0 and classgraph 5.0.3 CVE overrides: the parent (42.3.0), via Spring Boot
  4.2.0, still manages commons-codec 1.22.1, and querydsl 7.8 still manages classgraph 5.0.0
- Re-scan the dependency tree and the container image with Snyk: no open high or critical findings

## 4.21.4

### Changed

- Upgrade the jEAP Spring Boot parent from 42.0.0 to 42.2.0
- Upgrade querydsl from 7.7 to 7.8
- Retain the commons-codec 1.23.0 CVE override: the parent, via Spring Boot 4.2.0, still manages 1.22.1
- Override classgraph to 5.0.3:to SNYK-JAVA-IOGITHUBCLASSGRAPH-23787338

## 4.21.3

### Changed

- Update the business partner identity events to the versions carrying the shared `BusinessPartnerIdentityStatus` with
  `SUSPENDED`: `ti-business-partner-identity-activated-event` 4.0.0, `ti-business-partner-identity-deactivated-event`
  3.0.0, `ti-business-partner-identity-updated-event` 4.0.0

## 4.21.2

### Changed

- Run the demo-data import as a delayed, ShedLock-protected scheduled job instead of an ApplicationReadyEvent
  listener

## 4.21.1

### Changed

- Order module: resolved SonarQube findings (lambda replaced by method reference)

## 4.21.0

### Added

- Order API: product offer, place order, read and search orders, protected by the partner roles
  `ti_@order_#read` and `ti_@order_#write`
- A free order (governmental partner, payment disabled, trust renewal) is settled at once and announced with
  `TiOrderSettledEvent`; a chargeable order waits for its payment
- Error code `product_not_available` (409) when a product cannot be ordered

### Changed

- Payment finalization: a payment that was never completed is marked as failed in one place only

### Fixed

- Paid demo orders are marked as provisioned, so they no longer count as open
- The product offer of an already submitted trust submission is "already provisioned" instead of "order in progress"

## 4.20.2

### Changed

- fixed deprecated usage of @Valid

## 4.20.1

### Changed

- Upgrade the jEAP Spring Boot parent from 41.45.1 to 42.0.0
- Remove the postgresql 42.7.15 override: the parent now manages 42.7.15
- Keep the commons-codec 1.23.0 override: the parent (via Spring Boot 4.2.0) still manages 1.22.1
- Re-scan the dependency trees and the container image with Snyk: no open high or critical findings. The
  unfixed jaxb-core XXE finding SNYK-JAVA-ORGGLASSFISHJAXB-20883142 stays ignored until 2027-01-16

## 4.20.0

### Added

- add a public `/ping` endpoint that answers with HTTP 200 and an empty body (IF-009.005), expose it in all
  B2B OpenAPI groups and allow unauthenticated access for the external health monitoring

### Changed

- Load Vault secrets as env variables in the entrypoint (needed for the MAV→Vault migration, EID-6952)

## 4.19.3

### Changed

- Fix sonar deprecation issue for payment endpoint which is gonna be removed with EID-7407

## 4.19.2

### Changed

- re-enabled `/api/v2/internal/payment/initiate` so we can test the payment flow. marked as deprecated.

## 4.19.1

### Changed

- Tests only: resolve a Sonar finding in the demo data import test

## 4.19.0

### Added

- Order model and order table; every payment now belongs to an order
- `provisioned` flag on the business partner; all existing partners are provisioned
- Filter payments by order (`orderIds`); `orderId` on the payment
- Offboarding also deletes the payments and orders of the business partner

### Changed

- Demo orders and payments are only created for demo partners without an order, and no longer reset on startup

### Removed

- The order-less payment endpoints `POST /api/v2/internal/payment/initiate` and
  `POST /api/v2/internal/payment/retry`, and the error code `payment_not_retryable`
- All existing payments are deleted by the migration, since a payment without an order is no longer valid

### Fixed

- A payment that was never opened at Saferpay or that Saferpay reports as not completed is marked as failed with a
  warning instead of an error, and the failed state is no longer rolled back
- The pending demo payment gets a Saferpay session far in the future, so the reconciliation job leaves it pending

## 4.18.7

### Changed

- Upgrade the jEAP Spring Boot parent from 41.45.0 to 41.45.1
- Keep the postgresql 42.7.15 override: the parent still manages 42.7.14
- Keep the commons-codec 1.23.0 override: the parent still manages 1.22.1
- Re-scan the dependency trees and the container image with Snyk: no open high or critical findings. The
  unfixed jaxb-core XXE finding SNYK-JAVA-ORGGLASSFISHJAXB-20883142 stays ignored until 2027-01-16

## 4.18.6

### Changed

- payment: upgrade to saferpay API 1.55
- payment: added missing notify-url in payment initiation
- payment: cancel-on-missing-liability-shift path is now respected
- payment: cardholder no longer hard coded
- payment: removed the `CANCELLED` payment status. A payment that the payer cancelled or aborted ends as `FAILED`,
  like a declined or expired one. The API no longer reports the status, and a filter that still sends it is rejected
  as an invalid value

## 4.18.5

### Fixed

- PAMS api does not answer with a good 404 on already deleted BPs but with a 401

## 4.18.4

### Changed

- Upgrade the jEAP Spring Boot parent from 41.44.0 to 41.45.0
- Keep the postgresql 42.7.15 and commons-codec 1.23.0 overrides: the parent still manages 42.7.14 and
  1.22.1
- Re-scan the dependency trees and the container image with Snyk: no open high or critical findings. The
  unfixed jaxb-core XXE finding SNYK-JAVA-ORGGLASSFISHJAXB-20883142 stays ignored until 2027-01-16

## 4.18.3

### Changed

- Upgrade the jEAP Spring Boot parent from 41.42.0 to 41.44.0
- Remove the Spring Boot 4.1.3, Spring Framework 7.0.11, Spring Security 7.1.3 and Spring Kafka 4.1.3
  overrides: the parent now manages Spring Boot 4.2.0, Spring Framework 7.1.0, Spring Security 7.2.0 and
  Spring Kafka 4.2.0
- Override commons-codec to 1.23.0 to fix SNYK-JAVA-COMMONSCODEC-22391319 (high) in commons-codec 1.22.1
- Add jackson-datatype-jsr310 to swiyu-core-business-service-app: Spring Boot 4.2 defaults to Jackson 3 and
  no longer provides the Jackson 2 datatype modules used by the OpenAPI-generated client code
- Keep the postgresql 42.7.15 override: the parent still manages 42.7.14
- Re-scan the dependency trees and the container image with Snyk after the upgrade: no open high or critical
  findings. The unfixed jaxb-core XXE finding SNYK-JAVA-ORGGLASSFISHJAXB-20883142 stays ignored until
  2027-01-16

## 4.18.2

### Changed

- Upgrade ch.admin.bit.jeap:jeap-spring-boot-parent from 41.41.0 to 41.42.0
- Override postgresql to 42.7.15 to fix seven Snyk findings (four critical, three high) in
  org.postgresql:postgresql 42.7.14 (SQL injection, failing open, uncontrolled search path element)
- Keep the Spring Boot 4.1.3, Spring Framework 7.0.11, Spring Security 7.1.3 and Spring Kafka 4.1.3
  overrides: the parent still manages Spring Boot 4.1.2
- Re-scan the dependency trees and the container image with Snyk: no open high or critical CVE findings.
  The only remaining Maven finding is the high severity license finding for
  com.github.albfernandez:juniversalchardet 2.3.0 (GPL-3.0, LGPL-3.0, MPL-1.1), which is not a CVE and has
  no version-based fix

## 4.18.1

### Changed

- Override Spring Boot to 4.1.3, Spring Framework to 7.0.11, Spring Security to 7.1.3 and Spring Kafka to 4.1.3
  to fix eleven Snyk findings (three critical, eight high) in spring-boot-actuator, spring-boot-security,
  spring-beans, spring-core, spring-web, spring-kafka, spring-security-core, spring-security-web and
  spring-security-oauth2-client; the latest jEAP parent 41.41.0 still manages Spring Boot 4.1.2 and pins the
  Spring and Spring Kafka versions literally
- Re-scan the dependency trees and the container image with Snyk: no open high or critical findings

## 4.18.0

### Added

- add payment receipt generation

## 4.17.2

### Fixed

- Tests only: resolve the Sonar findings of the payment tests (a redundant `toString()` on a `String`) and of
  `TrustOnboardingServiceIT`, whose `assertThrows` lambdas contained two possibly throwing calls

## 4.17.1

### Fixed

- Errors of the PAMS API when creating, updating or deleting a business partner now keep the underlying HTTP error as
  the cause, so the response body and stack trace are no longer lost

## 4.17.0

### Added

- `PaymentReconciliationJob`: every 5 minutes it finalizes `PENDING` payments whose Saferpay webhook never arrived,
  once their Saferpay session has expired. Also fixes the payment events, which could not be published before (missing
  message contracts, wrong Kafka key, missing transaction in the webhook)

## 4.16.0

### Fixed

- A trust onboarding submission can no longer be edited once it has been submitted or resubmitted: the update endpoint
  answers 400 with `editing_blocked` instead of failing with a server error
- A trust onboarding submission can no longer ask for a partner type other than the one the business partner has; an
  update that omits the partner type keeps the stored one instead of reading it as `BUSINESS`

## 4.15.0

### Added

- Validate the vqPS subject DID against the identifier registry and limit the DCQL query to 100'000 characters

## 4.14.11

### Changed

- Replace curl with local entrypoint.sh in Dockerfile

## 4.14.10

### Changed

- Upgrade the jEAP Spring Boot parent from 41.36.0 to 41.37.0
- Re-run the Snyk Maven and container scans: no open high or critical findings. The jaxb-core XXE finding
  SNYK-JAVA-ORGGLASSFISHJAXB-20883142 stays ignored until 2027-01-16: 4.0.9 is still the latest jaxb-ri
  release

## 4.14.9

### Fixed

- Upgrade the DID resolver library (`ch.admin.swiyu:didresolver`) from 2.9.0 to 2.10.1 for its security fixes

## 4.14.8

### Changed

- Re-verify the dependency tree with Snyk: no open high or critical findings. The jEAP Spring Boot parent 41.36.0
  is already the latest release, so no dependency update or override was required
- Drop the 11 ubi9 base-image curl and libacl Snyk ignores, which no longer match any finding in the container
  scan after the base image was refreshed
- The jaxb-core XXE finding SNYK-JAVA-ORGGLASSFISHJAXB-20883142 stays ignored until 2027-01-16: 4.0.9 is still
  the latest jaxb-ri release

## 4.14.7

### Fixed

- add sonar exemption

## 4.14.6

### Changed

- Upgrade the jEAP Spring Boot parent from 41.34.0 to 41.36.0

### Fixed

- Upgrade commons-codec from 1.22.1 to 1.23.0 in the discrete validator client, fixing the high severity
  finding SNYK-JAVA-COMMONSCODEC-22391319 (improper neutralization of null byte or NUL character)
- Renew the ubi9 base-image Snyk ignores for 14 days: no fixed base image is available yet

## 4.14.5

### Fixed

- Fixed saferpay callback endpoint being public

## 4.14.4

### Changed

- The SwissSign root CA for Saferpay is no longer part of the repository: it is now provided per stage via the
  GitOps helm values, like the other additional root CAs

## 4.14.3

### Fixed

- Saferpay calls no longer fail with "PKIX path building failed": the `saferpay` SSL bundle now trusts the SwissSign
  RSA TLS Root CA 2022 - 1, which is missing in the Java truststore of the image

## 4.14.2

### Fixed

- Saferpay is reachable from the stages: its calls can now go through an outgoing HTTP proxy (`payment.saferpay.proxy` /
  `PAYMENT_SAFERPAY_PROXY`, e.g. `http://prxp01.admin.ch:8080`)

## 4.14.1

### Fixed

- Resolved the Sonar findings in the re-verification code: `currentlyTrustedDids` returns an `Optional` instead of
  `null`, and the integration test lost two unused leftover helpers

## 4.14.0

### Fixed

- A re-verification keeps the commercial register entry: the derived submission inherits it from the latest succeeded
  submission, and an update resolves "requested value or keep the stored one" instead of reading a missing field as
  `false`
- Business partner identity events that arrive out of order are ignored when they are older than the stored state
- A renewal or profile change has to prove exactly the currently trusted DIDs, compared as sets: a missing DID, an
  additional one and one without a valid proof are rejected. Another DID is onboarded through the add-DID flow
  (`EIDARTFE-1301`)
- Editing a draft re-aligns its proofs with the current trusted set, so a draft whose trusted set moved in the meantime
  can still be submitted
- The proof-of-possession check of a re-verification no longer depends on the registration feature toggle
- Applying an approved submission no longer branches on a null contact: every creation path supplies one and
  `contact_email` is NOT NULL, so the branch was unreachable
- Changing the commercial register entry discards a signed Declaration of Intent only for an `INDIVIDUAL`, where it
  selects the template. For `BUSINESS` and `GOVERNMENTAL_INSTITUTION` the signature is kept

## 4.13.1

### Fixed

- Tests only: resolve Sonar findings in the payment retry tests (one throwing call per `assertThatThrownBy` lambda) and
  fix the flaky `TrustOnboardingServiceIT.markAsInformationRequested_succeeds`, which failed when the clock crossed a
  second between two `Instant.now()` calls

## 4.13.0

### Added

- `POST /api/v2/internal/payment/retry` starts a new payment for a payment that failed or was cancelled, so the user can
  pay again. The previous payment is left unchanged: every attempt needs its own referenceId and Saferpay token, so a
  retry creates a new payment with the same product, amount and currency and sends the browser back to the same frontend
  page with the new payment id. A payment that is still pending or already succeeded is answered with `409 Conflict` and
  the new error code `payment_not_retryable`.

## 4.12.2

### Changed

- Upgrade the jEAP Spring Boot parent from 41.33.0 to 41.34.0

## 4.12.1

### Fixed

- `ContactDto`: the deprecated `address` field is no longer written when mapping a business partner's contact. It was
  always `null` and stays `null` in the response
- Resolve Sonar code smells in the business partner mapping and its tests

## 4.12.0

### Added

- Publish `TiBusinessPartner` change notifications through the transactional outbox: `TiBusinessPartnerUpdatedEvent`
  on partner registration, portal and management updates, `hardDeleteAllowed` changes and on the DevOps sync triggers
  (single partner and sync all), and `TiBusinessPartnerHardDeletedEvent` when a partner is hard deleted. Identity
  changes originating from TMS are never echoed back

### Changed

- `BusinessPartnerDto`: remove the deprecated fields `contactEmailAddress` and `contactPhone`. Use `contact.email` and
  `contact.phone` instead. The deprecated `trustVerificationStatus` and `maxDateForTrustVerificationStatus` fields stay
  until EID-7245
- `TrustOnboardingSubmissionDto`: remove `correspondingLanguage`. The `corresponding_language` column is dropped from
  `trust_onboarding_submission` (Flyway migration `V4_12_0`)

### Removed

- Legacy API types `BusinessEntityDto`, `CreateBusinessEntityDto` and `UpdateBusinessEntityDto`, and the obsolete
  `BusinessPartnerService` read/update methods `getAllEntities`, `getBusinessEntity` and `updateBusinessEntity`
- The deprecated `BusinessEntity` contact convenience getters `getContactEmail`/`getContactPhone` and the unused
  `BusinessEntity.setName` setter

## 4.11.5

### Changed

- Moved from TiPaymentNoficationReceivedEvent to TiPaymentChangeNotificationReceivedEvent

## 4.11.4

### Changed

- Upgrade the jEAP Spring Boot parent from 41.30.0 to 41.33.0

## 4.11.3

### Changed

- DevOps sync endpoints now require business partner sync permission instead of write

## 4.11.2

### Changed

- Fix verification of Add Did Proof of possession

## 4.11.1

### Changed

- Upgrade the jEAP Spring Boot parent from 41.28.0 to 41.30.0 and remove the obsolete Jackson overrides: the parent now
  manages Jackson 2.22.4 / 3.2.4

## 4.11.0

### Changed

- Added new email notification after did initialization with a new url query param to show a notification for the user.

## 4.10.3

### Changed

- Upgrade the jEAP Spring Boot parent from 41.23.0 to 41.28.0 and remove the obsolete Tomcat, PostgreSQL, Guava and
  snappy-java overrides: the parent now manages Tomcat 11.0.27, PostgreSQL 42.7.14, Guava 33.7.2-jre and snappy-java
  1.1.10.12

### Fixed

- Override Jackson to 2.22.4 / 3.2.4 to fix the critical deserialization findings
  SNYK-JAVA-COMFASTERXMLJACKSONCORE-21761837 and SNYK-JAVA-TOOLSJACKSONCORE-21761838

## 4.10.2

### Changed

- contact details are no longer removed when a TrustOnboardingSubmission succeeded
- creating a TrustOnboardingSubmission of type PROFILE_CHANGE_MANDATORY is no longer failing if the trustExpiry date is
  not within the 3 years. This validation is not yet working service portal ui flows. Only a warning is logged for now.
- create a 2nd demo business partner which is in state RE_VERIFICATION_REQUIRED

## 4.10.1

### Fixed

- Override the embedded Tomcat to 11.0.27 to fix six Snyk findings on Tomcat 11.0.25 (four critical and two high,
  including CVE-2026-101356 and CVE-2026-101296); 11.0.26 was no longer sufficient

## 4.10.0

### Added

- Saferpay callback handling with event publishing (TiPaymentNotificationReceivedEvent)
- implement payment finalization with Saferpay Assert and Capture API calls
- add payment state transitions (SUCCEEDED, CANCELLED) and liability shift tracking
- add TiPaymentSucceededEvent publishing and audit logging for successful payments
- add Kafka consumer and processor for payment change notifications

## 4.9.2

### Changed

- creation of a TrustOnboardingSubmission of type PROFILE_CHANGE_VOLUNTARY is no longer bound to a specific expiration
  threshold

## 4.9.1

### Changed

- Use the business partner identity status and the submission type to compute the verification progress of profile
  changes and renewals

## 4.9.0

### Added

- Internal endpoints to read a single payment and all payments paged and filtered
- implement Saferpay callback handling with event publishing

## 4.8.0

### Added

- support EdDSA verification methods for did:webvh log upload

## 4.7.0

### Changed

- Sync Demo BPs to PAMS

## 4.6.4

### Changed

- Upgrade the jEAP Spring Boot parent from 41.21.0 to 41.23.0

## 4.6.3

### Changed

- Only update PAMS BP info if name is changed

## 4.6.2

### Changed

- fix interpreting whitespace UID as uid when submitting TrustOnboardingSubmission
- when creating a new TrustOnboardingSubmission of type PROFILE_CHANGE_VOLUNTARY, PROFILE_CHANGE_MANDATORY or RENEWAL,
  the proof-of-possessions are initialized with the current trusted identifiers

## 4.6.1

### Changed

- Missing Audit events are now also delivered as scheduled audit commands instead of immediate sends

## 4.6.0

### Changed

- Audit events are now delivered as scheduled audit commands instead of immediate sends
- Updated jeap-spring-boot-parent from 41.14.0 to 41.21.0

## 4.5.6

### Removed

- The deprecated `region` field of the embeddable address, together with its demo data and mapper remnants

## 4.5.5

### Changed

- demo data fixes
- when upserting a TrustOnboardingSubmission it is now validated that the type did not change

## 4.5.4

### Fixed

- Raise the PostgreSQL JDBC driver to 42.7.14 for CVE-2026-107314 (fails open on cleartext-password requests)
- Raise snappy-java to 1.1.10.12 for CVE-2026-108106 and CVE-2026-93452, and drop the two obsolete snappy ignores
- Raise guava to 33.7.2-jre for CVE-2026-102554
- Ignore the jaxb-core XXE finding (CVE-2026-92877) until 16.01.2027 — no fixed release exists yet

## 4.5.3

### Fixed

- Restore migration 4.2.4 and move the payment table migration after it, so it is applied on existing databases

## 4.5.2

### Fixed

- Fixed flyway script naming conflict

## 4.5.1

### Fixed

- Resolve Sonar code-smell findings in the payment module

## 4.5.0

### Added

- Initiate Payment with Saferpay

## 4.4.4

### Changed

- fix missing dids in demodata

## 4.4.3

### Fixed

- Resolve Sonar code-smell findings in the trust onboarding verification progress tests

## 4.4.2

### Changed

- Updated the calculation of trust onboarding progress state

## 4.4.1

### Fixed

- Raise the embedded Tomcat to 11.0.26 for a critical authentication bypass (CVE-2026-69484, authentication bypass by
  alternate name) reported by Snyk on `tomcat-embed-websocket`. Pinned via the `tomcat.version` property so that
  `tomcat-embed-core` and `tomcat-embed-el` move with it instead of mixing releases inside one Tomcat. A parent bump is
  no alternative: every jeap parent up to 41.17.1 still pins 11.0.25.

## 4.4.0

### Added

- Offboarding: CBS consumes `TiHardDeleteBusinessPartnerCommand` and irreversibly deletes a business partner with all
  its data - core DB, status-registry DB, identifier-registry DB, the onboarding documents in S3 and the partner in
  PAMS. The deletion runs per datasource in a fixed order (children before parents, registry rows before the core rows
  that point at them) and can be repeated: a redelivered command resumes an interrupted run instead of failing.
- Offboarding safeguard is enforced on deletion: a partner whose `hardDeleteAllowed` flag is not set is refused with a
  visible error and the command is kept for resending, so ops can arm the partner and retry. Nothing is deleted in that
  case.
- Audit records with the pre-deletion snapshot for every deleted object: `BUSINESS_PARTNER_DELETED`,
  `BUSINESS_PARTNER_DOCUMENT_DELETED`, `IDENTIFIER_ENTRY_DELETED` (including the DID log) and `STATUS_LIST_DELETED`
  (including the status list). The trigger is taken from the deletion command, so the audit names the person who ordered
  the offboarding and not the consuming service.
- `TiBusinessPartnerHardDeletedEvent` is published after the core DB rows are gone, in the same transaction, so the
  trust management service can clean up its own data.

## 4.3.0

### Added

- Statistics Module

## 4.2.5

### Changed

- Update jeap-spring-boot-parent 41.3.0 -> 41.14.0 to fix the Jackson CVEs reported by Snyk: jackson 2.x 2.22.3 and
  jackson 3.x 3.2.3 are managed by the parent as of 41.13.0, so the Jackson CVE overrides are removed; the Tomcat
  override is removed as well because the parent now pins 11.0.25 itself

## 4.2.4

### Fixed

- OptimisticLockException when approving a TrustOnboardingSubmission: BusinessPartnerIdentity is now its own entity
  (table business_partner_identity), so TMS identity events no longer update the business partner row.

## 4.2.3

### Changed

- refactorings around TrustOnboardingSubmission
- improving of architectural rules

## 4.2.2

### Changed

- fix CVE SNYK-JAVA-COMFASTERXMLJACKSONCORE-20059683, SNYK-JAVA-COMFASTERXMLJACKSONCORE-20059179,
  SNYK-JAVA-TOOLSJACKSONCORE-20059180, SNYK-JAVA-TOOLSJACKSONCORE-20059682

## 4.2.1

### Changed

- Improve integration test

## 4.2.0

### Changed

- Contract cleanup for localized organization names: remove deprecated BusinessPartner name fields, request-level
  correspondingLanguage and MultiLanguageText entityName

## 4.1.3

### Added

- Add hardDeleteAllowed safeguard to business partners with ops toggle endpoint

## 4.1.2

### Changed

- fix SonarQube issues

## 4.1.1

### Added

- add GitHub action for SBOM generation

## 4.1.0

### Added

- Create and update PROFILE_CHANGE (mandatory/voluntary) and RENEWAL trust-onboarding submissions from verified partner
  data

## 4.0.7

### Changed

- make sure the global config is applied to all the Data sources

## 4.0.6

### Changed

- skip SNYK-JAVA-ORGXERIALSNAPPY-19964087

## 4.0.5

### Changed

- fix openapi configuration to avoid introspecting JsonNode class

## 4.0.4

### Fixed

- Resolve sonar findings (misleading comment in ArchitectureTest, duplicated test body in DevopsInternalControllerIT)

## 4.0.3

### Added

- Publish TiBusinessPartnerUpdatedEvent on business partner create/update and DevOps sync endpoints.

## 4.0.2

### Changed

- Update dependencies: archunit, spotless, sonar, greenmail, jackson-databind-nullable, openapi-generator, didresolver,
  openfeign-querydsl, kotlin, pdfbox, bcprov, jackson, commons-codec, mockserver, and docker-compose images

## 4.0.1

### Changed

- Extend support of nullability for BusinessPartnerType

## 4.0.0

### Changed

- Contract onboarding v1
- Remove CVE workaround for com.github.luben:zstd-jni:1.5.7-14

## 3.44.1

### Changed

- Fix cve about json-schema-validator, snappy-java, jackson-databind-nullable

## 3.44.0

### Added

- Added validation to status list upload (v2) that a status list must be newer than the one already uploaded (iat
  compare)
- Update jeap-spring-boot-parent -> 41.3.0

## 3.43.3

### Fixed

- Raise embedded Tomcat to 11.0.25, fixing three critical authentication and authorisation bypasses (CVE-2026-65182,
  CVE-2026-65905, CVE-2026-68525)

## 3.43.2

### Fixed

- Fix Sonar findings in `HtmlToPlainTextConverter`:
    - split the non-text element regex into three simple patterns, bringing its complexity under the allowed limit
    - escape the non-breaking space in the entity table, which was an invisible literal
    - reduce the reader loop to a single exit
    - move `tagName`, `href`, `normalise` and `wrap` into `Reader`, which is their only caller
    - replace the chained link condition with a named predicate, and the group fallbacks with
      `Objects.requireNonNullElse`
    - drop `flushListItem`, which did the same as `flushBlock` inside a list

### Changed

- The local SMTP sink is Mailpit instead of MailHog, on the same ports. The system tests read the mailbox through
  its API, and the stage they run against uses the same image - MailHog's API is not compatible with it

## 3.43.1

### Added

- `HtmlToPlainTextConverter`, which derives the text/plain part of the multipart message from the rendered HTML
- `DevHtmlEmailPreviewTest`, which writes a browser preview of all 15 emails to target/email-preview

### Changed

- Partner notification emails are sent as HTML multipart (text/plain and text/html) with hyperlinks, the swiyu logo
  as an inline image and accessible, W3C-conformant markup
- The email code reads the rendered documents without a third-party HTML parser: the subject comes out of `<title>`,
  the inline images out of the `cid:` references, and the text/plain part out of a single pass over the body
- The 15 email templates are HTML documents; the subject comes from `<title>` and the language sections from
  `<section lang="...">`
- Renamed `Email.plainTextMessage` to `Email.body`
- Added CVE override for com.github.luben:zstd-jni 1.5.7-14. It arrives transitively through kafka-clients; 1.5.6-10
  carries five high severity issues

### Removed

- The 15 plain-text email templates. The HTML templates replace them, and the `text/plain` part of the message is
  derived from the rendered HTML when sending

## 3.43.0

### Changed

- Allow partial profile edit for non-relevant information on the profile page to align with ui functionality
- Fix demo data to be consistent with flow capabilities

## 3.42.36

### Changed

- fixed audit categories and field names
- each sent email leads not to an audit event

## 3.42.35

### Fixed

- Fix sonar findings

## 3.42.34

### Fixed

- Fix sonar issue java:S1612 in EmailNotificationJobIT: replaced a lambda that only forwarded its argument with a method
  reference

## 3.42.33

### Added

- Added trust onboarding 'request additional information' (resubmit) support: submissions in the INFORMATION_REQUESTED
  state now carry a resubmit deadline and demo data showcases the flow.

## 3.42.32

### Added

- Nightly job publishing the scheduled partner notification emails: a reminder 180 / 150 / 120 / 90 / 30 days before the
  Trust Identity expires, and a reminder once a submission has been waiting for review for six days
- The reminders carry a composed, reproducible idempotence id instead of a generated one, so a partner is reminded once
  per stage and not once per night the job runs
- Configuration of the job via `EMAIL_NOTIFICATION_CRON` (default 03:15), `EMAIL_NOTIFICATION_WINDOW`
  (default 4d) and `EMAIL_NOTIFICATION_PAGE_SIZE` (default 100)
- The reviewed DE/FR/IT/EN texts of the three scheduled emails, taken from Email Templates v65. Only the repeated
  renewal reminder counts the remaining days down; the initial reminder and the delayed review notice state their period
  in the text or name none at all

### Removed

- Column `sent_notification.sent_at`. It held the same instant as `created_at`, which the auditing listener stamps in
  the same transaction, and nothing read it

## 3.42.31

### Changed

- Updated jeap-spring-boot-parent -> 40.4.0

## 3.42.30

### Changed

- Updated jeap-spring-boot-parent -> 40.1.0

## 3.42.29

### Fixed

- Fix sonar issues

## 3.42.28

### Added

- Consume the TiSendEmailCommand and send the composed partner notification email via SMTP. Every send is recorded in
  the new `sent_notification` table, so a redelivered command never results in a second email
- SMTP configuration via `spring.mail.*`. `MAIL_HOST` has no default and must be set on every stage, optionally with
  `MAIL_USERNAME` / `MAIL_PASSWORD` and `MAIL_SMTP_AUTH` where the gateway requires credentials
- MailHog in `docker-compose.local.yml` as a local SMTP sink, with its web UI on port 8025

## 3.42.27

### Fixed

- Removed incorrect @NotNull on TrustOnboardingSubmissionDto.contactPerson, which can legitimately be null for draft
  submissions

## 3.42.26

### Added

- Add demo data for protected verification submissions to support local end-to-end testing of the approve/reject flow

## 3.42.25

### Changed

- Moved trust onboarding correspondence language from the submission root to `contactPerson.correspondingLanguage`. The
  deprecated request-level `correspondingLanguage` field is still accepted as a fallback for API compatibility
- Restructured the business partner creation contract to carry nested `contact` and `address` objects. The contact now
  includes first name, last name and correspondence language, which are persisted on the business entity. Contact email
  is now validated for format.

## 3.42.24

### Changed

- Update ti-trust-onboarding-information-requested-event to 5.0.0.

## 3.42.23

### Added

- Expose submission type on the trust onboarding submission (always REGISTRATION for now; further types later)
  (EID-6622)

## 3.42.22

### Changed

- Demo Data update
- Event handlers do use their own service id now
- Update ti-business-partner-identity-activated-event to 3.0.0.
- Update ti-business-partner-identity-updated-event to 3.0.0.

## 3.42.21

### Changed

- fixed race condition when publishing vqps submissions (cloud-native approach by using db polling)

## 3.42.20

### Added

- Publish a TiSendEmailCommand with the fully composed partner notification email (subject and plain text body in
  DE/FR/IT/EN) for every trust event, gated by the `app.functionality.email-enabled` functionality flag
  (`FUNCTIONALITY_EMAIL_ENABLED`)

### Changed

- Updated spring boot parent
- Added CVE override for at.yawk.lz4:lz4-java
- Removed CVE override for ch.qos.logback:logback-classic
- Removed CVE override for org.apache.httpcomponents.core5:httpcore5-h2
- Removed CVE override for com.fasterxml.jackson.core:jackson-annotation

## 3.42.19

### Changed

- fixed race condition when publishing vqps submission

## 3.42.18

### Changed

- Merge TMS and CBS demo data to create comprehensive demo data scenario descriptions

## 3.42.17

### Changed

- Activate BusinessPartnerIdentity for demo business partners with a succeeded trust onboarding submission, so
  ProtectedVerification requests are no longer incorrectly rejected as untrusted

## 3.42.16

### Changed

- fixed missing dependency in discrete validator client

## 3.42.15

### Changed

- Updated demo data structure

## 3.42.14

### Changed

- fixed CVE-2026-8763, CVE-2026-58062, CVE-2026-59650 in discrete validator client
- adding kafka to local docker-compose since required for demo-data

## 3.42.13

### Changed

- Add missing delection for test data wich lead to error during mock data injection

## 3.42.12

### Changed

- Provide max data for verification for the BusinessPartner status values
  BusinessPartnerTrustStatus.ReVerificationStarted, BusinessPartnerTrustStatus.VerificationStarted
- For the partner status IdentityVerificationProgressStatusDto.VERIFICATION_INFORMATION_REQUESTED temporarily the same
  value is used like for

## 3.42.11

### Added

- Add Demo Data for Trusted Gov Business Partner

## 3.42.10

### Added

- Add protected verification submissions for AHV request

## 3.42.9

### Added

- Add overdue business partner and trust onboarding submission demo data
- Add jeap consumer contract for BusinessPartnerIdentity events

## 3.42.8

### Changed

- Fix sonar findings from latest merge

## 3.42.7

### Changed

- Upgrade used business partner identity event version
- Fix sonar findings

## 3.42.6

### Added

- Replace flat `contactEmail` / `contactPhone` / `trustVerificationStatus` fields on `BusinessEntity` with an embedded
  `Contact` (shared with `TrustOnboardingSubmission`) and a new `BusinessPartnerIdentity` embeddable.
- `Contact` gains `correspondingLanguage : Language`; the deprecated `address` field is removed from the embeddable
  (address overlap with `TrustOnboardingSubmission.contactPerson` handled via `@AttributeOverride`).
- New `BusinessPartnerIdentity` embeddable holds `status`, `validUntil`, `trustedIdentifier`, `lastActivated`, `uid`,
  `entityName`, `tmsVersion` — all owned by the Trust Management Service.
- Flyway migration `V1_24_0` adds BPI columns to `business_entity`, seeds `BusinessPartnerIdentity` from the latest
  SUCCEEDED `TrustOnboardingSubmission` (including DIDs from `TrustAdditionalDidsSubmission`), and drops the old
  `trust_verification_status` / `max_date_for_trust_verification_status` columns.
- New Kafka consumers `TiBusinessPartnerIdentityEventConsumer` + `TiBusinessPartnerIdentityEventProcessor` subscribe to
  TMS events `TiBusinessPartnerIdentityActivatedEvent`, `TiBusinessPartnerIdentityUpdatedEvent`,
  `TiBusinessPartnerIdentityDeactivatedEvent` and apply changes to `BusinessPartnerIdentity`.
- New endpoint `PUT /api/v2/internal/management/business-partners/{id}` — updates address and contact (always); also
  updates name and uid when the partner's identity is not yet ACTIVE.
- New endpoint `GET /api/v2/internal/management/business-partners/{businessPartnerId}/verification-progress` — returns
  `IdentityVerificationProgressDto` computed on the fly from `BusinessPartnerIdentity` + `TrustOnboardingSubmission`
  history.
- New enum `IdentityVerificationProgressDto` with 11 states covering the full first-time and re-verification lifecycle
  (`VERIFICATION_NOT_STARTED`, `VERIFICATION_STARTED`, `VERIFICATION_IN_PROGRESS`, `VERIFICATION_INFORMATION_REQUESTED`,
  `VERIFICATION_SUCCEEDED`, `RE_VERIFICATION_REQUIRED`, `RE_VERIFICATION_STARTED`, `RE_VERIFICATION_IN_PROGRESS`, and
  reserved `REJECTED`/`RE_VERIFICATION_SUCCEEDED` for EID-6620).
- `BusinessPartnerDto` gains new fields `contact : ContactDto` and
  `businessPartnerIdentity : BusinessPartnerIdentityDto`; deprecated fields `name`, `contactPhone`,
  `contactEmailAddress`, `trustVerificationStatus`, `maxDateForTrustVerificationStatus` are retained for backward
  compatibility.
- `ContactDto` gains `correspondingLanguage : LanguageDto`; deprecated `address` field is kept.
- The deprecated `trustVerificationStatus` in `BusinessPartnerDto` is now **computed on every read** (never persisted)
  from `BusinessPartnerIdentity` + submission history — no DB column required. The `PAMS` update call uses the TMS-owned
  `BusinessPartnerIdentity.entityName` when the identity is ACTIVE, and the self-declared `entityName` otherwise.

### Changed

- Migrate to Spring Boot 4 / Spring Framework 7 (jeap-spring-boot-parent 37.6.0)
- Remove CVE overrides for logback-core, postgresql and tomcat-embed-core now that the parent BOM already supplies safe
  (or newer, in the tomcat-embed-core case) versions

### Fixed

- Fix custom `hasRole`/`hasRoleForPartner` `@PreAuthorize` SpEL expressions no longer resolving (required bumping past
  jeap-spring-boot-security-starter 23.10.1)
- Add `spring-boot-security-test` dependency so `@WithJeapAuthenticationToken` works again with MockMvc-based
  integration tests
- Add missing `deferred_message.sampled` column migration required by the newer jeap-messaging-outbox schema
- Fix sliced `@DataJpaTest` context missing a `Tracer` bean by switching `@AutoConfigureMetrics` to
  `@AutoConfigureTracing`

## 3.42.5

### Fixed

- Fixed migration script conflict

## 3.42.4

### Changed

- Add CVE overrides

## 3.42.3

### Fixed

- Restrict JWT DID resolution to known swiyu registries and replace manual key lookup with library-provided method.

## 3.42.2

### Changed

- Update demo data

## 3.42.1

### Fixed

- Add CVE overrides

## 3.42.0

### Added

- Add state & identifier specific limit endpoints

## 3.41.3

### Changed

- add more unit test
- fix validation of POP
- fix tiny bugs in the conversion of TrustOnboardingSubmission

## 3.41.2

### Fix

- Add signing rule for test data
- Add public resolve url template for profile combination local,test-data-injection

## 3.41.1

### Changed

- Re-apply migration of `business_entity` records with type `UNKNOWN` or `INDIVIDUAL` to `BUSINESS` (migration
  `V1_22_0`), covering any partners created between the initial `V1_21_0` migration and the enforcement of the type
  constraint.
- Sync `requested_partner_type` on all `TrustOnboardingSubmission` records to match the current type of their associated
  `business_entity`, ensuring submissions that were created with `UNKNOWN` or `INDIVIDUAL` are updated to
  `BUSINESS`.

## 3.41.0

### Added

- Explicit check for existence of the BP ID in the ecosystem before interacting with the status lists.

## 3.40.7

### Changed

- Update demo data to align with feature set (Disable INDIVIDUAL BPs)

## 3.40.6

### Changed

- Format address in doi pdf correctly if street is missing

## 3.40.5

### Changed

- refactored discrete validator into maven sub-module

## 3.40.4

### Changed

- Marked UNKNOWN business partner type as to be removed with contract story EID-6656

## 3.40.3

### Changed

- Migrate all `business_entity` records with type `UNKNOWN` or `INDIVIDUAL` to `BUSINESS` (migration `V1_21_0`). The new
  v2 onboarding flow (`/api/v2/internal/management/business-partners/`) always requires an explicit partner type, so
  `UNKNOWN` is no longer produced for new partners.
- Deprecated `BusinessPartnerType.UNKNOWN` and `BusinessPartnerTypeDto.UNKNOWN`. All existing occurrences have been
  migrated; this value must not be used in new onboarding requests via the v2 controller.

## 3.40.2

### Changed

- Update confluentinc/cp-enterprise-control-center from 7.9.5 to 7.9.8
- Update confluentinc/cp-enterprise-kafka from 7.9.5 to 7.9.8
- Update confluentinc/cp-schema-registry from 7.9.5 to 7.9.8
- Update confluentinc/cp-zookeeper from 7.9.5 to 7.9.8
- Update maven from 3.9.12 to 3.9.16
- Update repo.bit.admin.ch:8444/postgres from 17.8 to 17.10
- Update at.yawk.lz4:lz4-java from 1.10.1 to 1.11.1
- Update net.java.dev.jna:jna from 5.18.1 to 5.19.1
- Update org.jetbrains.kotlin:kotlin-stdlib from 2.2.21 to 2.4.0
- Update org.apache.commons:commons-fileupload2-jakarta-servlet6 from 2.0.0-M4 to 2.0.0-M5
- Update org.apache.commons:commons-fileupload2-core from 2.0.0-M4 to 2.0.0-M5
- Update commons-logging:commons-logging from 1.2 to 1.4.0
- Update commons-io:commons-io from 2.19.0 to 2.22.0
- Update commons-codec:commons-codec from 1.11 to 1.22.0
- Update jakarta.json:jakarta.json-api from 2.1.2 to 2.1.3
- Update jakarta.activation:jakarta.activation-api from 2.1.2 to 2.1.4
- Update jakarta.xml.bind:jakarta.xml.bind-api from 4.0.0 to 4.0.5
- Update com.fasterxml.jackson.module:jackson-module-jakarta-xmlbind-annotations from 2.17.2 to 2.22.1
- Update com.fasterxml.jackson.jakarta.rs:jackson-jakarta-rs-base from 2.17.2 to 2.22.1
- Update com.fasterxml.jackson.jakarta.rs:jackson-jakarta-rs-json-provider from 2.17.2 to 2.22.1
- Update org.sonarsource.scanner.maven:sonar-maven-plugin from 5.5.0.6356 to 5.7.0.6970
- Update org.apache.maven.plugins:maven-surefire-plugin from 3.5.5 to 3.5.6
- Update ch.qos.logback:logback-core from 1.5.36 to 1.5.38
- Update ch.qos.logback:logback-classic from 1.5.36 to 1.5.38
- Update org.glassfish.jersey.connectors:jersey-apache-connector from 3.1.10 to 3.1.12
- Update org.glassfish.jersey.inject:jersey-hk2 from 3.1.10 to 3.1.12
- Update org.glassfish.jersey.core:jersey-common from 3.1.10 to 3.1.12
- Update org.glassfish.jersey.core:jersey-client from 3.1.10 to 3.1.12
- Update io.github.openfeign.querydsl:querydsl-jpa-spring from 7.1 to 7.4.0
- Update io.github.openfeign.querydsl:querydsl-apt from 7.1 to 7.4.0
- Update org.openapitools:openapi-generator-maven-plugin from 7.20.0 to 7.23.0
- Update com.diffplug.spotless:spotless-maven-plugin from 3.2.1 to 3.8.0
- Update org.openapitools:jackson-databind-nullable from 0.2.9 to 0.2.10
- Update com.nimbusds:nimbus-jose-jwt from 10.8 to 10.9.1
- Update com.tngtech.archunit:archunit-junit5 from 1.4.1 to 1.4.2
- Update com.tngtech.archunit:archunit-junit5 from 1.4.1 to 1.4.2
- Update com.tngtech.archunit:archunit-junit5 from 1.4.1 to 1.4.2

## 3.40.1

### Changed

- Update demo data to align with sonar ruleset

## 3.40.0

### Changed

- Identifier ID generation now explicit

### Added

- Support for local E2E tests

## 3.39.7

### Fixed

- Fix identifier update returning 500 instead of 400 for a did log with an unrecognized DID method

## 3.39.6

### Changed

- removed EIDARTFE_754_VC_SCHEMA feature toggle from VqpsSubmissionB2BController. They are unrelated
- removed unused feature toggle EID_5540_UPDATE_IS_GOVERNMENT

## 3.39.5

### Changed

- Update README.md file

## 3.39.4

### Changed

- Fix missing tracing span when loading demo data and during integration tests

## 3.39.3

### Changed

- Version bump logback to 1.5.36 and org.glassfish.jersey to 3.1.10 for security fixes

## 3.39.2

### Added

- Add declaration of intent templates in it,fr,en,de for actor type gov and biz

## 3.39.1

### Changed

- Add some details in the failure responses during the AddDitSubmission creation process

## 3.39.0

### Added

- Add multi-language entity names for business partner V2 responses and persist new trust onboarding organization name
  translations.

## 3.38.2

### Fixed

- Add iss claim into messaging system security context

## 3.38.1

### Changed

- Bump bouncycastle version to 1.84 to fix HIGH vulnerabilities

## 3.38.0

### Added

- Send portal audit commands for business partner registration/updates, trust onboarding document uploads and trust
  onboarding submissions

## 3.37.6

### Fixed

- fixed sonar issue

## 3.37.5

### Changed

- version bump ch.admin.swiyu:didresolver to 2.8.2 (security fix, no CVE)

## 3.37.4

### Changed

- version bump jeap-spring-boot-parent to 33.11.0

## 3.37.3

### Changed

- version bump org.glassfish.jersey to 3.1.10 (CVE-2025-12383)

## 3.37.2

### Changed

- version bump spring-kafka to 3.3.16 (CVE-2026-41731)
- version bump jeap-spring-boot-parent to 33.9.0

## 3.37.1

### Changed

- refactored scheduled jobs into a dedicated module

## 3.37.0

### Changed

- Add validation of declaration of intent with external diskreter validator service

## 3.36.0

### Added

- Send registry audit commands for identifier and status registry operations

## 3.35.0

### Changed

- Enable virtual threads (Project Loom) for Tomcat, @Async, and @Scheduled tasks

## 3.34.3

### Fixed

- fixed issue with not executing flyway migrations on openshift

## 3.34.2

### Fixed

- Resolve race condition on concurrent PUT identifier entry requests causing duplicate-key 500 error

## 3.34.1

### Fixed

- Add `@ValidLocalizedMap` validation to `VqpsSubmissionInternalDto.purposeName` and `purposeDescription` so the
  internal API contract enforces the same localized-map rules (default key required, BCP-47 locale keys) as the
  create-request DTO and domain entity

## 3.34.0

### Changed

- Add download/generation of filled doi document in requested language based current trust onboarding submission content

## 3.33.0

### Added

- Allow business partners to delete trust onboarding submission documents when the submission is in state UNSUBMITTED or
  INFORMATION_REQUESTED

## 3.32.0

### Added

- Allow attribute "profile_version" in DIDDoc

## 3.31.0

### Added

- Validate the DCQL Queries that are submitted for vqPS

## 3.30.0

### Changed

- waiting for publication of a VQPS is now optional when creating a VqpsSubmission

## 3.29.1

### Changed

- Improve validation error messages for trust onboarding and base onboarding to include which field is missing or
  invalid, and what the expected format is.

## 3.29.0

### Changed

- Align pattern validation for trust onboarding and base onboarding with swiyu-ecosystem-portal. This includes:
    - static uid validation if present
    - static swiss zip code validation
    - other mandatory fields

## 3.28.0

### Added

- Added Submission of Verification Query Public Statement (vqPS)

## 3.27.0

### Changed

- Add missing attributes apping for trust onboarding submission

## 3.26.0

### Added

- Added dummy declaration of intent templates for all doi-variants and languages.
- Draft implementation of the filling service for the pdfs using PDFBox.

## 3.25.0

### Added

- New B2B API endpoint `PUT /api/v2/status/.../status-list-entries/{id}` with Swiss profile conformity validation: `typ`
  header (`statuslist+jwt`), `profile_version` header (`swiss-profile-vc:1.0.0`), `exp` claim, decompressed `lst` size
  limit (200KB, zip-bomb protected), and bit-alignment checks.

### Deprecated

- `PUT /api/v1/status/.../status-list-entries/{id}` is deprecated in favour of the v2 endpoint.

## 3.24.0

### Added

- Added signingRule and signatories to TrustOnboardingSubmission

## 3.23.11

### Changed

- bump parent to fix some vulnerabilities.

## 3.23.10

### Changed

- StatusListValidator now derives the DID from kid header instead of iss claim when validating status list ownership

## 3.23.9

### Changed

- Removed dependency requirement on DIDDocs to contain an "authentication" key

## 3.23.8

### Changed

- Removed dependency on iss claim during statuslist issuer validation

## 3.23.7

### Changed

- Removed constraint that a status lists needs to contain an iss claim

## 3.23.6

### Changed

- Removed constraint that a JWTs kid needs to match its iss claim

## 3.23.5

### Changed

- Sanitize filename of partner document before uploading to S3

## 3.23.4

### Fixed

- Fixed `AuditObject.type` value in `CreateAuditRecordCommand` from `StatusList` to `STATUS_LIST` to match the expected
  naming convention

## 3.23.3

### Changed

- Removed deprecated `isGovActor` field from `TrustOnboardingSubmissionDto`
- `type` field in `CreateBusinessEntityDto` is now required (`@NotNull`)

## 3.23.2

### Changed

- Updated setVersions script to ensure -SNAPSHOT suffix and CHANGELOG entry

## 3.23.1

### Changed

- Updated to JEAP 33.6.0 which fixes broken health indicator metrics for multi db

## 3.23.0

### Changed

- Removed @context requirement for DIDDoc & DIDLogs
- Updated DIDResolver to 2.7, allowing for JSON Representation of DIDDoc & DIDLogs

## 3.22.9

### Fixed

- Exclude business partner role required to access API self-service-portal apimgmt%selfservice from token by using
  custom converter. Change was introduced by jeap with jeap-spring-boot-starters version 21.0.0.
  See https://bitbucket.bit.admin.ch/projects/JEAP/repos/jeap-spring-boot-starters/browse/CHANGELOG.md

## 3.22.8

### Fixed

- Updated jeap-spring-boot-parent to 33.2.0 to resolve tomcat CVEs

## 3.22.7

### Changed

- Align API error responses to use `BusinessExceptionErrorCode` directly and extend schemas with possible business error
  codes.

## 3.22.6

### Changed

- Enhance exception message for identifier registry url mismatch

## 3.22.5

### Fixed

- patch CVE-2026-33871

## 3.22.4

### Fixed

- patch CVE-2026-33870

## 3.22.3

### Fixed

- Update MessageContractsConfig to register TiTrustAddDidSubmissionAcceptedEvent and
  TiTrustAddDidSubmissionRejectedEvent

## 3.22.2

### Changed

- Disable kafka message encryption temporarily until we have a solution for the encryption issue related to vault
  transit engine

## 3.22.1

### Fixed

- Update jeap-spring-boot-parent to 31.4.0 to resolve CVE CVE-2026-22732

## 3.22.0

### Added

- Added message encryption

## 3.21.0

### Added

- Scheduled cleanup task for TrustAdditionalDidsSubmission that sets UNSUBMITTED entries older than 90 days to
  UNSUBMITTED_TIMEOUT.

## 3.20.1

### Changed

- Handle TrustAddDidSubmissionAcceptedEvent and TrustAddDidSubmissionRejectedEvent

## 3.20.0

### Added

- Integrated status- and identifier-registries authoring capabilities. Mutations to those registries are now directly
  stored to DB intead via API to authoring services.

## 3.19.12

### Changed

- Use the correct `client-id` for token inspection.

## 3.19.11

### Changed

- aligned audit-id for changes in audit metadata fields and auditing commands
- improved testability with kafka

## 3.19.10

### Changed

- Add B2B gateway introspection configuration.

## 3.19.9

### Added

- Added auditing for status list changes

## 3.19.8

### Changed

- Use lightweight token mode to inspect pruned tokens therefore removing a technical limitation on roles per user.

## 3.19.7

### Changed

- Move to aligned messaging error handling topic

## 3.19.6

### Added

- Added API to add additional DIDs to a trusted partner identity

## 3.19.5

### Changed

- upgraded to latest jeap-spring-boot-parent version 30.18.0 (fixes GHSA-72hv-8253-57qq)

## 3.19.4

### Changed

- introduced new maven structure for merging status- and identifier-authoring-service

## 3.19.3

### Changed

- Update confluentinc/cp-enterprise-control-center from 7.9.4 to 7.9.5
- Update confluentinc/cp-enterprise-kafka from 7.9.4 to 7.9.5
- Update confluentinc/cp-schema-registry from 7.9.4 to 7.9.5
- Update confluentinc/cp-zookeeper from 7.9.4 to 7.9.5
- Update repo.bit.admin.ch:8444/postgres from 15.15 to 17.8
- Update org.apache.maven.plugins:maven-surefire-plugin from 3.5.4 to 3.5.5
- Update at.yawk.lz4:lz4-java from 1.10.1 to 1.10.3
- Update org.jetbrains.kotlin:kotlin-stdlib from 2.2.21 to 2.3.10
- Update com.diffplug.spotless:spotless-maven-plugin from 3.1.0 to 3.2.1
- Update io.github.swiyu-admin-ch:didresolver from 2.4.0 to 2.6.0
- Update org.openapitools:openapi-generator-maven-plugin from 7.17.0 to 7.20.0
- Update org.openapitools:jackson-databind-nullable from 0.2.8 to 0.2.9
- Update com.nimbusds:nimbus-jose-jwt from 10.6 to 10.8
- Update ch.admin.bit.jeap:jeap-spring-boot-parent from 30.15.0 to 30.16.0

## 3.19.2

### Changed

- Removed deprecated URL string constructor usage

## 3.19.1

### Added

- Identifiers now also provide the URL required by the DIDToolbox to create the DIDLog in the GET endpoint

## 3.19.0

### Added

- Identifiers are now validated to point to a known base registry

## 3.18.3

### Changed

- Added permission check to BP creation to only create governmental BPs if user is allowed to do so

## 3.18.2

### Changed

- added requestedPartnerType attribute to TrustOnboardingSubmission

## 1.18.1

### Changed

- Removed IsGovernmental controller which only been used for testing purpose

## 1.18.0

### Added

- Identifier upload now allows only for updated identifiers to protect from DID forking

## 1.17.0

### Added

- Add support for TrustOnboardingSubmission list endpoint to filter for Business Partners

## 1.16.2

### Changed

- Re-allow authorized users to create new business partners

## 1.16.1

### Changed

- enabled REST request tracing by default

## 1.16.0

### Changed

- Updated java version from 21 to 25 and jeap-spring-boot-parent to 30.15.0

## 1.15.10

### Added

- added log in case of BusinessException

## 1.15.9

### Changed

- added requestedPartnerType attribute to TrustOnboardingSubmission

## 1.15.8

### Changed

- cleaned up API identifiers in OpenAPI spec

## 1.15.7

### Changed

- Fixed issue which occurred while saving did detail description

## 1.15.6

### Changed

- added null-check for UID when creating trust onboarding submission.

## 1.15.5

### Changed

- default resource id is now bj-swiyu-ecosystem as configured in mock and real oauth server

## 1.15.4

### Changed

- updated jeap-spring-boot-parent to 30.10.0
- enabled support for detailed health metrics

## 1.15.3

### Added

- integrated support for validating whether a user is member of the "Swiyu Governmental Allowlist" which allows the
  creation of governmental business partners.

## 1.15.2

### Changed

- REST Endpoints are now secured by checking against the following roles:
    - ti_@trustonboardingsubmission_@read
    - ti_@trustonboardingsubmission_@write
    - ti_@vcschemasubmission_@read
    - ti_@vcschemasubmission_@write
    - ti_@businesspartner_#read
    - ti_@businesspartner_#write
    - ti_@identifier_#read
    - ti_@identifier_#write
    - ti_@status_#read
    - ti_@status_#write

## 1.15.1

### Added

- Added commercial register property to trust onboarding submission

## 1.15.0

### Added

- Added aggregation field for trust status to business partner

## 1.14.1

### Added

- Did Detail page

## 1.14.0

### Added

- new business partner internal V2 API
- deprecated old business partner APIs

## 1.13.38

### Changed

- Add sonar ignore for deprecation warning while in use / till contract

## 1.13.37

### Changed

- Add missing deprecated as part of 1.3.20 business partner type extension

## 1.13.36

### Changed

- Fixed logging output to be JSON again

## 1.13.35

### Changed

- Upgraded to JEAP 30.2.0
- Re-Enabled Pact Test

## 1.13.34

### Changed

- Remove PostAuthorize from trust onboarding submit endpoint because authorization is already done at start of method

## 1.13.33

### Changed

- Pop of TrustOnboardingSubmission is only replaced during update if the did selection changed

## 1.13.32

### Changed

- disabled pact test while it still has bugs

## 1.13.31

### Added

- Add missing POP validation on submit

## 1.13.30

### Changed

- removed migrateAddMissingDidToIdentifierEntries on startup (not needed any longer and leads to flaky tests)
- improved tests (less verbose logging, fixed certain warnings)

## 1.13.29

### Changed

- do not allow arbitrary properties/items in document root of did:tdw and did:webvh schema validations

## 1.13.28

### Changed

- Improved Pact Test for Trust Onboarding Submission
- Upgraded to Jeap 30.1.0
- fixed CVE-2025-66566 by updating "at.yawk.lz4:lz4-java" to "1.10.1"

## 1.13.27

### Changed

- Fixed by CVE-2025-12183 by updating to lz4-java 1.8.1

## 1.13.26

### Changed

- improved authorization handling for trust onboarding endpoints

## 1.13.25

### Changed

- fixed TrustOnboardingPactProviderTest, improved onboarding test data

## 1.13.24

### Changed

- changed authentication for trust onboarding endpoints. removed post authorize and added token check at start of method

## 1.13.23

### Changed

- refactor to enforce partner document module boundaries

## 1.13.22

### Changed

- Added sonar plugin dependency in pom.xml to fix build failure in pipeline

## 1.13.21

### Changed

- Update confluentinc/cp-enterprise-control-center from 7.9.2 to 7.9.4
- Update confluentinc/cp-enterprise-kafka from 7.9.2 to 7.9.4
- Update confluentinc/cp-schema-registry from 7.9.2 to 7.9.4
- Update confluentinc/cp-zookeeper from 7.9.2 to 7.9.4
- Update repo.bit.admin.ch:8444/postgres from 15.14 to 15.15
- Update net.java.dev.jna:jna from 5.18.0 to 5.18.1
- Update org.jetbrains.kotlin:kotlin-stdlib from 2.2.20 to 2.2.21
- Update com.diffplug.spotless:spotless-maven-plugin from 3.0.0 to 3.1.0
- Update io.github.swiyu-admin-ch:didresolver from 2.2.0 to 2.3.0
- Update org.openapitools:openapi-generator-maven-plugin from 7.15.0 to 7.17.0
- Update org.openapitools:jackson-databind-nullable from 0.2.7 to 0.2.8
- Update com.nimbusds:nimbus-jose-jwt from 10.5 to 10.6
- Update ch.admin.bit.jeap:jeap-spring-boot-parent from 27.2.0 to 28.3.0

## 1.13.20

### Added

- Introduced new BusinessPartnerType values: BUSINESS, INDIVIDUAL, UNKNOWN (with UNKNOWN as migration/default)
- Added businessPartnerType field to TrustOnboardingSubmissionDto (enum), keeping deprecated isGovActor for transition
- updateBusinessEntityIsGovernment now sets UNKNOWN instead of null when unsetting governmental type

### Deprecated

- isGovActor field in TrustOnboardingSubmissionDto marked for removal when contracting

## 1.13.19

### Added

- Authorization for Trust Onboarding Submissions
- phase out old DIDs by setting their status to deactivated

## 1.13.18

### Changed

- align kafka usage in local/shared profile

## 1.13.17

### Added

- GET endpoint to retrieve single business partner

### Changed

- validate version of trust onboarding submission on submit

## 1.13.16

### Changed

- Fixed wrong kafka topic configuration

## 1.13.15

### Changed

- Update demo data to mimic prod data

## 1.13.14

### Changed

- Demo data import can now reset itself

## 1.13.13

### Changed

- system user context is now set during did migration of identfier entries (no errors should occur anymore)
- replaced Page with PagedModel for paged GET Identifier APIs
- introduced querydsl for a generic search example

## 1.13.12

### Changed

- fixed local kafka startup in docker-compose

### Added

- demo data importer now creates for each partner one identifier entry

## 1.13.11

### Changed

- Removed optimistic locking handling for trustonboardingsubmission since causes issues with status updates (will be
  fixed later)

## 1.13.10

### Changed

- Fixed did resolving on identifier entries

## 1.13.9

### Changed

- Add test for new identifier internal control to pass sonar gate

## 1.13.8

### Changed

- Add identifier internal endpoint so bp identifier registry data are available for ecosystem portal

## 1.13.7

### Changed

- Finish B2B endpoint for trust onboarding submissions

## 1.13.6

### Changed

- Rename previous migration script V1_10_1_ which hasn't been applied yet and therefore lead to error

## 1.13.5

### Changed

- Align migration script file name with pom version

## 1.13.4

### Added

- Full DID is now saved on identifier entry.
- Add migration for all old identifier entries with valid DID:TDW stored on base registry

## 1.13.3

### Added

- Proof of Possession (PoP) validation for trust onboarding submissions
- Bare for b2b endpoint for trust onboarding submissions

## 1.13.2

### Changed

- Virus scan utilizes basic authorization

## 1.13.1

### Changed

- Virus scan base url can now be suffixed by /scan

## 1.13.0

### Added

- Add virus scan module
- TrustOnboardingSubmission now auto timeout after 90 days (all associated documents get deleted)

### Changed

- Virus scan uploaded TrustOnboardingSubmission documents

## 1.12.4

### Changed

- simplified feature toggle handling
- added feature toggle EID_5540_UPDATE_IS_GOVERNMENT in order to allow setting the partner type governmental via rest
  endpoint

## 1.12.3

### Changed

- Update confluentinc/cp-enterprise-control-center from 5.3.1 to 7.9.2
- Update confluentinc/cp-enterprise-kafka from 5.3.1 to 7.9.2
- Update confluentinc/cp-schema-registry from 5.3.1 to 7.9.2
- Update confluentinc/cp-zookeeper from 5.3.1 to 7.9.2
- Update maven from 3.9.10 to 3.9.11
- Update repo.bit.admin.ch:8444/postgres from 15.13 to 15.14
- Update org.apache.maven.plugins:maven-surefire-plugin from 3.5.2 to 3.5.4
- Update net.java.dev.jna:jna from 5.17.0 to 5.18.0
- Update org.jetbrains.kotlin:kotlin-stdlib from 2.2.0 to 2.2.20
- Update com.diffplug.spotless:spotless-maven-plugin from 2.45.0 to 3.0.0
- Update io.github.swiyu-admin-ch:didresolver from 2.0.1 to 2.2.0
- Update org.openapitools:openapi-generator-maven-plugin from 7.14.0 to 7.15.0
- Update com.networknt:json-schema-validator from 1.5.8 to 1.5.9
- Update org.openapitools:jackson-databind-nullable from 0.2.6 to 0.2.7
- Update com.nimbusds:nimbus-jose-jwt from 10.3.1 to 10.5

## 1.12.2

### Changed

- Fix S3 jeap client
- Fix Document not found exception

## 1.12.2

### Changed

- Fix S3 jeap property import

## 1.12.0

### Added

- Add endpoint to set if a business partner is government or not

## 1.11.0

### Added

- Conformity check for deactivated DID

## 1.10.0

### Added

- Added document upload capabilities

## 1.9.7

### Changed

- submit requires version as parameter, only succeeds if user tries to submit latest version
- change to listItemDto for getting all trust onboarding submissions

## 1.9.6

### Changed

- Update jeap-spring-boot-parent dependency

## 1.9.5

### Added

- Added Demo test data injector capabilities

## 1.9.4

### Added

- Added TrustOnboardingSubmission endpoints

## 1.9.3

### Changed

- Update to latest jeap-spring-boot-parent

## 1.9.2

### Changed

- enforce software architecture requirement to differentiate between internal api and external api for VCSchema classes

## 1.9.1

### Changed

- Add missing Health Indicator for StatusListData service

## 1.9.0

### Changed

- Updated message dependencies to latest version
- Updated event handling for TiTrustOnboardingRejectedEvent, TiTrustOnboardingInformationRequestedEvent

### Added

- Added reject/decline reasons and partner note to TrustOnboardingSubmission

## 1.8.13

### Changed

- Update message dependencies to latest versions

## 1.8.12

### Changed

- Handle trust onboarding status update events

## 1.8.11

### Changed

- Upgrade message dependency for failed and succeeded event because topic name was wrong

## 1.8.10

### Changed

- Configure kafka related settings to handle events and retrieve data via api client

## 1.8.9

### Changed

- Use the newest event type for submission accepted event

## 1.8.8

### Changed

- Fixing message reference key for event messages keys

## 1.8.7

### Changed

- Using a message reference key for event messages as key

## 1.8.6

### Changed

- Using a business id for event messages as key

## 1.8.5

### Changed

- changed recently added API endpoint "/api/v1/internal/business-entities" to "
  /api/v1/internal/management/business-partners"
- aligned namings/descriptions of APIs

### Added

- Consuming and processing TiVcSchemaPublicationSucceeded and TiVcSchemaPublicationFailed events

## 1.8.4

### Changed

- Fix startup property validation

## 1.8.3

### Changed

- Update maven from 3.9.9 to 3.9.10
- Update repo.bit.admin.ch:8444/confluentinc/cp-kafka from 7.5.0 to 8.0.0
- Update repo.bit.admin.ch:8444/confluentinc/cp-kafka from 7.5.0 to 8.0.0
- Update repo.bit.admin.ch:8444/confluentinc/cp-schema-registry from 7.5.0 to 8.0.0
- Update org.jetbrains.kotlin:kotlin-stdlib from 2.1.21 to 2.2.0
- Update com.diffplug.spotless:spotless-maven-plugin from 2.44.4 to 2.45.0
- Update org.openapitools:openapi-generator-maven-plugin from 7.13.0 to 7.14.0
- Update com.networknt:json-schema-validator from 1.5.6 to 1.5.8
- Update com.nimbusds:nimbus-jose-jwt from 10.3 to 10.3.1
- Update ch.admin.bit.jeap:jeap-spring-boot-parent from 26.64.1 to 26.68.0

## 1.8.2

### Added

- Status list validation failures now contain more additional details as to why the validation failed

## 1.8.1

### Added

- The service now also validates that an uploaded status list is not older than 24 hours
- The service now also validates that the issuer of a status list belongs to the same business partner
- The service now also validates that the issuer of a status list is the same during its lifetime

## 1.8.0

### Added

- The service now also validates that an uploaded status list is a valid VC.

## 1.7.0

### Added

- Added VcSchemaSubmission controller for internal communication (service to service)

## 1.6.4

### Changed

- Updated jeap-spring-boot-parent version to 26.61.0

## 1.6.3

### Changed

- Updated jeap-spring-boot-parent version to 26.60.0

## 1.6.2

### Changed

- Fixed sonar code smells (S3740, S5778)

## 1.6.1

### Changed

- Fixed sonar code smells (S1161, S1118, S5976)

## 1.6.0

### Added

- Add create, read and list endpoints for VcSchema

## 1.5.1

### Added

- Implemented missing validations for DID Log, DID Document, and Status List to ensure specification compliance.

## 1.5.0

### Other

- Update Interface Summaries

## 1.4.9

### Changed

- Downgrade maven-sunfire-plugin due to archunit incompatibility

## 1.4.8

### Changed

- Update org.springframework.security:spring-security-crypto from 6.4.5 to 6.5.0
- Update org.jetbrains.kotlin:kotlin-stdlib from 1.9.25 to 2.1.21
- Update com.nimbusds:nimbus-jose-jwt from 9.48 to 10.3
- Update ch.admin.bit.jeap:jeap-spring-boot-parent from 26.50.0 to 26.50.1

# 1.4.6

### Other

- Fix audit metadata author for both user and api-gw call

## 1.4.5

### Other

- Fixed major or critical sonar issues

## 1.4.4

### Other

- Added spotless plugin

## 1.4.3

### Changed

- Fix sonar issues which occurred after main merge

## 1.4.2

### Changed

- Align audit metadata usage with other services

# 1.4.1

### Changed

- Actually use the documented enum constants in the management endpoint

# 1.4.0

### Added

- Now supports update of organisation name property.

# 1.3.2

### Changed

- Updated jeap spring boot parent version to 26.41.0
- Set version of spring-security-crypto specifically to 6.4.4 to resolve vulnerability CVE-2025-22228

# 1.3.1

### Changed

- Updated DID Resolver to 2.0.1

### Changed

- Update dependencies due to CVE-2025-24813

# 1.3.0

### Added

- add new context for diddoc to conform to didtoolbox 1.2.0 changes

# 1.2.4

### Changed

- Removed link to team e-mail which is then used by the openapi client generator

# 1.2.3

### Changed

- Upgrade did-resolver library from version 1.0.1 to 2.0.0

## 1.2.2

### Changed

- Changed mail pattern for mgmt object to be conformant with HTML5 email
  validation https://html.spec.whatwg.org/multipage/input.html#valid-e-mail-address

## 1.2.1

### Changed

- Changed mail pattern for mgmt object to be RFC2822 conform

## 1.2.0

### Added

- Management now reports current limits per business partner

### Changed

- DID creation returns in error if limit is surpassed
- Statuslist creation returns error if limit is surpassed
- ApiError now explicitly declares which error codes exists

# 1.1.2

### Changed

- Set connection timeout, read timeout and max redirects for rest client.

## 1.1.1

### Changed

- unhandled errors are now logged with stack trace

## 1.1.0

### Added

- Extending prometheus export with metrics for build

## 1.0.1

### Added

- Check health endpoints of status authoring, identifier authoring and PAMS api

## 1.0.0

- Initial Release
