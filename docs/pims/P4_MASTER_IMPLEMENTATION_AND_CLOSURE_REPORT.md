# P4 Master Implementation & Consolidated Closure Report

## 1. Executive Summary

P4 master implementation is **in progress**. The first accepted prerequisite, a safe canonical storage lifecycle boundary, is implemented. P4-A through P4-E have not yet been completed or closed.

## Storage Lifecycle & Purge Safety Boundary

| Item | Evidence |
|---|---|
| Previous contract | `DocumentStorageService` exposed `store` and `read` only. |
| Identified gap | No governed, idempotent authoritative-object purge boundary; P4-C must not call filesystem code directly. |
| Implementation | `DocumentStorageService.purge(PurgeRequest)` returns typed `PurgeResult` with `PURGED` or `ALREADY_ABSENT`. `PurgeRequest` requires a server-owned storage key and operation UUID. |
| Local/development adapter | `LocalStorageServiceImpl` uses its existing root-confined `resolve` method and `Files.deleteIfExists`; it deletes the encrypted object without read/decrypt. |
| Idempotency | A repeat request yields `ALREADY_ABSENT`, a successful outcome suitable for a durable execution orchestrator. |
| Storage-key protection | Existing normalization and root-prefix check rejects traversal/root escape; no filesystem path is accepted from an API. |
| Partial-failure strategy | The boundary returns/throws only the physical-provider result. P4-C governance still requires a durable outbox/execution state before it can claim a document is purged. |
| Metadata preservation | No document metadata is deleted by this boundary. P4-C must retain lineage, disposition decision, actor/timestamps, correlation, and outcome. |
| Crypto-erasure | Not claimed. Local object deletion is application object purge only; per-document external key destruction is an external integration concern. |
| Backup age-out | External infrastructure responsibility; not implemented or claimed. |
| Focused coverage | `LocalStorageServiceLifecycleTest` covers intended encrypted-object deletion, idempotent retry, and root escape rejection. Execution is pending the next backend gate. |

## Current Classification

`P4_A_STATUS = NOT_STARTED`  
`P4_B_STATUS = NOT_STARTED`  
`P4_C_STATUS = PREREQUISITE_IMPLEMENTED_GOVERNANCE_PENDING`  
`P4_D_STATUS = NOT_STARTED`  
`P4_E_CONSOLIDATED_GATE = NOT_RUN`  
`P4_SOFTWARE_IMPLEMENTATION = INCOMPLETE`

No migration, shared database, employee data, production secret, commit, push, or deployment was used for this prerequisite.

---

# P4-E Consolidated Closure — 2026-09-26

## Executive Summary

P4 software closure is supported by current source review and executed evidence. The implementation extends the existing e-Personal File, retention, security-admission, audit, storage, and RBAC systems; it does not create parallel subsystems. V138 is the migration head and remains frozen. The only remaining items are business configuration/authority assignment and UAT/production infrastructure readiness; all remain fail-closed.

## P4-A — e-Personal File UX and Lifecycle

`P4_A = COMPLETE`.

The existing Personal File page/panel, server-authorized employee/HR access paths, verification workflow, version history, and secure content endpoints remain canonical. `PersonalFileService` continues to apply scope and visibility rules; `PersonalFileVerificationService` remains the verification authority. Executed governed purge denies preview/download before storage read while preserving metadata, version, verification, and audit evidence.

## P4-B — Configuration, Privacy, and Admission

`P4_B = SOFTWARE_COMPLETE_BCR_CONFIGURATION_PENDING`.

Document taxonomy/visibility remain DB-driven. Privacy notices and acknowledgements are server-issued and actor/subject/operation-bound; missing, stale, replayed, or mismatched acknowledgements fail closed. Admission remains mandatory and is not bypassed. Actual retention policy values, notice content, and authority assignments remain business-controlled configuration, not invented defaults.

## P4-C — Retention, Holds, Disposition, and Application-Object Purge

`P4_C = SOFTWARE_COMPLETE_BCR_CONFIGURATION_PENDING`.

V131 retention structures are reused. V138 adds immutable revision/application evidence, finite holds, maker-checker dispositions, and durable attempts. Retention expiry establishes evidence/eligibility only and does not call storage. Holds resolve from canonical document/employee/type state and block destructive execution. Maker/checker separation, independent executor permission/scope, server-owned storage identity, durable attempt-before-side-effect, first-time `ALREADY_ABSENT` fail-closed behavior, same-operation reconciliation, and post-purge content denial are covered by the focused suites. The result is accurately termed **application-object purge**, not crypto-erasure.

## P4-D — Security Operations Boundaries

`P4_D = SOFTWARE_COMPLETE_DEVELOPMENT_VERIFIED_EXTERNAL_PRODUCTION_INFRA_PENDING`.

The existing persistent security-event chain, hash integrity, security admission, privacy boundary, audit, and development-safe storage/scanning contracts are retained. Production malware scanning, KMS/HSM custody/rotation, NTP assurance, SIEM/WORM delivery, object storage, backup age-out, and key-destruction/crypto-erasure are external infrastructure controls and are not claimed as deployed.

## P4-E Consolidated Verification

| Gate | Current evidence |
|---|---|
| Spring constructor correction | VERIFIED: explicit `@Autowired` production constructor for `PersonalFileSecurityIntakeService`; no default constructor or optional dependency added. |
| P4/P3 non-Docker regression | 128/128 PASS |
| P4-C focused regression | 58/58 PASS |
| Current lifecycle/integration | 121/121 PASS; historical reproducible P3 baseline remains 120/120 PASS |
| P6 PG16 smoke | 54/54 PASS |
| Clean/isolated PG16 Spring | 8/8 PASS |
| Frontend Vitest | 165/165 PASS across 24 files |
| Frontend TypeScript | PASS |
| Frontend lint | PASS with warnings/no errors |
| Frontend production build | PASS; >500 kB chunk warning is a non-blocking optimization item |
| Backend source/test compilation | PASS |

## RBAC, BOLA, and Scope

Permissions and personnel scope remain backend-authoritative. `SYSTEM_ADMIN` has no implicit security-review, verification, hold, disposition, approval, or execution authority. REGION continues to fail closed. Governance APIs derive actors, scope, document ownership, retention state, and storage identity server-side; no client storage key/path or actor identity becomes authoritative. Newly introduced V138 business permissions have zero automatic role assignments.

## Migration and Safety Register

- Migration head: `V138__epf_retention_hold_disposition_governance.sql`.
- V131 is the original retention-policy foundation; V137 is the security-admission foundation; V138 is governance evidence/workflow.
- V137 SHA-256: `4334E8DBF2B33BF00DE92B4A110A7FEBCAA8A396206BC999593A7B4BF0D0F336`.
- V138 SHA-256: `19E617F73A157076619899017B93E7CA858BE12BF9F5877CE68D1CDB0DC7C217`.
- V137/V138 were not modified during closure.
- Shared database writes: 0. Employee 2801 writes: 0. No commit, push, or deployment.

## Business Confirmation and Infrastructure Register

| Dependency | Status | P4 software blocker |
|---|---|---|
| Retention policy values/type assignment | Configuration/policy confirmation required; fail-closed | No |
| Hold/disposition/executor role assignments | Security-governance confirmation required; unassigned by design | No |
| Privacy notice content/activation | Business configuration required; missing active notice fails closed | No |
| Malware scanner | Production integration/procurement required | No |
| KMS/HSM, KEK rotation, production object storage | Production infrastructure required | No |
| NTP, SIEM, WORM, monitoring, backup age-out/key destruction | UAT/production infrastructure required | No |

## Non-blocking Items and Next Phase

- Frontend main bundle exceeds Vite's 500 kB warning threshold. Recommended future work: route/component dynamic imports, dependency chunk review, and lazy loading of administrative workspaces.
- P4 does not establish UAT or production infrastructure readiness.

`P4_E_CONSOLIDATED_REGRESSION = PASS`  
`P4_SOFTWARE_IMPLEMENTATION = COMPLETE`  
`P4_UAT_INFRASTRUCTURE_READINESS = PENDING`  
`P4_PRODUCTION_INFRASTRUCTURE_READINESS = PENDING`  
`P4_OVERALL_STATUS = SOFTWARE_COMPLETE_BCR_CONFIGURATION_PENDING`

Recommended next activity: **Scope Compliance Matrix before P5 consolidated pre-UAT readiness.** P5 is not started by this closure.

## Formal Programme Transition

`P4 = CLOSED`

The agreed sequence is:

1. **Scope Compliance Matrix** — establish requirement-by-requirement compliance, known scope gaps, HR/BCR/configuration dependencies, integration/infrastructure dependencies, and the documented baseline entering UAT. This is an audit and reconciliation activity; ordinary scope gaps are not remediated during this stage.
2. **P5 Consolidated Pre-UAT Readiness** — establish that the application is technically safe and stable for UAT, reconcile known gaps, prepare the UAT baseline, and distinguish accepted gaps from UAT blockers.
3. **UAT** — execute the approved UAT programme against the established baseline.
4. **Post-UAT remediation and acceptance** — consolidate Scope Compliance Matrix gaps and UAT observations; prioritize and obtain approval for remediation; implement, regress/retest, and proceed to final acceptance/readiness.

## P4-C Schema Design Checkpoint — V138 Draft Only

### Existing structures reused

V131 remains the canonical retention foundation: `retention_policies`,
`RetentionPolicy`, `RetentionCalculator`, existing mode/basis/unit enums, and
the retention policy/version references on `employee_documents`. A forward design
must extend these structures rather than create a parallel policy subsystem.

### Required forward extensions

- A durable retention-policy **revision/application evidence** model is required
  to reconstruct the policy/version, basis date and calculated eligibility that
  governed a document at disposition time. It must permit revision history; it
  must not impose a unique `document_type` rule that prevents revisions.
- A first-class hold model is required. Its target is explicitly constrained by
  schema (document, employee, or a defined policy scope), rather than ambiguous
  nullable target columns. It records basis, reason, authority/owner, placer,
  start/review/expiry, release, optimistic version, and audit correlation. A
  missing or expired authority/configuration fails closed; no indefinite hold is
  invented.
- A disposition request/tombstone and separate purge-attempt evidence model are
  required. Requested/approved/rejected/execution-pending/executing/executed,
  retryable/terminal failure, and hold-cancelled states will be narrowed to the
  minimum concrete state set during implementation. A failed attempt can never
  imply successful purge.

### Governance and idempotency

The maker, checker and technical executor are separate actors. The service layer
must prevent self-approval, use optimistic versions/row locks as appropriate, and
give every execution a server-generated idempotency correlation. The executor must
re-resolve the canonical `EmployeeDocument` and storage key server-side immediately
before calling `DocumentStorageService`; client storage references are never trusted.

### Storage and external boundaries

`DocumentStorageService.purge` is the only application object-purge boundary. It
is idempotent and root-confined but does not decide business authority. Application
object purge, crypto erasure, backup age-out, and external KMS/HSM lifecycle remain
separate evidence categories. No DEK-erasure field or SHA-256 "erasure proof" will
be claimed; if evidence hashing is added it will be named only as execution-evidence
hash and defined accordingly.

### BCR/fail-closed position

BCR-P4-05/06/07 remain unresolved. Unknown retention values create no automatic
purge; unassigned hold/purge authority grants no business action; no external
crypto/backup operation is reported as complete. Production infrastructure absence
does not block the application model, but it is not evidence of external erasure.

### Migration and verification status

The repository migration head is V137 and V138 is currently unused. V137 and every
earlier migration remain untouched. This checkpoint is a design review only: no V138
SQL, entity, controller, service, test, database write, shared `jcihrms` access, or
employee 2801 mutation was performed after the review instruction.

### V138 verification and freeze

Operator-confirmed status: `V138 = VERIFIED_AND_FROZEN`. The forward migration
`V138__epf_retention_hold_disposition_governance.sql` is therefore treated as
immutable input for subsequent P4 entity/service/API work. This record does not
represent a local rerun by Codex; V137 remains unchanged.

### Corrected P4-C schema specification — review draft

The forward model will extend V131 `retention_policies`, not introduce a parallel
policy table. It requires a revision/evidence table keyed to the canonical policy
ID and a document-policy-application record keyed to the canonical `BIGINT`
`employee_documents.id`. The application evidence records policy revision, basis
date, calculated due date and eligibility result. Retention due creates
`DISPOSITION_ELIGIBLE` only; it never authorises storage deletion.

The hold table must use an explicit `target_kind` plus constrained target columns:
`DOCUMENT` requires document only, `EMPLOYEE` requires employee only, and any
future type scope requires document type only. Check constraints reject every other
combination. It records case/reference, basis, reason, authority/owner, placer,
placed/review/expiry timestamps, status, release actor/time/reason, version and
timestamps. An active hold blocks execution as `BLOCKED_BY_HOLD`; it does not
silently cancel a disposition. Expired/released holds require eligibility and
approval revalidation before execution.

A disposition request holds distinct maker, checker and technical executor IDs.
States must support `PENDING_APPROVAL`, `APPROVED`, `REJECTED`,
`BLOCKED_BY_HOLD`, `EXECUTION_PENDING`, `EXECUTING`, `EXECUTED`, retryable and
terminal failure. A maker/checker inequality is enforced in both service logic and
a database check where both IDs are present. A separate execution-attempt table
uses a unique server-generated idempotency UUID, attempt number, actual storage
outcome, safe error category, executor and timestamps. No successful tombstone is
created before `DocumentStorageService.purge(PurgeRequest)` returns success.

Execution reloads the authoritative document/version and rechecks policy evidence,
hold, approval and maker/checker state before resolving its server-owned storage
key. The only established outcome is `APPLICATION_OBJECT_PURGE`: root-confined,
idempotent deletion of the encrypted object without read/decrypt. Crypto erasure,
backup age-out and KMS/HSM lifecycle remain separate external outcomes. Any optional
hash is an execution-evidence integrity hash only, never erasure proof.
