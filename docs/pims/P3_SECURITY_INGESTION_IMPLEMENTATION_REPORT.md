# P3 e-Personal File security ingestion — implementation and closure report

## Delivered

- V137 creates the privacy-notice, acknowledgement, security-intake, and append-only security-event foundation, plus unassigned security administration/review permissions.
- `PersonalFileSecurityAdmissionService` is the only security-admission path for initial and replacement uploads. A document/version is allocated only after successful admission.
- Malware, scanner-unavailable, redaction failure, review-required, transform failure, and processing failure all fail closed. Temporary payloads are removed in `finally`.
- Privacy notices are server-selected. Acknowledgements bind the authenticated actor, subject employee, source operation, and active notice, and yield a server-generated opaque UUID.
- Upload and replacement require that UUID. It is single-use and locked when consumed, giving the endpoint a replay-safe idempotency boundary. Client lifecycle, actor, and security fields remain ignored/not accepted.
- The replacement UI obtains the notice, requires acknowledgement, submits the opaque UUID, and displays no scanner/provider or other sensitive security detail.

## Focused P3 tests added

- `PersonalFileSecurityAdmissionServiceTest`: malicious and scanner-unavailable replacement admission return no content, never invoke redaction, and remove temporary files.
- `PersonalFileLifecycleServiceTest`: unsafe admission outcomes preserve verified/current V1 and create/store no ordinary V2.
- `CleanDatabaseBootstrapIT`: requires Flyway through V137, checks the five V137 tables, the two security permissions, and confirms those permissions are not assigned to roles.

## Verification status at closure attempt

| Requested verification | Result |
| --- | --- |
| Focused P3 tests | Blocked before compilation: Maven cannot write `backend/target*/classes/application.yml` (Access denied). |
| PostgreSQL/Flyway clean bootstrap through V137 | Blocked by the same Maven resource-output lock; Testcontainers did not start. |
| P1+P2 98/98 regression | Not started; blocked before compilation. |
| P6 smoke | Not started; blocked before compilation. |
| Frontend 165/165 baseline | Blocked before test discovery: Vite configuration startup fails with Windows `spawn EPERM`. |

No migration, source, or test was reverted to work around these environment locks. No commit, push, deployment, database write, or secret output occurred.

## Rerun sequence once locks are released

1. Run focused P3 tests and `CleanDatabaseBootstrapIT`.
2. Run the established P1+P2 98-test regression command.
3. Run the P6 smoke set from the P2 lifecycle report.
4. Run the frontend incoming baseline and update this report with exact counts.

## Reproducible P2/P3 lifecycle baseline — 2026-09-26

This section supersedes the earlier environment-blocked closure-attempt status for the
P2/P3 lifecycle verification described here.

- The explicit Maven selector below completed with **120 tests, 0 failures, 0 errors,
  0 skipped**. It includes the P2 lifecycle, replacement, verification, controller,
  and integration coverage; the P3 security-admission coverage; and the ten named
  privacy-acknowledgement security checks.
- `PersonalFileLifecycleControllerTest` and `PersonalFileLifecycleIT` fixtures were
  repaired only to obtain a server-issued acknowledgement prerequisite before the
  existing upload/replacement assertions. The controller mock receives a syntactically
  valid UUID; the integration test creates an active test notice and obtains a fresh
  acknowledgement through the HTTP endpoint for each relevant operation. No production
  security boundary was bypassed.
- The integration portion started a disposable Testcontainers PostgreSQL 16.15
  database, applied Flyway through V137, and used its isolated `jcihrms_it_*` database;
  it did not connect to shared `jcihrms`.
- Existing focused P3 evidence remains green: the dedicated P3 security suite is
  28/28 and the clean PG16 bootstrap/context gate is 8/8. The privacy checks include
  missing, random, replayed, wrong-actor, wrong-employee, wrong-operation, and stale
  or superseded-notice acknowledgement rejection.
- The `PersistentSecurityEventService` and `PersonalFilePrivacyNoticeService`
  constructor-selection remediations were verified by their subsequent application
  context gates; neither change is part of this fixture-only repair.

Frozen lifecycle selector:

```powershell
mvn -f backend/pom.xml "-Dtest=PersonalFileLifecycleServiceTest,PersonalFileReplacementVerificationTest,PersonalFileVerificationServiceTest,PersonalFileLifecycleControllerTest,PersonalFileVerificationControllerTest,PersonalFileLifecycleIT,PersonalFileSecurityAdmissionServiceTest,PersonalFileSecurityAdmissionMatrixTest,PersonalFilePrivacyNoticeServiceSecurityTest#activeNotice_returnsOnlyServerPublishedNotice+noActiveNotice_failsClosed+acknowledgement_isServerIssuedAndBoundToActorSubjectAndOperation+missingAcknowledgement_failsBeforeRepositoryLookup+randomAcknowledgement_failsClosed+validAcknowledgement_isConsumedOnce+acknowledgementWithWrongActorFailsClosed+acknowledgementWithWrongEmployeeFailsClosed+acknowledgementWithWrongOperationFailsClosed+staleOrSupersededNoticeAcknowledgementFailsClosed" test
```

## Post-P3 broader P1+P2 regression gate — 2026-09-26

The historical P1+P2 result remains 98/98 PASS. Its documented class inventory
now discovers 106 tests because `PersonalFileLifecycleServiceTest` expanded
from 39 to 47 tests. The exact seven-class selector completed 106/106 with zero
failures, errors, or skips and `BUILD SUCCESS`; the post-P3 expected total is
therefore 106. `P1_P2_FROZEN_REGRESSION_GATE_PASSED`.

The integration class used disposable PostgreSQL 16.15 Testcontainers and
Flyway through V137. No production, test, migration, or POM change was
retained by this regression gate.

## P6 post-P3 minimum integration smoke — 2026-09-26

`PimsDataVerificationIT`, `PimsDataVerificationHttpIT`,
`PimsFieldGovernanceCatalogueTest`, `ServiceBookGateCSecurityIT`, and
`CleanDatabaseBootstrapIT` completed **54/54** with zero failures, errors, or
skips and `BUILD SUCCESS`. The run used disposable PostgreSQL 16.15
Testcontainers databases and Flyway through V137; no shared database was used.
`P6_POST_P3_INTEGRATION_SMOKE = PASS`.

## Frontend post-P3 regression baseline — 2026-09-26

Historical frontend evidence remains **165/165 PASS**. The current corresponding
Vitest inventory also completed **24 files / 165 tests** with zero failures.
The replacement-upload fixture was updated only to accept the rendered privacy
notice and mock the server-issued acknowledgement before asserting the multipart
request; it now verifies `privacyAcknowledgementId` is supplied and that no
client lifecycle flags are sent.

```powershell
npm --prefix frontend run test
npx --prefix frontend tsc --noEmit
npm --prefix frontend run build
```

All three commands passed. The production build completed through Vite; the
configured `oxlint` script also exited successfully (warnings only). Static
inspection confirms server capability-driven ePF actions, the server-issued
privacy acknowledgement path, lifecycle/history UI, the existing Bearer path,
and the PIMS verification UI remain present. No ePF-sensitive client storage
or frontend vault/server secret material was found. No source, configuration,
or dependency change was retained beyond the targeted test fixture.

`FRONTEND_POST_P3_REGRESSION_BASELINE = FROZEN`.

## P3 CONSOLIDATED CLOSURE — 2026-09-26

### Gate decision

`P3_CONSOLIDATED_CLOSURE_GATE = PASSED`.

The accepted verification evidence is green: P1/P2 **106/106**, frozen P2/P3
**120/120**, focused P3 **28/28**, clean PostgreSQL 16 bootstrap/context **8/8**,
P6 **54/54**, and frontend **165/165** with clean TypeScript and production build.
The isolated database runs used Testcontainers PostgreSQL 16.15 and Flyway through
V137; they did not access shared `jcihrms`. The V137 migration remains SHA-256
`4334E8DBF2B33BF00DE92B4A110A7FEBCAA8A396206BC999593A7B4BF0D0F336`.

P3 cannot yet be recorded as complete, however. V137 creates
`personal_file_security_intakes`, but the production source has no intake entity,
repository, JDBC write, or equivalent persistence path. `PersonalFileService`
creates a new in-memory `UUID` for admission after consuming the privacy
acknowledgement; it does not persist the admission's terminal outcome, scanner
metadata, redaction-policy version, or admitted-document linkage. This conflicts
with the approved metadata-only-intake design and its stated P4 disposition
handover. The green gates therefore establish regression safety, not completion of
that required durable intake control.

### Requirement reconciliation

| Requirement | Implemented and verified evidence | Boundary / outstanding action |
| --- | --- | --- |
| 1. Redaction | Admission accepts a required policy only after `REDACTED`; review/failure refuse the upload. Synthetic-content tests prove no raw test identifier is returned and temporary files are removed. | The default resolver supplies `none` and the production adapter is pass-through. Approved document-type masking policy, redaction provider and confidence threshold are BCR/deployment inputs. |
| 2. Raw-identity handling | Safe result/reason contracts, random temp names, sanitized filename, no extracted text in event context, and no client storage of ePF data are implemented. | This is a technical control, not a legal determination that every identifier is covered; operational logging and support procedures need the same data-minimisation review. |
| 3. Notice acknowledgement | Server-selected active notice; opaque UUID bound to actor, subject, operation and current notice; locked single use. Ten focused negative-path tests and the real HTTP lifecycle fixture cover it. | It is explicitly a notice acknowledgement, not consent. Approved notice text, contact and activation are BCR-owned. |
| 4 / 11 / 12. Retention, holds and purge | V137 has timestamps and correlation fields that can support future disposition. | No authoritative-document retention engine, legal-hold model, destruction workflow, disposal certificate, purge job, or hold override exists in P3. These are P4 scope, not evidence of completion. |
| 5 / 13. Malware admission | `CLEAN` is the only admitted scan result; malicious, suspicious, error, timeout and unavailable outcomes fail closed before redaction. All listed outcomes and temp cleanup are covered by the P3 matrix. | The shipped adapter is deliberately `UnavailableMalwareScanner`; a scanner endpoint, credentials, SLA, health monitoring and escalation/SOC operation are deployment dependencies. |
| 6 / 14. Security events and monitoring | `PersistentSecurityEventService` uses a separate `REQUIRES_NEW` transaction, row-locked stream head, sequence and SHA-256 previous/event hash. Constructor and chain contract tests pass. | The contract test uses mocked JDBC; a database-backed rollback-survival/chain-verification integration test is still absent. SIEM forwarding and alerting are infrastructure/SOC work, not implemented export. |
| 7. Trusted time | UTC `Clock` injection and time-health event/refusal behaviour are implemented; unknown/unhealthy health refuses admission before a payload is written. | The default provider is configuration metadata only. NTP synchronisation/source monitoring is a deployment responsibility. |
| 8. Tamper evidence | Append-only schema constraints, locked chain head, sequence uniqueness and deterministic canonical hashing are implemented. | This is local tamper-evident chaining, not WORM/immutable external retention. WORM/archive retention remains infrastructure/P4 planning. |
| 9. Statutory distinction | The design correctly labels notice acknowledgement rather than consent and distinguishes JCI application controls from external policy decisions. | No new legal conclusion is made here; privacy/legal owners must approve the policy text and applicability. |
| 10. Aadhaar / identity masking | Required-policy admission can accept a masked transform only; synthetic tests assert the source token is absent from admitted bytes. | No production OCR/redaction provider or live type policy is configured; whether a document type requires masking is BCR-owned. |
| 15. Vault and temporary processing | The vault crypto path uses runtime KEK configuration and AES-GCM; temporary processing uses a restricted configured root, random names and `finally` cleanup. UI contains no vault secret material. | Production key custody/rotation, storage access, temp-volume permissions, startup sweeping and forensic disposal assurances require deployment/BCR evidence. |
| 16. RBAC, lifecycle and frontend | Server capability flags and endpoint re-authorisation remain authoritative; self/in-scope HR access is enforced, with no implicit system-admin content grant. The frontend sends only the server-issued acknowledgement and exposes safe notice/category UX. P1/P2, P2/P3 and frontend gates are green. | This does not add a reviewer promotion route or a raw-content review flow; both remain intentionally unimplemented pending isolated-review governance. |

### Required remediation before a final P3-complete decision

1. Persist every terminal admission outcome into the V137 security-intake model,
   including safe reason, scan/redaction policy metadata, actor/subject/source and
   correlation; link an admitted intake to its authoritative document.
2. Preserve the same correlation from acknowledgement through admission, and define
   the documented retry/idempotency behaviour rather than generating an unrelated
   in-memory UUID.
3. Add a disposable-PG16 integration test proving terminal intake persistence,
   no ordinary document for refused/review outcomes, admitted linkage, and the
   `REQUIRES_NEW` event surviving a surrounding document-transaction rollback.
4. Re-run only the affected P3, clean PG16, frozen P2/P3, P1/P2, P6 and frontend
   gates after that implementation work, then replace this decision with a final
   closure result.

### Controlled deferrals and P4 handover

After the above remediation is complete, P4 should own authoritative retention
schedules, legal holds, disposition approvals, purge execution, certificate/audit
evidence, and any retention-aware WORM/archive strategy. Deployment/BCR owners
separately own approved notice/contact and type policy, scanner integration,
redaction provider/confidence, KEK custody/rotation, restricted temp storage and
sweeping, trusted-time monitoring, SIEM destination, alert routing and operational
runbooks. These must remain fail-closed where P3 already requires it; they are not
evidence that those external services are live.

### Closure-task safety record

This consolidated reconciliation made no production, backend-test, frontend-test,
POM, migration, configuration, infrastructure, database, commit, push, deployment
or secret change. The only change in this task is this documentation section. The
repository has pre-existing untracked work, including the earlier separately
authorised frontend fixture update; that historical change is not represented as a
change made by this closure task.

### Remediation implementation and revalidation attempt — 2026-09-26

The persistence remediation is now implemented without changing V137. A new
`PersonalFileSecurityIntake` JPA entity/repository maps the existing
`personal_file_security_intakes` table. `PersonalFileService` uses the consumed
privacy-acknowledgement UUID as the admission correlation rather than generating a
second transient UUID. It writes refused/review terminal metadata in
`REQUIRES_NEW`, and writes admitted metadata plus the saved authoritative document
link in the enclosing upload/replacement transaction. Safe scanner provider/engine,
reason, state and redaction-policy version are persisted; binary content, extracted
text and filename are not. A consumed acknowledgement is also committed in its own
transaction so a refused attempt cannot roll it back for replay.

`PersonalFileSecurityIntakePersistenceTest` passed **2/2** and the focused
lifecycle/admission slice passed **59/59**. The full backend run compiled all
1,516 main and 304 test sources but was intentionally stopped from using the shared
database by `TestDatabaseGuard`: 2,103 tests were discovered and 299 Spring-context
errors reported the protected `jcihrms` datasource before any database write. The
frozen P2/P3 selector retained **120** tests, but its 13 lifecycle-IT errors had
the same guard abort before Testcontainers/Flyway could start. The native frontend
Vitest command likewise stopped at Vite config startup with Windows `spawn EPERM`;
the user-supplied `--watchAll=false --ci` variant is not accepted by this Vitest
version.

The Codex-environment aborts were not a product failure and were superseded by the
normal Windows PowerShell/Docker closure run supplied on 2026-09-26. That run
reported: P1+P2 **106/106**, reproducible lifecycle IT **120/120**, dedicated P3
security **28/28**, clean PG16/Spring integration **8/8**, P6 minimum smoke
**54/54**, and frontend post-P3 **165/165**, all passed. It also confirmed durable
JPA intake linkage and V137 SHA-256
`4334E8DBF2B33BF00DE92B4A110A7FEBCAA8A396206BC999593A7B4BF0D0F336`.

`P3_CONSOLIDATED_CLOSURE_GATE = PASSED`. No migration or temporary POM output
override was retained by the Codex remediation task.
