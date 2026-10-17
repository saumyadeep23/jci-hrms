# Release 10 — Workforce: Recruitment Requisition and Appointment

**Status: CLOSED — operational schema released on 2026-10-04.**

Flyway V161 is recorded `SUCCESS` on operational `jcihrms`, with zero failed
Flyway rows. The repository's validate-only Flyway/Hibernate profile passed at
schema version 161. The migration introduced recruitment schema and RBAC
configuration only; it created no recruitment, appointment, joining, employee,
incumbency, payroll, leave, attendance, APAR, or seniority business records.

## Frozen scope

Release 10 implements only the auditable recruitment-to-joining vertical path for an
existing vacant sanctioned seat or a new sanctioned seat created through the existing
Post Management maker-checker workflow. It excludes applicant tracking, interviews,
offers, onboarding documents, probation, workforce forecasting, promotion/R&P changes,
and payroll redesign.

## Lifecycle

`DRAFT -> SUBMITTED -> APPROVED -> APPOINTED -> JOINED` is the successful path.
Requisitions can be `RETURNED`, `REJECTED`, `CANCELLED`, or `EXPIRED`; appointments can
be `CANCELLED` or `EXPIRED`. A joining operation is idempotent and terminal after the
first successful POST-07 activation.

## Ownership and controls

The requisition stores an immutable snapshot of the selected seat or sanctioned group,
hierarchy facts, and business date. Existing-seat validation rejects missing, occupied,
frozen, abolished, promotion-reserved, drifted, invalid-group, and ambiguous facts using
stable reason codes. New-seat approval submits a controlled Post Creation Request; it
never writes `post_master` directly. Capacity is revalidated at approval.

Recruitment permissions are database-backed and resolved by `/auth/me`. Makers cannot
approve their own requisition or appointment. Joining uses the established POST-07
executor/separation controls. Every state action appends an immutable IST audit event
with actor, database-resolved role, correlation/idempotency key, references, snapshot,
and evidence. Read-only preview, timeline, and diagnostics endpoints have RBAC and no
side effects.

## APIs and UI

The Workforce/Post Management surface provides requisition creation, existing-seat and
new-seat modes, capacity/seat preview, approval, appointment, joining, status/failure
detail, and timeline. The UI only enables actions granted by authoritative `/auth/me`
permissions and explains the next permitted action.

## POST-07 / POST-09 boundary

Joining does not write `post_master` or `post_incumbency`. It creates and executes a
POST-07 `JOINING_POSTING` request; POST-07 remains the exclusive source of substantive
occupancy and emits the committed EFFECTIVE event. POST-09 remains the authoritative
exactly-once downstream consumer. Joining replay creates neither another movement nor
incumbency, terminal audit event, or downstream effect.

## Acceptance suite

1. Clean Flyway V161 application and Hibernate schema validation on Testcontainers.
2. Existing vacant-seat requisition -> approval -> appointment -> joining.
3. New-seat-within-capacity through approved Post Management creation -> appointment -> joining.
4. Failure matrix: no capacity; occupied, frozen, abolished, reserved, missing, ambiguous, drifted, invalid-group, invalid-hierarchy facts.
5. Database-backed RBAC, maker-checker, and self-approval denials.
6. Duplicate appointment and joining replay/idempotency.
7. POST-07 incumbency correctness and exactly-once POST-09 processing contract.
8. No mutation of historic/finalized payroll, leave-route snapshots, attendance, APAR, seniority, Release 09 promotion data, or unrelated routing.
9. Frontend permission, status, capacity/seat preview, rejection reason, timeline, and no-access component tests.
10. TypeScript check.

## Deliberately deferred

Applicant tracking, interview scoring, offer negotiation, onboarding documents,
probation, workforce forecasting, promotion/R&P rules, and payroll redesign remain for
later releases.
