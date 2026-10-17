# Phase 2C dependency and testability audit

## Executive summary and safety

Phase 2C is **PARTIAL**. This audit changed no production source, tests, or migrations. Shared database writes and Employee 2801 writes are zero. P2C-DB-01 (PostgreSQL 16 Testcontainers) is blocked by Docker Desktop named-pipe access and remains mandatory.

## Component inventory and dependency graph

`Authentication -> SecurityUtils.currentEmployeeId -> EmployeeRepository -> RbacSecurity -> subject-employee scope -> EmployeeDocument lifecycle -> AuditLogRecorder`.

`DocumentUploadService -> DocumentStorageService -> LocalStorageServiceImpl -> DocumentVaultCrypto`; the vault test already proves AES-GCM round-trip and tamper/wrong-key failure.

`DocumentType + DocumentVisibilityRule -> PersonalFileService -> metadata/preview/download`; policy is partly centralized in `PersonalFileService`. Configuration is in `PersonalFileConfigurationService` and controller. `PersonalFileVerificationService` exists; replacement, supersession, history, and capabilities are not implemented.

## Authentication, RBAC, and scope

`ApplicationUser.employee` maps application identity to `Employee`; application-user, employee, and employee-code identifiers are distinct. Phase 2C verification resolves the actor via `SecurityUtils.currentEmployeeId(Authentication)` then `EmployeeRepository.findById`; missing mapping fails closed. `RbacSecurity.hasPermissionInScope` is canonical and fails unresolved `REGION` closed. Permissions: configuration (`PERSONAL_FILE_*_ADMIN`), view/upload, and unassigned `PERSONAL_FILE_VERIFY`. SYSTEM_ADMIN has no hard-coded content or verification bypass.

Static principal extraction is **T3** (testability refactor recommended): inject a small current-employee resolver or use Mockito static mocking. Repositories/RBAC/audit are **T2** mockable.

## Lifecycle and fixtures

`EmployeeDocument` has V133 PENDING/VERIFIED/REJECTED, actor/time/remarks, chain/version/current/supersession fields and `@Version`. Public construction supports ordinary documents; legitimate lifecycle fixtures need service lifecycle calls or a narrowly scoped test factory. Reflection is currently required to construct persisted-like IDs/version/chain state in pure unit tests. V133 PostgreSQL/JPA validation is **T6 BLOCKED_BY_P2C_DB_01**.

## Vault, storage, retention, configuration

Vault crypto is **T1** and already tested. Local storage with a temporary directory is **T4** and can proceed without PostgreSQL. Upload/list/preview/download need mocks plus filesystem integration. Retention calculator is **T1**; expiry is non-destructive. Configuration service is **T2** for validation/audit and **T6** for persistence/concurrency. Holds exist as schema foundation only.

## Implementation gaps

1. Verify/reject REST DTOs and endpoints.
2. Focused verification unit tests (static actor seam is the immediate obstacle).
3. Replacement/version allocation, supersession, and history services.
4. Central server-derived capabilities.
5. Employee/HR ePF workspaces, queue, and controlled viewer.
6. API/BOLA and workflow-evidence integration coverage.

## PostgreSQL-only deferred tests

Flyway V131-V134, JPA mapping, legacy-row compatibility, partial unique chain/current indexes, real optimistic races, transactional supersession, and rollback are **BLOCKED_BY_P2C_DB_01**. H2 and shared `jcihrms` are not substitutes.

## Test readiness matrix

| Area | Status | Test class | Current blocker |
|---|---|---|---|
| Vault crypto | implemented/tested | T1 | none |
| Storage/upload | implemented | T4 | temp fixture |
| Content policy | partial | T2 | policy fixtures |
| Verification/rejection | implemented, untested | T2/T3 | actor fixture/static seam |
| Configuration/retention | implemented, untested | T2/T6 | DB persistence deferred |
| Version/supersession/history | missing | T8 | implementation missing |
| Capabilities/UI/viewer/queue | missing/partial | T8/T5 | implementation missing |
| BOLA/API | partial | T2/T6 | endpoint and DB suite |

## Recommended test waves

1. **Wave 0 (now):** introduce a minimal injectable current-employee resolver or approved static-mocking convention, plus a legitimate `EmployeeDocument` test factory.
2. **Wave 1 (now):** entity transition and verification-service unit tests, RBAC/scope/audit mocks.
3. **Wave 2 (now):** vault/local-storage temporary-directory and content-policy tests.
4. **Wave 3:** configuration validation and retention calculator unit tests.
5. **Wave 4:** implement and test versioning/capabilities/API/UI.
6. **Wave 5 (deferred):** P2C-DB-01 migration, constraint, concurrency, and integration tests.

## Final classification

Phase 2C remains **PARTIAL**. Recommended immediate action: Wave 0—establish the smallest safe actor-resolution and document-fixture test seam before writing verification service tests.

## POST-LIFECYCLE-IMPLEMENTATION DELTA AUDIT — 2026-09-24

### Findings superseded by implementation

The earlier statements that verify/reject DTOs and REST endpoints were missing are **SUPERSEDED_BY_IMPLEMENTATION**. `PersonalFileDecisionRequest` accepts only expected entity version and safe remarks/reason; it has no fields for status, actor, decision time, chain/version identity, current flag, or supersession state. `PersonalFileController` routes verify/reject to `PersonalFileVerificationService`; the service resolves the actor from the authenticated principal, resolves the subject from `EmployeeDocument.employee`, rejects a missing actor and self-decision, checks `PERSONAL_FILE_VERIFY` in the subject's scope, checks expected version, performs the entity transition, flushes, and records safe audit context. `ConcurrencyConflictException` uses the existing 409 handler.

`RbacSecurity` remains the authoritative DB-backed scope evaluator. SELF, OFFICE, HO, and ALL_JCI are evaluated against the subject employee; REGION always denies. Configuration/content permissions and SYSTEM_ADMIN have no hard-coded substitute for `PERSONAL_FILE_VERIFY`.

Initial governed upload now creates a server-generated logical UUID, version number 1, PENDING lifecycle state, and non-current state. Client upload parameters cannot select lifecycle/version identity. V131 through V134 were inspected unchanged.

### Current lifecycle semantics

First upload is PENDING and becomes current only when verified. The verification service is `@Transactional`; before verifying a document in a known logical chain it locates an existing current version and marks that version superseded, then marks the selected document VERIFIED/current and flushes. This is an **application transaction boundary**, not executable proof of PostgreSQL atomicity.

There is no replacement-upload operation that creates V2 in V1's logical chain. Consequently the intended V1-current/V2-pending, reject-V2, one-pending-replacement, N+1 allocation, and version-history behaviours are **NOT_IMPLEMENTED**, rather than verified lifecycle behaviours. The service's supersession branch is present but has no supported replacement entry point. PostgreSQL ordering/constraint/race guarantees remain **BLOCKED_BY_P2C_DB_01**.

### Capability/content findings

Capabilities are **PARTIALLY_CENTRALIZED** in `PersonalFileService`: metadata, preview, download, lifecycle state and a few static flags are returned. The list path supplies `verifier=false`, so `canVerify` and `canReject` are always false; the calculation does not incorporate the authenticated principal's verification permission/scope, confidentiality, content mode, current/superseded state, or replacement permission. This is a functional gap, not authority bypass: preview/download/verify/reject endpoints independently re-authorize and do not consume client capability values.

Metadata/preview/download use visibility rules and scope at the controller/service boundary, and DTOs omit storage paths and vault material. Confidentiality and special content-mode semantics (including IN_APP_ONLY, METADATA_ONLY, and NO_SELF_ACCESS) are not represented in the current domain policy and therefore remain **STILL_APPLICABLE** implementation gaps.

### Audit and testability

Verify/reject audit records operation name, old/new status, subject employee id, actor employee id, chain id, version number and safe remarks. It excludes binary, storage, and vault secrets. Supersession has no distinct audit event; it is only implicit in the verification audit context.

The static `SecurityUtils.currentEmployeeId` seam and missing persisted-document fixture remain **STILL_APPLICABLE**. `EmployeeDocument` has legitimate lifecycle methods, but unit fixtures cannot establish realistic id/version/chain/current state without reflection. Therefore verify-service and supersession unit testing are **REFACTOR_REQUIRED**; controller authorization tests can be written immediately with existing mock MVC conventions.

### Immediate focused test matrix

| Requested cases | Classification | Count |
|---|---|---:|
| Client-owned-field rejection/absence; verify/reject endpoint authorization; stale endpoint 409; server-derived response fields; endpoint reauthorization | EXECUTABLE_NOW_NON_DB | 6 |
| Verify/reject actor, scope, self, permission, state, stale, audit, BOLA, and upload identity cases | REQUIRES_SMALL_TESTABILITY_REFACTOR | 23 |
| Pending/verify/reject replacement lifecycle cases | REQUIRES_MISSING_IMPLEMENTATION | 3 |
| Flyway/JPA/legacy rows/partial unique indexes/real races/atomic switch/rollback | BLOCKED_BY_P2C_DB_01 | 9 |

The prior “verification/rejection missing” and “capabilities missing” findings are respectively **RESOLVED** and **SUPERSEDED_BY_IMPLEMENTATION**; the capability finding is now narrowed to partial/incomplete derivation. Replacement, history, special content modes, and the fixture/actor seam remain applicable.
