# P2 — e-Personal File Document Lifecycle: Implementation Report

Capability model + replacement/versioning + version history. Date: 2026-09-25.

## 1. Executive status

**P2 = IMPLEMENTATION_COMPLETE_INTEGRATION_PENDING**

All three P2 objectives are implemented and proven on PostgreSQL 16 (Testcontainers) plus deterministic unit/controller tests, and P1 is intact (25/25). "Integration pending" is used, not "COMPLETE", for two honest reasons:

1. Three business confirmations (`BCR_PENDING`, §28) are still fail-closed defaults, not JCI-approved policy.
2. The unfiltered default `mvn test` run contains 39 failing tests that are **not** ePF-related (CPF/seed-data/order-dependence, §23). They were not fixed here, and P2 did not cause them, but the whole-repo suite is therefore not green.

P6 smoke (PIMS↔ePF evidence) passed; the P6 evidence-link contract was not modified.

## 2. Bounded delta audit (what existed vs. what P2 added)

| Requirement | Existing | P2 action |
|---|---|---|
| Chain / version / current columns, unique(chain,version), unique current | V133 | reused; tested; **not** recreated |
| Initial upload (chain, v1) | `PersonalFileService.upload` | kept; now records the uploader (actor); shares one ingestion path with replacement |
| Replacement upload | missing | new explicit endpoint + service |
| Verify V2 → supersede V1 | `decide()` set the flag, unordered/unlocked | chain-locked, ordered flush, audit of supersession, out-of-order guard |
| Reject V2 preserves V1 | implicit | explicit + tested (V1 is not even written) |
| Capability model | 7-field DTO, `canVerify/Reject/Upload` hard-wired `false` | server-evaluated from actor+scope+policy+lifecycle+chain |
| Version history | repository query only | authorised API + safe DTO |
| Multiple pending | none | service 409 + DB partial unique index |
| Frontend | none for documents | bounded panel, page, routes, nav, config checkbox |

## 3. Files changed

Backend main
- `db/migration/V136__epf_document_replacement_lifecycle.sql` (new)
- `entity/EmployeeDocument.java` (uploader, `lifecycleState()`, guarded `supersede`, getters)
- `entity/DocumentLifecycleState.java` (new enum)
- `entity/DocumentType.java` (maps existing `versioning_allowed`)
- `repository/EmployeeDocumentRepository.java` (chain lock, history query)
- `service/PersonalFileService.java` (replacement, history, capabilities, shared ingestion)
- `service/PersonalFileVerificationService.java` (supersession ordering/lock/audit; P1 contract preserved)
- `controller/PersonalFileController.java` (+`/replacements`, `/versions`; actor resolution moved into the service)
- `dto/PersonalFileDocumentResponse.java` (additive fields), `dto/PersonalFileVersionResponse.java` (new)
- `dto/PersonalFileConfigurationDtos.java`, `service/PersonalFileConfigurationService.java` (`versioningAllowed`, backward compatible: null = unchanged)

Backend tests (new/extended)
- `testsupport/PersonalFileFixture.java` (extended, test sources only)
- `service/PersonalFileLifecycleServiceTest` (39), `service/PersonalFileReplacementVerificationTest` (12)
- `controller/PersonalFileLifecycleControllerTest` (9), `controller/PersonalFileLifecycleIT` (13, PostgreSQL 16)

Frontend
- `types/personalFile.ts`, `components/epf/PersonalFileDocumentsPanel.tsx` (+ `.test.tsx`, 10 tests), `pages/ess/PersonalFilePage.tsx`
- `App.tsx` (2 routes), `components/layout/nav-config.ts` (1 ESS entry), `pages/admin/PersonalFileConfigurationPage.tsx` (replacement-allowed checkbox/column)

## 4. Migration added

`V136__epf_document_replacement_lifecycle.sql` — next free number (V135 was the latest; V136 was not assumed, it was checked). Forward-only. V121–V135 untouched.

## 5. Schema changes

- `employee_documents.uploaded_by_employee_id` (FK, nullable; legacy rows NULL) — actor attribution; subject stays `employee_id`.
- `uq_employee_document_chain_pending`: at most one `PENDING` version per logical chain.
- `ck_employee_document_chain_version`: chain member ⇒ positive version number.
- `ck_employee_document_current_is_verified`: a CURRENT version is always VERIFIED and never superseded.
- Trigger `trg_employee_documents_protect_decided`: once VERIFIED/REJECTED, binary identity (storage key, sha256, mime, size, filename), chain identity (chain id, version number), subject, uploader, document type and the decision (status/actor/time/remarks) are immutable through any UPDATE; a superseded version can never be revived. Only supersession fields, `legal_hold` and the optimistic version stay writable.
- **No new policy column**: the type-level replacement policy reuses the existing V131 column `document_types.versioning_allowed` (default `FALSE` = fail-closed). A redundant column drafted first was removed before commit of work.

## 6. Capability model

Server-computed per version; independent flags (metadata ⇏ preview ⇏ download). Names follow the established DTO; `canUploadReplacement` is the established name for "upload new version".

| Flag | TRUE only when |
|---|---|
| `canViewMetadata` / `canPreview` / `canDownload` | visibility rule of the actor class for the document type permits that action (missing rule ⇒ false) |
| `canVerify` / `canReject` | version is PENDING **and** actor ≠ subject **and** `PERSONAL_FILE_VERIFY` in scope over the subject |
| `canUploadReplacement` | metadata visible; type active and `versioning_allowed`; actor is SELF, or holds `PERSONAL_FILE_UPLOAD` in scope; version is the chain head; no PENDING in chain; head is CURRENT_VERIFIED or REJECTED |
| `canViewVersionHistory` | metadata visible under RBAC + scope + policy |

Unresolvable actor ⇒ `AccessDenied` (list/history/content) — fail closed. Capabilities are hints only; §7/§10 re-authorise independently. The frontend never reads roles.

## 7. Replacement API

`POST /api/v1/employees/{employeeId}/personal-file/{documentId}/replacements` (multipart: `file`, `expectedVersion`, optional `title`, `documentDate`, `effectiveDate`, `expiryDate`).

- Subject authorised first (SELF, or `PERSONAL_FILE_UPLOAD` in scope) **before** any document lookup; cross-employee ⇒ 403 / not found.
- The path names the logical document; chain id, version number, current/superseded/status are **not bindable** (test-proven: extra params are ignored, service signature has no such parameter). Type, confidentiality inherited from the source.
- Refusals: source missing/foreign (400), legacy/untyped (400), policy forbids (400), not head (409), stale `expectedVersion` (409), pending replacement exists (409 `PERSONAL_FILE_PENDING_REPLACEMENT_EXISTS`), race lost on DB constraint (409 `PERSONAL_FILE_REPLACEMENT_CONFLICT`).
- Result: `V(n+1)` PENDING, NOT current. V1 remains VERIFIED/CURRENT and untouched.
- Storage: through the existing `DocumentStorageService` → vault (new key, new DEK/nonce per object). The DB row is flushed first, then the binary stored; a storage failure rolls the row back (no orphaned version).

## 8. Version-chain model

One logical chain (`logical_document_id`), server-allocated monotonically increasing `version_number` (`head + 1` under the chain lock), ≤1 CURRENT, ≤1 PENDING. Derived display state (`DocumentLifecycleState`): `PENDING_INITIAL`, `PENDING_REPLACEMENT`, `CURRENT_VERIFIED`, `SUPERSEDED`, `REJECTED`. Chain lock = transaction-scoped PostgreSQL advisory lock + a fresh re-read after acquiring it (a plain `SELECT … FOR UPDATE` was tried first and **failed the race test** — a waiting transaction did not see a row committed while it waited; replaced, see §16).

A rejected head may be replaced by a corrected upload (V3 after rejected V2; V2 after rejected V1). Business-decision note in §28.

## 9. Verification / supersession transaction

Single P1 path (`PersonalFileVerificationService`), no second service. One `@Transactional`: resolve actor → deny self → `PERSONAL_FILE_VERIFY` in scope on `EmployeeDocument.employee` → advisory-lock chain → optimistic check → require PENDING (before any side effect) → guard `prior.version < new.version` → **supersede + flush prior first** (the partial unique index admits one CURRENT) → promote new → flush → audit verify → audit supersede. Any failure rolls the whole transaction back (proved by fault injection, §16).

## 10. Rejection semantics

Rejects V2 (`REJECTED`, non-current, reason mandatory). V1 is not loaded for write, not flushed, no version bump, no audit row (unit test asserts `saveAndFlush(v1)` never occurs).

## 11. Version-history API

`GET …/personal-file/{documentId}/versions` → all versions, `version_number DESC`, exactly one current. Fields: id, chain id, version number, type, title, filename, mime, size, confidentiality, dates, uploadedAt, lifecycle state, status, current/superseded, entity version, capabilities. **Never** returns storage key/path, DEK/nonce/KEK (structural test on the record components + response-body assertion). HR-in-scope additionally sees uploader code, decider code/time, decision remarks and sha256; the employee sees state/dates only (BCR §28).

## 12. Historical preview / download controls

No new content endpoint. The existing `/{documentId}/preview|download` re-apply, for **every** version: authentication, actor class (SELF/HR-in-scope via real RBAC), personnel scope, per-type visibility rule, and vault decryption. Verified on PostgreSQL: superseded V1 decrypts byte-for-byte for in-scope HR; the employee (metadata-only rule) gets 403 on the same V1; strangers/out-of-scope 403. On disk the objects are ciphertext (no `%PDF` in any stored file) and V1/V2 have distinct keys.

## 13. Frontend changes

`PersonalFileDocumentsPanel` (grouped per logical document, newest first): badges for Current·Verified / Superseded / Pending replacement / Pending verification / Rejected; banner "the previous verified version remains the current document"; buttons Preview / Download / Verify / Reject (reason required) / Upload New Version (multipart, only file + expectedVersion + dates) / Version History (panel) — **each shown only from server capabilities**. 409 shows the server message and reloads. Routes: `/ess/personal-file` (own file), `/personal-file/:employeeId` (`PERSONAL_FILE_VIEW`). Config page gained a "replacement allowed" checkbox/column bound to `versioning_allowed`.

## 14. RBAC / scope behaviour

- `hasPermissionInScope` unchanged (no admin bypass, REGION always denies). SYSTEM_ADMIN with `ALL_JCI` and no `PERSONAL_FILE_*` grant is denied on every P2 endpoint (real seeded roles, PostgreSQL).
- SELF is honoured only where the document-type visibility rule allows it; nothing is inferred from `EmployeeDocument.employee == caller`.

## 15. BOLA / IDOR results — PASS

Denied/failed-closed (403, or 400 not-found for foreign ids) for stranger, out-of-scope-office HR, REGION HR and SYSTEM_ADMIN on: list, history, historical preview, historical download, replacement, verify, reject. Foreign `documentId` under one's own scope: history/preview/replacement refused; zero rows created for the foreign employee; the chain stayed intact. Verify/reject authorise on the document's real subject, not the URL employee.

## 16. Concurrency results — PASS

PostgreSQL, real transactions, released simultaneously by a latch; stable across 3 consecutive runs:
- verify vs reject of the same V2 → exactly one wins, loser fails with a stale/optimistic error; CURRENT count stays 1; end state is either (V2 VERIFIED/CURRENT + V1 superseded) or (V2 REJECTED + V1 CURRENT).
- verify vs verify → one wins, V1 superseded exactly once.
- two simultaneous replacements → `201` + `409`, exactly 1 PENDING, 2 rows.
- **Defect found and fixed by these tests**: a row-level pessimistic lock let the loser of a concurrent replacement reach the DB unique index and surface a 500. Fixed with an advisory lock + fresh re-read + mapping of the constraint violation to 409.
- Rollback: supersession-audit failure injected *after* both row updates flushed → V1 still current, not superseded, V2 pending, one CURRENT; the workflow works on retry. Storage failure on replacement → no orphan V2 row; chain not poisoned.

## 17. Audit results — PASS for state changes

Distinct ACTOR and SUBJECT in each record; no binary, keys, hashes, storage paths, passwords, tokens:
- `DOCUMENT_REPLACEMENT_UPLOAD` (`CREATE`, on the new version: actor, subject, version, `replacesDocumentId`)
- `DOCUMENT_VERIFY` / `DOCUMENT_REJECT` (P1 record, + `supersededDocumentId`)
- `DOCUMENT_SUPERSEDE` (on the superseded version: actor, subject, `supersededByDocumentId`)

**Not done / handed to P3:** read-access auditing (history view, historical preview/download) and denied-action auditing. `audit_logs.action` is constrained to `CREATE|UPDATE|DELETE`, i.e. a data-change log; logging reads there would be misleading. Existing audit policy does not audit content reads. A security-event log is P3 scope.

## 18. P1 regression

`PersonalFileVerificationServiceTest` 13 + `PersonalFileVerificationControllerTest` 4 + `RbacSecurityTest` 8 = **25 / 25 PASS** (re-run after all P2 changes, and again inside the combined 98-test run). No P1 test was modified. The P1 controller constructor (`PersonalFileService`, `RbacSecurity`, `PersonalFileVerificationService`) and service constructor were kept, so the P1 testability seam is unchanged.

## 19. P6 integration / smoke

PASS (no P6 source or test modified): `PimsDataVerificationIT` 28, `PimsDataVerificationHttpIT` 7, `PimsFieldGovernanceCatalogueTest` 10, `CleanDatabaseBootstrapIT` 7 (clean Flyway bootstrap incl. V136), plus onboarding/leave services that touch `EmployeeDocument`. P6 reads only `getVerificationStatus()` / `getSupersededAt()`; both keep their meaning. The list response is additive, so the P6 evidence picker (`currentVersion !== false`) still hides pending replacements and superseded versions.

## 20. PostgreSQL 16 / Testcontainers

Docker/Testcontainers **worked** (the P1-era named-pipe blocker did not recur). `PersonalFileLifecycleIT`: 13/13 ×3 runs. Flyway clean chain incl. V136 and Hibernate `ddl-auto: validate` pass at startup; constraints, trigger, transactional supersession, concurrency and vault-backed storage exercised. The shared `jcihrms` DB was never used (`HRMS_TEST_DATABASE_URL` / `SPRING_DATASOURCE_URL` unset; container DB names `jcihrms_it_*`).

## 21. Frontend typecheck / Vitest

`tsc -p tsconfig.app.json` and `tsconfig.node.json`: exit 0. Vitest: **24 files / 165 tests PASS** (10 new). `oxlint` on new files: clean. `vite build` to an isolated output dir: success (repo `dist` not touched; the established external lock was not encountered).

## 22. Commands executed (Windows; backend paths absolute, no `cd`)

```
mvn -f backend\pom.xml -q -o compile
mvn -f backend\pom.xml -o "-Dtest=PersonalFileVerificationServiceTest,PersonalFileVerificationControllerTest,RbacSecurityTest" test
mvn -f backend\pom.xml -o "-Dtest=PersonalFileLifecycleServiceTest,PersonalFileReplacementVerificationTest" test
mvn -f backend\pom.xml -o "-Dtest=PersonalFileLifecycleControllerTest" test
mvn -f backend\pom.xml -o "-Dtest=PersonalFileLifecycleIT" test                       # x3
mvn -f backend\pom.xml -o "-Dtest=<P2 unit+controller+P1 regression+PersonalFileLifecycleIT>" test   # 98 tests
mvn -f backend\pom.xml -o "-Dtest=PimsDataVerificationIT,PimsDataVerificationHttpIT,PimsFieldGovernanceCatalogueTest,CleanDatabaseBootstrapIT,IsolatedDatabaseIT,EmployeeOnboardingServiceTest,CommutedLeaveLifecycleServiceTest,LeaveApplicationServiceTest" test
mvn -f backend\pom.xml -o test                                                          # default (non-IT) suite, informational
frontend\node_modules\.bin\tsc.cmd -p frontend\tsconfig.app.json --noEmit --incremental false   # and tsconfig.node.json
frontend\node_modules\.bin\vitest.cmd run --root frontend
frontend\node_modules\.bin\vite.cmd build frontend --outDir %TEMP%\p2-vite-out --emptyOutDir
```

## 23. Test counts

| Suite | Result |
|---|---|
| P1 regression | 25 / 25 |
| P2 unit (lifecycle service 39 + replacement verification 12) | 51 / 51 |
| P2 controller/security | 9 / 9 |
| P2 PostgreSQL IT | 13 / 13 (×3) |
| **P2 backend total** | **73 / 73** |
| Combined P1+P2 run | 98 / 98 |
| P6 smoke set | 122 run; 121 pass; 1 fail = `IsolatedDatabaseIT` (below) |
| Frontend Vitest | 165 / 165 |

## Post-P3 P1+P2 frozen regression baseline — 2026-09-26

The historical combined result remains **98/98 PASS**. Its documented class
inventory was re-executed post-P3 with the same seven classes; current
`PersonalFileLifecycleServiceTest` now discovers 47 tests rather than the
historical 39. The resulting post-P3 frozen baseline is therefore **106/106
PASS**, not a rewrite of the historical 98/98 result.

```powershell
mvn -f backend/pom.xml "-Dtest=PersonalFileVerificationServiceTest,PersonalFileVerificationControllerTest,RbacSecurityTest,PersonalFileLifecycleServiceTest,PersonalFileReplacementVerificationTest,PersonalFileLifecycleControllerTest,PersonalFileLifecycleIT" test
```

The execution completed with zero failures, errors, and skips, and `BUILD
SUCCESS`. `PersonalFileLifecycleIT` used an isolated Testcontainers PostgreSQL
16.15 database (`jcihrms_it_*`) and Flyway applied through V137. No shared
database was used. `P1_P2_FROZEN_REGRESSION_GATE_PASSED`; expected total: 106.

**Non-P2 failures in the whole default `mvn test` (2065 run, 39 failing) — reported, not hidden:**
- 37 reproduce with **no P2 test in the JVM**, in 12 classes unrelated to ePF (`Cpf*` seed data: "Unknown purpose code MARRIAGE", "No notified CPF interest rate…"; `StateMasterRepositoryTest`; `IncrementProcessingServiceIntegrationTest`; `Manpower4TierReportServiceIntegrationTest`; `SeparatedEmployeeDirectoryServiceIntegrationTest`). They depend on reference/seed data absent from the B117-baseline clean database. Not investigated further; **not caused by P2** (V136 only touches `employee_documents`/`document_types`).
- `IsolatedDatabaseIT` (role-count assertion) fails whenever any IT that inserts a role shares the JVM — reproduced with the **P6** `PimsDataVerificationHttpIT` alone (no P2 test); passes alone. My IT also inserts one role; the collision is a pre-existing test-isolation weakness.
- `AuditLogRepositoryTest` and `ServiceBookGateCSecurityIT` failed only in the combined run and pass in isolation (shared-container ordering; the latter is an `ro_master` code collision in the 30–59 range, which the P2 IT does not use — it takes 10–29 like the P6 IT).

## 24. Shared DB writes — ZERO
## 25. Employee 2801 writes — ZERO
Unit tests use in-memory ids only; ITs create synthetic employees in the disposable container.

## 26. Frozen migrations
V121–V135 **unmodified** (mtime check: only V135 [P6, 10:31, before this session] and the new V136 changed today). V136 is forward-only.

## 27. Secrets exposure — NONE
The vault KEK in the IT is 32 random bytes generated in memory per run; never printed, logged or persisted. No credentials in tests or docs.

## 28. BCR_PENDING (implemented fail-closed; not JCI policy)

1. `MULTIPLE_PENDING_REPLACEMENT_POLICY` — only one PENDING version per chain (service 409 + DB index).
2. `EMPLOYEE_ORIGINATED_REPLACEMENT_PER_DOCUMENT_TYPE` — an employee may replace their own document only if the type's SELF visibility rule permits metadata and the type has `versioning_allowed`. (Note: pre-existing *initial* self-upload has no such visibility check; untouched.)
3. `TYPE_LEVEL_REPLACEMENT_AUTHORITY` — `versioning_allowed` defaults to `FALSE`; existing/new types cannot be replaced until an admin enables them.
4. `REJECTION_REMARKS_VISIBILITY_TO_EMPLOYEE` — employee history hides decider identity, remarks, uploader and fingerprint.
5. `HISTORY_VISIBILITY_FOR_CONFIDENTIAL_TYPES` — history follows the per-type METADATA_VIEW rule per actor class.
6. `UPLOADER_VERIFIER_SEPARATION` — an HR user who uploaded a version may also verify it (only subject≠actor is enforced, per P1). Uploader is now recorded so a maker-checker rule could be added without migration.
7. `REJECTED_HEAD_CORRECTED_UPLOAD` — a corrected replacement after a rejected head is allowed.

## 29. P3 handover

- Ingestion is a single private path (`PersonalFileService.ingest`) shared by initial upload and replacement → the natural hook for AV scan / quarantine / Aadhaar redaction.
- Read-access and denied-action auditing need a security-event log (audit table only supports CREATE/UPDATE/DELETE).
- Uploader attribution now exists (`uploaded_by_employee_id`) for privacy-notice / SIEM correlation.
- Storage-object orphaning on a DB commit failure *after* a successful store (extremely narrow; replacement flushes the row first) is not covered by a sweeper.

## 30. Unresolved blockers / notes

- **P2 → P6 INTEGRATION REQUIREMENT:** PIMS evidence links point at a specific version. If the linked version is later superseded, the link stays on the historical version (P6 already surfaces `supersededAt`). Whether P6 must prompt re-linking to the new current version is a P6/BCR decision; P2 did not touch P6.
- The non-P2 failing tests in §23 need their own triage (seed data / test isolation) before the whole repo can be called green.
- No client-side per-type ePF configuration beyond the new checkbox (no edit-type UI exists; out of P2 scope).
- Nothing was committed, pushed or deployed. Working tree remains intentionally dirty.
