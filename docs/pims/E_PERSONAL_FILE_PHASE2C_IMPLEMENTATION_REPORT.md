# PIMS Phase 2C — e-Personal File implementation report

## Current implementation state

### Lifecycle/security continuation

- V134 adds `PERSONAL_FILE_VERIFY` without granting it to administrative roles.
- `PersonalFileVerificationService` enforces authenticated principal, explicit scoped permission, self-decision denial, PENDING-only transitions, expected optimistic version, server-owned actor/time, audit, and verified-current supersession.
- `PersonalFileController` exposes authenticated verify/reject endpoints. Decision DTOs do not accept status, actor, timestamp, logical-chain, version-chain, or current/supersession fields.
- `EmployeeDocument` owns lifecycle state changes and server-generated logical version identity. No ordinary endpoint overwrites a verified object.
- Response capabilities are server-derived hints; endpoints continue to enforce RBAC, scope, visibility, and action checks.

P2C-DB-01 remains **BLOCKED_BY_EXECUTION_ENVIRONMENT**. Flyway/JPA/PostgreSQL constraints and real DB concurrency have not been claimed as verified. The post-lifecycle delta audit additionally confirms that replacement upload and version history are not yet implemented, and that response capabilities are only partially derived (verification capability flags are not principal-aware).

This continuation established the forward-only database governance foundation in `V131__pims_epersonal_file_governance.sql` and the first governed content lifecycle in `V132__pims_epersonal_file_content_permissions.sql`.

- Database-driven visibility: normalized `document_visibility_rules` supports actor class and separate metadata, preview, and download decisions.
- Database-driven retention: reusable `retention_policies` supports finite/permanent modes, controlled period units and supported calculation bases.
- Historical safety: the employee document table has policy id/version fields; legacy records remain unclassified and restricted.
- Confidentiality: NORMAL_HR, RESTRICTED_HR, and HIGHLY_CONFIDENTIAL are controlled values.
- Configuration boundary: four DB-backed `PERSONAL_FILE_*` configuration permissions are granted to SYSTEM_ADMIN; no content, verification, or confidential-read permission is granted.
- Retention calculation: `RetentionCalculator` has no destructive action and returns a configuration exception for an unavailable basis date.
- Governed content API: `POST/GET /api/v1/employees/{employeeId}/personal-file` plus policy-gated preview/download.  It validates the active document-type rule, checks magic bytes, records SHA-256 provenance, snapshots the retention-policy version, and denies access when no matching visibility rule exists.
- Vault boundary: local binary storage uses AES-256-GCM when `HRMS_DOCUMENT_VAULT_KEK_BASE64` is injected. `HRMS_DOCUMENT_VAULT_KEK_ID` is an identifier only; staging/prod refuses to start without a valid 32-byte key. Legacy plaintext objects remain readable for controlled migration.

## Remaining Phase 2C blockers

The full Phase 2C implementation is **PARTIAL**. The following are not yet implemented: configuration CRUD with audit, document-type administration UI, employee e-Personal File UI, document verification/version supersession workflow, and focused content-access/retention test suites. Content permissions are seeded but intentionally **unassigned**: security administration must attach them to approved scoped roles after the classification matrix is approved. Backend compilation is verified using an isolated output directory because the normal `backend/target/classes/application.yml` remains externally locked.

MALWARE SCANNING = NOT_IMPLEMENTED_INFRASTRUCTURE_CONFIRMATION_REQUIRED.
