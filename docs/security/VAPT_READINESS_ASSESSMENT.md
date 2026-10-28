# JCI HRMS — VAPT Readiness Assessment

**Assessment type:** Independent static source/configuration readiness review. **This is NOT a completed VAPT.** No dynamic testing, exploitation, network scanning, or testing against a running/deployed system was performed. No real employee data was accessed. No secret values are reproduced anywhere below — only file paths, variable names, and risk descriptions. A formal VAPT by a CERT-In empanelled auditor, plus STQC audit, is still required before any production launch, and MeitY/GI-Cloud empanelment plus IT Security Committee sign-off is still required before this system goes beyond the `dev` environment, per this repository's own `CLAUDE.md`.

**Date:** 2026-10-25
**Repository state:** branch `main`, HEAD commit `9ac5e12`, working tree clean.
**Scope:** `backend/` (Spring Boot 3.3.2 / Java 21, 215 controllers, 271 Flyway migrations), `frontend/` (React 19 / Vite), `infra/` (Terraform), `.github/workflows/`, Docker (`backend/Dockerfile`, `docker/compreface`, `docker/minivision`), and the existing `VAPT_READINESS_REPORT.md`, `VAPT_REMEDIATION_SUMMARY.md`, and `docs/security/*` documents, which were explicitly re-verified against current code rather than trusted as evidence.
**Method:** Six parallel static-review passes (authentication/session/JWT/RBAC mechanics; object-level authorization and data isolation across medical/CEA/CPF/payroll/TDS/biometric modules; injection/XSS/CSRF/CORS/headers/rate-limiting; file handling/secrets/audit-logging/error-handling; Docker/CI-CD/Terraform; and validation of the two existing VAPT documents plus dependency/test baselines), each followed by direct spot-verification of the highest-severity claims by re-reading the cited code myself. Frameworks used: **OWASP ASVS 4.0.3** and **OWASP API Security Top 10 2023**.
**Prior work incorporated:** `VAPT_READINESS_REPORT.md`, `VAPT_REMEDIATION_SUMMARY.md`, `docs/security/VAPT_READINESS_REGISTER.md`, and the RBAC-specific audit documents in `docs/security/`. Their claims are treated as unverified assertions throughout this document and are explicitly marked **verified-accurate**, **stale/inaccurate**, or **unverifiable from code** wherever checked (Section 5).

---

## 1. Overall readiness verdict

**NOT READY for a formal CERT-In VAPT engagement or any production/staging launch. Appropriate to continue as a `dev`-only system while the items in Section 2 are closed and the scope gap in Finding VRA-H2 is resolved.**

This codebase shows genuinely mature security engineering in most of the areas it has already been through remediation for: JWT revocation on logout, DB-backed account lockout plus IP-keyed rate limiting on authentication endpoints, `SameSite=Strict`+`HttpOnly` cookies, a CORS configuration that fails application startup rather than silently accepting a dangerous wildcard+credentials combination, a deliberately-reasoned CSRF posture, a strong Content-Security-Policy/Permissions-Policy header set, parameterized queries everywhere (no SQL injection found across ~2,600 backend files), well-guarded file uploads (allowlist + magic-byte content verification + path-traversal backstop + encryption at rest), and a scoped RBAC engine (`RbacSecurity`) that is correctly used as the dominant authorization pattern across CPF, JCIECCS, CEA, and the newer medical-claims modules.

However, readiness is blocked by:

1. **A scope-currency problem in the existing VAPT documentation itself** (VRA-H2): the two existing VAPT documents claim to have audited commit `283a305`, but both documents are themselves last-committed at the *current* HEAD (`9ac5e12`) — the same commit that introduced an entirely new Medical Claims/CEA bill-processing module (`MedicalClaimPortalController`, `MedicalClaimBillLineController`, `MedicalClaimFinanceController`, `MedicalClaimAuthorityGateController`, migrations V255–V265) that neither document mentions anywhere. A sizeable, financially- and medically-sensitive attack surface has never been through any VAPT-style review.
2. **A systemic, confirmed access-isolation gap** (VRA-H1): a cluster of endpoints — payroll regional-summary reports, the employee directory, and the unmasked-PII grant that governs who sees a real PAN/bank account number — are gated by flat, organization-wide role membership (`hasRole`, `hasHrDirectoryRole`, `EMPLOYEE_RECORD_EDIT_ROLES`) with **no regional-office scoping check anywhere in the call path**. This is not a new discovery — the project's own `docs/security/JCI_HRMS_ROLE_ACCESS_MATRIX.md` already rates this HIGH and open — but it was independently re-confirmed in this review and directly affects the access-isolation-across-regional-offices requirement the assessment was specifically asked to evaluate.
3. **Unresolved items carried over from the existing report, re-confirmed still open**: three PostgreSQL dump files (~7.4MB) committed to git with unverified content (VRA-H3), and partial-but-incomplete remediation of Aadhaar/PAN/bank-account field protection (VRA-H4 — Aadhaar is now fully resolved via irreversible masking, but PAN and bank account number are still stored in plaintext with no column-level encryption).
4. **Legacy Medical IDOR remediation:** VRA-C1 has been fixed in the current working tree and the controller remains disabled; see its remediation update and the Medical/CEA authorization review. Other readiness blockers remain.

None of this contradicts the project's own stated posture that it is early-stage, `dev`-only infrastructure, and the two deliberately-flat items called out in `CLAUDE.md` (HTTP-only ALB listener pending an ACM cert; single NAT gateway on non-`prod`) are correctly treated here as intentional, documented non-findings, not defects.

---

## 2. Verified findings, ranked by severity

Severity reflects impact if the described condition is exploited; **Prerequisites** and **Reachability** describe how likely that is today. All file:line references were independently re-read by the assessor, not taken solely on a sub-reviewer's word.

### VRA-C1 — Critical (dormant) — Authorization remediated in the working tree; legacy controller remains disabled

**Remediation update (2026-10-25):** The dormant IDOR has been fixed with authenticated ownership checks, permission-specific office scoping, scoped SQL listing, dependent ownership validation, server-attributed HTTP decisions, and service method-security guards. Legacy mutations cannot operate on modern submitted claims. The active Medical/CEA reviewer routes, histories, documents, queues, register/dashboard totals, and Medical/CEA payment handoffs were also reviewed and hardened. The feature flag remains false outside isolated tests. See [Medical/CEA authorization review](MEDICAL_CEA_AUTHORIZATION_REVIEW.md) for the coverage matrix, behavior changes and remaining release limitations. Verification: the final targeted run passed 145 tests with 0 failures/errors, including all 25 HTTP authorization tests, against disposable PostgreSQL with the real migrations; the broader earlier Medical/CEA run passed 175 tests. These overlapping counts are not additive. This update does not authorize enabling the controller or deploying the application.

The original finding and reproduction below are retained as historical evidence; statements that the code is "unfixed" describe the pre-remediation snapshot.

- **File:Line:** `backend/src/main/java/in/gov/jci/hrms/controller/MedicalClaimController.java:30-34` (class-level `@ConditionalOnProperty(name="hrms.features.medical-claims.enabled", havingValue="true")`, no `matchIfMissing`); `backend/src/main/java/in/gov/jci/hrms/service/MedicalClaimService.java` (`getById()`/`list()` have no owner scoping; `create()` trusts a body-supplied `employeeId`).
- **Route:** `/api/reimbursements/medical/{id}` and the unscoped list endpoint — **only reachable if `HRMS_FEATURE_MEDICAL_CLAIMS_ENABLED=true`**, which defaults `false` in `application.yml:92` and was confirmed not set in any committed config/CI file.
- **Confirmed/Suspected:** Confirmed (the underlying code defect is real and unfixed); the compensating control (feature flag defaulting off) is also confirmed, so current exploitability is **none** absent an operational error.
- **Prerequisites:** none if the flag is ever set `true`; a valid low-privileged `EMPLOYEE` session is sufficient once it is.
- **Impact:** any authenticated employee could read or create medical reimbursement claims (health + financial PII) for any other employee.
- **Safe reproduction (requires the flag set true in an isolated throwaway instance with synthetic test data only):** authenticate as a low-privilege test employee; call `GET /api/reimbursements/medical/{id}` for an id belonging to a different test employee; confirm it returns data rather than 403/404.
- **Recommendation:** either delete `MedicalClaimController`/`MedicalClaimService` outright if the newer, properly-scoped `MedicalClaimPortalController`/`MedicalClaimDocumentController` module (added in commit `9ac5e12`, see VRA-H2) is a full functional replacement, or fix the ownership scoping to match the pattern used in `CeaClaimController.myClaim()`/`CpfTrustPassbookService` before ever enabling the flag. Do not treat "flag defaults off" as a permanent substitute for fixing the code.
- **Acceptance check:** grep every `application-*.yml`, CI/CD workflow, and deployment script for `HRMS_FEATURE_MEDICAL_CLAIMS_ENABLED` and confirm it is never set `true` anywhere until the controller is deleted or fixed; add a CI assertion that fails the build if it ever is, absent a corresponding fix.

### VRA-H1 — High — RESOLVED (2026-10-25) for the three endpoint families named below; two residual gaps remain open

**Remediation implemented:** the office-access scope model (`ScopeType.OFFICE/REGION/HO/ALL_JCI`) is now resolved live from the caller's (and, for direct lookups, the target's) current place of posting via a new shared `OfficeHierarchyResolver`, instead of the flat role-membership checks described below. Schema: `V270__office_scope_hierarchy_and_permissions.sql` adds `OfficeType.SUBORDINATE_OFFICE` and `ro_master.parent_ro_id`, so REGION now resolves to "the RO + every subordinate office sharing that RO," and ALL_JCI genuinely spans HO/RO/subordinate offices; HO now also validates the *caller's* own posting (previously it only checked the target's, which was this finding's exact gap). Three new permission codes (`EMPLOYEE_DIRECTORY_VIEW`, `EMPLOYEE_RECORD_EDIT`, `EMPLOYEE_PII_UNMASK_VIEW`) replace the flat `hasHrDirectoryRole`/`EMPLOYEE_RECORD_EDIT_ROLES` checks; `EMPLOYEE_PII_UNMASK_VIEW` is a dedicated sensitive-data permission, so office authorization alone no longer unmasks PAN/bank-account data. `UserRoleAssignmentService.assign()` and a DB trigger (`trg_ura_office_scope_fitness_guard`) both reject an HO/REGION grant whose assignee's own posting doesn't fit, and reject any non-null `scope_value` (OFFICE/REGION/HO are live, not frozen at grant time).

**Resolved, with automated regression evidence:**
- `PayrollRegionalSummaryReportController`/`PayrollRegionalSummaryReportService` (`view`/`pdf`/`data`): scope resolved and filtered before pagination/aggregation; an explicit out-of-scope `regionalOfficeId` is denied (403), not silently narrowed. Evidence: `PayrollRegionalSummaryReportServiceTest` (`tabular_noScopedAccess_throwsAccessDenied`, `tabular_explicitRegionalOfficeOutsideScope_throwsAccessDenied`, `tabular_officeScoped_onlyIncludesTheAuthorisedOfficesRow_notTheOtherOffice`, `tabular_allJci_includesBothOffices`).
- `EmployeeController` (`GET /`, `/{id}`, `/{id}/360`, `/{id}/superannuation/calculation-preview`) and the 7 sub-record controllers sharing the same central `RbacSecurity` methods (`EmployeeBankAccountController`, `EmployeeVehicleAllotmentController`, `EmployeeSocialProfileController`, `EmployeeQuarterAllotmentController`, `EmployeeQualificationController`, `EmployeePastServiceRecordController`, `EmployeeFamilyNomineeCompositeController`, `EmployeeAddressController`): directory list filtered at the query level (`EmployeeSpecification.officeScope`); an explicit out-of-scope `roId` yields an empty page (200), a deliberate difference from the Payroll report's 403, documented to avoid an existence-leak inconsistency. Evidence: `EmployeeDirectoryOfficeScopeSecurityIT` (12 tests: ALL_JCI/OFFICE/REGION/HO positive+negative, forged `roId`, cross-office direct-lookup BOLA, self-access).
- `RbacSecurity.mayViewUnmaskedEmployeePii` (feeding `EmployeeResponse`/`EmployeeBankAccountResponse`): now requires `EMPLOYEE_PII_UNMASK_VIEW` in a covering scope, not mere office authorization. Evidence: `EmployeeDirectoryOfficeScopeSecurityIT` (`officeScopedDirectoryAccess_withoutThePiiPermission_stillMasksPan`, `allJciPiiGrant_seesUnmaskedPan`, `self_alwaysSeesOwnUnmaskedPan`).
- Core scope-resolution logic (ALL_JCI/OFFICE/REGION/HO across HO + 2 regions + subordinate offices + a WAREHOUSE edge case, DPC-only-posting fallback, fail-closed on unresolvable posting, and liveness across a simulated transfer): `RbacSecurityTest` (31 tests, full rewrite).

**Explicitly NOT resolved by this change (inventoried, not silently dropped):**
1. Nine export-adjacent controllers were not investigated or touched: `PayrollBatchController`, `PayrollSalarySlipDispatchController`, `SalaryRegisterController`, `AlmsReportController`, `PostMasterController`, `PimsReportController`, `LtcRegisterController`, `PostEstablishmentController`, `LateCondonationController`.
2. `PostManagementLookupController`/`RbacSecurity.hasPostManagementPermission` deliberately keep their existing, pre-V270 HO-scope semantics (HO as "organisation-wide, post data has no per-office partitioning," not "HO office only") — left unchanged by design (see that method's updated javadoc). Note: this means an `HO`-scoped `HR_ADMIN_PERS`/`HR_ADMIN`/`AUDITOR`/`DIRECTOR`/`CMD` grant whose holder is not personally HO-posted now fails the new HO-fitness guard at grant/check time for every *other* HO-scoped permission, even though `hasPostManagementPermission` itself is unaffected — a pre-deployment audit (below) is required to find any such existing grant before this ships.
3. **A separate, pre-existing defect found while testing this change, NOT caused by it**: `LeavePolicyGovernanceSecurityIT`, `LeaveReconciliationAdminSecurityIT`, and `ServiceBookGateCSecurityIT` (all last touched at commit `283a305`) grant `HR_ADMIN_PERS` at `OFFICE`/`REGION`/`SELF` scope in their test fixtures — a combination the *pre-existing* V141 trigger (`ura_post_management_scope_guard`) has always rejected, since `HR_ADMIN_PERS` is in `POST_MANAGEMENT_ROLES` (HO/ALL_JCI only). These three fixtures cannot complete `setUp()` against a real Postgres instance at all (confirmed via Testcontainers in this session — the first time these specific ITs appear to have been run against a real database, since the prior VAPT assessment pass had no Docker access). This is unrelated to office-access scope enforcement and was not fixed here; it needs its own remediation (likely: swap the OFFICE/REGION/SELF-scoped test identities to a role outside `POST_MANAGEMENT_ROLES` that still holds the permission under test).

**Mandatory pre-deployment data audit** (run against the real `jcihrms` database before this ships — cannot be verified from source alone):
```sql
-- Existing OFFICE grants pinned to a different office than the assignee's live posting (now irrelevant/stale columns)
SELECT ura.id, ura.role_code, ura.scope_value AS pinned_office_id, e.ro_id AS actual_posting_office_id
FROM user_role_assignments ura
JOIN application_users au ON au.id = ura.user_id
JOIN employees e ON e.id = au.employee_id
WHERE ura.revoked_at IS NULL AND ura.scope_type = 'OFFICE'
  AND (e.ro_id IS NULL OR e.ro_id <> ura.scope_value);

-- Existing HO/REGION grants whose assignee's live posting won't satisfy the new fitness guard
SELECT ura.id, ura.role_code, ura.scope_type, e.ro_id, ro.office_type
FROM user_role_assignments ura
JOIN application_users au ON au.id = ura.user_id
JOIN employees e ON e.id = au.employee_id
LEFT JOIN ro_master ro ON ro.id = e.ro_id
WHERE ura.revoked_at IS NULL AND ura.scope_type IN ('HO','REGION');
-- flag: scope_type='HO' AND office_type IS DISTINCT FROM 'HEAD_OFFICE'
-- flag: scope_type='REGION' AND (office_type='HEAD_OFFICE' OR office_type IS NULL)
```
Every flagged row changes that user's effective access the moment this migration ships, with no visible edit to their `user_role_assignments` row — each needs individual review before deploy.

---

### VRA-H1-ORIGINAL — High — Confirmed lack of regional-office scoping on flat-role-gated endpoints exposing payroll and unmasked PII org-wide (superseded by the remediation above; kept verbatim for audit trail)

- **File:Line:**
  - `backend/src/main/java/in/gov/jci/hrms/controller/PayrollRegionalSummaryReportController.java:41-65` — `@PreAuthorize(VIEW)` where `VIEW = "hasAnyRole('HR_ADMIN','HR_ADMIN_BILL','HR_MAKER_BILL','FINANCE_ADMIN','FIN_ADMIN_DISB') or @rbac.hasPermission(authentication,'PAYROLL_VIEW')"`; `regionalOfficeId` is an optional `@RequestParam` (lines 45, 55, 63) and `PayrollRegionalSummaryReportService.java:113` treats a null value as "all regional offices."
  - `backend/src/main/java/in/gov/jci/hrms/controller/EmployeeController.java:112` (`GET /{id}`), `:125-126` (`GET /` — directory list), `:150` (`GET /{id}/360`), `:177` (`GET /{id}/superannuation/calculation-preview`) — all gated by `@rbac.hasHrDirectoryRole(authentication) or @employeeSecurity.isSelf(...)`, where `hasHrDirectoryRole` is a flat role-membership check with no office comparison.
  - `backend/src/main/java/in/gov/jci/hrms/security/RbacSecurity.java:113-121` — `mayViewUnmaskedEmployeePii()`: any caller holding a role in `EMPLOYEE_RECORD_EDIT_ROLES` (flat membership, independently verified) is granted unmasked PAN and bank-account-number visibility for **every** employee, with no office check, feeding `EmployeeResponse`'s masking decision (`EmployeeResponse.java:183` javadoc, "RVAPT-H2/SEC-027") and `EmployeeBankAccountResponse.withBankAccountNumber()`.
- **Route:** `GET /api/v1/payroll/reports/regional-summary`, `/pdf`, `/data`; `GET /api/employees/{id}`, `/api/employees`, `/api/employees/{id}/360`, `/api/employees/{id}/superannuation/calculation-preview`.
- **Confirmed/Suspected:** Confirmed that no server-side office/region check exists anywhere in these call paths. Whether this is a true defect or an intentional centralized-role design is **suspected/needs business confirmation** — but the project's own `docs/security/JCI_HRMS_ROLE_ACCESS_MATRIX.md` (lines 86, 171, 200) already rates this pattern HIGH and open, i.e. the project itself does not consider it settled.
- **Prerequisites:** a valid session holding `HR_ADMIN`, `HR_ADMIN_BILL`, `HR_MAKER_BILL`, `FINANCE_ADMIN`, `FIN_ADMIN_DISB`, or any role in `EMPLOYEE_RECORD_EDIT_ROLES` — these are seeded as global, unscoped legacy roles with no office tie.
- **Impact:** any holder of these roles — which include billing/finance roles that could plausibly be assigned per-office — can retrieve or PDF-export the full payroll/salary summary for every regional office (or any single one, by varying a query parameter), list every employee org-wide, and view unmasked PAN/bank-account numbers for employees outside their own office.
- **Safe reproduction (local, synthetic data only):** create two test employees in two different `RegionalOffice` rows; create two test HR accounts, each scoped (via `UserRoleAssignment`) to only their own office; log in as account A and call `GET /api/v1/payroll/reports/regional-summary/data?year=2026&month=1&regionalOfficeId=<officeB>` (or omit the parameter) — if office B's (or all offices') data is returned, isolation fails. Repeat against `EmployeeController`'s `/{id}` with an id from the other office.
- **Recommendation:** for roles intended to be office-scoped, route these endpoints through `RbacSecurity.hasPermissionInScope`/`resolveScopedAccess` — the mechanism already correctly used by `MedicalClaimPortalController` and `ServiceBookController` — instead of flat `hasRole`/`hasHrDirectoryRole`/`EMPLOYEE_RECORD_EDIT_ROLES` membership checks. For any role confirmed as intentionally global/centralized (e.g., a single org-wide payroll administrator function), document that explicitly rather than leaving it ambiguous in the access matrix.
- **Acceptance check:** the reproduction above returns 403/empty for cross-office access once resolved, for every endpoint listed, with an automated regression test covering at least the payroll-regional-summary and employee-directory paths.

### VRA-H2 — High — Existing VAPT documents' stated audit scope does not match the commit they are checked into; a large, never-audited module shipped alongside them
**Working-tree update (2026-10-25):** A source and local runtime authorization review of Medical/CEA has now been completed and documented in [MEDICAL_CEA_AUTHORIZATION_REVIEW.md](MEDICAL_CEA_AUTHORIZATION_REVIEW.md). This addresses the authorization coverage gap locally; independent VAPT coverage, the historical reports' scope mismatch and the other readiness findings remain unresolved. The original audit-snapshot evidence below is retained for traceability.

- **Evidence:** `git log --oneline -1 -- VAPT_READINESS_REPORT.md` and the same for `VAPT_REMEDIATION_SUMMARY.md` both resolve to `9ac5e12` (current HEAD) — not `283a305`, the commit the report's own header claims as "repository state at audit time." `git log --oneline --diff-filter=A -- backend/src/main/java/in/gov/jci/hrms/controller/MedicalClaimPortalController.java` also resolves to `9ac5e12`: the entire new medical-claims-portal/bill-line/finance/authority-gate/document/dashboard controller set (plus Flyway migrations V255–V265 covering bill lines, the admissibility engine, finance sanction, and the authority gate) was added in the exact same commit the VAPT documents are themselves committed at — and is mentioned nowhere in either document.
- **Confirmed/Suspected:** Confirmed as a documentation/process gap. The new module itself is **not** separately confirmed vulnerable — a sampling pass found it consistently uses the correct `@rbac.hasPermissionInScopeByEmployeeCode(authentication, PERMISSION, #employeeCode)` scoped-RBAC pattern (unlike the old, dormant `MedicalClaimController`) — but it has never been through any dedicated IDOR/BOLA review, and its `OFFICE`/`HO` scope-branch behavior under a spoofed `employeeCode` path variable was not independently re-verified end-to-end in this pass either.
- **Impact:** any readiness sign-off based on the existing two documents would be certifying a snapshot that excludes a materially large, sensitive (medical + financial) feature surface that shipped afterward — a false sense of coverage.
- **Recommendation:** do not cite `VAPT_READINESS_REPORT.md`/`VAPT_REMEDIATION_SUMMARY.md` as covering the medical-claims-portal module. Commission a dedicated review of `MedicalClaimPortalController`, `MedicalClaimBillLineController`, `MedicalClaimBillSectionController`, `MedicalClaimFinanceController`, `MedicalClaimAuthorityGateController`, and `MedicalClaimDocumentController` specifically, with the same BOLA rigor used elsewhere, before treating this repository's VAPT documentation as current.
- **Acceptance check:** a VAPT document exists (this one, or a follow-up) whose stated scope/commit matches its own git-log provenance, and which explicitly lists the medical-claims-portal module as reviewed.

### VRA-H3 — High (unresolved, carried over) — Three PostgreSQL database dumps committed to git, content still unverified

- **File:** `backups/jcihrms_pre_v144_20260928.dump` (2.8MB), `backups/jcihrms_pre_v147_20260930.dump` (2.8MB), `jcihrms_clean_baseline_2026-09-20.backup` (1.8MB, repo root) — re-confirmed tracked via `git ls-files` in this session.
- **Confirmed/Suspected:** Confirmed present in git (and therefore in git history, effectively undeletable without a history rewrite). **Content (schema-only vs. real data rows) remains unverified** — `pg_restore` was unavailable in this session as well as the original audit's, so this has now gone unresolved across at least two review passes.
- **Impact:** if these contain data rows rather than schema only, this is employee PII (potentially including the pre-masking Aadhaar reference format, PAN, bank account numbers per the schema) sitting in git, reachable by anyone who clones or forks the repository.
- **Recommendation:** unchanged from the original report — in an isolated, disposable sandbox with network access to install `pg_restore`/PostgreSQL client tools, run `pg_restore -l` on each file to list table-of-contents without loading data. If any `TABLE DATA` entries are present, treat as a data-exposure event per JCI's process, purge from git history (`git filter-repo` or BFG across all three files plus any other `.dump`/`.backup` matches), rotate any credential-shaped value found inside, and move backups to an access-controlled, encrypted store (e.g., S3+SSE-KMS) outside the repository going forward. Add `*.dump`, `*.backup`, `backups/` to `.gitignore` regardless of outcome (this review found `infra/*.tfstate*`/`*.tfvars*` are already gitignored — the same pattern should extend here).
- **Acceptance check:** `pg_restore -l` output recorded for all three files; if real data, a documented purge-and-rotation completed; `git ls-files | grep -iE "\.dump$|\.backup$"` returns nothing going forward.

### VRA-H4 — High (partially resolved since the original report) — PAN and bank-account-number fields remain stored with no column-level encryption; Aadhaar is now fully resolved by irreversible masking

- **File:Line:**
  - Aadhaar — **resolved**: `backend/src/main/java/in/gov/jci/hrms/dto/EmployeeRequest.java:49-50` (comment: "Raw 12-digit Aadhaar as captured from the user — EmployeeService masks it to 'XXXX-XXXX-1234' before persisting"); `backend/src/main/java/in/gov/jci/hrms/service/EmployeeService.java:325-331,338` confirms `maskAadhaar()` is actually called in `applyOptionalFields()` before the entity is ever saved — the full 12-digit value is **never persisted at all**, only the last 4 digits. This is a stronger control than encryption (nothing to decrypt or leak) and fully resolves the original report's RVAPT-H2 concern for this specific field.
  - PAN — **still open**: `backend/src/main/java/in/gov/jci/hrms/entity/Employee.java:115-116` (`@Column(name = "pan_number", nullable = false, length = 10)`, plain `String`, no `@Convert`/encryption). Response-layer masking was added (`EmployeeResponse.java:183` javadoc, "RVAPT-H2/SEC-027", via `RbacSecurity.mayViewUnmaskedEmployeePii`) for viewers who are neither the employee nor a holder of `EMPLOYEE_RECORD_EDIT_ROLES` — but the column itself remains plaintext, and (per VRA-H1) that role check is flat/org-wide, not office-scoped.
  - Bank account number — **still open**: `backend/src/main/java/in/gov/jci/hrms/entity/EmployeeBankAccount.java:66` (`@Column(name = "bank_account_number", nullable = false, length = 35)`, plain `String`). Same response-layer masking pattern added via `EmployeeBankAccountResponse.withBankAccountNumber()` and `util/BankAccountMasking.java`, with the same flat-role caveat.
- **Confirmed/Suspected:** Confirmed for all three sub-findings (one resolved, two still open at the storage layer).
- **Impact:** a direct database-level compromise, an overly broad `SELECT` grant, or the already-open dump-in-git issue (VRA-H3) exposes PAN and bank-account numbers in clear text — the application-layer masking added since the original report only narrows *API-level* exposure for ordinary callers, not a DB-layer compromise. `CLAUDE.md` explicitly names Aadhaar-linked data as the trigger for the STQC/CERT-In sign-off gate; this finding is the concrete remaining gap that gate would need to evaluate for the two fields still unencrypted.
- **Recommendation:** apply column-level encryption to `pan_number` and `bank_account_number` (the existing `DocumentVaultCrypto` AES-256-GCM pattern, with its fail-closed KEK check in staging/prod, is a reusable template), or adopt the same irreversible-masking strategy used for Aadhaar if the full value is genuinely never needed after initial verification — note bank account number is a case where the full value is legitimately needed again for disbursal, so masking-at-rest is not viable the way it was for Aadhaar; encryption-at-rest with a controlled decrypt path is the appropriate control. Resolve the flat-role masking bypass described in VRA-H1 in the same pass.
- **Acceptance check:** `SELECT pan_number, bank_account_number FROM ...` against the raw table (as a DBA, not through the app) returns ciphertext, not plaintext, for both columns; `mayViewUnmaskedEmployeePii` is office-scoped.

### VRA-M1 — Medium — PII access-audit logging covers only 2 of the sensitive modules it should

- **File:** `backend/src/main/java/in/gov/jci/hrms/security/PiiAccessAuditLogger.java` — `logUnmaskedAccess()` is called only from `EmployeeController.java` and `EmployeeBankAccountController.java` (re-confirmed via repo-wide grep in this session: those are the only two call sites outside the logger's own definition).
- **Confirmed/Suspected:** Confirmed absent from medical claims, CEA claims, CPF/ECCS loans, payroll, TDS, and biometric modules.
- **Impact:** "who viewed this person's unmasked sensitive detail" is answerable only for employee-record and bank-account views; for every other sensitive category the user asked this assessment to pay particular attention to, there is no equivalent structured, queryable audit trail, despite the logging mechanism itself (CloudWatch-queryable, per its own design) already existing and working correctly where it's wired up.
- **Recommendation:** extend the same call pattern (or generalize it into an AOP aspect keyed on an annotation, consistent with the existing `audit/Auditable.java` marker already used for CRUD before/after audit elsewhere) to cover medical-claim detail reads, CPF/loan detail reads, payroll/TDS detail reads, and biometric enrollment/match reads.
- **Acceptance check:** a `logUnmaskedAccess`-equivalent call exists on at least one representative sensitive-field read path in each of those modules, verified by grep and by a test asserting the audit log entry is produced.

### VRA-M2 — Medium — Frontend dependency vulnerabilities have drifted since the existing register's "0 vulnerabilities" snapshot; no CI-time SCA gate for either stack

- **Evidence:** `npm --prefix frontend audit --omit=dev` run in this session returns **9 vulnerabilities (6 high, 2 moderate, 1 low)** — `vite` 8.2.0–8.2.2 (cross-origin script execution / dev-server file-serving issues), `source-map-js` (DoS), `serialize-javascript`, and `uuid`, reached transitively via the direct dependency `exceljs@^4.4.0`. `backend/pom.xml` was confirmed to have no OWASP Dependency-Check (or equivalent) plugin configured. The CI workflow (`.github/workflows/ci-cd.yml`) has no Trivy/Grype/`npm audit`/`dependency-check` step; ECR's `scan_on_push=true` (Terraform) only scans *after* an image is already pushed, not as a pre-deploy gate.
- **Confirmed/Suspected:** Confirmed. This matches and re-confirms the existing register's **SEC-020 (NON_COMPLIANT, still open)**; the specific "0 vulnerabilities at time of check" evidence in the register is now **stale** — not because the finding was wrong, but because dependency state has moved on since.
- **Recommendation:** upgrade `vite`/`exceljs` (or the transitive chain) to resolve the 6 high-severity findings; add a CI-time SCA step for both manifests with a severity-based failure threshold, gating merge/deploy, not just a post-push scan.
- **Acceptance check:** `npm audit --omit=dev` returns 0 high/critical findings; a CI job fails the build on a newly introduced high/critical dependency vulnerability for both `backend/` and `frontend/`.

### VRA-M3 — Medium — No general-purpose rate limiting beyond the three pre-authentication endpoints

- **File:** `AuthRateLimiter` (Caffeine-backed) is confirmed wired only to `/api/auth/login`, `/api/public/password/forgot`, and `/api/public/activation`. No bucket4j/resilience4j/custom interceptor was found protecting any authenticated, data-heavy endpoint (report generation, bulk export, etc.).
- **Confirmed/Suspected:** Confirmed absent by code search; not confirmed by an actual load test (none was run, per the assessment's own constraints against disruptive testing).
- **Impact:** a single authenticated low-privilege account (including a compromised or shared one) could repeatedly call heavy report/export endpoints (payroll, LTC, CPF reports) to exhaust resources on the single Fargate task currently provisioned for `dev` — OWASP API4:2023 (Unrestricted Resource Consumption). WAF, where present, is only attached in `staging`/`prod` per `local.hardened` and would not itself throttle a legitimately-authenticated caller's token-based abuse.
- **Recommendation:** extend the existing Caffeine-based limiter pattern (or a distributed equivalent before any multi-task horizontal scaling) to the heaviest report/export endpoints; at minimum, log and alert on abnormal per-user call volume.
- **Acceptance check:** an automated test confirms the N+1th call within a window to a representative export endpoint returns 429.

### VRA-M4 — Medium — No startup fail-closed guard for default DB/keystore passwords, unlike the JWT-secret guard

- **File:Line:** `backend/src/main/resources/application.yml:10` (`key-store-password: ${SERVER_SSL_KEY_STORE_PASSWORD:changeit}`), `:20` (`password: ${SPRING_DATASOURCE_PASSWORD:changeme}`).
- **Confirmed/Suspected:** Confirmed present as weak hardcoded fallback defaults. Contrast: `security.jwt.local-dev-secret` has an explicit `AuthenticationModeGuard` that throws `IllegalStateException` at startup if a `staging`/`prod`/`production` profile would run with the published default secret — no equivalent guard exists for these two.
- **Impact:** a misconfigured or omitted environment variable on a non-local deployment would silently start the application with `changeme`/`changeit` instead of refusing to boot. Mitigated today by CLAUDE.md's confirmed Secrets-Manager wiring for every environment, so this requires an operational mistake, not an externally-reachable attack path.
- **Recommendation:** add a startup guard mirroring `AuthenticationModeGuard` that fails closed if a production-like profile is active and either value still equals its published default.
- **Acceptance check:** booting with `SPRING_PROFILES_ACTIVE=prod` and no `SPRING_DATASOURCE_PASSWORD`/`SERVER_SSL_KEY_STORE_PASSWORD` set refuses to start.

### VRA-M5 — Medium — Document storage implementation does not match the S3/KMS design described in infra; durability and the stated encryption boundary are unverified for `dev`

- **File:** `backend/src/main/java/in/gov/jci/hrms/service/LocalStorageServiceImpl.java` is the only `DocumentStorageService` implementation present — files are written to `${HRMS_STORAGE_LOCAL_DIR:./uploads}` on the ECS task's own filesystem, not to the S3 documents bucket Terraform provisions (`infra/main.tf`, task-role S3 permissions scoped to that bucket). `DocumentVaultCrypto` (AES-256-GCM, fail-closed KEK check in staging/prod) correctly encrypts the blob before it's written — but it's encrypting onto local/likely-ephemeral ECS storage, not into the IAM/KMS boundary the infra design and CLAUDE.md describe.
- **Confirmed/Suspected:** Confirmed as a mismatch between infra design intent and current backend implementation. Whether the ECS task's local filesystem is backed by durable storage (EBS/EFS) or ephemeral container storage was not verified in this review (infra-level question).
- **Impact:** uploaded/encrypted documents may not survive ECS task replacement (availability concern), and are not protected by the S3 bucket's own access-control/KMS boundary described elsewhere in this repository's own documentation — an auditor reading the Terraform alone would reasonably but incorrectly conclude documents live in S3.
- **Recommendation:** implement the S3-backed `DocumentStorageService` (the interface is already designed for this swap) before any environment beyond `dev`, or update infra documentation to accurately describe the current local-disk reality and its durability implications.
- **Acceptance check:** uploaded documents are confirmed to survive an ECS task replacement in a test deployment, or an S3-backed implementation is in place and in use.

### VRA-M6 — Medium — `Secure` cookie flag is tied to Spring profile, not actual TLS; will silently break login if staging/prod is stood up ahead of the ALB's ACM certificate

- **File:Line:** `backend/src/main/java/in/gov/jci/hrms/security/auth/AuthCookies.java:41,51` — `.secure(EnvironmentProfiles.isProductionLike(environment))`, deliberately decoupled from whether the connection is actually TLS, because the ALB currently terminates nothing but HTTP (per CLAUDE.md: "ALB HTTPS listener... stays HTTP-only until `var.acm_certificate_arn` is set — no cert exists yet for any environment").
- **Confirmed/Suspected:** Confirmed in code; impact is a configuration-interaction risk, not an attacker action.
- **Impact:** if a `staging`/`prod` ECS task is ever stood up before the ACM cert and HTTPS listener are actually provisioned, every browser will refuse to send the `Secure` auth cookie back over the still-HTTP connection, breaking cookie-based login entirely in that environment — a safe failure, but one that will look like a mysterious outage rather than a known, nameable interaction if nobody connects these two facts at rollout time.
- **Recommendation:** no code change required now; add this exact interaction as an explicit pre-flight checklist item for the first staging/prod rollout (see Section 6).
- **Acceptance check:** at first staging/prod stand-up, the ACM cert + ALB HTTPS listener are provisioned before or simultaneously with activating the `staging`/`prod` Spring profile, and `/api/auth/login` is confirmed to round-trip a cookie the browser re-sends.

### VRA-M7 — Medium — Terraform state is local-only; not yet wired to the already-stubbed S3+DynamoDB backend

- **File:** `infra/versions.tf:11-19` (S3+DynamoDB backend commented out); `infra/terraform.tfstate` exists on disk, confirmed untracked (matches `.gitignore`).
- **Confirmed/Suspected:** Confirmed. This matches CLAUDE.md's own stated caveat that this should be wired up "before this is used by more than one person."
- **Impact:** Terraform state holds the RDS master password and other resource attributes in plaintext at rest (Terraform does not encrypt local state); loss or compromise of the one workstation holding it is a full secrets/topology leak, and a second concurrent operator risks state corruption.
- **Recommendation:** wire up the stubbed S3 (encrypted, versioned, bucket-policy-restricted) + DynamoDB lock backend before a second person touches this infrastructure, as CLAUDE.md already anticipates.
- **Acceptance check:** `terraform init` reports the `s3` backend in use; local `terraform.tfstate` is no longer authoritative.

### VRA-M8 — Medium (hygiene/inventory) — `_r12_isolated/` is a full duplicate backend tree with its own, unremediated Dockerfile

- **Evidence:** `git ls-files _r12_isolated | wc -l` → 30,474 tracked files, added in commit `283a305`. `_r12_isolated/backend/Dockerfile` uses floating base-image tags (`maven:3.9-eclipse-temurin-21`, `eclipse-temurin:21-jre-jammy`), has no `HEALTHCHECK`, and predates the digest-pinning/healthcheck remediation already applied to the real `backend/Dockerfile`. The CI workflow only ever builds `backend/` (`working-directory: backend`), so this duplicate is not part of the deployed artifact today.
- **Confirmed/Suspected:** Confirmed present and inert; not independently confirmed why it exists (no README found).
- **Impact:** roughly doubles the amount of code an auditor or SCA tool must reason about with no stated purpose (OWASP API9, Improper Inventory Management); if anyone ever built from it directly or wired a second CI job to it, it would reintroduce already-fixed Docker issues, and it may contain a frozen, since-patched copy of application code that could confuse vulnerability scanning scoped at repo root.
- **Recommendation:** flag directly to the repository owner — either delete `_r12_isolated/` if it is leftover scaffolding from an earlier isolated-worktree task, or add a README stating explicitly what it is and that it is not deployed. **This assessment does not delete it itself**, per the instruction not to modify application code/content without direction.
- **Acceptance check:** `_r12_isolated/` is either removed or explicitly documented as non-deployed scaffolding.

### VRA-M9 — Medium — No dependency/container vulnerability scanning gate in the CI pipeline itself

Already covered under VRA-M2 as part of the SEC-020 re-confirmation; listed separately here because it is an infra/pipeline-design gap distinct from the dependency-version findings themselves. ECR's `scan_on_push=true` gives post-push visibility only; nothing in `.github/workflows/ci-cd.yml` blocks `aws-actions/amazon-ecs-deploy-task-definition` on the scan result.

### VRA-M10 — Medium — RDS and ECS security groups both permit unrestricted egress

- **File:** `infra/main.tf` — `aws_security_group.ecs_service` and `aws_security_group.rds` egress blocks both use `cidr_blocks = ["0.0.0.0/0"]`, `protocol = "-1"`.
- **Confirmed/Suspected:** Confirmed. ECS needing broad egress (NAT-routed AWS API calls, SMTP) is reasonable; the RDS security group has no legitimate reason to need any outbound internet access.
- **Impact:** a compromised DB-tier process (e.g., via a future Postgres extension/plugin vulnerability) could exfiltrate data outbound with no network-layer control in the way.
- **Recommendation:** remove the `0.0.0.0/0` egress rule from the RDS security group (RDS does not need to initiate outbound connections); scope ECS egress more tightly where feasible.
- **Acceptance check:** `aws_security_group.rds` has no `0.0.0.0/0` egress rule.

### VRA-L1 — Low — No malware/virus scanning anywhere in the upload pipeline

Confirmed absent by code read, not an oversight relative to what was built — MIME + extension allowlist + magic-byte content verification exist and work well, but none of that substitutes for scanning a legitimately-well-formed PDF/DOCX carrying an embedded exploit payload. This is a gap requiring an infrastructure/product decision (e.g., ClamAV sidecar, S3 Macie/GuardDuty Malware Protection), not a code defect to "fix" in this codebase alone.

### VRA-L2 — Low — `document.write` HTML-reconstruction pattern in print preview, not currently exploitable but a landmine if copied

`frontend/src/components/leave/EncashmentSanctionMemoModal.tsx:121-131` builds a print window via `document.write()` using already React-escaped `outerHTML` plus a template-literal-interpolated `sanctionRef` built only from a numeric database id (`\`ELE-${app.id}\``) — not user-controlled free text, so no injection exists today. Recommend: when extending any print/export view, keep free-text fields passed through React JSX rather than template-literal HTML concatenation, or sanitize (e.g., DOMPurify) before any future `document.write`/`innerHTML` use.

### VRA-L3 — Low — Hardcoded weak credentials in two local-only Docker Compose sidecars

`docker/compreface/docker-compose.yml` (`POSTGRES_PASSWORD: compreface`, repeated 3x) and the equivalent in the biometric local stack — both explicitly scoped to localhost-only ports per the files' own comments, and the Postgres container itself publishes no host port. Low risk as currently scoped; recommend documenting (or parameterizing) so the pattern is never copied toward a shared host.

### VRA-L4 — Low — `docker/minivision/Dockerfile` uses a floating base-image tag, unlike the digest-pinned `backend/Dockerfile`

`FROM python:3.11-slim` (not pinned by digest). Recommend pinning for consistency with the remediation already applied to the main backend image.

### VRA-L5 — Low — `infra/dev.tfplan` is not covered by `.gitignore`

Untracked today, but nothing currently prevents a future `git add -A` from committing it, and a saved Terraform plan can embed resolved variable values (including `db_password`) in plaintext. Recommend adding `infra/*.tfplan` to `.gitignore` proactively.

### VRA-L6 — Low/Info — Two authorization-related documents in `docs/security/` are stale pre-RBAC snapshots and should not be cited as current

`docs/security/CURRENT_AUTHORIZATION_MODEL.md` and `RBAC_SECURITY_TEST_REPORT.md` both describe a flat 7-role model as "today's" model; current code (`RbacPermission.java`) defines well over 100 granular permission codes and the full SELF/OFFICE/HO/ALL_JCI/REGION scope model these documents call "future." Valuable as historical baselines, materially misleading if read as current state.

### VRA-L7 — Low — A handful of controllers enforce authorization imperatively in the service layer rather than declaratively at the controller

`PersonalFileGovernanceController.java` (0 of 8 methods carry `@PreAuthorize`), `PostManagementLookupController.java`, `PostManagementMasterLookupController.java` — independently verified **not currently exploitable**: the underlying services (`PersonalFileHoldService`, `PersonalFileDispositionService`, `PersonalFilePurgeOrchestrator`) call `rbac.hasPermissionInScope(...)` inline and throw `AccessDeniedException` before any state change, with maker≠checker enforcement on the purge path. The risk is purely a future-regression one: a new method added to one of these controllers without copying the inline check would silently default to "any authenticated user," unlike the ~205-of-215-controller norm where the gate is visible at the method signature. Recommend adding `@PreAuthorize` mirroring the inline checks for defense-in-depth and reviewer visibility, no behavior change.

### VRA-L8 — Info — Stale javadoc in `SecurityUtils.java`

Lines 6-11 state "there is no separate 'user' table in this schema," contradicted by `ApplicationUser`/`AuthSession` and the password-login path (V98/V241/V248). Not a vulnerability; update when next touching the file.

### VRA-I1 — Informational — No CI/CD pipeline exists for the frontend at all

`.github/workflows/ci-cd.yml` triggers only on `backend/**`; there is no automated build/test/security gate for `frontend/`. Not a vulnerability, but relevant to inventory completeness (OWASP API9) for whoever picks this up next.

---

## 3. Remediation recommendations summary with acceptance checks

| ID | Recommendation | Acceptance check |
|---|---|---|
| VRA-C1 | Delete or fix `MedicalClaimController`/`MedicalClaimService` ownership scoping; never rely on the feature flag alone | Flag confirmed never `true` anywhere without a corresponding fix; CI assertion added |
| VRA-H1 | **RESOLVED 2026-10-25** for Payroll regional-summary, Employee directory/lookup, and PAN/bank unmask — see the resolution note under VRA-H1 above. 9 export-adjacent controllers and `PostManagementLookupController` remain explicitly open | Cross-office test accounts denied cross-office data — verified via `RbacSecurityTest`, `PayrollRegionalSummaryReportServiceTest`, `EmployeeDirectoryOfficeScopeSecurityIT` |
| VRA-H2 | Commission a dedicated BOLA/IDOR review of the medical-claims-portal module added in `9ac5e12`; correct the audit documents' stated scope/commit | A VAPT document exists whose scope matches its own git provenance and explicitly covers this module |
| VRA-H3 | Run `pg_restore -l` on the three committed dumps in an isolated sandbox; purge from git history and rotate if real data; gitignore future dumps | `pg_restore -l` output recorded; no tracked `.dump`/`.backup` files going forward |
| VRA-H4 | Apply column-level encryption to `pan_number` and `bank_account_number`; fix the flat-role masking bypass | Raw `SELECT` against those columns returns ciphertext; unmasked-PII grant is office-scoped |
| VRA-M1 | Extend `PiiAccessAuditLogger` coverage to medical/CPF/payroll/TDS/biometric reads | Audit entry produced on a representative read in each module |
| VRA-M2 | Upgrade vulnerable frontend deps; add CI-time SCA gate for both stacks | 0 high/critical `npm audit` findings; CI fails on new high/critical findings |
| VRA-M3 | Extend rate limiting beyond auth endpoints to heavy report/export endpoints | 429 on N+1th call within a window, automated test |
| VRA-M4 | Add a startup fail-closed guard for default DB/keystore passwords | Boot with `SPRING_PROFILES_ACTIVE=prod` and no password set refuses to start |
| VRA-M5 | Implement S3-backed document storage or correct infra documentation to match local-disk reality | Durability confirmed under task replacement, or S3 implementation in place |
| VRA-M6 | Treat ACM cert + Secure-cookie interaction as a staging/prod rollout pre-flight item | Checklist item present; login round-trips a cookie on first staging/prod stand-up |
| VRA-M7 | Wire up the stubbed S3+DynamoDB Terraform backend before multi-operator use | `terraform init` confirms S3 backend in use |
| VRA-M8 | Decide fate of `_r12_isolated/` — delete or document | Directory removed or clearly documented as non-deployed |
| VRA-M9 | Gate CI/CD deploy on ECR scan result, not just post-push visibility | Deploy job blocked on a failed/pending scan |
| VRA-M10 | Remove unrestricted egress from the RDS security group | No `0.0.0.0/0` egress rule on `aws_security_group.rds` |
| VRA-L1–L8, I1 | See individual entries above | See individual entries above |

---

## 4. Coverage matrix

### Verified controls (confirmed correctly implemented)

| Area | Control | Evidence |
|---|---|---|
| AuthN | JWT revocation on logout (`TokenValidAfterValidator` + `AuthSessionValidator`, single-active-session) | `SecurityConfig.java:186-201`; wired into both decoder paths |
| AuthN | Startup fail-closed guard against the default JWT secret in staging/prod | `AuthenticationModeGuard.java:50-78` |
| AuthN | DB-backed account lockout (7-warn/10-lock) + IP-keyed rate limiting on login/forgot-password/activation | `AuthRateLimiter`, `LoginAuthService.java:85-134` |
| AuthN | No account-enumeration oracle — identical generic error on all login-rejection paths | `LoginAuthService.java:85-134` |
| AuthN | BCrypt password hashing, reasonable length-based policy | `PasswordEncoderConfig`, `PasswordPolicy.java` |
| Session | `HttpOnly` + `SameSite=Strict` cookies | `AuthCookies.java:41-52` |
| AuthZ core | RBAC resolved server-side from DB (`UserRoleAssignment`), independent of JWT claims | `RbacSecurity.java` |
| AuthZ (BOLA) | CPF trust loans, CPF withdrawal apps, CPF passbook, JCIECCS loans, CEA claims self-service, medical-claims-portal documents, employee self-record, station leave, APAR, ESS payroll — ownership/scope re-verified server-side per record | See individual controller/service pairs cited by the object-level-authz review |
| Injection | Zero exploitable SQL/JPQL injection across all native/JPQL queries sampled | All `:paramName`-bound; one literal `createNativeQuery` with no parameters |
| XSS | No dangerous sinks (`dangerouslySetInnerHTML`, `innerHTML=`, `eval`) found in frontend | Repo-wide grep |
| CSRF | Deliberately disabled with a documented, defensible rationale tied to `SameSite=Strict` | `SecurityConfig.java:84-89` |
| CORS | Exact-origin allowlist; fails startup if `*`+credentials is ever configured | `SecurityConfig.java:71-75` |
| Headers | CSP, Referrer-Policy, Permissions-Policy explicitly set; Spring Security framework defaults (nosniff, X-Frame-Options, conditional HSTS) not disabled | `SecurityConfig.java:95-104` |
| Input validation | PAN/Aadhaar/UAN/phone/IFSC regex validation; cross-field bank-account re-entry match | `EmployeeRequest.java`, `EmployeeBankAccountRequest.java` |
| Error handling | No stack-trace/SQL-detail leakage; deliberately no catch-all exception handler (documented tradeoff); generic `AccessDeniedException` message; no 404-vs-403 authorization oracle on sampled paths | `GlobalExceptionHandler.java` |
| File upload | Category-specific MIME+extension allowlist, size caps, magic-byte content verification, server-generated UUID filenames | `DocumentUploadService.java:36-87`, `FileSignatureValidator` |
| File storage | Path-traversal backstop (`startsWith(rootDir)` check); AES-256-GCM encryption at rest with fail-closed KEK check in staging/prod | `LocalStorageServiceImpl.java:51-57`, `DocumentVaultCrypto.java:27` |
| Secrets | SMTP password correctly never passes through a `${VAR:default}` fallback pattern | `MailConfig`/`SmtpConfiguredCondition` |
| Docker | Digest-pinned base images, non-root `appuser`, multi-stage build, `HEALTHCHECK` | `backend/Dockerfile` |
| CI/CD | GitHub OIDC (no static AWS keys); fork PRs cannot reach the AWS-credentialed deploy job; deploy hardcoded to `dev` only | `.github/workflows/ci-cd.yml` |
| Terraform/IAM | Execution vs. task role split, both least-privilege scoped; DB password via Secrets Manager in every environment | `infra/main.tf` |
| Terraform/Network | SG chain (internet→ALB→ECS→RDS) with no broad CIDR ingress; RDS not publicly accessible, encrypted, multi-AZ gated correctly on `local.hardened` | `infra/main.tf` |
| Terraform/S3 | Public access block all-true regardless of environment; KMS/WAF hardening gates match CLAUDE.md exactly | `infra/main.tf` |
| Repo hygiene | No tracked `.tfstate`/`.tfvars`; `.gitignore` correctly covers both patterns | `git ls-files` checks |

### Failed / confirmed-open controls

See Section 2 (VRA-C1, H1–H4, M1–M10, L1–L8). None of the Critical/High items should be treated as closed by the existing documentation.

### Controls requiring runtime or infrastructure validation (not verifiable from source alone)

- Actual header bytes on the wire (`curl -I` against a running instance) to confirm CSP/Referrer-Policy/Permissions-Policy/nosniff/X-Frame-Options/HSTS all appear as expected with no conflicting upstream override.
- Live CORS preflight behavior from a disallowed origin against a deployed instance.
- Actual WAF managed-rule blocking behavior on a hardened (`staging`/`prod`) ALB — none is deployed to test against today.
- Actual ACM certificate status for any environment (confirmed via code that none is wired in Terraform; whether one has since been provisioned out-of-band is outside this repository).
- Distributed behavior of the Caffeine-based auth rate limiter once the ECS service scales beyond one task (currently single-instance, so the control silently weakens, not breaks, under scale-out).
- `EssTdsStatementController`/`TdsController` and `BiometricReviewMediaService.read` internals — sampled but not fully traced to the same depth as the modules listed as verified above; recommend a dedicated pass.
- Role-assignment granularity in the live production/`jcihrms` database for the flat roles named in VRA-H1 (whether they are in practice assigned to one trusted centralized person or broadly) — needs a DB query, not available from source.
- Content of the three committed database dumps (VRA-H3) — needs `pg_restore` in an isolated sandbox.
- Whether the ECS task's local filesystem (VRA-M5) is backed by durable or ephemeral storage.

---

## 5. Checks executed, results, and limitations

### Validation of existing VAPT documents

| Claim | Verdict | Evidence |
|---|---|---|
| RVAPT-C1 (MedicalClaimController gated off) | **Verified accurate** (for that controller) — see VRA-C1 above for the residual risk | `application.yml:92`, `MedicalClaimController.java:30-34` |
| RVAPT-C2 (3 DB dumps tracked, content unverified) | **Verified accurate, still unresolved** | `git ls-files`; see VRA-H3 |
| RVAPT-H1/SEC-015 (lockout + rate limiting added) | **Verified accurate** | `AuthRateLimiter.java`, `LoginAuthService.java` |
| RVAPT-H2 (Aadhaar/PAN/bank fully unencrypted, unmasked) | **Partially stale** — Aadhaar now fully resolved via irreversible masking (not reflected in the original report's text); PAN/bank-account still open as originally described, now with partial API-layer masking the original report predates | See VRA-H4 |
| RVAPT-H4 (no JWT revocation on logout) | **Stale** — the report's own remediation-status table already marks this Fixed; only the original-findings-table text is outdated | `SecurityConfig.java:48,57,186-201` |
| RVAPT-M10/SEC-016 (cookie `SameSite` tightened to Strict) | **Verified accurate** | `AuthCookies.java:42,52` |
| RVAPT-M4/SEC-018 (CSP/Referrer-Policy/Permissions-Policy added) | **Verified accurate** | `SecurityConfig.java:95-103` |
| SEC-012 (XLSX formula-injection escaping) | **Verified accurate** | `XlsxExportService.java:99,114` |
| SEC-020/RVAPT-M9 ("0 vulnerabilities at time of check," no SCA in CI) | **Stale on the evidence, still accurate on the conclusion** | `npm audit` now shows 9 findings; no SCA plugin found — see VRA-M2 |
| "Repository state at audit time: commit `283a305`" | **Misleading as stated** — both documents are themselves committed at HEAD `9ac5e12`, the same commit that added the unaudited medical-claims-portal module | See VRA-H2 |
| `docs/security/JCI_HRMS_ROLE_ACCESS_MATRIX.md` (regional scoping gap) | **Verified accurate — not a stale claim** | Independently re-confirmed as VRA-H1 |
| `docs/security/CURRENT_AUTHORIZATION_MODEL.md`, `RBAC_SECURITY_TEST_REPORT.md` | **Stale — describe a pre-RBAC 7-role model, not current code** | See VRA-L6 |

### Checks run and their results

- **`git ls-files | grep -iE "tfstate|tfvars"`** — empty; no Terraform state/variable files committed. ✅
- **`git grep -niE "BEGIN (RSA|EC|OPENSSH) PRIVATE KEY|aws_secret_access_key|-----BEGIN CERTIFICATE-----"`** — one hit, inside a compiled `ffmpeg-win-x86_64-v7.1.exe` binary under `tmp/video-review-tools/` — confirmed a binary-byte false positive, not a real secret, consistent with the existing register's own note about that file being repo-hygiene clutter rather than a credential.
- **`npm --prefix frontend audit --omit=dev`** — 9 vulnerabilities (6 high, 2 moderate, 1 low); see VRA-M2.
- **`grep -n "dependency-check" backend/pom.xml`** — no match; no SCA plugin configured.
- **`mvn -f backend/pom.xml -B clean test`** (and a narrower `-Dtest=*Security*,*Auth*,*Rbac*,*Jwt*,*Session*` run) — both produced large numbers of reported errors (670 and 175/71 respectively across the two independent runs) that trace to the **same root cause**, not independent defects: Docker's daemon was unreachable in this sandbox (`docker version` succeeds for the client, fails to connect to the daemon), so every Testcontainers-backed `@SpringBootTest`/`*IT` class fails at `ApplicationContext` load, and separately, a pre-existing `@PreAuthorize("@rbac...")` SpEL/mock-bean gap in `@WebMvcTest` slices (not wired with a mock `RbacSecurity` bean) causes Spring Test's context-cache failure-threshold logic to fan one root failure out into many reported errors per shared configuration signature. Running an affected class alone (`SecurityConfigTest`) passed cleanly, confirming the failures are cascading artifacts, not per-class regressions. **This matches the project's own recorded pre-existing baseline** (~67-68 unrelated failures as of 2026-10-10: RBAC SpEL, CPF purpose codes, Designation/GradeScale) and should not be read as a newly-introduced regression.
- **Limitation:** no clean, Docker-available test-pass/fail baseline could be established in this session. The code-level findings in Section 2 were verified by direct reading of the implementing code, not by a passing/failing test signal, and should be treated accordingly. An independent VAPT team with a working Docker daemon should re-run the full suite (`mvn -f backend/pom.xml -B clean verify`) to get a trustworthy baseline before drawing conclusions from test results alone.
- **Limitation:** `pg_restore` was unavailable in this sandbox (as it was in the original audit's sandbox), so VRA-H3's content question remains open across two independent review passes now.
- **Limitation:** no live instance was started or exposed; all header/CORS/WAF/rate-limiter-under-scale claims in Section 4's "requires runtime validation" list are genuinely unverified, not merely unconfirmed.
- **Frameworks used throughout:** OWASP ASVS 4.0.3; OWASP API Security Top 10 2023. Both versions are stated here and were consistent across all six review passes.

---

## 6. Prioritized checklist for handing off to an independent VAPT team

1. **Resolve the audit-scope mismatch first** (VRA-H2) — have the independent team's scope explicitly include the medical-claims-portal module (`MedicalClaimPortalController` and siblings, migrations V255–V265) added in commit `9ac5e12`; do not let them rely on the existing `VAPT_READINESS_REPORT.md`/`VAPT_REMEDIATION_SUMMARY.md` as covering it.
2. **Determine the content of the three committed DB dumps** (VRA-H3) via `pg_restore -l` in an isolated, disposable sandbox, before the repository is shared with any external party, including the VAPT team itself if they'll be given repository access rather than a sanitized export.
3. **Dynamically test the regional-scoping gap** (VRA-H1) with real test accounts across two offices — this is exactly the kind of access-isolation issue that benefits from live exploitation attempts, not just code review.
4. **Independently validate the Medical/CEA authorization remediation** (VRA-C1): the local 25-case HTTP suite now passes with the legacy flag enabled only in disposable tests. Include the new scope/payment/authority coverage in independent VAPT; keep the legacy controller disabled outside those tests.
5. **Confirm column-level protection status for PAN and bank-account-number** (VRA-H4) against a real database connection, and specifically test whether the flat-role unmasked-PII grant can be exercised cross-office.
6. **Request a clean, Docker-available test run** of `mvn -f backend/pom.xml -B clean verify` before relying on this repository's test suite as evidence of anything — this assessment could not establish a trustworthy baseline.
7. **Verify actual security headers, CORS behavior, and (if applicable) WAF rule effectiveness** against a running instance — none of this was dynamically tested here.
8. **Resolve dependency vulnerabilities** (VRA-M2) and confirm a CI-time SCA gate exists before re-testing, so the team isn't scoring against a known-stale dependency snapshot.
9. **Ask the repository owner directly about `_r12_isolated/`** (VRA-M8) before including or excluding it from scope — it is currently undocumented.
10. **Treat every "Confirmed" finding above as something to re-verify dynamically, and every "Suspected"/business-confirmation-needed item as a question to put to the application owner before scoring it** — this assessment is static-review-only and, per its own instructions, did not and should not be read as equivalent to dynamic penetration testing.
11. Only after the above are addressed should this system be considered for the STQC audit and CERT-In empanelled VAPT, and only after *that* VAPT (plus MeitY/GI-Cloud empanelment and IT Security Committee sign-off) should it move beyond the `dev` environment, per `CLAUDE.md`'s own compliance notes.

---

**Critical/High blockers still open:** VRA-H2, VRA-H3, VRA-H4. VRA-C1 is remediated and regression-tested in the working tree; the legacy controller remains disabled and this is not release approval. VRA-H1 is resolved for its three named endpoint families (2026-10-25) but the pre-deployment data audit in that section's resolution note must still be run and reviewed before deploy, and the two explicitly-open residual gaps (9 export controllers, `PostManagementLookupController`) should be scheduled.
**Recommended next action:** run VRA-H1's pre-deployment audit queries, resolve the audit-scope gap (VRA-H2), then proceed through the remaining High findings before any staging/production conversation begins.
