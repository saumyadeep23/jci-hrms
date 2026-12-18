# Combined CL → RH → CL application — UAT, 4 November 2026

## Employee workflow

Open Leave Management → Combined CL + RH → Entire absence period. Choose overall From/To dates and an eligible notified RH within the period, enter a reason and optional outstation details, then preview. The server derives every day and leave segment. Review the breakdown and acknowledge it before submitting the complete request.

For 6–10 November 2026 at an HO/RO without roster overrides, RH Govardhan Puja on 9 November produces CL on 6 November (1), weekly offs on 7–8 November (0), RH on 9 November (1), CL on 10 November (1). Total: 2 CL + 1 RH. Submission checks eligibility and both balances again. No employee leave was submitted during this implementation.

## Group lifecycle and accounting

New requests use the existing group_application_id plus server-owned, versioned category_details metadata (CL_RH_PERIOD_V1). The lowest segment ID is the stable LV- reference. Existing legacy pairs retain their independent lifecycle. No schema migration is required.

New creation and submission are one transaction. Every group lifecycle action locks all segments in ID order, verifies group integrity/status/assignee consistency, and acts on the complete group, including requests addressed to a child segment. Each type retains its own balance row and reservation/debit. Submission snapshots routes using the overall start date and rejects differing authority routes atomically. Forward, sanction, reject and withdraw execute all segments together; no partial commit is allowed. Independent conversion/edit of new combined segments is rejected.

Inbox, counts, outbox, ESS history and sanction history display one aggregate entry. The employee lookup, routing history and review drawer show the segment/calendar breakdown. Review context totals all CL/RH debits, excludes all own segments from other-team overlap counts and projects availability across the whole absence. Link Officer requirements use aggregate leave days and one designation covering the full period. Outstation permission is attached to the aggregate anchor only.

CL working days now use the employee roster and location-applicable gazetted holidays; optional RH and other-state holidays are not automatically excluded from standard CL. Requests are full-day, contain one notified RH, are limited to 31 calendar days and stay within one leave year. Special CL/classic prefix/suffix drafting remains available via the classic form.

## API

POST /api/leave-applications/combined/period/preview
POST /api/leave-applications/combined/period

Fields: startDate, endDate, rhHolidayId, reason, and existing optional outstation details. Identity is resolved from the authenticated principal, not an employee selector. Existing group mutation endpoints dispatch by their selected segment ID and apply to the entire new group.

## Validation and deployment

114 backend tests passed, including seven transaction/integration tests against a temporary password-protected PostgreSQL instance on loopback port 55439 with schema only and synthetic fixtures. Tests prove rollback of last-segment submission/sanction/forward failures, grouped accounting, one inbox entry, withdrawal/rejection and principal-bound API access. The temporary database was stopped and its password file removed. 43 frontend tests, TypeScript, lint, whitespace checks and production builds passed.

UAT artifacts: backend/target/hrms-backend-0.1.0-SNAPSHOT.jar and frontend/dist.
Rollback artifacts: backups/combined-cl-rh-period-20261104/.
Build artifacts: backend/target-combined-period-release/ and frontend/dist-combined-period-release/.

A rollback to a backend predating this feature must account for any new managed groups submitted after release: older code does not enforce their atomic lifecycle. Do not process those groups through the older backend.
