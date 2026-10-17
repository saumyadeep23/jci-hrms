# P1 e-Personal File Verification & Testability Closure Report

## Classification

**P1 = COMPLETE**

The non-database Verify/Reject security scope is covered by deterministic tests and passes. P2 replacement upload, supersession workflow reachability, version history, and capability completion remain explicitly out of scope.

## Scope and accepted baseline inspected

Inspected only the Phase 2C audit; `EmployeeDocument`; `PersonalFileController`; `PersonalFileVerificationService`; `PersonalFileDecisionRequest`; `CurrentEmployeeResolver` production adapter; `RbacSecurity`/`PERSONAL_FILE_VERIFY`; document and employee repositories; `AuditLogRecorder`; the global 409 handler; and focused tests.

The accepted baseline was confirmed: actor identity is server-resolved, subject is `EmployeeDocument.employee`, verification uses `PERSONAL_FILE_VERIFY` plus subject personnel scope, self-decision fails closed, and stale requests use the established conflict contract.

## Exact testability blocker and refactor

**Blocker:** `PersonalFileVerificationService` invoked static `SecurityUtils.currentEmployeeId` directly, and there was no reusable test fixture for a persisted-like `EmployeeDocument` carrying an id and optimistic version.

**Refactor:** injected a narrow `CurrentEmployeeResolver` into the service. Its sole production implementation delegates to the unchanged `SecurityUtils.currentEmployeeId` JWT logic. Added `PersonalFileFixture` under test sources only; it constructs a pending document and supplies persistence-owned fields strictly for non-DB lifecycle tests. No caller-controlled verifier, timestamp, status, or lifecycle bypass was introduced.

## Changed files

- `backend/src/main/java/in/gov/jci/hrms/security/CurrentEmployeeResolver.java`
- `backend/src/main/java/in/gov/jci/hrms/security/SecurityUtilsCurrentEmployeeResolver.java`
- `backend/src/main/java/in/gov/jci/hrms/service/PersonalFileVerificationService.java`
- `backend/src/test/java/in/gov/jci/hrms/testsupport/PersonalFileFixture.java`
- `backend/src/test/java/in/gov/jci/hrms/service/PersonalFileVerificationServiceTest.java`
- `backend/src/test/java/in/gov/jci/hrms/controller/PersonalFileVerificationControllerTest.java`

## Test execution and results

The normal `backend/target` output was locked by another local process. It was neither deleted nor modified. A temporary isolated Maven output directory was used for the successful run, and the normal `pom.xml` configuration was restored immediately afterward.

Commands executed from repository root:

```powershell
mvn -f backend/pom.xml -Dtest=PersonalFileVerificationServiceTest,PersonalFileVerificationControllerTest,RbacSecurityTest test
```

The final isolated run compiled 1,457 production sources and 291 test sources, then passed **25 tests**: 4 controller, 8 RBAC, and 13 verification-service tests. **Failures: 0; errors: 0; skipped: 0.**

## Security matrix results

| Area | Result | Evidence |
|---|---|---|
| Authentication | PASS | Anonymous verify/reject return 401; missing actor mapping fails closed in service. |
| Permission and SYSTEM_ADMIN non-bypass | PASS | Calls deny when `PERSONAL_FILE_VERIFY` scoped authorization is false. |
| Personnel scope and REGION fail-closed | PASS | Out-of-scope verifier is denied; existing RBAC test proves REGION always denies. |
| Actor/subject separation and self-decision | PASS | Actor derives from resolver; document subject cannot become actor; self-decision is denied. |
| Lifecycle | PASS | Pending verifies/rejects; repeated decision is rejected by entity lifecycle. |
| Optimistic concurrency | PASS | Stale expected version throws the established conflict and controller returns 409. |
| Server authority | PASS | Request DTO exposes only expected version plus safe remarks/reason; tests assert server-derived actor and decision outcome. |
| Rejection | PASS | Blank reason is rejected; rejected document remains non-current. |
| Audit | PASS | Successful decisions record actor, subject context, document/action/status, with no content hash or storage path in audit context. |
| BOLA/IDOR | PASS | Authorization is re-evaluated against `EmployeeDocument.employee`; changing the document id does not alter the resolved actor. |

## Safety and deferred work

- P2C-DB-01 = **BLOCKED_BY_EXECUTION_ENVIRONMENT** (known Docker named-pipe access blocker; not retried).
- Shared DB writes = **ZERO**.
- Employee 2801 writes = **ZERO**; only in-memory test identifiers were used.
- Frozen migrations V121-V134 modified = **NO**.
- Secrets exposed = **NO**.

Unresolved work is P2 only: replacement upload, reachable supersession, version history, and capability-model completion. PostgreSQL migration, constraint, atomicity, and real-race validation remain deferred to the database-dependent package when P2C-DB-01 is available.

## P2 handover

P2 can build replacement upload/version allocation and history on the verified actor, scope, lifecycle, optimistic-version, and audit foundations. It must retain server-owned version identity and use forward-only migrations if schema work becomes necessary.
