# Release 11 — Workforce Separation and Vacancy Release

## Frozen scope and lifecycle

Release 11 supports only `RETIREMENT`, `RESIGNATION`, `TERMINATION`, `DEATH`, and
`DEPUTATION_OUT`.  A separation request follows `DRAFT → SUBMITTED → APPROVED →
EFFECTIVE → COMPLETED`; maker-checker outcomes may be `RETURNED`, `REJECTED`,
`WITHDRAWN`, or `CANCELLED` only when the transition is valid.  Every request names
one employee, the active substantive post at the effective business date, a supported
reason, and mandatory evidence/reference.

## Boundaries and ownership

POST-07 remains the sole owner of substantive incumbency closure and Post Master seat
release.  Release 11 asks POST-07 to perform an idempotent release; it never updates
`post_master` or `post_incumbency` directly.  The existing committed POST-07 movement
event is consumed by POST-09, which remains the downstream authority.  The same seat
is retained and becomes `VACANT`; it is never recreated or auto-assigned.

Release 09 promotion and Release 10 recruitment behaviour are read-only boundaries.
This release does not implement pension, gratuity, PF, leave encashment, final payroll,
full-and-final settlement, clearance, asset recovery, replacement/recruitment,
redeployment, succession, promotion, sanctioned-strength, or leave/attendance/APAR/
seniority/disciplinary/document-return changes.

## Access, audit, and UI

All permissions are resolved from persisted RBAC through `/auth/me`; token role claims
are not trusted.  A maker cannot approve their own request.  Immutable timeline rows
record actor, database-resolved role, IST timestamp, reason, effective date, evidence,
correlation key, employee/post identifiers, action, and before/after snapshots.
Timeline and diagnostics reads are RBAC-protected and side-effect-free.

The Workforce/Post Management UI provides draft/submit, reason and evidence entry,
checker actions, effective/completed and released-seat state, next action/failure
reasons, and the immutable timeline.

## Mandatory acceptance

Validation uses only disposable Testcontainers PostgreSQL: clean V162 Flyway plus
Hibernate validation; all five straight-through reasons; persisted RBAC and
maker-checker; fail-closed no-partial-write cases; retry idempotency; cross-domain
non-mutation; and TypeScript, production build, and focused Separation page tests.
