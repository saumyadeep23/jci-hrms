# P7 Integration Hardening Report — POST-01 through POST-07
**Date:** 2026-09-28  
**Scope:** PIMS → Post Management (all 13 routes, backend API, DTOs, services, RBAC, tests)  
**Migration baseline:** V141–V145. *Status as of 2026-09-28:* the header originally read "V143–V145 not applied to operational DB"; a **read-only** query of `flyway_schema_history` in the operational `jcihrms` database (Docker container `jci-hrms-local-db`) shows versions 134–145 all applied successfully (`success = true`), max version 145, no failed rows, no gaps between 118 and 145, and the POST-01…07 tables present (`post_master`, `post_incumbency`, `post_creation_requests`, `post_reconciliation_*`, `post_roster_*`, `post_movement_*`, …). The operational database also holds the expected `POST_*` role grants. Not verified against the operational database: Flyway checksum validation and Hibernate `ddl-auto: validate` (both run at application start; they pass on the isolated Testcontainers databases built from the same migrations).

---

## Summary

| Category | Count |
|---|---|
| BLOCKER defects fixed | 3 |
| HIGH defects fixed | 2 |
| MEDIUM defects fixed | 1 |
| HIGH usability defect fixed (D-07: numeric employee/post ids in the UI) | 1 |
| BLOCKER architecture gap (documented, backend fix deferred) | 1 |
| New forward migration required | No |
| Backend tests added / updated | 9 (PostIncumbencyControllerTest rewritten) + D-07 suite (see Test Commands) |
| Frontend TS errors introduced | 0 (and the 20+ pre-existing errors found during D-07 are fixed — `tsc` is clean) |

---

## Defects Found and Fixed

### D-01 — Wrong `requestType` enum values in Post Requests form
**Severity:** BLOCKER  
**Affected:** `PostRequestsPage.tsx`, `types/api.ts`  
**Root cause:** `PostCreationRequestType` in `api.ts` was declared as `'NEW_POST' | 'IDENTITY_ASSIGNMENT' | 'IDENTITY_CORRECTION'`. The backend enum (`PostCreationRequestType.java`) only accepts `CREATE_POST` and `IDENTITY_CHANGE`. Every POST to `/v1/post-requests` returned HTTP 400 with Jackson deserialization failure.  
**Fix:**  
- `types/api.ts`: Changed `PostCreationRequestType` to `'CREATE_POST' | 'IDENTITY_CHANGE'`  
- `PostRequestsPage.tsx`: Option values corrected (`CREATE_POST`, `IDENTITY_CHANGE`)  
- Form state default and reset corrected to `CREATE_POST`  
**Regression test:** TypeScript strict-mode catch (compile-time). Manual: submit now succeeds.

---

### D-02 — Post Requests form missing all required backend fields
**Severity:** BLOCKER  
**Affected:** `PostRequestsPage.tsx`  
**Root cause:** The form only submitted `requestType`, `proposedTitle`, `reason`, `orderReference`, `effectiveFrom`. The backend `PostCreationRequestDto` requires `proposedDepartmentId`, `proposedDesignationId`, `proposedGradeSegment`, `proposedBudgeted`, and `effectiveFrom` as `@NotNull`. Every submission failed with 400 validation errors listing all missing fields.  
**Fix:**  
- Added master-data queries for departments (`/departments`), designations (`/v1/admin/masters/designations`), grade scales (`/v1/masters/grade-scales`), ROs (`/v1/master/ro`), DPCs (`/v1/master/dpc`) — loaded lazily when form is open  
- Added required fields to form state and payload: `proposedDepartmentId`, `proposedDesignationId`, `proposedGradeSegment`, `proposedBudgeted`, `targetPostId` (conditional on `IDENTITY_CHANGE`)  
- Made `effectiveFrom` required in the HTML `<input required>`  
- Added `isFormReady` guard that disables Submit until all required fields are filled  
- Improved error banner fallback message: `'Validation failed — check all required fields.'`  
**Regression test:** TypeScript strict-mode catch; form Submit button is disabled until all required fields are non-empty.

---

### D-03 — Approvals page: creation request approve/reject missing `expectedVersion`
**Severity:** BLOCKER  
**Affected:** `PostApprovalsPage.tsx`  
**Root cause:** `PostApprovalRequestDto.expectedVersion` is `@NotNull Long`. The `approveCreationMutation` and `rejectCreationMutation` sent only `{ remarks }` to `/v1/post-requests/{id}/approve` and `/reject`. Backend returned HTTP 400 on every approve/reject of a creation request.  
**Fix:**  
- On Approve/Reject button click, `setExpectedVersion(req.version)` is called before `setActionTarget(...)` (matching the pattern already used for reconciliation approvals)  
- Both mutations now include `expectedVersion` in the request body  
- `setExpectedVersion(undefined)` added to `onSuccess` handlers  
**Regression test:** TypeScript: `PostApprovalRequestDto.expectedVersion` is now satisfied. Manual: approve/reject no longer 400s.

---

### D-04 — `PostRegisterPage` React Fragment missing `key` prop
**Severity:** HIGH  
**Affected:** `PostRegisterPage.tsx` (line 164)  
**Root cause:** The `.map()` over posts rendered `<>...</>` (anonymous fragment) wrapping the main `<tr>` and the conditional detail `<tr>`. React requires the outermost element per iteration to carry the `key`. The `key={post.id}` was placed on the inner `<tr>` instead of the fragment, producing the "Each child in a list should have a unique key" warning and potentially causing stale expand/collapse UI state after re-renders.  
**Fix:**  
- Added `import { Fragment, useState } from 'react'`  
- Changed `<>` / `</>` to `<Fragment key={post.id}>` / `</Fragment>`  
- Removed the now-redundant `key={post.id}` from the inner `<tr>`  
**Regression test:** React key warning no longer emitted in browser console.

---

### D-05 — `PostIncumbencyControllerTest` testing removed controller path
**Severity:** HIGH  
**Affected:** `backend/src/test/java/.../controller/PostIncumbencyControllerTest.java`  
**Root cause:** The test was written for an old `PostIncumbencyController` at `/api/post-incumbencies` (with `PostIncumbencyService`). POST-07 replaced this with a new `PostIncumbencyController` at `/api/v1/post-incumbency` using `PostMovementService`. The `@WebMvcTest(PostIncumbencyController.class)` loaded the new controller but the test mocked the wrong service, causing `ApplicationContext` failures and 7 test errors.  
**Fix:**  
- Rewrote test to target the actual POST-07 endpoints: `GET /by-post/{postId}` and `GET /by-employee/{employeeId}`  
- Replaced `@MockBean PostIncumbencyService` with `@MockBean PostMovementService`  
- Added `@MockBean(name = "rbac") RbacSecurity rbac` with a `@BeforeEach` that grants `POST_MOVEMENT_VIEW` by default  
- 9 new test methods covering: success, empty result, 404, 403 (permission denied), 401 (anonymous) for both endpoints  
**Regression test:** 9/9 pass.

---

### D-06 — Form state not reset to `CREATE_POST` on cancel
**Severity:** MEDIUM  
**Affected:** `PostRequestsPage.tsx`  
**Root cause:** The Cancel button set `setShowNewForm(false)` but did not call `setForm(...)`, leaving stale form state if the user reopened the form. The default `requestType` in `setForm(...)` inside `createMutation.onSuccess` was `'NEW_POST'` (wrong value).  
**Fix:** Extracted `emptyForm()` factory function returning `{ requestType: 'CREATE_POST', ... }`. Cancel button now calls both `setShowNewForm(false)` and `setForm(emptyForm())`. `createMutation.onSuccess` also calls `setForm(emptyForm())`.

---

### D-07 — Post Management UI asked business users for internal numeric `employee_id` / `post_id`
**Severity:** HIGH (usability / data-entry integrity)  
**Date:** 2026-09-28  
**Affected:** every POST-01…POST-07 screen that accepted or displayed an employee or post identifier (table below).  
**Symptom:** users had to type or memorise database ids ("Employee ID", "Target Post ID", "Source Post ID", "Destination Post ID", "Liaison Officer Employee ID", "Post ID"), found by hand in another screen. A wrong number silently resolved to a *different* employee or seat. Read-only screens showed internal post codes and titles without the business post code, incumbents without names, and numeric request ids (`request #184`, `Movement request: #77`, `Linked reconciliation request ID`).  
**Root cause:** the POST-01…POST-07 UI was built directly on the workflow APIs' internal-id parameters. Post Management had no lookup API of its own: the only employee search (`GET /api/v1/employees`) is gated by `HR_ADMIN`/`CPF_ADMIN`/`FINANCE_ADMIN` roles and returns the full employee record; `GET /api/v1/posts` had no eligibility filter, no incumbent data and did not search department, designation or incumbent. The response DTOs carried the internal `postCode` but not the business post code, and the roster liaison officer was stored and returned as a bare `Long`.

**Business rule now enforced:** a business user never types, sees or is asked for `employee_id` / `post_id`. Employees are identified by `EMPLOYEE_CODE — Employee Name`; posts title-first — `Manager (IT) — HO-IT-E3-004 — IT / E3 — VACANT`. Internal ids stay in API payloads, but only ever taken from a record the user picked from a lookup.

**Fix — backend**
- New `PostManagementLookupController` (`/api/v1/post-management/lookups/posts` and `/employees`) and `PostManagementLookupService`. Each request carries a `purpose` that fixes **both** the Post Management permission the caller must hold (checked with `@rbac.hasPostManagementPermission`, HO/ALL_JCI scope) **and** the seat/employee eligibility — the browser cannot widen either. Holding another workflow's permission does not open a lookup (403).
- Post lookup: server-side paginated (page size capped at 20), searches post number, business code, legacy code, internal post code, title, department, designation and the **active incumbent's employee code/name**, LIKE wildcards escaped, exact-code hits ranked first. Returns only `id, postNumber, businessPostCode, legacyPostCode, title, departmentName, designationTitle, vacancyStatus, incumbent{employeeCode, employeeName}`.
- Employee lookup: requires ≥2 characters (a blank query never lists the workforce), paginated, returns only `id, employeeCode, fullName, designationTitle, currentPost` — no personal, statutory, bank or contact data. In-service employees only (not RETIRED/RESIGNED/DECEASED/TERMINATED/INACTIVE; a new joiner is `ON_PROBATION`), except the read-only posting-history search, which includes separated staff.
- Eligibility per purpose: substantive destination (joining/transfer/promotion) = **VACANT only**; non-substantive destination (acting/additional charge/look-after) = **VACANT or OCCUPIED, never FROZEN, ABOLISHED or APPROVED_PENDING**; movement source, reconciliation hold, identity change = non-abolished; roster mapping = non-abolished and non-frozen; history views = all seats. Liaison-officer employee lookup = employees with an **active `LIAISON_OFFICER` Functional Role** as of today.
- `PostMovementService` now also enforces the non-substantive rule server-side at draft and submit (FROZEN / ABOLISHED / APPROVED_PENDING rejected) — the lookup is a convenience, the service remains the final control. `LiaisonOfficerValidationService` remains the final control for the liaison officer and its error message no longer prints the internal employee id.
- `GET /api/v1/posts` (Post Register search) now also matches department, designation and incumbent code/name.
- Additive response fields (old constructors kept, so no caller changed): `businessPostCode` on movement/roster/reconciliation/incumbency responses; `employeeName` on `PostIncumbencyResponse`; `liaisonOfficerEmployeeCode`/`Name` on roster responses (resolved by `PostRosterMappingService`); `movementRequestNumber` on `IncumbencyHistoryResponse`.
- No migration (next migration remains V146 — V145 is POST-07).

**Fix — frontend**
- `SearchableCombobox` (ARIA 1.2 combobox/listbox, 300 ms debounce, server-side search, loading / empty / error+retry / cleared states, arrow/Enter/Escape keyboard support, `aria-activedescendant`, live status regions, labelled clear button), wrapped by `EmployeeCodeSelector` and `PostBusinessSelector`. The typed text is only a search term: `onChange` always receives a whole server record, so a typed number can never become a submitted id. An exactly-typed employee code/business code shows a "Resolved: …" line immediately; an unmatched entry shows "No employee found with code or name …" / "No eligible post found for …".
- `lib/postManagementLabels.ts` — single source of the display formats.

**Screens changed**

| Page | Before | After |
|---|---|---|
| Movement Requests (create) | Employee ID, Source Post ID, Destination Post ID text boxes | `EmployeeCodeSelector`; source seat suggested from the employee's own substantive post (`PostBusinessSelector`, narrowed to that employee); destination selector whose purpose follows the movement type; Create Draft disabled until every required selection is made |
| Movement Requests (list / submit / review) | name + code, post title only | `CODE — NAME`; `Title — business code` |
| DoPT Roster Mapping | Target Post ID, Liaison Officer Employee ID numeric boxes | roster-eligible `PostBusinessSelector`; `EmployeeCodeSelector` limited to active Liaison Officers; detail shows the validated officer as `CODE — NAME` |
| Roster Register (history tab) | Post ID + "Load History" | `PostBusinessSelector`, loads on selection; table is title-first and shows the liaison officer |
| Reconciliation & Holds | Target Post ID | `PostBusinessSelector` (non-abolished); rows title-first |
| Post Requests (identity change) | Target Post ID | `PostBusinessSelector`; selection cleared when the request type changes |
| Posting History | "Post ID / Employee ID" toggle + numeric box | Post / Employee toggle with the two selectors; history loads on selection; request shown as `CR-MVT-…` number |
| Post Register | `?postId=` deep link; incumbents as bare code; internal post code; "Linked reconciliation request ID" | `?post=<business code>` deep link (legacy `?postId=` is ignored); incumbent `CODE — NAME`; title first; numeric request id removed |
| Dashboard | `?postId=` navigation; internal post code first | `?post=<business code>`; title first |
| Approvals | "request #184" | request number (`TMP-POST-…`, `CR-RECON-…`) |
| Audit Trail | `PostMaster #123` | entity name + "Internal ID 123" (technical audit detail, explicitly labelled) |

Unchanged (no ids shown): Reports, Establishment Summary.

**Regression coverage**
- Backend: `PostManagementLookupIT` (real PostgreSQL via Testcontainers) — search by post number, business code, legacy code, title, department, designation, incumbent code and name; incumbent summary; exact-code ranking; LIKE-wildcard literalness; page-size cap; **eligibility per purpose excluding frozen / abolished / occupied / approved-pending seats as specified**; source seat narrowed to the employee's own; employee search by code/name, separated/probation handling, current-post prefill, Liaison-Officer-only filter, short/blank query returns nothing; Post Register search by incumbent/department/designation. `PostManagementLookupControllerTest` — 403 for every purpose without permission, each purpose requires its own workflow permission, another workflow's permission is not enough, invalid purpose → 400, employee JSON exposes exactly the five selector fields. `PostManagementLookupServiceTest` — eligibility sets, escaping, page-size cap, minimum query length. `PostMovementServiceTest` — non-substantive destinations allowed on OCCUPIED/VACANT and blocked on FROZEN/APPROVED_PENDING/ABOLISHED at draft and submit; business codes and request numbers in responses. `PostRosterMappingServiceTest` — liaison officer code/name and business post code in responses.
- Frontend: `EmployeeCodeSelector.test.tsx`, `PostBusinessSelector.test.tsx` (resolution, display format, debounce/server params, keyboard, loading / empty / error / cleared states, not-found message, typed digits never selected, no numeric input); page tests for Movement (incl. "Create Draft stays disabled from typed numbers", resolved ids in the request URL, purpose per movement type, IST time), Roster Mapping (resolved `postId`, `liaisonOfficerEmployeeId`), Roster Register history, Reconciliation, Post Requests, Posting History, Post Register (business deep link, legacy `?postId=` ignored), Dashboard deep link, Approvals (request numbers).

**Pre-existing defects found and fixed while doing this**
- **D-07a — Movement Requests "New Request" button never rendered.** `MovementRequestPage` passed `action=` but `PageHeader` takes `actions=`, so a maker could not open the create form at all. Fixed and covered by the new page tests.
- **D-07b — `tsc` was not clean (contrary to the earlier "0 errors" line in this report).** 20+ type errors in the POST-06/07 pages: `ErrorState` had no `retry` prop (used by three pages), `describeApiErrorList` called with one argument and its `string[]` stored as `string` (Movement), lucide icon given a `title`, `GradeScaleMasterResponse.scaleName` (does not exist — grade labels rendered blank; now `idaScaleLabel`), unused variables, duplicate `id` keys in the dashboard test fixture, and `VacancyStatus` missing `APPROVED_PENDING`. `npm run build` (`tsc -b`) would have failed. All fixed; `tsc -p tsconfig.app.json --noEmit` is now clean.
- **D-07c — `PostMasterServiceTest` did not compile** (constructor gained `PostMasterVersionRepository`), which blocked compilation of the whole backend test tree. Test updated with the missing mock.
- **D-07d — unlabelled form fields** on the movement submit form (Effective Date, Order Reference, Order Date, Reason now have associated labels).

**Known limits / follow-ups**
- Employee lookup excludes RETIRED/RESIGNED/DECEASED/TERMINATED/INACTIVE for movement and roster purposes; SUSPENDED, ON_LEAVE and ON_PROBATION employees are selectable and the workflow services remain the final control.
- `APPROVED_PENDING` non-substantive check is enforced at draft and submit, not re-checked at activation.
- `PostMasterResponse` still does not return `activeReconciliationRequestId` although the TS type declares it; the numeric display was removed, and showing the linked request *number* on the Post Register needs a small backend addition.
- Pre-existing quirk found by the integration test: the Post Register search (`GET /api/v1/posts`) query's location-type predicate navigates `p.regionalOffice`, which JPQL turns into an inner join — a seat with **no regional office** never appears in that search (the new lookup query is unaffected; its IT covers seats without one). Worth a separate fix if seats without an RO are legitimate.
- AG-01 (master-data dropdowns for `HR_ADMIN_PERS`) was not addressed by D-07; it is resolved separately in D-08 using the same lookup pattern.
- Lookups are `LIKE '%…%'` scans; fine at current sanctioned-post volumes, revisit with trigram indexes if the catalogue grows by orders of magnitude.

---

### D-08 — AG-01 resolved: HR_ADMIN_PERS can load the Post Requests form's master data
**Date:** 2026-09-28 (reclassified by the product owner from "architecture gap" to a P7 authorization defect that must be fixed before POST-08)  
**Root cause / symptom:** see AG-01 below — the five master-data controllers are `HR_ADMIN`-only, so a maker holding only `HR_ADMIN_PERS` got 403 on every dropdown of the Post Requests form.  
**Fix (option b, as recommended):** a narrow read-only lookup under Post Management permission — `PostManagementMasterLookupController` at `/api/v1/post-management/lookups/{departments,designations,grade-scales,regional-offices,dpcs}`.
- Requires `POST_REQUEST_SUBMIT` at HO/ALL_JCI scope (`@rbac.hasPostManagementPermission`). Verified read-only against the operational `jcihrms` database: `HR_ADMIN_PERS` holds `POST_REQUEST_SUBMIT`; `HR_ADMIN`, `AUDITOR`, `DIRECTOR`, `CMD` do not, so they cannot load these lists through this endpoint (they don't submit requests). No other Post Management permission opens it.
- Returns only `{id, label}` (grade scales: `{scaleCode, label}`); regional offices, DPCs and grade scales only while active; sorted by name (grades by hierarchy level). No master-data write path is touched and the master-data controllers remain `HR_ADMIN`-only — nothing is widened.
- `PostRequestsPage` now loads its dropdowns from these endpoints (lazily, only when the form is open) and no longer calls any master-data administration endpoint.
**Regression coverage:** `PostManagementMasterLookupControllerTest` (403 for every endpoint without the permission and with every *other* Post Management permission; exact `{id,label}` shape); `PostManagementLookupIT` (real PostgreSQL: departments/designations, active-only and sorted offices/DPCs, grade scales); `PostRequestsPage.test.tsx` (dropdowns populated from the lookups, no master-data admin URLs called, nothing loaded before the form opens).

---

## Architecture Gap (RESOLVED by D-08 — retained for history)

### AG-01 — HR_ADMIN_PERS cannot access master-data APIs required by Post Requests form
**Severity:** BLOCKER (architecture) — **resolved, see D-08**  
**Affected:** `DepartmentController`, `DesignationController`, `DpcController`, `RegionalOfficeController`, `GradeScaleController`  
**Root cause:** All five master-data controllers require `hasRole('HR_ADMIN')` or `hasAnyRole('HR_ADMIN', ...)`. `HR_ADMIN_PERS` (the maker role for post creation requests) is a distinct Spring Security role without `HR_ADMIN`. The Post Requests form's dropdown queries will receive HTTP 403 for any user who holds only `HR_ADMIN_PERS`.  
**Status:** Not fixed in this pass (fixing requires modifying unrelated master-data controllers, which is out of scope per the hardening spec).  
**Resolution path:** Either (a) grant `HR_ADMIN_PERS` read access to those endpoints via a new shared `hasAnyRole(...)` guard, or (b) add PIMS-specific lightweight lookup endpoints under `@rbac.hasPostManagementPermission(... 'POST_REQUEST_SUBMIT')` that return the minimal id+name lists needed for the form. Option (b) is preferred — it keeps the scope guard consistent with the rest of PIMS and does not widen master-data write routes.  
**Interim mitigation:** The form now shows per-dropdown error messages ("Could not load departments — check permissions") instead of crashing. A user who holds both `HR_ADMIN_PERS` and `HR_ADMIN` (which is the common operational assignment) is unaffected.

---

## Route-by-Route Audit Results

| # | Route | Path | Result | Notes |
|---|---|---|---|---|
| 1 | Dashboard | `/pims/post-management` | **PASS** | Reads `/v1/posts/summary`; POST_MASTER_VIEW guard correct |
| 1 | Dashboard | `/pims/post-management` | **PASS** (D-07 update) | Title-first results; `?post=<business code>` deep link |
| 2 | Post Register | `/pims/post-management/register` | **FIXED** | React key warning fixed (D-04); business-code deep link, incumbent `CODE — NAME`, wider search (D-07) |
| 3 | Post Requests | `/pims/post-management/requests` | **FIXED** | Wrong enum values + missing fields fixed (D-01, D-02, D-06); Target Post ID → `PostBusinessSelector` (D-07) |
| 4 | Reconciliation & Holds | `/pims/post-management/reconciliation` | **FIXED (D-07)** | Target Post ID → `PostBusinessSelector`; rows title-first |
| 5 | Approvals | `/pims/post-management/approvals` | **FIXED** | Missing `expectedVersion` on creation approve/reject fixed (D-03); request numbers instead of ids (D-07) |
| 6 | Incumbency History (legacy) | `/pims/post-management/incumbency` | **PASS** | Read-only; POST_MASTER_VIEW guard; `/v1/posts/{id}/incumbency-history` correct |
| 7 | Audit Trail | `/pims/post-management/audit` | **CHANGED (D-07)** | Numeric entity id labelled "Internal ID" |
| 8 | Reports | `/pims/post-management/reports` | **PASS** | Read-only; POST_REPORT_VIEW guard correct |
| 9 | Roster Mapping | `/pims/post-management/roster-mapping` | **FIXED (D-07)** | Target Post ID and Liaison Officer Employee ID → business selectors (liaison limited to active LIAISON_OFFICER holders) |
| 10 | Roster Register | `/pims/post-management/roster-register` | **FIXED (D-07)** | History tab Post ID → `PostBusinessSelector`; title-first; liaison officer shown |
| 11 | Establishment | `/pims/post-management/establishment` | **PASS** | Read-only summary; correct |
| 12 | Movement Requests | `/pims/post-management/movement-requests` | **FIXED (D-07, D-07a)** | Employee/Source/Destination IDs → business selectors; "New Request" button restored |
| 13 | Posting History | `/pims/post-management/incumbency-history` | **FIXED (D-07)** | Post ID / Employee ID → business selectors; request numbers |

---

## RBAC Verification Summary

| Role | Can access Post Management? | Access granted by |
|---|---|---|
| `HR_ADMIN_PERS` | Yes (POST_REQUEST_SUBMIT/VIEW) | V141 permission grants |
| `HR_ADMIN` | Yes (POST_REQUEST_APPROVE/VIEW, POST_REQUEST_SUBMIT via permission set) | V141 |
| `AUDITOR` | Yes (POST_MASTER_VIEW, POST_REQUEST_VIEW, POST_REPORT_VIEW) | V141 |
| `DIRECTOR` | Yes (same as AUDITOR) | V141 |
| `CMD` | Yes (same as AUDITOR) | V141 |
| `HR_ADMIN_EST` | No — POST_* permissions not granted | Confirmed by existing 403 tests |
| `HR_MAKER_EST` | No — POST_* permissions not granted | Confirmed by existing 403 tests |

---

## Test Commands and Results

### Backend (run from repo root)
```
mvn -f backend/pom.xml test -Dtest=PostMovementServiceTest,PostMovementControllerTest,PostMasterControllerTest,PostIncumbencyControllerTest,PostIncumbencyServiceTest
```
**Result:** 77 tests, 0 failures, 0 errors — BUILD SUCCESS

| Suite | Tests | Result |
|---|---|---|
| PostMovementControllerTest | 22 | PASS |
| PostMovementServiceTest | 18 | PASS |
| PostMasterControllerTest | 14 | PASS |
| PostIncumbencyControllerTest | 9 | PASS (rewritten) |
| PostIncumbencyServiceTest | 14 | PASS |

### Frontend (run from `frontend/`)
```
npx vitest run src/components/layout/nav-config.test.ts
npx tsc --noEmit
```
**nav-config.test.ts:** 28 tests, 0 failures — PASS  
**tsc --noEmit:** 0 errors — PASS *(this line was recorded before D-07b; at that point `tsc -p tsconfig.app.json --noEmit` actually reported 20+ errors — see D-07b)*

### D-07 (numeric-id → business selector correction), 2026-09-28
```
mvn -B -f backend/pom.xml "-Dtest=PostManagementLookupServiceTest,PostManagementLookupControllerTest,PostMovementServiceTest,PostRosterMappingServiceTest,PostMasterServiceTest,PostMovementControllerTest,PostRosterMappingControllerTest,PostReconciliationControllerTest,PostReconciliationServiceTest,PostIncumbencyControllerTest,PostMasterControllerTest,PostManagementRbacControllerTest,PostCreationRequestControllerTest,PostCreationRequestServiceTest" test
mvn -B -f backend/pom.xml "-Dtest=PostManagementLookupIT" test        # real PostgreSQL via Testcontainers (Docker required)
npm --prefix frontend exec -- tsc -p frontend/tsconfig.app.json --noEmit
npm --prefix frontend exec -- vitest run --root frontend
```

| Suite | Tests | Result |
|---|---|---|
| PostManagementLookupIT (new, real PostgreSQL; 19 for D-07 + 3 for D-08 master-data choices) | 22 | PASS |
| PostManagementMasterLookupControllerTest (new, D-08) | 4 | PASS |
| PostManagementLookupControllerTest (new) | 8 | PASS |
| PostManagementLookupServiceTest (new) | 12 | PASS |
| PostMovementServiceTest | 26 (was 18; +5 non-substantive eligibility, +3 business-identifier responses) | PASS |
| PostRosterMappingServiceTest | 21 (was 19) | PASS |
| PostMovementControllerTest / PostRosterMappingControllerTest / PostReconciliationControllerTest / PostReconciliationServiceTest / PostMasterControllerTest / PostMasterServiceTest / PostIncumbencyControllerTest / PostManagementRbacControllerTest / PostCreationRequestControllerTest / PostCreationRequestServiceTest | 22 / 21 / 16 / 21 / 14 / 16 / 9 / 18 / 11 / 12 | PASS (unchanged; existing POST-01…07 suites stay green) |
| Frontend: full suite | 281 tests in 37 files (279 after D-07; +2 for D-08) | PASS |
| Frontend: new selector tests (`EmployeeCodeSelector`, `PostBusinessSelector`) | 28 | PASS |
| Frontend: new page tests (Movement, Roster Mapping, Roster Register, Reconciliation, Post Requests, Post Register, Posting History, Approvals, Dashboard deep link) | 40 | PASS |
| `tsc -p tsconfig.app.json --noEmit` | 0 errors (was 20+) | PASS |
| `oxlint` on changed files | 0 findings in changed files (1 pre-existing warning in `SubmitJoiningReportModal.tsx`, untouched) | — |

---

## Changed Files

| File | Type | Change |
|---|---|---|
| `frontend/src/types/api.ts` | Frontend type | Fixed `PostCreationRequestType` enum values |
| `frontend/src/pages/pims/post-management/PostRequestsPage.tsx` | Frontend page | Complete form rewrite: correct types, all required fields, master-data dropdowns |
| `frontend/src/pages/pims/post-management/PostApprovalsPage.tsx` | Frontend page | Added `expectedVersion` to creation approve/reject mutations |
| `frontend/src/pages/pims/post-management/PostRegisterPage.tsx` | Frontend page | Fixed React Fragment key warning |
| `backend/src/test/java/.../controller/PostIncumbencyControllerTest.java` | Backend test | Rewrote from orphaned `/api/post-incumbencies` tests to actual POST-07 controller |
| `docs/pims/P7_INTEGRATION_HARDENING_REPORT.md` | Documentation | This report |

**D-08 (AG-01) — additional files:** `backend/.../controller/PostManagementMasterLookupController.java`, `service/PostManagementMasterLookupService.java`, `dto/{PostMasterDataOption,PostGradeScaleOption}.java` (new); `backend/src/test/.../controller/PostManagementMasterLookupControllerTest.java` (new); `PostManagementLookupIT.java` (3 tests added); `frontend/src/pages/pims/post-management/PostRequestsPage.tsx`, `PostRequestsPage.test.tsx`, `frontend/src/types/api.ts` (dropdowns now use the Post Management lookups).

**D-07 (business selectors) — additional files**

| File | Type | Change |
|---|---|---|
| `backend/.../controller/PostManagementLookupController.java`, `service/PostManagementLookupService.java`, `dto/{PostLookupPurpose,EmployeeLookupPurpose,PostLookupResponse,EmployeeLookupResponse}.java` | Backend (new) | Purpose-scoped, permission-checked, paginated lookups |
| `backend/.../repository/{PostMasterRepository,PostIncumbencyRepository,EmployeeSpecification}.java` | Backend | Lookup queries; Post Register search widened to department/designation/incumbent |
| `backend/.../service/{PostMovementService,PostRosterMappingService,LiaisonOfficerValidationService}.java` | Backend | Non-substantive eligibility rule; liaison officer code/name; business codes and request numbers in responses; no internal id in liaison error |
| `backend/.../dto/{MovementRequestResponse,RosterMappingRequestResponse,RosterMappingResponse,ReconciliationRequestResponse,PostIncumbencyResponse,IncumbencyHistoryResponse}.java` | Backend | Additive fields (old constructors kept) |
| `backend/src/test/.../{PostManagementLookupIT,PostManagementLookupControllerTest,PostManagementLookupServiceTest}.java` | Backend test (new) | See Test Commands |
| `backend/src/test/.../{PostMovementServiceTest,PostRosterMappingServiceTest,PostMasterServiceTest}.java` | Backend test | New cases; constructor/mocks updated |
| `frontend/src/components/common/SearchableCombobox.tsx`, `components/pims/{EmployeeCodeSelector,PostBusinessSelector}.tsx`, `lib/postManagementLabels.ts`, `test/postLookupFixtures.ts` | Frontend (new) | Reusable selectors, label formats, fixtures |
| `frontend/src/pages/pims/post-management/{MovementRequest,RosterMapping,RosterRegister,ReconciliationHolds,PostRequests,IncumbencyHistory,PostRegister,PostManagementDashboard,PostApprovals,PostAuditTrail}Page.tsx` | Frontend pages | Selectors, business labels, request numbers |
| `frontend/src/components/common/ui.tsx`, `frontend/src/types/api.ts`, `frontend/src/pages/admin/PostMasterAdminPage.tsx` | Frontend | `ErrorState` retry; lookup/DTO types, `APPROVED_PENDING`; status-tone map entry |
| `frontend/src/pages/pims/post-management/*.test.tsx` (new: Movement, RosterMapping, RosterRegister, Reconciliation, PostRequests, PostRegister, IncumbencyHistory, PostApprovals, Dashboard deep link; edited: dashboard fixture keys) | Frontend test | See Test Commands |

---

## New Forward Migration

**None required.** All defects were in the frontend form payload or test setup. No schema drift was detected between V141–V145 and the Hibernate entity model.

---

## P7 Stability Assessment

**Validation profile (`schema-validation`, 2026-09-28):** `backend/src/main/resources/application-schema-validation.yml` + `SchemaValidationFlywayConfig`. Start with `SPRING_PROFILES_ACTIVE=schema-validation` (datasource from `SPRING_DATASOURCE_*` as usual). It sets `spring.main.web-application-type=none`; `hrms.bootstrap.enabled=false` (switches off `SystemAdminBootstrapRunner` and `SystemAdminPasswordSetupRunner` — the only startup code that writes or sends mail); `hrms.scheduling.enabled=false` (switches off `SchedulingConfig`/`@EnableScheduling`, so `ExitInitiationScheduler` and `SuperannuationScheduledTask` cannot fire); `ddl-auto=validate`; Flyway enabled with `validate-on-migrate`, `target=145`, `out-of-order=false`, `clean-disabled=true`; and a validate-only `FlywayMigrationStrategy`, so Flyway reports a database that is behind instead of upgrading it. The runners and scheduler are controlled by `@ConditionalOnProperty(... matchIfMissing = true)`, so a normal start is unchanged. `SchemaValidationProfileIT` (disposable Testcontainers database only) proves: non-web context, no runners / no scheduling post-processor, target 145, zero rows changed (history, users, role assignments, audit), and that the start **fails** on a wrong checksum, a migration missing from the history, and a failed-migration record — without re-applying the missing migration.

**POST-08 entry gate (2026-09-28):** AG-01 is resolved (D-08); the operational `jcihrms` database is at Flyway V145 with no failed rows (read-only check, see header). **Still to be confirmed at release:** Flyway checksum validation and Hibernate schema validation against the operational database at application start. No migration was applied and no application was started against the operational database in this pass.

**Gate impact of the Employee personal-details change (V146, 2026-09-28):** the working tree now also contains migration `V146__employee_personal_disability_qualification_pastservice_options.sql` (see `docs/pims/EMPLOYEE_PERSONAL_DETAILS_V146.md`), and the mapped entities need its columns (`disability_type_master.superseded_by_code`, `employee_social_profiles.disability_percentage_band` / `udid`). Consequences for the gate: (1) V146 is **not** applied to the operational `jcihrms` and needs explicit release approval; (2) until it is, Hibernate `validate` of *this tree* against `jcihrms` (still at V145) fails by design — `schema-validation` is pinned to 145 and must be raised to 146 in the same release; (3) POST-08 therefore stays blocked, unchanged from the earlier decision.

*Original assessment (before D-07/D-08):* P7 was considered stable enough to resume POST-08 with AG-01 open; that item is now closed.

All BLOCKER runtime defects (D-01, D-02, D-03) that caused HTTP 400 or HTTP 403 on every action are fixed. The two high-priority issues (D-04 React key warning, D-05 broken tests) are fixed. No regression was introduced in any of the 77 backend or 28 frontend tests.
