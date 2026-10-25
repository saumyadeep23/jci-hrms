# JCI HRMS — VAPT Readiness Report

**Audit type:** Read-only source/configuration readiness review. **This is NOT a completed VAPT.** No dynamic testing, exploitation, scanning, or runtime verification was performed against a running system. Findings marked "Potential" require runtime verification before being treated as confirmed vulnerabilities. A formal VAPT must still be performed by a CERT-In empanelled auditor before any production launch, per this repository's own `CLAUDE.md` compliance notes (STQC audit + CERT-In VAPT expected before production; MeitY/GI-Cloud empanelment + IT Security Committee sign-off expected before going beyond the `dev` environment).

**Date:** 2026-10-17
**Repository state at audit time:** branch `main`, commit `283a305`, working tree clean (no uncommitted changes were made, altered, or discarded by this audit).
**Scope:** `backend/` (Spring Boot 3.3.2 / Java 21, ~2600 files), `frontend/` (React 19 / Vite), `infra/` (Terraform), `.github/workflows/`, `backend/src/main/resources/db/migration` (242 Flyway migrations), `deploy/`, root-level repo hygiene.
**Method:** Static/source review only — Glob/Grep/Read and read-only shell commands (`git status`, `git ls-files`, `file`, `grep`). No destructive, state-changing, or network-scanning commands were run. No secret values are reproduced anywhere in this report — only file paths, variable/key names, and risk descriptions.
**Prior work incorporated:** This repo already has `docs/security/VAPT_READINESS_REGISTER.md` (baseline commit `6067227b`, pre-RBAC audit, 27 tracked findings SEC-001–SEC-027) and three extensive RBAC-remediation passes since. This report does **not** re-litigate items already closed there; it re-verifies the items still open, folds in two since-updated items, and adds findings from code that either postdates that baseline or was out of its scope (e.g. medical-claims module, Windows deployment scripts, DB dump files, Flyway migration content).

---

## Executive summary

**Readiness rating: NOT READY (for production or formal VAPT engagement). Appropriate to continue as a `dev`-only system while the items below are closed.**

The codebase shows a genuinely mature security posture in the areas that have already been through remediation: the RBAC/BOLA pattern used across leave, attendance, and CPF/JCIECCS financial modules is consistent and well-tested (SEC-002 through SEC-010 in the existing register), file upload handling is well-guarded (MIME + extension + magic-byte + path-traversal checks), password-reset/activation tokens are cryptographically sound, JWT startup is fail-closed against forgeable secrets (SEC-001), and no SQL injection, command injection, or unsafe deserialization was found anywhere in ~2600 backend files or 242 migrations.

However, two **Critical** findings block readiness outright:

1. **A real, unscoped IDOR/BOLA in `MedicalClaimController`** — any authenticated employee can read or create medical-reimbursement claims (health + financial PII) for *any other employee*, with no ownership check anywhere in the call path. This is a clear outlier against the codebase's own established RBAC pattern, not a systemic issue — but it is directly exploitable today with nothing more than a valid low-privilege session.
2. **Three PostgreSQL database dumps are committed to git** (`backups/jcihrms_pre_v144_20260928.dump`, `backups/jcihrms_pre_v147_20260930.dump`, `jcihrms_clean_baseline_2026-09-20.backup`), totaling ~7.4MB. Whether they contain real data rows or schema only could not be verified in this session (`pg_restore` was unavailable); this must be checked before the repository is shared, forked, or made public in any form.

Four **High** findings (no rate limiting/lockout on auth endpoints, Aadhaar/PAN/bank-account fields stored with zero column-level encryption anywhere in the system, the Windows service installer running the backend as `LocalSystem` by default, and no server-side JWT revocation on logout) should be closed before any staging rollout, and are directly relevant to the Aadhaar-data compliance gate already called out in `CLAUDE.md`.

The remaining Medium/Low findings are largely either already-tracked, open items from the existing register (CSP, CSRF/cookie hardening, dependency scanning in CI, Docker digest pinning, Terraform state encryption) or repo-hygiene issues (several tracked files under `tmp/`, `output/`, and the repo root have filenames suggestive of real personal data and should be content-reviewed and removed from git history).

None of this changes the project's own stated posture: it is explicitly early-stage, `dev`-only infrastructure, and the HTTP-only ALB listener and single-NAT-gateway simplifications are correctly treated as deliberate, documented, non-findings per `CLAUDE.md`.

---

## Remediation status (as of 2026-10-18)

A remediation pass followed this audit; full detail, changed-file list, tests run, and the formal re-test checklist are in **`VAPT_REMEDIATION_SUMMARY.md`**. This is remediation and readiness preparation only — it is not a certification, and this system must not be described as "VAPT certified" or "production secure" on the strength of it.

| ID | Final status |
|---|---|
| RVAPT-C1 (MedicalClaimController IDOR) | **Unreleased Module** — gated behind `hrms.features.medical-claims.enabled` (default `false` everywhere); the IDOR itself is not fixed, only unreachable. |
| RVAPT-C2 (DB dumps in git) | **Requires Operational Decision** — not deleted/rewritten; `.gitignore` updated to prevent new ones; content-review + authorized-cleanup plan in `docs/security/REPOSITORY_HYGIENE_REMEDIATION_PLAN.md`. |
| RVAPT-H1 / SEC-015 (rate limiting/lockout) | **Fixed** — DB-backed per-account lockout + IP-keyed rate limiting on login/forgot-password/activation. |
| RVAPT-H2 / SEC-027 (PAN/bank exposure) | **Mitigated** — masked to last 4 characters for non-self/non-privileged viewers, with audit logging of privileged unmasked access. Aadhaar was already stored pre-masked at write time — the "plaintext" characterization in the original finding was not accurate for storage. |
| RVAPT-H2/M8 (no column-level encryption) | **Requires Operational Decision** — no key invented; masking + RBAC + audit logging is the control in place; a real key-management decision is needed before field-level encryption is added. |
| RVAPT-H3 (Windows service → LocalSystem) | **Fixed (script) / Requires Operational Decision (execution)** — installer now supports a dedicated service account with documented permissions; nothing was installed on any machine. |
| RVAPT-H4 (no logout/token revocation) | **Fixed** — JWT validator rejects tokens issued before the account's last logout. |
| RVAPT-M1 / SEC-024 (Terraform state) | **Requires Operational Decision** — backend already stubbed; actually migrating it is a stateful operation out of this pass's scope. |
| RVAPT-M2 (missing CI permissions block) | **Fixed**. |
| RVAPT-M3 / SEC-019 (Actions tag vs SHA) | **Deferred by Design**. |
| RVAPT-M4 / SEC-018 (CSP) | **Mitigated** — backend security headers added; frontend CSP meta tag injected for production builds only. |
| RVAPT-M5 (CORS misconfig risk) | **Mitigated** — fail-fast startup guard against a wildcard origin. |
| RVAPT-M6 / SEC-017 (no catch-all handler) | **Deferred by Design** — attempted, then reverted after it broke standard Spring MVC exception handling across dozens of unrelated controllers; see `VAPT_REMEDIATION_SUMMARY.md`'s "What was tried and reverted". |
| RVAPT-M7 (dev JWT sign-in ships in bundle) | **Deferred by Design** — already gated by a dev-only flag; tightening further not done this pass. |
| RVAPT-M9 / SEC-020 (no SCA in CI) | **Fixed** — Dependabot added for Maven/npm/GitHub Actions. |
| RVAPT-M10 (CSRF posture) | **Mitigated** — cookie `SameSite` tightened to `Strict`; a double-submit CSRF token was deliberately not layered on top. |
| RVAPT-L4 / SEC-022 (Docker tag vs digest) | **Fixed** — both base images pinned by digest, resolved live and verified with `docker build --check`. |
| RVAPT-L5 (no Dockerfile HEALTHCHECK) | **Fixed**. |
| RVAPT-L8 / L9 (possibly-sensitive tracked files) | **Requires Operational Decision** — review-then-decide plan written; nothing deleted or inspected for content. |
| SEC-012 (XLSX formula injection) | **Fixed**. |
| SEC-009 (409 vs 500 on concurrent batch create) | **Fixed**. |
| SEC-011, SEC-013, SEC-021 (minor consistency/hardening) | **Deferred by Design** — each better reviewed independently. |

---

## Findings — new or materially updated this pass

Severity ordering: Critical → High → Medium → Low → Informational. Each finding is tagged **Confirmed** (visible directly in source/config) or **Potential** (requires runtime verification). Where a finding updates or overlaps an existing register entry, the SEC-ID is cross-referenced.

### Critical

| ID | Category | Evidence (file:line) | Risk | Remediation | Verification | Tag |
|---|---|---|---|---|---|---|
| **RVAPT-C1** | Authorization (IDOR/BOLA) — health PII | `backend/src/main/java/in/gov/jci/hrms/controller/MedicalClaimController.java:22-70` (class-level role check only); `backend/src/main/java/in/gov/jci/hrms/service/MedicalClaimService.java:66-111` (`create()` trusts body-supplied `employeeId`; `getById()`/`list()` have no owner scoping — `list()` is a plain `findAll`) | Any authenticated `EMPLOYEE`-role user can read every other employee's medical reimbursement claims (health + financial PII) via `/api/reimbursements/medical/{id}` or the list endpoint, and can submit claims against an arbitrary `employeeId`. Contrast with the correct, self-scoping pattern used in `CeaClaimController.myClaims()` (`controller/CeaClaimController.java:51-56`) in the same codebase. | Scope `getById`/`list` to the caller's own `employeeId` unless the caller holds `HR_ADMIN`/`FINANCE_ADMIN`; derive `employeeId` for `create` from `Authentication`; add an ownership guard mirroring the `@leaveSec.isSelf`/`RbacSecurity.hasPermissionInScope` pattern used elsewhere. | As a low-privileged `EMPLOYEE` token, call `GET /api/reimbursements/medical/{id}` and the list endpoint for claims/IDs not belonging to that employee — confirm both are reachable today. | **Confirmed** |
| **RVAPT-C2** | Secrets/data exposure in git | `backups/jcihrms_pre_v144_20260928.dump` (2.8MB), `backups/jcihrms_pre_v147_20260930.dump` (2.8MB), `jcihrms_clean_baseline_2026-09-20.backup` (1.8MB, repo root) — all confirmed tracked via `git ls-files`; all are PostgreSQL custom-format `pg_dump` files | If these contain data rows (not schema-only), this is employee/PII data — potentially Aadhaar-reference/bank-account/PAN data per the schema in finding RVAPT-H2 — sitting in git history, reachable by anyone who clones or forks the repo, and effectively un-deletable without a history rewrite. Even a schema-only dump leaking the full data model into a shared repo is residual risk. `pg_restore` was not available in this session to list the table-of-contents, so content (data vs. schema-only) is unverified. | In an isolated, disposable environment: run `pg_restore -l <file>` to list contents without loading data. If any `TABLE DATA` entries contain real rows, treat as a data-exposure incident per JCI's process — purge from git history (`git filter-repo`/BFG across all three files), rotate anything in the dumps that could be a credential, and move future backups to an access-controlled, encrypted store (S3 + SSE-KMS) outside the git repository, never committed. Add `*.dump`, `*.backup`, `backups/` to `.gitignore` regardless of outcome. | `pg_restore -l backups/jcihrms_pre_v147_20260930.dump` (outside this session, disposable sandbox). | **Confirmed** (existence in git) / **Potential** (actual data content) |

### High

| ID | Category | Evidence (file:line) | Risk | Remediation | Verification | Tag | Register cross-ref |
|---|---|---|---|---|---|---|---|
| **RVAPT-H1** | Authentication — brute force / abuse | `backend/src/main/java/in/gov/jci/hrms/security/auth/LoginAuthService.java` (no attempt counter); `ApplicationUser` entity has no lockout/failed-attempt fields; repo-wide grep for rate-limit/lockout libraries found none outside unrelated attendance/biometric modules. Affects `POST /api/auth/login`, `/api/public/password/forgot`, `/api/public/password/complete`, `/api/public/activation` (all `permitAll`) | Unlimited password-guessing against login (partially mitigated by BCrypt + 12-char minimum, but no throttle); unlimited forgot-password calls could mail-bomb a target; no lockout after repeated failures. | Add IP/account-based rate limiting (Bucket4j, or a WAF/API-gateway rule) on all four endpoints; consider progressive delay/lockout after N failures. | Script N login attempts against a known account; confirm no 429/backoff occurs. | **Confirmed** | Re-confirms **SEC-015** (still `NON_COMPLIANT`/open in the register) |
| **RVAPT-H2** | Sensitive data exposure — Aadhaar/PAN/bank data stored unencrypted | `backend/src/main/java/in/gov/jci/hrms/entity/Employee.java:119-120` (`aadhaar_ref_number VARCHAR(20)`, plain `String`, no `@Convert`/encryption, unlike uploaded documents which go through `DocumentVaultCrypto`); `dto/EmployeeResponse.java:39,137` returns it unmasked; migration `B117__authoritative_baseline.sql` + `V27__enrich_employees_for_pims_spec.sql:20` (`aadhaar_ref_number`), `V30__employee_addresses_and_bank_accounts.sql:35-36` (`bank_account_number VARCHAR(35)`, `bank_ifsc VARCHAR(11)`). Exhaustive grep across all 242 migrations confirms **zero** use of `pgcrypto`/`pgp_sym_encrypt`/`digest()` anywhere — no column in the entire schema is encrypted at the SQL layer. | Full Aadhaar reference number, PAN, and bank account number sit in the primary tables in clear text, protected only by RDS-level encryption-at-rest and application RBAC — no field-level encryption, hashing, masking, or tokenization. A DB-level compromise, an overly broad `SELECT` grant, or a `pg_dump`/logical backup (see RVAPT-C2) exposes these fields directly. `CLAUDE.md` explicitly flags Aadhaar-linked data as requiring STQC/CERT-In sign-off before production — this is the concrete gap that sign-off would need to evaluate. | Apply column-level encryption (reuse the existing document-vault KEK/vault pattern) or tokenize these fields server-side with only a masked/last-4 value in ordinary API responses; mask in `EmployeeResponse` for all but a narrowly-permissioned viewer role. At minimum, explicitly decide and document whether RDS-at-rest + TLS-in-transit + RBAC is the accepted control set for Aadhaar data pre-launch, consistent with the STQC/CERT-In gate already named in `CLAUDE.md`. | Inspect a DB row directly, or call `GET /api/employees/{id}` with an HR-directory-role token and confirm the full unmasked value is returned. | **Confirmed** | Expands **SEC-027** (register scoped this to list-view DTO over-exposure pending business confirmation; this finding is broader — there is no encryption or masking control on this field at all, in any view) |
| **RVAPT-H3** | Infrastructure — Windows deployment privilege | `deploy/windows/install-hrms-backend-service.ps1:83-94` — configures the NSSM service wrapper (`AppParameters`, `AppDirectory`, restart/logging) but never calls `nssm set <svc> ObjectName ...`, so the service defaults to running as **LocalSystem**. | A Spring Boot process that parses untrusted HTTP input and uses PDF/XLSX libraries (`jasperreports`, `poi-ooxml`, `pdfbox` — common CVE targets) running as LocalSystem on a Windows host is a significant privilege-escalation surface if the application is ever compromised. | Create a dedicated least-privilege local/service account for the backend service; call `nssm set <svc> ObjectName .\<account> <password>`; restrict ACLs on the install and log directories to that account plus Administrators. | Query the running service's logon account (`sc qc <svc>` / Services MMC) on a deployed Windows host and confirm it is not `LocalSystem`. | **Confirmed** | Not previously tracked (register predates/excludes Windows deployment scope) |
| **RVAPT-H4** | Session management — no server-side token revocation | `backend/src/main/java/in/gov/jci/hrms/controller/AuthController.java:55-60` (`logout()` only clears the cookie client-side); `SecurityConfig` uses `SessionCreationPolicy.STATELESS` JWT validation with no blacklist/denylist store; default session TTL is 12 hours (`hrms.auth.session-ttl-hours:12`). | If a token/cookie is exfiltrated (XSS, shared device, proxy log) it remains valid for up to 12 hours after the user "logs out." This is a normal tradeoff of pure stateless JWT, but is worth closing given the Aadhaar-data compliance posture. | Consider a short-lived access token + revocable refresh token, or a server-side token-version/denylist check at minimum for high-privilege roles (`HR_ADMIN`, `FINANCE_ADMIN`, `SYSTEM_ADMIN`). | Capture a valid session cookie, call `/logout`, then replay the captured cookie against an authenticated endpoint — confirm whether it still succeeds. | **Confirmed** (design, from source) / **Potential** (end-to-end exploitability requires a separate exfiltration vector) | Not previously tracked |

### Medium

| ID | Category | Evidence | Risk (brief) | Remediation (brief) | Tag | Register cross-ref |
|---|---|---|---|---|---|---|
| **RVAPT-M1** | Secrets — Terraform state | `infra/versions.tf:11-19` — S3+DynamoDB backend commented out, state is local-only | Plaintext DB password and other sensitive resource attributes sit in cleartext local `terraform.tfstate`, no encryption/locking/audit trail | Stand up the already-stubbed S3(SSE-KMS)+DynamoDB backend; migrate state | **Confirmed** | Re-confirms **SEC-024** (`REQUIRES_INFRA_VERIFICATION`, open) |
| **RVAPT-M2** | CI/CD — least privilege | `.github/workflows/ci-cd.yml:22-40` — `build-and-test` job (runs on every PR, incl. forks) has no explicit `permissions:` block, unlike the deploy job | Effective `GITHUB_TOKEN` scope depends on repo/org defaults, not pinned in-repo | Add explicit `permissions: { contents: read }` to the build-and-test job | **Potential** (depends on org settings not visible from repo) | Not previously tracked (adjacent to SEC-019) |
| **RVAPT-M3** | Supply chain — CI/CD | `.github/workflows/ci-cd.yml` — third-party actions pinned by floating tag (`@v4` etc.), not commit SHA, in a job holding `id-token: write` | A compromised/retagged upstream action could run with deploy-role assumption capability | Pin actions to commit SHAs; use Dependabot/Renovate to bump | **Confirmed** | Re-confirms **SEC-019** (`NON_COMPLIANT`, open) |
| **RVAPT-M4** | Security headers / CSP | No CSP anywhere: `SecurityConfig.java` never calls `.headers(...)`; `frontend/index.html` has no CSP meta tag; `frontend/vite.config.ts` has no CSP plugin. Spring Security framework defaults (nosniff, `X-Frame-Options: DENY`) apply only because nothing overrides them; HSTS is moot while the ALB stays HTTP-only. | No content-injection defense-in-depth beyond default framing/sniffing protection, though no exploitable sink was found in this pass (zero `dangerouslySetInnerHTML`/`innerHTML=`/`eval` in frontend source) | Define a staged CSP (meta tag or reverse-proxy header) once deployment topology/TLS is fixed | **Confirmed** (absence) | Re-confirms **SEC-018** (`PARTIAL`, open) |
| **RVAPT-M5** | CORS misconfiguration risk | `backend/src/main/java/in/gov/jci/hrms/security/SecurityConfig.java:103-117` + `application.yml:105` — origins are env-driven (`hrms.cors.allowed-origins`), exact-match, `allowCredentials(true)`; code as written is safe, but no startup guard exists against a future misconfigured env value resolving to a wildcard with credentials enabled | Current code is sound; the residual risk is operational — a bad `HRMS_CORS_ALLOWED_ORIGINS` value in staging/prod combined with credentialed CORS would be a cross-origin credential-theft vector | Validate/lock down the env var in CI/CD for non-dev environments; fail startup if it resolves to `*` with credentials enabled | **Confirmed** (code) / **Potential** (actual deployed env value) | Adjacent to **SEC-023** |
| **RVAPT-M6** | Error handling | `backend/src/main/java/in/gov/jci/hrms/exception/GlobalExceptionHandler.java` — ~20 specific handlers, no `@ExceptionHandler(Exception.class)` catch-all; falls through to Spring Boot's default error controller (safe-by-default, no stack trace, since `server.error.include-stacktrace` is unset) | Low leakage risk today (framework default is safe), but no pinned/tested guarantee for every failure path | Add a final catch-all returning a generic sanitized 500; add a test asserting no stack trace/SQL ever appears in a response body | **Confirmed** (gap) / **Potential** (actual leakage) | Re-confirms **SEC-017** (`PARTIAL`, open) |
| **RVAPT-M7** | Token security — dev-only path ships in prod bundle | `frontend/src/api/client.ts:6,83-89`, `frontend/src/auth/AuthContext.tsx:26-35,77-80` — primary login now sets an HttpOnly session cookie server-side (an update to **SEC-016**, which predates this change); a legacy "paste a JWT" developer sign-in path still stores a bearer token in `localStorage`, gated by `import.meta.env.DEV \|\| VITE_ENABLE_DEVELOPER_JWT_SIGN_IN === 'true'` (not set in any committed `.env` file) | The dev-signin code path ships in the bundle even though dormant in production builds today; a misconfigured `VITE_ENABLE_DEVELOPER_JWT_SIGN_IN=true` in staging/prod would silently re-enable a localStorage-token flow with no other guard | Strip the dev-signin UI from non-dev builds via a build-time constant rather than a runtime env var, or add a startup assertion refusing to render it outside `import.meta.env.DEV`; add `VITE_ENABLE_DEVELOPER_JWT_SIGN_IN` to `.env.example` with an explicit "never set true outside local dev" warning | **Confirmed** (code path exists) / **Potential** (exploitability depends on ops never setting the flag) | **Updates SEC-016** — primary flow finding is resolved; this is a new, narrower residual |
| **RVAPT-M8** | Encryption at rest — systemic | Exhaustive grep across all 242 Flyway migrations: zero use of `pgcrypto`/`pgp_sym_encrypt`/`digest()` in any `CREATE EXTENSION` or function body, system-wide | Confirms RVAPT-H2 is not an isolated gap — no column in the schema is ever encrypted at the SQL layer; the system relies entirely on RDS-level encryption-at-rest + app-layer RBAC | Decide and explicitly document whether this control set is accepted for Aadhaar-linked data pre-launch, or whether column-level encryption will be added | **Confirmed** (absence, exhaustive) | New (DB migration audit) |
| **RVAPT-M9** | Dependency / SCA | `backend/pom.xml`: Spring Boot 3.3.2 parent, plus `jasperreports 6.21.3`, `poi-ooxml 5.3.0`, `pdfbox 3.0.3` (common CVE targets for document-parsing libraries); `frontend/package.json`: React 19.2.8, axios 1.19.0, vite 8.2.2, etc. No SCA tool (OWASP Dependency-Check/Snyk/Trivy) wired into CI for either manifest. | Vulnerable dependencies could ship undetected; version numbers alone suggest nothing obviously EOL as of this audit date, but this was not independently CVE-scanned | Add SCA scanning to CI (OWASP Dependency-Check or Trivy/Grype for Maven, `npm audit`/Dependabot for the frontend) | **Confirmed** (absence) | Re-confirms **SEC-020** (`NON_COMPLIANT`, open) |
| **RVAPT-M10** | CSRF | `frontend/src/api/client.ts:75-81` — `axios.create({ withCredentials: true })`, no CSRF token header logic anywhere in `src/api`/`src/auth`. Auth is now a **hybrid**: HttpOnly session cookie (primary) + legacy Bearer header (dev-only) — not purely Bearer-in-header, so CSRF is not automatically moot. | Whether cookie-authenticated state-changing requests (leave, CPF, payroll, onboarding, etc.) are forgeable cross-site depends entirely on backend cookie `SameSite` attributes and whether Spring Security's CSRF filter is enabled — not independently confirmed in the frontend-only pass. The backend audit found `AuthCookies.java` sets `sameSite("Lax")`, which mitigates but does not eliminate CSRF risk for `GET`-triggered state changes or top-level navigation. | Confirm Spring Security CSRF filter state for cookie-authenticated endpoints; if any gap exists, add a double-submit CSRF token header in the axios request interceptor | **Potential** — requires runtime/config cross-check between frontend and backend findings | New (frontend audit, backend `AuthCookies.java` cross-reference) |

### Low / informational (new this pass)

| ID | Category | Evidence (brief) | Risk (brief) | Tag | Register cross-ref |
|---|---|---|---|---|---|
| RVAPT-L1 | Network | `infra/main.tf:124-129,145-150,166-171` — egress fully open (`0.0.0.0/0`, all ports) on ALB/ECS/**RDS** security groups | RDS egress to the internet has no legitimate use case; narrow it | Confirmed | New |
| RVAPT-L2 | WAF coverage | `infra/main.tf:484-521` — only AWS Common + Known-Bad-Inputs managed rule groups attached when hardened | No rate-based rule or SQLi-specific group; consider before prod given Aadhaar-adjacent data | Confirmed | New |
| RVAPT-L3 | Resilience | No deletion protection on ALB/S3 (RDS has it, prod only) | Accidental deletion risk, not a security vuln per se | Confirmed | New |
| RVAPT-L4 | Supply chain | `backend/Dockerfile:2,10` — base images tag-pinned, not digest-pinned | Floating within tag as upstream pushes new images | Confirmed | Re-confirms **SEC-022** (open) |
| RVAPT-L5 | Container hygiene | `backend/Dockerfile` — no `HEALTHCHECK` instruction | ECS/ALB covers this externally; image has no standalone check | Confirmed | New |
| RVAPT-L6 | CI/CD governance | GitHub branch-protection rules on `main` not inspectable from the repo | Needs confirmation in GitHub repo settings (required status checks, no force-push) | Potential | New |
| RVAPT-L7 | Windows deployment | `deploy/windows/install-hrms-backend-service.ps1:103-110` — logs written in plaintext under `<repo>\logs\`, rotated but not explicitly ACL-restricted | Could contain stack traces/request data readable by any local user | Confirmed | New |
| RVAPT-L8 | Repo hygiene / possible PII | `tmp/pdfs/jolly-1.png,jolly-2.png,singh-1.png,singh-2.png,official-1.png,official-2.png`, `tmp/ltc-video-review/frame-01.jpg,frame-02.jpg`, `tmp/video-review-tools/imageio_ffmpeg/...` (incl. a compiled `ffmpeg-win-x86_64-v7.1.exe` and `.pyc` files), `outputs/leave-baseline-takeon-upload.csv`, `output/pdf/ta-da-claim-bill-*.pdf` — all confirmed tracked in git | Filenames (`jolly-*`, `singh-*`) read like real surnames rather than generic placeholders; claim-bill PDFs and video-review frames typically carry name/ID/bank or document-image data; a compiled binary and bytecode committed to source control is also a supply-chain/repo-bloat issue | Confirmed (tracked) / Potential (actual PII content) | New |
| RVAPT-L9 | Repo hygiene | `JCI_HRMS_CPF_Trust_Handover_Policy_Engine_UAT.docx`, `JCI_HRMS_EPF_CPF_Handover_Policy_Engine_UAT.docx`, `P7 Business Requirement Confirmation Post Master and e Service Book - simplified questions.docx` tracked at repo root; `build_epf_cpf_handover.py`/`create_*_uat.py` scripts generate them | UAT/handover documents belong in a document system, not a code repo; confirm the generator scripts use synthetic data only, not a live DB export | Potential (content unverified) | New |
| RVAPT-L10 | Frontend — anti-pattern | `frontend/src/components/leave/EncashmentSanctionMemoModal.tsx:121,124-132` — reads `outerHTML` of a DOM node and passes it to `printWindow.document.write(...)` for a print preview | Browser-escaped today (no exploitable sink found), but `document.write` with DOM-derived HTML is a recognized anti-pattern that would become exploitable if a future change renders raw/attribute-context data into that subtree | Potential (low likelihood, easy to regress) | New |
| RVAPT-L11 | CI/CD / IAM | `infra/github-actions-deploy-role/trust-policy.json` — OIDC trust `sub` scoped to any ref in the repo, not just `push` to `main`; one dead/non-matching pattern present | Broader trust grant than the single current job needs; moot today (one correctly `if`-gated workflow) | Confirmed | Re-confirms **SEC-021** (open) |
| RVAPT-L12 | Authorization consistency | `MasterStateController` (`isAuthenticated()`) vs `StateMasterController` (`hasRole('SUPER_ADMIN')`) — same conceptual low-sensitivity master data, different gates | Minor inconsistency | Confirmed | Re-confirms **SEC-011** (open) |
| RVAPT-L13 | Input validation — export | `XlsxExportService.java:97-103` — free-text DB values written via `setCellValue()` with no `=+-@` prefix-escaping | Formula-injection risk if a malicious value is opened in a vulnerable spreadsheet client | Confirmed | Re-confirms **SEC-012** (open) |
| RVAPT-L14 | SQL hardening | `AlmsReportService.java` (9 sites) concatenates Java-built numeric ID lists into `IN (...)` SQL text; values are DB-sourced longs today, not raw request text | Not currently exploitable; relies on Java type safety rather than JDBC parameterization | Confirmed | Re-confirms **SEC-013** (open) |
| RVAPT-L15 | Concurrency | `PayrollBatchService.create():38-42` — check-then-insert race under concurrency returns an unhandled 500 instead of the same 409 the sequential path returns (DB unique constraint still prevents actual duplication) | Reliability gap, not a data-integrity break | Confirmed | Re-confirms **SEC-009** (open) |

---

## Confirmed findings (summary list)

All findings tagged **Confirmed** above: RVAPT-C1, RVAPT-C2 (existence), RVAPT-H1, RVAPT-H2, RVAPT-H3, RVAPT-H4 (design), RVAPT-M1, RVAPT-M3, RVAPT-M4, RVAPT-M6 (gap), RVAPT-M7 (code path), RVAPT-M8, RVAPT-M9, RVAPT-L1 through RVAPT-L5, RVAPT-L7, RVAPT-L8 (tracked), RVAPT-L11, RVAPT-L12, RVAPT-L13, RVAPT-L14, RVAPT-L15 — plus every register item still marked `NON_COMPLIANT`/`PARTIAL` in `docs/security/VAPT_READINESS_REGISTER.md` (SEC-009, 011, 012, 013, 015, 016 [superseded, see RVAPT-M7], 017, 018, 019, 020, 021, 022, 023).

## Potential findings requiring runtime verification

- **RVAPT-C2** — actual data content of the three committed DB dumps.
- **RVAPT-H1** — end-to-end brute-force exploitability (control absence is confirmed; live throttling behavior is not).
- **RVAPT-H4** — end-to-end token-replay-after-logout (design confirmed; requires a live token-capture scenario).
- **RVAPT-M2** — effective `GITHUB_TOKEN` permissions (depends on org/repo default settings not visible from the repo).
- **RVAPT-M5** — actual deployed `HRMS_CORS_ALLOWED_ORIGINS` value per environment.
- **RVAPT-M7** — whether `VITE_ENABLE_DEVELOPER_JWT_SIGN_IN` is ever set to `true` outside local dev in any real build pipeline.
- **RVAPT-M10** — Spring Security CSRF filter state for cookie-authenticated endpoints.
- **RVAPT-L6** — GitHub branch-protection configuration on `main`.
- **RVAPT-L8 / RVAPT-L9** — actual PII content of tracked images/PDFs/CSV/docx files.
- Backend audit's **M1** (security headers) and **M3** (exception handling) — framework defaults should apply but were not confirmed against a running instance.
- One item surfaced by the backend audit but not escalated to the table above: whether `SystemAdminBootstrapRunner`/`PasswordCredentialTokenService`'s initial admin bootstrap ever seeds a fixed default password (migrations confirm no hash is seeded via SQL; the Java bootstrap-runner code path itself was out of the migrations-only audit's scope and should be separately confirmed).

## Manual test checklist

- [ ] `pg_restore -l` on all three committed dump files (RVAPT-C2) in an isolated, disposable environment — confirm data vs. schema-only.
- [ ] Attempt the `MedicalClaimController` IDOR (RVAPT-C1) with a low-privilege session against another employee's claim ID.
- [ ] Script repeated login and password-reset attempts against a test account; confirm presence/absence of throttling or lockout (RVAPT-H1).
- [ ] Capture a valid session cookie, call `/logout`, replay the cookie against an authenticated endpoint before its 12-hour TTL expires (RVAPT-H4).
- [ ] Inspect `Set-Cookie` attributes from `/api/auth/login` and confirm Spring Security's CSRF filter state (RVAPT-M10).
- [ ] Build the frontend with `VITE_ENABLE_DEVELOPER_JWT_SIGN_IN=true` in a production-mode build; confirm whether the dev sign-in UI renders (RVAPT-M7).
- [ ] Run a header scan (`curl -I`) against a running instance for CSP/HSTS/X-Frame-Options/Referrer-Policy/Permissions-Policy.
- [ ] Confirm GitHub branch-protection rules on `main` (required checks, no force-push bypass) (RVAPT-L6).
- [ ] Confirm the actual deployed value of `HRMS_CORS_ALLOWED_ORIGINS` in each environment (RVAPT-M5).
- [ ] Confirm the WAF is actually associated and blocking (not default-allow) once attached on a hardened environment.
- [ ] Confirm RDS is unreachable from outside the VPC via an external network check.
- [ ] Review the actual content of `tmp/pdfs/*`, `tmp/ltc-video-review/*`, `outputs/leave-baseline-takeon-upload.csv`, `output/pdf/*`, and the three root-level `.docx` files for real PII before deciding on history remediation (RVAPT-L8, RVAPT-L9).
- [ ] Export an XLSX report with a cell value of `=1+1`; confirm whether it is prefix-escaped on output (SEC-012 / RVAPT-L13).
- [ ] Confirm whether `SystemAdminBootstrapRunner`/initial-admin bootstrap code seeds any fixed default credential.
- [ ] Once SCA is wired into CI (RVAPT-M9), review its first findings for both `pom.xml` and `package.json`.

---

## Prioritized remediation plan

**Critical — before any further rollout or sharing of this repository:**
1. Fix `MedicalClaimController`/`MedicalClaimService` ownership scoping (RVAPT-C1).
2. Determine the content of the three committed DB dumps and, if they contain real data, treat as a disclosure event and purge from git history; regardless of content, stop committing dumps/backups to git going forward (RVAPT-C2).

**High — before any staging rollout:**
3. Add rate limiting/lockout to login, password-reset, and activation endpoints (RVAPT-H1).
4. Decide and implement the encryption/masking posture for Aadhaar/PAN/bank-account fields before any Aadhaar-linked data is handled in a non-dev environment (RVAPT-H2, RVAPT-M8).
5. Fix the Windows service installer to run under a dedicated least-privilege account, not `LocalSystem` (RVAPT-H3).
6. Add JWT revocation (denylist or short-lived access + revocable refresh) at least for privileged roles (RVAPT-H4).

**Medium — before a formal VAPT engagement:**
7. Migrate Terraform state to the stubbed S3+DynamoDB encrypted backend (RVAPT-M1 / SEC-024).
8. Add explicit least-privilege `permissions:` blocks to all CI jobs and pin GitHub Actions to commit SHAs (RVAPT-M2, RVAPT-M3 / SEC-019).
9. Define and roll out a CSP; harden other security headers (RVAPT-M4 / SEC-018).
10. Tighten the dev-only JWT sign-in path so it cannot ship live in a misconfigured non-dev build (RVAPT-M7).
11. Wire SCA (OWASP Dependency-Check/Trivy + `npm audit`/Dependabot) into CI for both manifests (RVAPT-M9 / SEC-020).
12. Confirm and, if needed, close the CSRF gap for cookie-authenticated endpoints (RVAPT-M10).
13. Add a sanitized catch-all exception handler (RVAPT-M6 / SEC-017).

**Low — housekeeping, before or alongside the above:**
14. Remove `tmp/`, `output/`, `outputs/` and the stray UAT `.docx`/binary/bytecode artifacts from git tracking (after the PII content review above); add them to `.gitignore`; coordinate with the C2 history cleanup rather than doing this piecemeal (RVAPT-L8, RVAPT-L9).
15. Narrow RDS security-group egress; add rate-based/SQLi-specific WAF rule groups; add deletion protection to ALB/S3; pin Docker base images by digest; add a Dockerfile `HEALTHCHECK`; scope the OIDC trust policy `sub` to `ref:refs/heads/main` (RVAPT-L1 through L5, L11).
16. Close the remaining long-open register items at low urgency: SEC-009 (409 vs 500 on concurrent payroll-batch creation), SEC-011 (master-data authorization consistency), SEC-012 (XLSX formula-injection escaping), SEC-013 (parameterized `IN(...)` binding).

**Explicitly not a finding — deliberate, documented, and correctly deferred per `CLAUDE.md`:** the HTTP-only ALB listener (no ACM cert provisioned yet) and the single NAT gateway on non-`prod` environments. Both are correctly implemented as designed and should be revisited specifically when a real staging/prod rollout is planned, not as drive-by cleanup now.

---

## Dependency manifests (for SCA reference, not independently CVE-scanned)

- **Backend** (`backend/pom.xml`): Spring Boot 3.3.2 (Java 21) parent BOM; `spring-boot-starter-{web,data-jpa,actuator,validation,security,oauth2-resource-server,cache,mail}`; `caffeine`; `postgresql` (runtime); `flyway-core` + `flyway-database-postgresql`; `poi-ooxml 5.3.0`; `pdfbox 3.0.3`; `jasperreports 6.21.3`; test-scope `spring-security-test`, `testcontainers:postgresql 1.21.3`.
- **Frontend** (`frontend/package.json`): `react ^19.2.8`, `react-dom ^19.2.8`, `react-router-dom ^7.18.2`, `@tanstack/react-query ^5.102.2`, `axios ^1.19.0`, `tailwindcss ^4.3.3`, `lucide-react ^1.33.0`, `vite-plugin-pwa ^1.3.0`; dev: `vite ^8.2.2`, `typescript ~6.0.2`, `vitest ^5.0.1`, `@vitejs/plugin-react ^6.1.0`, `oxlint ^1.79.0`.
- **Recommendation:** run OWASP Dependency-Check (or Trivy/Grype) against the Maven build and `npm audit`/Dependabot against the frontend; do not treat the above enumeration as a vulnerability scan.

---

## Positive controls confirmed this pass (for completeness)

- No SQL injection, command injection, or unsafe deserialization found anywhere in ~2600 backend Java files or 242 Flyway migrations.
- File upload pipeline: MIME + extension allow-list + magic-byte validation + size cap + filename sanitization + independent path-resolution guard, with content encrypted at rest via `DocumentVaultCrypto`.
- Password-reset/activation tokens: `SecureRandom`, 256-bit, SHA-256 hash-only persistence, single-use enforcement, generic error responses.
- JWT startup is fail-closed against a forgeable default signing key in any production-like profile (SEC-001, closed).
- Cookie flags correct: `httpOnly(true)` always, `sameSite("Lax")`, `secure()` tied to profile detection; JWT never returned in a response body.
- SMTP password sourced only from `System.getenv()`, never via Spring `Environment` (so never exposed via actuator even if actuator were misconfigured), never logged.
- Actuator exposure minimal and correctly gated (`health,info` only, `show-details: when-authorized`).
- No DB-level privilege escalation statements (`GRANT ALL`, `CREATE ROLE`, etc.) in any of the 242 migrations — DB privilege management is left entirely to Terraform/Secrets Manager, as designed.
- No literal PII found in any Flyway seed data; a `data_classification` column (`GENUINE` vs `TEST_FIXTURE`) with a CHECK constraint explicitly prevents test fixtures from being marked operationally active.
- No hardcoded password hash seeded via any migration.
- Flyway integrity settings (`validate-on-migrate`, no `baseline-on-migrate`, no `out-of-order`) are intact via Spring Boot defaults; no config found that weakens them.
- Terraform security-group chain (internet → ALB → ECS → RDS) is correctly enforced with no broader ingress found; RDS `publicly_accessible` hardcoded `false`; S3 public-access-block fully enabled; IAM policies use scoped ARNs with no wildcard resource/action; `local.hardened`/`local.is_prod` gating is wired correctly, not just documented.
- CI/CD uses GitHub OIDC federation (no long-lived AWS keys); the deploy job (holding the AWS role) never runs on `pull_request`, only on `push` to `main` — fork-PR secret exfiltration is not a live risk.
- Frontend: zero `dangerouslySetInnerHTML`, `innerHTML=`, `eval`, or `new Function` anywhere in `frontend/src`; no markdown-rendering library present; production builds do not emit source maps; the PWA service worker explicitly excludes `/api/*` from caching so punches/payroll data are never served stale.
- Env example files (`deploy/windows/hrms-backend.env.example`, `frontend/.env.example`) contain no real secrets — all sensitive keys are left blank with placeholder guidance.
- `certs/` (local HTTPS dev certs) and `pims-verification-root-cause.log` are correctly `.gitignore`d, not tracked.

---

*End of report. This document supplements, and should be read alongside, `docs/security/VAPT_READINESS_REGISTER.md` and `PRE_RBAC_SECURITY_AUDIT.md`. Re-run this readiness review after the Critical and High items above are closed, and before engaging a CERT-In empanelled auditor for the formal VAPT required by `CLAUDE.md` prior to production launch.*
