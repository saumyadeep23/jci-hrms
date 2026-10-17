# P6 — PIMS Master Data Governance: Implementation Report (Claude → Codex handover)

Date: 2026-09-25 · Branch: `main` (working tree, nothing committed) · Author: Claude (Sonnet 5)

## 1. Executive status

**P6 = IMPLEMENTATION_COMPLETE_INTEGRATION_PENDING**

The backend foundation, HR verification workspace, dashboard, exception/discrepancy management, permanent domain locking and the governance-route catalogue are implemented and tested on disposable PostgreSQL 16. It is not marked COMPLETE because (a) three P1/P6 and business items are genuinely open (sections 24, 26, 27), (b) no role has been assigned the new permissions (deliberate), and (c) one Phase 2B-2 item (Present Address / Permanent Address PIN lookup) was verified as an **existing, pre-P6 gap that P6 did not change** (see section 2).

| | |
|---|---|
| Migrated take-on (PENDING → IN_PROGRESS → VERIFIED_LOCKED) | Implemented, tested |
| Domain-level locking (8 domains) | Implemented, DB-trigger protected, tested |
| Generic-edit protection of verified domains | Implemented on the 10 generic CRUD controllers, tested (service IT + HTTP IT) |
| HR verification workspace (6 tabs) | Implemented, Vitest-tested |
| Dashboard (scoped, server-side) | Implemented, tested |
| Exceptions / employee discrepancy (REPORT_DISCREPANCY) | Implemented, tested |
| Governance-route catalogue (9 routes) | Implemented as code catalogue; matrix content is **provisional (BCR)** |
| Post-verification change-request governance | Reuses existing engines; catalogue + tests bind them to routes. No second engine created |
| ePF evidence | Reference links only (no copy, no verification coupling) |

## 2. Bounded delta audit

| P6 ITEM | EXISTING | PARTIAL | MISSING | ACTION |
|---|---|---|---|---|
| Migrated lifecycle PENDING/IN_PROGRESS/VERIFIED_LOCKED (per domain) | – | – | yes | **Built** (V135, entities, service) |
| Domain locking + no unlock | – | – | yes | **Built** (state machine + DB triggers + generic-edit guard) |
| HR verification workspace / dashboard | Leave-only take-on page (`LeaveBaselineTakeOnPage`) | – | yes | **Built** |
| Exceptions / discrepancy register | – | – | yes | **Built** |
| Governance routes (9) | Scattered implicit rules (7-field generic-update guard, contact self-update, CR engines) | yes | catalogue | **Built** catalogue; existing engines untouched |
| Personal-particulars CR (5 types) | yes (V127/V128) | – | – | Preserved; bound to catalogue by test |
| Permanent Address workflow / Bank ESS / Qualification / Family-Nominee CR | yes (V129/V130) | – | – | Preserved (VERIFIED, not rewritten) |
| Maker≠checker, optimistic version, scope, audit on those CRs | yes | – | – | Preserved |
| Generic Update protection of workflow-controlled fields | yes (7 fields) | – | – | Preserved |
| Present Address PIN lookup + server validation | `PincodeLookupService` exists | not verified end-to-end this session | – | **Not re-verified** (quota); recorded as remaining (section 26) |
| Permanent Address PIN lookup + server validation | same | same | – | same |
| ESS Bank change IFSC lookup + server validation | `IfscLookupService` exists | not verified this session | – | same |
| View Profile remaining domains | Profile page expanded (P2B-2) | – | – | Not re-audited |
| Service Book Number governance | yes | – | – | Preserved; catalogue marks it PERMANENTLY_LOCKED + discrepancy allowed |
| Frontend governed-request interaction tests | Permanent Address only | Bank/Qualification/Family | – | Two **stale** pre-existing frontend tests repaired (section 17) |
| Valid-login → Bearer → Profile chain | JWT (5) + RBAC (8) unit tests | full chain not run | – | Not re-run |

## 3. Architecture implemented

```
PIMS (current facts) ── owns ── domain verification state (this change)
   ▲ approved events update                 ▲ evidence *references* only
Workflow engines / CR engines               e-Personal File (EmployeeDocument, untouched)
   └─ Service Book only for service-significant events (catalogue flag; P7 not started)
```

* `PimsDataVerificationService` — take-on lifecycle, readiness, evidence links, exceptions, config. Every entry point re-checks **authenticated actor + DB permission + personnel scope over the subject employee** (`PimsVerificationAccess` → `RbacSecurity`).
* `PimsVerificationDashboardService` — worklist + dashboard; scope resolved into the SQL `WHERE` from the caller's DB grants (SELF / OFFICE / HO / ALL_JCI); **REGION fails closed**; no scope ⇒ `AccessDeniedException`.
* `PimsDomainLockGuard` — called by the generic direct-CRUD controllers; governed approvals/specialised workflows do not go through it (they are the authorised route).
* `PimsFieldGovernanceCatalogue` — single source of "how may this value change after verification".
* `PimsVerificationAuditService` — `REQUIRES_NEW` audit events that survive rollback (verification refused, stale conflict). State changes are audited by the entities' existing `AuditableEntityListener`.

## 4. DB migrations created

`V135__pims_master_data_governance.sql` (next free number verified: V134 was the latest; nothing above). Forward-only, additive, no existing table altered, no employee data touched.

## 5. Entities / tables changed

New tables: `pims_domain_verifications`, `pims_verification_evidence_links`, `pims_verification_issues`, `pims_verification_domain_config` (8 seed rows, all placeholder defaults). Two PL/pgSQL trigger functions: `pims_domain_verification_lock_guard` (no UPDATE/DELETE of a VERIFIED_LOCKED row — there is **no unlock path**, not even by SQL) and `pims_evidence_link_lock_guard`. Four new permissions in `permissions` (no `role_permissions` rows). No existing table changed.

## 6. Backend files changed

New: `entity/Pims{VerificationDomain,VerificationState,IssueSource,IssueStatus,GovernanceRoute,DomainVerification,VerificationEvidenceLink,VerificationIssue,VerificationDomainConfig}`, four `repository/Pims*Repository`, `exception/VerifiedDomainLockedException`, `dto/PimsDataVerificationDtos`, `service/{PimsDataVerificationService,PimsVerificationDashboardService,PimsVerificationAccess,PimsVerificationAuditService,PimsDomainLockGuard,PimsFieldGovernanceCatalogue}`, `controller/PimsDataVerificationController`.

Modified (one guard call + constructor param each): `EmployeeController` (PUT), `EmployeeAddressController`, `EmployeeBankAccountController`, `EmployeeQualificationController`, `EmployeeSocialProfileController`, `EmployeePastServiceRecordController`, `EmployeeFamilyController`, `EmployeeNomineeController`, `EmployeeDependentController`, `EmployeeFamilyNomineeCompositeController`, `GlobalExceptionHandler` (409 handler). These controllers already carried other uncommitted changes from earlier work; none was reverted.

## 7. Frontend files changed

New: `types/pimsVerification.ts`, `pages/admin/pims/PimsDataVerificationPage.tsx` (+ `.test.tsx`), `pages/ess/PimsDataGovernancePage.tsx`. Modified: `App.tsx` (2 routes), `components/layout/nav-config.ts` (2 items; PIMS group also visible for `PIMS_DATA_VERIFY_VIEW`). Two stale tests repaired: `ProfilePage.permanentAddress.test.tsx` (fixture lacked `gender/maritalStatus/nationality/panNumber` that the current `ProfilePage` requires), `Step1Personal.controlledMasters.test.tsx` (assertion now checks the derived minority classification is read-only rather than absent).

## 8. Endpoints (`/api/v1/pims`)

| Method + path | Permission (DB, scoped to subject) |
|---|---|
| GET `/data-verification/dashboard` | `PIMS_DATA_VERIFY_VIEW` (SQL-scoped) |
| GET `/data-verification/worklist?q&officeId&domain&state&exceptionState&minAgeingDays&page&size` | `..._VIEW` (SQL-scoped) |
| GET `/data-verification/employees/{id}` | `..._VIEW` in scope of `{id}` |
| POST `/data-verification/employees/{id}/domains/{domain}/start` | `..._PREPARE` |
| PUT `.../draft` · POST `.../evidence` · POST `.../evidence/{linkId}/unlink` | `..._PREPARE` + `expectedVersion` |
| POST `.../verify` | `..._LOCK` + `expectedVersion` + explicit `confirmed` |
| POST `.../domains/{domain}/issues` · POST `.../issues/{issueId}/resolve` | `..._PREPARE` |
| GET/PUT `/data-verification/configuration[/{domain}]` | VIEW / `..._CONFIG` at **ALL_JCI** |
| GET `/governance/routes` | any authenticated user (read-only reference) |
| POST/GET `/ess/discrepancies` | authenticated employee; subject = token, never the body |

## 9. Permissions / scopes

New permissions: `PIMS_DATA_VERIFY_VIEW`, `_PREPARE`, `_LOCK`, `_CONFIG`. **Proposed (not applied) default assignment:** a dedicated HR verifier role (e.g. `HR_MAKER_PERS` → VIEW+PREPARE, `HR_ADMIN_PERS` → VIEW+LOCK) at OFFICE/HO/ALL_JCI as JCI decides; CONFIG only to a governance role at ALL_JCI. **No role, and in particular not SYSTEM_ADMIN/SUPER_ADMIN/legacy HR_ADMIN, receives any of them.** REGION scope is inert (unchanged platform behaviour).

## 10–11. Migrated-data lifecycle and domain locking

Domains (BCR: final catalogue): `PERSONAL_BIODATA, ADDRESS, SOCIAL_STATUTORY, BANK, QUALIFICATION, PAST_SERVICE, FAMILY_NOMINEE, SERVICE_POSTING`. PENDING = no row (migration never implies verification). `start` is idempotent. `verify` re-evaluates readiness on the server: open exceptions, data completeness (mandatory fields for biodata/service; *records-or-declared-NIL* for the rest), pending governed change requests for the domain (permanent-address / bank / family-nominee / personal-particulars), mandatory evidence when configured, self-verification forbidden, optional distinct-verifier rule. A locked domain cannot be re-started, drafted, evidence-changed or re-verified; a stale `expectedVersion` is a 409 and is audited. One domain locking does not affect another.

## 12–13. Workspace and dashboard

Tabs: Overview, Employee Verification, Document Digitisation, Daily Progress, Processing Statistics, Exceptions. Filters (server-side): code/name, office, domain, state, exception state, ageing. No region filter (REGION unresolved ⇒ fail closed, documented in the UI). Dashboard: total, pending/in-progress/locked employees, per-domain completion, exceptions (HR vs employee), PIMS evidence coverage, **ePF document digitisation as a separate figure**, 30-day daily progress, ageing buckets, per-verifier throughput.

## 14. Change-request governance

No second engine. `PimsFieldGovernanceCatalogue` maps every governed field/domain to one of the 9 routes and marks whether the owning engine exists (`implemented`) and whether an approved change is service-significant. Tests bind the existing five `PersonalParticularType`s to CHANGE_REQUEST/RESTRICTED, the 7 generic-update-protected fields + service events to WORKFLOW_CONTROLLED, and fix DIRECT_SELF_UPDATE to exactly `personalEmail, personalMobile`. Submission-does-not-mutate, approve-once, reject-preserves, duplicate-pending, stale-approval, maker≠checker and BOLA for the existing CR engines were already covered by the Phase 2B-2 suites and were not re-implemented.

## 15. Evidence / ePF integration

`pims_verification_evidence_links` references `employee_documents(id)` only. Linking requires PREPARE in scope; the document must belong to the **subject** employee (a foreign id is indistinguishable from a missing one), must not be superseded or ePF-REJECTED. PIMS verification never reads-writes ePF verification state (tested: status and entity version unchanged; a VERIFIED ePF document does not verify the domain; a locked domain does not verify documents). Unlink is impossible after lock (service + DB trigger).

## 16. Service Book boundary

Only entries flagged `serviceSignificant` (SERVICE_POSTING workflow-controlled events) are candidates; contact/profile edits are not. P6 emits **no** Service Book events and does not touch `ServiceBook*`; P7 owns that.

## 17. Tests executed

See section 19 for counts. New: `PimsDataVerificationIT` (28), `PimsDataVerificationHttpIT` (7), `PimsFieldGovernanceCatalogueTest` (10), `EmployeeAddressControllerTest` (+1), frontend `PimsDataVerificationPage.test.tsx` (8). Pre-existing controller tests updated for the new constructor dependency: `EmployeeAddressControllerTest`, `EmployeeControllerTest`, `EmployeeQualificationControllerTest`, `EmployeePastServiceRecordControllerTest`.

## 18. Exact commands

```
mvn -B -q -f backend/pom.xml test-compile
mvn -B -q -f backend/pom.xml test "-Dtest=PimsFieldGovernanceCatalogueTest,PimsDataVerificationIT,PimsDataVerificationHttpIT,EmployeeAddressControllerTest,EmployeeControllerTest,EmployeeQualificationControllerTest,EmployeePastServiceRecordControllerTest"
mvn -B -q -f backend/pom.xml test                                   # full backend regression
npx --prefix frontend tsc -p frontend/tsconfig.app.json  --noEmit --incremental false
npx --prefix frontend tsc -p frontend/tsconfig.node.json --noEmit --incremental false
npx --prefix frontend vitest run --root frontend
```

## 19. PASS / FAIL counts

**Focused P6 run (first run):** `PimsFieldGovernanceCatalogueTest` 10/10, `PimsDataVerificationHttpIT` 7/7, controller tests `EmployeeAddressControllerTest` 4/4, `EmployeeControllerTest` 14/14, `EmployeeQualificationControllerTest` 5/5, `EmployeePastServiceRecordControllerTest` 5/5, `PimsDataVerificationIT` 27/28 — the one failure was a test-isolation bug in my own assertion (it counted another IT's test role); fixed.

**Full `mvn test` (surefire default = `*Test` classes only, ITs are not included):** 2005 tests, **12 failures + 27 errors, all in 13 suites unrelated to P6**: `AuditLogRepositoryTest`, `StateMasterRepositoryTest`, `IncrementProcessingServiceIntegrationTest`, `Manpower4TierReportServiceIntegrationTest`, `SeparatedEmployeeDirectoryServiceIntegrationTest` and the `Cpf*` suites. Root causes inspected for 8 of the 13 (`AuditLogRepositoryTest`, `StateMasterRepositoryTest`, `CpfApplicationTask4Test`, `CpfWithdrawalRuleEngineTest`, `IncrementProcessing…`, `Manpower4Tier…`, `SeparatedEmployee…`, `CpfSelfServicePassbookServiceTest`): they need **seed data that exists in the shared dev database but not in a clean Testcontainers database** (e.g. "Dev DB has no active current IDA DA rate", "No notified CPF interest rate", Employee 2913, seeded states/audit rows). The other 5 (`Cpf*` family) were not opened. No baseline (pre-P6) comparison run was executed, so "pre-existing" is an inference from those messages, not a measured fact.

**Integration tests (`-Dtest=*IT,*CIT`) — INCOMPLETE:** the run was stopped by Claude Code because the machine was critically low on memory, after 30 suites / 313 tests: **311 passed, 2 errors**. `PimsDataVerificationIT` 28/28 and `PimsDataVerificationHttpIT` 7/7 passed in that run; `PimsPersonalParticularsIT` 30/30, all Leave/Attendance/Late-condonation ITs passed. The 2 errors are `ServiceBookGateCSecurityIT` (`duplicate key … uq_ro_master_ro_code`): **caused by my new ITs** taking two-digit office codes that other ITs hard-code. I moved the P6 ITs to codes 10–29 created once per JVM and confirmed it compiles, but **did not re-run** (per the memory-pressure notice). **Not run at all:** `CleanDatabaseBootstrapIT`, `DesignationTitleInvariantIT`, `FixtureQuarantineIT` (`testsupport`, run after the kill point). V135 itself applied cleanly on clean PostgreSQL 16 in every IT that ran.

Re-run command for whoever picks this up (memory permitting, e.g. in two batches): `mvn -B -q -f backend/pom.xml test "-Dtest=*IT,*CIT" "-Dsurefire.failIfNoSpecifiedTests=false"`.

Frontend: typecheck (app + node) PASS; Vitest **155 passed / 0 failed** (23 files; was 147 + 8 new). ESLint **not run** (the `npx` invocation resolved a different ESLint without the project config; not investigated). Vite production build **not run** — classify `SOURCE BUILD = PASS` (both tsc projects), `NORMAL BUILD = NOT_RUN` (known external EPERM lock; not investigated).

## 20. BOLA / security tests

Covered in `PimsDataVerificationIT` / `PimsDataVerificationHttpIT`: no-grant denied; SYSTEM_ADMIN alone denied (service + HTTP 403); no shipped role holds a P6 permission; out-of-scope HR denied on view/start/verify/raise; REGION fails closed on view, worklist and dashboard (service + HTTP); worklist never returns out-of-scope rows and an `officeId` filter cannot widen scope; cross-employee evidence denied as not-found; issue id under another subject's path denied; employee discrepancy subject is the token (body `employeeId` ignored) and stranger cannot read it; client-supplied `verifiedBy/verifiedAt/state` ignored (verifier from token); Aadhaar/PAN-shaped free text rejected; config change needs ALL_JCI; audit snapshot excludes remarks and identity numbers; audit actor = principal.

## 21–23. Shared DB / Employee 2801 / frozen migrations

* Shared `jcihrms` writes: **ZERO** (all DB tests ran on Testcontainers PostgreSQL 16 databases `jcihrms_it_*`; the application was never started against the shared DB; **V135 is NOT applied to the shared DB** — Flyway will apply it on the next start).
* Employee 2801 writes: **ZERO** (all fixtures synthetic).
* Frozen migrations V121–V134 modified: **NONE** (only `V135__pims_master_data_governance.sql` has a modification time today; V135 was validated on a clean PG16 database: "Successfully applied 19 migrations … now at version v135").

## 24. Unresolved BCR items (nothing here was invented)

1. Final verification-domain catalogue (8 proposed).
2. Mandatory evidence by domain (`evidence_required` = false everywhere; configurable at ALL_JCI).
3. Distinct verifier/checker rule (`distinct_verifier_required` = false everywhere; configurable).
4. Per-domain mandatory content (currently: biodata/service = mandatory fields; others = records-or-NIL).
5. Exact HR verifier role assignment (no role has the permissions).
6. Exceptional-correction authority and process for a wrongly verified baseline (**none implemented; there is deliberately no unlock**).
7. Final field-by-field editability/governance matrix (`PROVISIONAL_PENDING_JCI_CONFIRMATION`; entries with `implemented=false` are proposals).
8. Employee discrepancy rights (currently: any field the employee cannot change directly).
9. **Present Address after verification:** existing behaviour allows direct self-edit; once ADDRESS is locked the generic PUT is blocked for everyone, so an employee's Present Address change has **no route** other than REPORT_DISCREPANCY (matches the still-open Phase 2B-2 "Address = BUSINESS_CONFIRMATION_REQUIRED").
10. Whether take-on/verification is allowed for separated/retired employees (currently allowed).

## 25. Environmental blockers

None hit. Testcontainers PostgreSQL worked (Docker Desktop 29.7.2, Testcontainers 1.21.3). Known Vite EPERM lock not re-investigated.

## 26. Exact remaining work

0. **First:** finish the integration-test sweep (section 19): re-run `ServiceBookGateCSecurityIT` and the P6 ITs together to confirm the ro_code fix, and run `CleanDatabaseBootstrapIT`, `DesignationTitleInvariantIT`, `FixtureQuarantineIT` (never executed). `CleanDatabaseBootstrapIT` may assert schema/permission inventories that V135 extends.
1. Not re-verified this session (existing Phase 2B-2 items 1–3, 4, 10): Present/Permanent Address PIN lookup + server validation, ESS Bank IFSC lookup + server validation, View Profile remaining domains, valid-login → Bearer → Profile chain. Code for `PincodeLookupService`/`IfscLookupService` exists; run/inspect their existing tests before marking VERIFIED.
2. Frontend interaction tests for governed Bank/Qualification/Family-Nominee requests (only Permanent Address has one).
3. Assign the four P6 permissions to roles once JCI confirms (forward migration or admin assignment).
4. Optional: HTTP-level wiring tests for the remaining generic endpoints (POST/PUT bodies). The guard call is identical and compile-checked in all 10 controllers; HTTP-tested for the four DELETE endpoints (qualification, past-service, nominee, dependent); unit-tested for Address.
5. Optional UI: office filter depends on `/regional-offices`; verifier/started-by are shown as employee ids (no name lookup endpoint added).
6. Change-request work that P6 explicitly did **not** build: a generic (non-specialised) request engine for `REPORT_DISCREPANCY`-routed fields (name, DOB, gender, PAN, height, present address, past service, social profile). They are discrepancy-only until JCI defines a route.
7. ESLint on the new frontend files.

## 27. Codex handover instructions

* Do not edit V121–V135. Any further schema change ⇒ next free forward migration (V136+; re-check the directory).
* `PimsDomainLockGuard` is the only place that enforces the generic-edit lock; if you add a new generic CRUD endpoint for a locked domain, call it. Governed approvals must **not** call it.
* Keep the DB triggers; do not add an unlock. An exceptional correction, if approved, needs its own permission, maker-checker, audit and a new forward migration that changes the trigger deliberately.
* Test convention: DB tests are `@SpringBootTest` on the isolated Testcontainers database; they share one database per JVM, so use fresh offices/employees (see `freshOffice` in `PimsDataVerificationIT`) for count assertions and never assume empty tables.
* **P1/P6 INTEGRATION REQUIREMENTS** (nothing in P1-owned code was modified):
  1. P6 reads `EmployeeDocument.verificationStatus`, `supersededAt` and `getDocumentCategory()/getDocumentTitle()` only. If P1 renames/reshapes these, update `PimsDataVerificationService.linkEvidence/domainView`.
  2. P6 links only documents that are not superseded and not `REJECTED`. If P1 changes the meaning of `currentVersion`/`supersededAt` (legacy rows have `current_version = false`), re-check `linkEvidence`.
  3. The evidence picker reuses `GET /api/v1/employees/{id}/personal-file` (needs `PERSONAL_FILE_VIEW` in scope; UI falls back to a document-id field on 403). No P1 change is required, but the response shape (`id`, `title`, `documentTypeName`, `verificationStatus`, `currentVersion`) is a UI dependency.
  4. If P1 introduces document deletion/withdrawal, decide whether a document linked to a VERIFIED_LOCKED baseline may be deleted (the FK currently blocks physical deletion).

## Process note

While inspecting the repository I used `cd` inside three `Bash` calls, contrary to the recorded shell rule; the tool's working directory drifted and returned to the repo root on its own. No file was affected. All later commands used absolute paths or `-f`/`--prefix` from the repo root.

## Post-P3 minimum integration smoke — 2026-09-26

The evidence-based P6 smoke completed **54/54 PASS** with zero failures, errors,
or skips and `BUILD SUCCESS`:

```powershell
mvn -f backend/pom.xml "-Dtest=PimsDataVerificationIT,PimsDataVerificationHttpIT,PimsFieldGovernanceCatalogueTest,ServiceBookGateCSecurityIT,CleanDatabaseBootstrapIT" test
```

`PimsDataVerificationIT` covers migrated take-on, verification/locking, RBAC,
scope, BOLA, stale decisions, and audit. `PimsDataVerificationHttpIT` covers
the HTTP authority, token-identity, stale-conflict, and generic-CRUD lock
boundaries. `PimsFieldGovernanceCatalogueTest` confirms specialised workflow
routing; `ServiceBookGateCSecurityIT` covers Gate C; and
`CleanDatabaseBootstrapIT` proves migration compatibility. The run used only
disposable PostgreSQL 16.15 Testcontainers databases (`jcihrms_it_*`) and
Flyway through V137. No shared database was used.

`P6_POST_P3_INTEGRATION_SMOKE = PASS`. P6 remains
`IMPLEMENTATION_COMPLETE_INTEGRATION_PENDING`; this smoke does not close the
documented business-confirmation items.
