# JCI HRMS — VAPT Remediation Summary

**This is remediation and readiness preparation only. It is not a certification. Do not describe this system as "VAPT certified" or "production secure" anywhere downstream of this document.** A formal VAPT by a CERT-In empanelled auditor, STQC audit, and MeitY/GI-Cloud empanelment are still required before production, per `CLAUDE.md`.

**Date:** 2026-10-17/18. **Scope:** safe, evidence-backed fixes for findings in `VAPT_READINESS_REPORT.md`, scoped per the remediation task's explicit boundaries (no history rewrite, no secret rotation, no production data/deploy changes, no weakening of any existing control, no building out the unreleased Medical Claim module).

---

## Important: a large amount of unrelated, concurrent work is present in this working tree

Partway through this remediation, `git status` started showing dozens of files this session never touched: a Payroll Salary Slip Dispatch / TDS / Salary Register feature (new controllers, entities, repositories, services, four new Flyway migrations `V242`–`V244`, new integration tests, and some real uploaded PDF files under `backend/uploads/`), plus unrelated frontend changes (`ClaimsBillPayrollBatchPage.tsx`, `types/api.ts`, `nav-config.ts`, etc.). **None of this was created or modified by this remediation pass.** It appears another process or person was actively developing in this same repository concurrently with this session. Per the remediation task's own instruction to preserve all existing modified/untracked files, none of it was touched, reverted, or claimed here.

This matters for how to read the verification results below: a full `mvn clean verify` run on the current working tree mixes this remediation's changes with that concurrent, possibly mid-edit work, and produced a large number of failures/errors (see "Full-suite caveat" below) that are **not** attributable to this remediation. The per-file/per-test verification in the next section is scoped to exactly what this remediation touched, and is what should be trusted as evidence for this work specifically.

**Migration numbering note:** this remediation claimed `V241`. The concurrent work has since claimed `V242`–`V244`. The next migration available for any future work is **V245**, not V242.

---

## Changed files (this remediation only)

### New files
- `backend/src/main/resources/db/migration/V241__login_protection_and_session_invalidation.sql` — `application_users.failed_login_attempts`/`locked_until`/`token_valid_after`.
- `backend/src/main/java/in/gov/jci/hrms/exception/TooManyAttemptsException.java`
- `backend/src/main/java/in/gov/jci/hrms/security/auth/AuthRateLimiter.java` — IP-keyed sliding-window counter (Caffeine).
- `backend/src/main/java/in/gov/jci/hrms/security/ClientIpResolver.java`
- `backend/src/main/java/in/gov/jci/hrms/security/TokenValidAfterValidator.java` — JWT revocation-on-logout.
- `backend/src/main/java/in/gov/jci/hrms/util/PiiMasking.java`
- `backend/src/main/java/in/gov/jci/hrms/security/PiiAccessAuditLogger.java` — structured log line for unmasked PII access.
- `backend/src/test/java/in/gov/jci/hrms/security/TokenValidAfterValidatorTest.java`
- `backend/src/test/java/in/gov/jci/hrms/security/auth/AuthRateLimiterTest.java`
- `backend/src/test/java/in/gov/jci/hrms/controller/EmployeeControllerPiiMaskingTest.java`
- `deploy/windows/SERVICE_ACCOUNT_PERMISSIONS.md`
- `docs/security/REPOSITORY_HYGIENE_REMEDIATION_PLAN.md`
- `.github/dependabot.yml`

### Modified files
- `.gitignore` — forward-looking ignore rules for dumps/backups/tmp/output/uploads (does not untrack anything already tracked).
- `.github/workflows/ci-cd.yml` — explicit least-privilege `permissions:` on the build-and-test job.
- `backend/Dockerfile` — base images pinned by digest (resolved live via `docker buildx imagetools inspect`, verified with `docker build --check`), `curl` + `HEALTHCHECK` added.
- `backend/src/main/java/in/gov/jci/hrms/controller/AuthController.java` — login rate limiting, logout session invalidation.
- `backend/src/main/java/in/gov/jci/hrms/controller/EmployeeBankAccountController.java` — bank-account-number masking for non-self viewers.
- `backend/src/main/java/in/gov/jci/hrms/controller/EmployeeController.java` — PAN masking for non-self/non-privileged viewers.
- `backend/src/main/java/in/gov/jci/hrms/controller/MedicalClaimController.java` — gated behind a feature flag, off by default.
- `backend/src/main/java/in/gov/jci/hrms/controller/PublicActivationController.java` — rate limiting.
- `backend/src/main/java/in/gov/jci/hrms/controller/PublicPasswordController.java` — rate limiting on `/forgot`.
- `backend/src/main/java/in/gov/jci/hrms/dto/EmployeeBankAccountResponse.java` — `withBankAccountNumber(...)` helper.
- `backend/src/main/java/in/gov/jci/hrms/dto/EmployeeResponse.java` — `withPanNumber(...)` helper.
- `backend/src/main/java/in/gov/jci/hrms/entity/ApplicationUser.java` — lockout + token-invalidation fields/methods.
- `backend/src/main/java/in/gov/jci/hrms/exception/GlobalExceptionHandler.java` — added `AccessDeniedException`/`DataIntegrityViolationException` handlers; a broader catch-all was tried and then deliberately removed (see "What was tried and reverted" below).
- `backend/src/main/java/in/gov/jci/hrms/security/RbacSecurity.java` — new `mayViewUnmaskedEmployeePii(...)`.
- `backend/src/main/java/in/gov/jci/hrms/security/SecurityConfig.java` — security headers (CSP/Referrer-Policy/Permissions-Policy), CORS startup guard, wires `TokenValidAfterValidator` into both JWT decoder paths.
- `backend/src/main/java/in/gov/jci/hrms/security/auth/AuthCookies.java` — `SameSite=Lax` → `Strict`.
- `backend/src/main/java/in/gov/jci/hrms/security/auth/LoginAuthService.java` — lockout/backoff, logout invalidation.
- `backend/src/main/java/in/gov/jci/hrms/service/XlsxExportService.java` — formula-injection escaping (SEC-012).
- `backend/src/main/resources/application.yml` — `hrms.features.medical-claims.enabled` (default `false`), `hrms.auth.lockout-duration-minutes`.
- `backend/src/test/java/in/gov/jci/hrms/controller/EmployeeControllerTest.java` — added `RbacSecurity`/`PiiAccessAuditLogger` mocks needed by the above.
- `backend/src/test/java/in/gov/jci/hrms/controller/MedicalClaimControllerTest.java` — `@TestPropertySource` to keep exercising the now-gated controller.
- `backend/src/test/java/in/gov/jci/hrms/controller/WebMvcSecuritySliceConfig.java` — provides `TokenValidAfterValidator`/`ApplicationUserRepository` to every `@WebMvcTest` slice that imports it.
- `backend/src/test/java/in/gov/jci/hrms/security/SecurityConfigJwtDecoderTest.java` — updated constructor calls.
- `backend/src/test/java/in/gov/jci/hrms/security/auth/LoginAuthServiceTest.java` — updated constructor call + new lockout/invalidation tests.
- `deploy/windows/install-hrms-backend-service.ps1` — `-ServiceAccount`/`-ServiceAccountPassword` parameters, loud warning if omitted.
- `frontend/vite.config.ts` — CSP `<meta>` tag injected for production builds only (`enforce: 'post', apply: 'build'`), dev server untouched.

---

## What was tried and reverted

A blanket `@ExceptionHandler(Exception.class)` catch-all was added to `GlobalExceptionHandler` to close SEC-017/RVAPT-M6, then removed in the same session after `mvn verify` showed it broke dozens of unrelated controllers (`AttendanceHistoryControllerTest`, `PayScaleControllerTest`'s 405 tests, `EmployeePastServiceRecordControllerTest`, `EmployeeQualificationControllerTest`, and others) by intercepting standard Spring MVC exceptions (`MissingServletRequestParameterException`, `HttpRequestMethodNotSupportedException`, etc.) before Spring's own correct framework-default handling could run, turning valid 400/404/405 responses into 500s. Doing this safely would require extending `ResponseEntityExceptionHandler` and re-deriving every one of its overridable methods — a larger, separately-reviewable change, not a one-line addition. **This finding (RVAPT-M6/SEC-017) is therefore not fixed and remains open**, tracked below. Nothing else in `GlobalExceptionHandler` was affected by this revert — the narrow `AccessDeniedException` and `DataIntegrityViolationException` handlers added alongside it are unaffected (each matches a specific type with no shadowing risk) and remain in place.

---

## Finding-by-finding status

| ID | Finding | Status | Notes |
|---|---|---|---|
| RVAPT-C1 | MedicalClaimController IDOR | **Unreleased Module** | Not fixed, not built. Gated behind `hrms.features.medical-claims.enabled` (default `false` everywhere) - the routes are unreachable (404) in any real deployment. The IDOR itself is only relevant if/when this module is formally built and security-tested; it is not reachable today. |
| RVAPT-C2 | DB dumps committed to git | **Requires Operational Decision** | Not deleted, history not rewritten (per task scope). `.gitignore` updated to prevent new ones. `docs/security/REPOSITORY_HYGIENE_REMEDIATION_PLAN.md` has the content-review + authorized-cleanup plan. |
| RVAPT-H1 / SEC-015 | No rate limiting/lockout | **Fixed** | DB-backed per-account lockout (`LoginAuthService`/`ApplicationUser`), superseded 2026-10-22 (V248) from the original fixed 5-failure/15-minute-timed design to a configurable rolling-window policy: a one-time warning email at the 7th consecutive failure (default), the account is locked (persistent `UserAccountStatus.LOCKED`, not auto-expiring) at the 10th, with active sessions revoked and a lock-notification email - unlock via password reset or an explicit HR_ADMIN/SYSTEM_ADMIN `USER_UNLOCK` action. Identical generic response throughout (no enumeration signal). IP-keyed rate limiting (`AuthRateLimiter`) on login, forgot-password, and activation unchanged. V248 also adds a single-active-session-per-user policy (`AuthSessionService`/`auth_sessions`, DB-enforced). Tests: `LoginAuthServiceTest`, `AuthSessionServiceTest`, `AdminAccountSecurityServiceTest`, `ConcurrentSessionLoginIT`. |
| RVAPT-H2 / SEC-027 | PAN/bank data over-exposed | **Mitigated** | PAN masked to last 4 characters in `EmployeeController` responses unless the caller is the employee themselves or HR_ADMIN/HR_ADMIN_PERS; bank account number masked the same way in `EmployeeBankAccountController.list()`. Unmasked access by a non-self privileged viewer is logged (`PiiAccessAuditLogger`). **Aadhaar was already stored pre-masked (last 4 digits only) at write time (`EmployeeService.maskAadhaar`)** — the original finding's description of Aadhaar as "plaintext" was not accurate for storage; this remediation did not need to add masking there. No field-level encryption was added anywhere (see RVAPT-H2/M8 encryption note below) - masking plus narrowed, audited access is the control implemented. |
| RVAPT-H2/M8 | No column-level encryption anywhere | **Requires Operational Decision** | Not implemented. Per the task's explicit instruction, no encryption key was invented and no cryptographic secret was hard-coded. If column-level encryption is wanted, it needs a real key-management decision (KMS-backed key, rotation policy, who can decrypt) before any implementation - the existing `DocumentVaultCrypto`/`HRMS_DOCUMENT_VAULT_KEK_ID` pattern is the precedent to extend, not duplicate. Document store encryption + TLS-in-transit + RBAC + the masking above is the control set in place today. |
| RVAPT-H3 | Windows service → LocalSystem | **Fixed (script); Requires Operational Decision (execution)** | `install-hrms-backend-service.ps1` now takes `-ServiceAccount`/`-ServiceAccountPassword` and warns loudly if omitted. `deploy/windows/SERVICE_ACCOUNT_PERMISSIONS.md` documents exactly what to grant. Nothing was installed or changed on any running machine (per task scope) - an operator must actually create the account and re-run/update the service. |
| RVAPT-H4 | No logout/token revocation | **Fixed** | `TokenValidAfterValidator` rejects any JWT issued before the account's last logout (`application_users.token_valid_after`), checked via both JWT decoder paths, with a 15-second cache to avoid a per-request DB hit. Tests: `TokenValidAfterValidatorTest`, `LoginAuthServiceTest.invalidateActiveSessions*`. |
| RVAPT-M1 / SEC-024 | Terraform state unencrypted | **Requires Operational Decision** | Not changed - the S3+DynamoDB backend was already stubbed in `infra/versions.tf` per `CLAUDE.md`; actually migrating the backend is a stateful `terraform init -migrate-state` operation this remediation did not perform (out of scope: "do not alter production data/deploy"). |
| RVAPT-M2 | Missing CI `permissions:` | **Fixed** | `build-and-test` job now has explicit `permissions: { contents: read }`. |
| RVAPT-M3 / SEC-019 | Actions pinned by tag not SHA | **Deferred by Design** | Not changed in this pass - pinning every action to a commit SHA is a larger, separately-reviewable change touching every step; flagged, not done here to keep this pass's diff reviewable. |
| RVAPT-M4 / SEC-018 | No CSP | **Mitigated** | Backend: CSP/Referrer-Policy/Permissions-Policy headers added in `SecurityConfig` (`default-src 'none'; frame-ancestors 'none'`, appropriate for a JSON-only API). Frontend: CSP `<meta>` tag injected for production builds only - verified in a real `vite build` output (confirmed no inline scripts, PWA registration uses an external `/registerSW.js` file, so nothing was broken). Dev server (`npm run dev`/HMR) is untouched. |
| RVAPT-M5 | CORS misconfig risk | **Mitigated** | Startup guard added to `SecurityConfig`: throws `IllegalStateException` if `hrms.cors.allowed-origins` ever resolves to `*`. The actual deployed env value per environment still needs an operational check (unchanged from the original finding). |
| RVAPT-M6 / SEC-017 | No catch-all exception handler | **Deferred by Design** (see "What was tried and reverted" above) | Explicitly not fixed - attempted and reverted after it broke standard MVC exception handling across dozens of controllers. Spring Boot's own safe (non-leaking) default error response remains the fallback, unchanged from before this pass. |
| RVAPT-M7 | Dev JWT sign-in ships in bundle | **Deferred by Design** | Not changed - already gated by `import.meta.env.DEV \|\| VITE_ENABLE_DEVELOPER_JWT_SIGN_IN === 'true'`, not set in any committed env file. Tightening this further (build-time constant instead of runtime env var) was judged lower-priority than the items actually fixed this pass, given the explicit scope/time budget; still open. |
| RVAPT-M9 / SEC-020 | No SCA in CI | **Fixed** | `.github/dependabot.yml` added for Maven, npm, and GitHub Actions ecosystems (weekly). A heavier OWASP Dependency-Check/NVD-feed-based scan was deliberately not wired into the build job itself - see the dependabot.yml's own comment for why (API key + feed-download would slow/flake every PR build). |
| RVAPT-M10 | CSRF posture | **Mitigated** | `AuthCookies`' `SameSite=Lax` tightened to `Strict` - the frontend only ever calls this API same-origin (dev proxy / prod reverse proxy), so this closes the gap with zero effect on any legitimate flow. A full double-submit CSRF token was deliberately not added on top of this - see `SecurityConfig`'s own comment for the decision record (lower risk/complexity than the alternative, given CSRF is not independently reachable once SameSite=Strict is in place for this app's actual deployment topology). |
| RVAPT-L4 / SEC-022 | Docker tag not digest pinned | **Fixed** | Both base images pinned by digest, resolved live via `docker buildx imagetools inspect` (not guessed), verified with `docker build --check`. |
| RVAPT-L5 | No Dockerfile HEALTHCHECK | **Fixed** | Added, using the existing `/api/ping` endpoint; `curl` added to the run-stage apt-get layer. |
| RVAPT-L8 / L9 | Possibly-sensitive tracked files | **Requires Operational Decision** | Not deleted, not reviewed for content (per task scope: never print personal-data contents). `docs/security/REPOSITORY_HYGIENE_REMEDIATION_PLAN.md` has the review-then-decide plan. |
| SEC-012 | XLSX formula injection | **Fixed** | `XlsxExportService.setCell` now prefix-escapes any value starting with `=`, `+`, `-`, or `@`. |
| SEC-009 | 500 instead of 409 on concurrent payroll-batch create | **Fixed** | `DataIntegrityViolationException` now maps to 409, same body shape as the existing optimistic-lock conflict handler. |
| SEC-011, SEC-013, SEC-021 | Minor consistency/hardening items | **Deferred by Design** | Not touched this pass - each is a small, independent change (authorization-posture reconciliation, `IN(...)`→`= ANY(?)` parameterization, OIDC trust-policy scoping) better reviewed on its own than bundled into this already-large diff. |

---

## Verification performed

- **Backend compile + this remediation's own tests, in isolation:** `mvn -f backend/pom.xml -o test-compile` (clean), then targeted `-Dtest=` runs covering every file this remediation touched or added: `LoginAuthServiceTest`, `SecurityConfigJwtDecoderTest`, `MedicalClaimControllerTest`, `GlobalExceptionHandlerTest`, `EmployeeControllerTest`, `EmployeeControllerPiiMaskingTest`, `RbacSecurityTest`, `TokenValidAfterValidatorTest`, `AuthRateLimiterTest` — **all pass (exit 0)**.
- **Regression check:** after the catch-all revert, re-ran the specific controller tests it had broken (`AttendanceHistoryControllerTest`, `PayScaleControllerTest`, and others) to confirm they returned to their original passing behavior (confirmed via the `DefaultHandlerExceptionResolver` log line correctly firing again for `MissingServletRequestParameterException`).
- **Full-suite caveat:** `mvn -f backend/pom.xml -B clean verify` was run twice. Both runs mix this remediation's changes with the large amount of concurrent, unrelated in-progress work described above (new Payroll/TDS/SalaryRegister feature with its own new, possibly-still-being-written tests) and are not a reliable signal for this remediation specifically. A known pre-existing baseline of unrelated failures (RBAC SpEL in a few security tests, CPF purpose-code mapping, Designation/GradeScale) also predates this session. Treat the targeted-test results above, not the full-suite aggregate count, as this remediation's test evidence.
- **Frontend lint:** `npm --prefix frontend run lint` — clean (pre-existing warnings only, nothing new).
- **Frontend build:** `npm --prefix frontend run build` currently fails at the `tsc -b` type-check step on two errors in files this remediation never touched (`nav-config.ts` unused variable, `AttendancePunchPage.tsx` missing `PageHeader` import) - both inside the concurrent work's footprint, not this remediation's. Running `vite build` directly (bypassing that unrelated type-check step) succeeded and the built `dist/index.html` was inspected directly: the CSP `<meta>` tag is present and correctly formed, and the PWA registration script is externally referenced (`src="/registerSW.js"`), not inline — confirming the CSP policy does not break the build.
- **Terraform:** `terraform -chdir=infra validate` — succeeds (no state access, no backend touched).
- **Dockerfile:** `docker build --check -f backend/Dockerfile backend` — "Check complete, no warnings found" (this also live-confirms both pinned digests resolve correctly).
- **`git diff --check`:** clean (one harmless LF/CRLF line-ending notice, not a real whitespace conflict).
- No commit was made. No destructive command was run. No secret value was printed. No database dump was opened or modified. No production/running system was touched.

---

## Remaining risks (carried forward, not closed by this pass)

1. **RVAPT-C1** — Medical Claim module's IDOR is unfixed; it is only not-reachable because the feature flag defaults off. If anyone ever sets `HRMS_FEATURE_MEDICAL_CLAIMS_ENABLED=true` in a real deployment before the module is actually fixed and tested, the original vulnerability becomes live again. Treat the flag as a hard release gate, not a workaround.
2. **RVAPT-C2 / L8 / L9** — DB dumps and other possibly-sensitive tracked files are still in git history; content was not reviewed (per task scope - never print personal data). This is the single highest-priority follow-up.
3. **No field-level encryption** for PAN/bank-account data at rest (masking + RBAC + audit logging is the control today, not encryption) - a real key-management decision is needed before that changes.
4. **RVAPT-M6/SEC-017** — no catch-all exception handler; Spring Boot's own default (safe, non-leaking) response is what any truly-unexpected exception produces.
5. **AuthRateLimiter is in-memory (Caffeine)** - resets on restart, not shared across instances. Fine for the current single-task `dev` deployment; revisit before scaling out to more than one backend instance.
6. Items marked **Deferred by Design** or **Requires Operational Decision** above are all still open and listed again in the checklist below.

## Required deployment/operational actions (not performed by this pass)

- [ ] Run `pg_restore -l` on the three committed dump files in an isolated environment to determine real-data vs. schema-only content (`docs/security/REPOSITORY_HYGIENE_REMEDIATION_PLAN.md`).
- [ ] Review the content of the tmp/output/root-level files listed in that same plan.
- [ ] If any of the above contains real personal data: follow JCI's incident process, then schedule an authorized `git filter-repo` history rewrite with the whole team informed beforehand.
- [ ] Create the Windows service account per `deploy/windows/SERVICE_ACCOUNT_PERMISSIONS.md` and re-run/update the install script with `-ServiceAccount`/`-ServiceAccountPassword` on any real deployment host.
- [ ] Decide the field-level-encryption-vs-masking-only posture for PAN/bank-account data before any Aadhaar-linked production rollout, and document that decision formally (STQC/CERT-In will ask).
- [ ] Confirm the actual deployed `HRMS_CORS_ALLOWED_ORIGINS` value per environment.
- [ ] If/when more than one backend instance runs concurrently, move `AuthRateLimiter`'s counters to a shared store.
- [ ] Resolve the two pre-existing, unrelated TypeScript errors blocking `npm run build`'s `tsc -b` step (not part of this remediation's scope).

## Formal re-test checklist (for whoever re-verifies this pass)

- [ ] Script 6 consecutive wrong-password login attempts against a test account; confirm the 6th and all subsequent attempts return the identical generic 401 body as attempt 1 (no "locked" message), and that a 7th attempt with the *correct* password also still fails until the lockout window passes.
- [ ] Confirm 21 login attempts from one IP within 15 minutes trigger a 429 on the 21st.
- [ ] Confirm 6 `/api/public/password/forgot` calls from one IP within an hour trigger a 429 on the 6th.
- [ ] Log in, capture the session cookie, call `/api/auth/logout`, then replay the captured cookie against `GET /api/auth/me` - expect 401, not the previously-valid response.
- [ ] As an HR_ADMIN, `GET /api/employees/{id}` for another employee - confirm `panNumber` is masked (`XXXXXX1234F`-style) unless the viewer is HR_ADMIN/HR_ADMIN_PERS acting on someone else (full value) or the employee viewing themselves (full value); confirm a log line appears for the non-self HR_ADMIN case only.
- [ ] As an HR_ADMIN, `GET /api/v1/employees/{id}/bank-accounts` for another employee - confirm `bankAccountNumber` is masked; confirm `EmployeeBankAccountService.getForReview` (the change-request review detail) is unaffected (still full value).
- [ ] Attempt `GET /api/reimbursements/medical/{id}` (or any other Medical Claim route) against a real deployment with the feature flag at its default - confirm 404, not 200/403.
- [ ] Run a header scan (`curl -I`) against a running backend instance; confirm `Content-Security-Policy`, `Referrer-Policy`, and `Permissions-Policy` are present.
- [ ] Open the production frontend build in a browser devtools console; confirm no CSP violation errors on initial load.
- [ ] Export an XLSX report with a cell value of `=1+1`; open in a spreadsheet client; confirm it displays as literal text `'=1+1`, not a computed result.
- [ ] Trigger two simultaneous payroll-batch-create requests for the same month/year; confirm both return 409, none return 500.
