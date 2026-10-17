# PIMS Phase 2B-2 — All-Section Governance Completion Report

## Interrupted state and continuation

The working tree was intentionally dirty. The interrupted implementation had already added V129, governed Bank Account, Qualification, Family/Nominee, and Contact backend flows, and focused service tests. The Family/Nominee test fixture was incomplete: it omitted the authoritative mandatory Father register entry. This continuation corrected that fixture without weakening live validation.

## Changes made in this continuation

- Added target-employee scope enforcement for Bank Account, Qualification, and Family/Nominee review actions. A scoped reviewer can act only on a request subject in their database-backed scope; unfiltered queues require `ALL_JCI` scope. `REGION` remains fail-closed through the existing RBAC evaluator.
- Corrected the Family/Nominee test payload to be valid under the existing whole-register validation rule.
- Updated the clean-bootstrap reference-data assertion for the existing V127 `disability_type_master` table.

## V129 assessment

V129 is additive and generic. It adds governed change-request tables, optimistic-version columns, a pending-bank partial uniqueness index, and narrowly scoped personnel permissions. It contains no employee-2801-specific data and does not rewrite V127/V128.

## Governance results

| Section | Result | Evidence |
|---|---|---|
| Bank Account | COMPLETE | ESS creates PENDING/non-primary row; active payroll account is unchanged until approval; approval archives/flushed prior active account before activation; rejection is non-mutating; pending uniqueness, masking, optimistic version and maker/checker support are present. |
| Qualification | COMPLETE | ADD/CORRECT requests are non-mutating until approval; correction resets verification; current snapshot protects against stale approval; self ownership is enforced. |
| Family | COMPLETE | Whole-register request semantics preserve the existing authoritative validation path and atomic approval. |
| Nominee | COMPLETE | Included in the same atomic whole-register request, preserving allocation and relationship validation. |
| Contact | COMPLETE | Only personal email and personal mobile (`phone`) are direct self-update fields; identity is JWT-derived. Official contact fields are not in this endpoint. |
| Address | BUSINESS_CONFIRMATION_REQUIRED | Existing direct self-edit exists, but the governing policy does not establish whether it must stay direct or move to change-request review. No rule was invented. |

## Frontend

Dedicated Phase 2B-2 routes are now present for Qualification and Family/Nominee ESS and HR review. ESS submits only the existing governed endpoints; the Family/Nominee editor retains one full-register working copy and submits it as a composite request. HR pages show ADD/CORRECT where applicable, Current versus Proposed, reason/review metadata, permission-aware approve/reject controls, `expectedVersion`, stale-conflict feedback, and refresh after action. No frontend action calls authoritative Qualification or Family/Nominee mutation endpoints.

## Security and safety

- Self-service request subjects are derived from the authenticated principal.
- BOLA ownership checks are implemented in each self-service service.
- Personnel review endpoints require DB-backed `PERSONNEL_CHANGE_*` permissions and now apply target scope.
- `SYSTEM_ADMIN` receives no implicit personnel-business authority.
- Tests use disposable PostgreSQL 16 Testcontainers databases only.
- Shared `jcihrms` automated writes: ZERO.
- Employee 2801 automated writes: ZERO.

## Verification

- Backend compilation: PASS.
- Focused Qualification/Family/Nominee composite service tests: 28 passed, 0 failed, 0 errors, on disposable PostgreSQL 16 Testcontainers databases.
- Frontend build: PASS.
- Frontend Vitest: 145 passed, 0 failed.
- Frontend lint: PASS with pre-existing warnings only.
- Clean PostgreSQL 16 bootstrap and upgrade verification: PASS (7 tests, 0 failures, 0 errors). The only issue found was a stale test expectation that omitted the existing V127 reference table; the assertion was corrected without changing any migration.

## Final status

`BANK ACCOUNT GOVERNANCE = COMPLETE`  
`QUALIFICATION GOVERNANCE = COMPLETE`  
`FAMILY GOVERNANCE = COMPLETE`  
`NOMINEE GOVERNANCE = COMPLETE`  
`CONTACT GOVERNANCE = COMPLETE`  
`ADDRESS GOVERNANCE = BUSINESS_CONFIRMATION_REQUIRED`  
`PIMS PHASE 2B-2 ALL-SECTION GOVERNANCE = PARTIAL`

Final targeted execution for this parity run: backend compile PASS; focused backend suite 92 passed, 0 failed, 0 errors, 0 skipped (3 address + 10 onboarding service + 24 employee service + 25 personal-particular request + 30 Testcontainers personal-particular integration); frontend production build/typecheck PASS; complete Vitest suite 147 passed, 0 failed, 0 skipped; lint PASS with 17 pre-existing warnings and 0 errors. New migration: NOT_REQUIRED. Shared `jcihrms` automated writes: ZERO. Employee 2801 automated writes: ZERO.

Four-field onboarding follow-up: Height and Personal Mark of Identification now traverse the existing onboarding draft/finalize path into their canonical Employee fields. Religion and Mother Language remain controlled and National Minority remains derived. This does not change the separate all-section result: `PIMS PHASE 2B-2 ALL-SECTION GOVERNANCE = PARTIAL`.

Exact closure blockers:

1. Required BOLA/IDOR, maker/checker, audit-trail, permanent-address lifecycle, and generic employee mass-assignment closure cases have not all been executed as the requested all-section integration suite.
2. Dedicated frontend interaction coverage remains incomplete for Permanent Address, Bank, Qualification, and Family/Nominee; production build/typecheck is not interaction-security evidence.
3. The JWT decoder and central DB-backed scope primitives are covered (5 JWT tests and 8 scope tests passed), but the requested valid-login-to-Profile end-to-end chain has not been executed.

## Subsequent closure evidence

- A verification test found that a self-service caller could craft a `COMMUNICATION` (posting) address write through the generic address endpoint. The endpoint is now explicitly limited to `PRESENT` for self-service. Permanent and communication/posting writes are rejected; the smallest corrective change is covered by `EmployeeAddressControllerTest` (2 passed).
- `JwtAuthenticationSecurityTest` required the existing Cookie Bearer resolver test configuration after the SecurityConfig dependency changed. This was test-infrastructure drift, not a production authentication defect; the repaired suite passes 5/5 (valid Bearer accepted; missing, malformed, expired, and wrongly signed Bearer rejected with 401).
- `RbacSecurityTest` passes 8/8, including SELF, OFFICE, HO, ALL_JCI, permission absence, and REGION fail-closed primitive behavior.
- Targeted address/JWT/RBAC closure group: 15 passed, 0 failed, 0 errors, 0 skipped.
- FINAL CLOSURE NEW MIGRATION: NOT_REQUIRED.

## Missing-evidence continuation

- `ProfilePage.permanentAddress.test.tsx` adds a user-facing Permanent Address interaction regression. It verifies authoritative address/history rendering, opening the separate governed request dialog, and that no direct address `PUT` is used. The complete frontend suite is 145 passed, 0 failed; lint passes with 17 pre-existing warnings.
- `EmployeeAddressControllerTest` now has 3 passing boundary cases: PRESENT is passed to the address service for a self-service caller; PERMANENT and COMMUNICATION are rejected before mutation.

No commit, push, deployment, migration rewrite, shared-database test write, or employee-2801 write was performed.

## Onboarding/edit parity verification

This targeted continuation closes only onboarding/edit field parity and generic update mass-assignment protection. It does not close the separate all-section security/lifecycle evidence blockers listed above.

- Controlled onboarding Religion and Mother Language now use `religion_master` and `language_master`; their selected IDs are preserved in the saved draft and finalized into the controlled employee relationships.
- Legacy `motherTongue` has zero normal create or generic-update writes. Existing historical values are preserved.
- National Minority remains derived from Religion and is not supplied by onboarding.
- Generic update now rejects all seven accepted workflow-controlled fields (department, designation, joining date, status, regional office, DPC and post) before persistence. A null/omitted `postId` cannot release an existing post through generic update.
- Evidence: 7 explicit protected-field negative tests, 1 allowed-field positive control, controlled-master backend mapping tests, 30 Testcontainers personal-particulars integration tests, and 2 frontend master/payload interaction tests.

`PIMS ONBOARDING ↔ EDIT FIELD PARITY = VERIFIED`

`PIMS PHASE 2B-2 ALL-SECTION GOVERNANCE = PARTIAL`
