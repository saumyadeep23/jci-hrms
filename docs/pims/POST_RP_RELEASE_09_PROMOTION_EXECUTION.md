# Release 09 — R&P Promotion Order Execution

**Status: CLOSED — deployed to operational `jcihrms` on 2026-10-03.**

Flyway V159 and V160 are recorded `SUCCESS`, with zero failed Flyway rows.
The deployment was validated with the repository's validate-only Flyway/Hibernate
profile. Promotion-order, reservation, and audit tables were empty immediately
after deployment; no employee, post-incumbency, payroll, leave, attendance, APAR,
or seniority business data was created or changed by the release.

V160 required an unapplied-source correction before deployment: legacy views
depending on `post_master.vacancy_status` are recreated safely when that legacy
schema shape exists. The amended migration passed clean disposable PostgreSQL
Flyway/Hibernate validation before operational application.

## Lifecycle

An order moves from `DRAFT` to `SUBMITTED`, `APPROVED`, and `EXECUTED`. A draft or submitted order may be withdrawn by its maker; an approved order may only be cancelled before execution with an auditable reason. The maker may neither approve nor execute their own order. Every transition is append-only audit evidence and execution accepts a caller idempotency key.

## Panel and seat controls

An order references one approved, unexpired Release 08 panel entry. Main entries retain their frozen target seat or target group. Reserve entries require a newly-qualified vacancy and cannot silently take another seat. Revalidation checks candidate identity, panel status/expiry, authoritative seniority reference, allocation, effective date, and live post drift. Inactive, frozen, occupied, identity-changed, wrong-group, or unavailable seats produce explicit reason codes and an exception/reallocation record; no automatic replacement occurs.

## Execution and consequences

Execution delegates exclusively to the established POST-07 movement/incumbency workflow. Release 09 never writes Post Master or incumbency tables directly. After the committed movement, POST-09 payroll integration is invoked idempotently. Existing finalized-payroll and mid-month split rules remain authoritative. Historic leave-route snapshots remain immutable; future route resolution follows the effective hierarchy. Attendance, APAR, DOA, and leave logic are not otherwise changed. Seniority is never updated directly; only an approved integration/audit signal is emitted.

## Transaction, time, and recovery model

The order orchestrator is the outer execution boundary. It calls the transactional POST-07 bridge; a failed bridge rolls back movement, incumbency, reservation consumption and the seniority signal together. Only after that rollback does the independent `REQUIRES_NEW` failure logger retain a retryable failure and one immutable audit event. Replay observes persisted order state and idempotency keys, so an executed order has no second movement, incumbency, payroll consequence, outbox signal, or terminal audit event.

Production business time is `Asia/Kolkata`. Deferred orders remain `APPROVED_PENDING_MOVEMENT` with their exact target in `RESERVED_FOR_PROMOTION` until the IST due boundary. The deferred worker uses the same orchestration path as immediate execution. The expiry worker is idempotent: it expires eligible unexecuted orders, releases only their own reservation, and records `EXPIRED` plus `RESERVATION_RELEASED` once.

## Target, reserve draw, audit, and outbox

Target eligibility is resolved from the exact selected post and effective-date facts: active identity, vacancy state, effective sanctioned-group assignment, frozen case scope, drift, and reservation ownership. Where no exact target is supplied and more than one otherwise-eligible seat exists, resolution must fail as `AMBIGUOUS_TARGET`; it never infers a seat from employee profile data.

A reserve draw uses frozen vacancy snapshots to establish the primary boundary, requires a genuine unconsumed reserve entry, one authorized trigger and competent-authority evidence, then creates only a normal order/reservation. It creates no incumbent or downstream domain data. The audit timeline is append-only and DTO-only: actor and exact database-resolved role, IST instant, case/order/target context, idempotency/correlation identifiers, and immutable before/after detail payloads are retained. The seniority outbox is emitted only in the successful movement transaction.

## Tests

Disposable PostgreSQL/Testcontainers tests cover main and qualifying-reserve execution, expired panels, maker-checker controls, every drift reason, retry idempotency, source/target incumbency, one-time payroll integration, immutable historic leave snapshots, no cross-domain mutation, DB-backed RBAC, schema validation, and the permission-gated UI.

## Deployment checklist

1. Review and approve the forward migration in the release bundle; do not modify V1–V159.
2. Back up and change-control the production deployment separately.
3. Apply the migration only with explicit operational approval.
4. Verify RBAC grants and POST-07/09 service health.
5. Run drift preview before executing each approved order and retain its audit trail.
