# Leave review context — UAT implementation, 3 November 2026

Implemented in the real Sanction / Forwarding Workbench drawer at `/leave-approvals`.

## Team overlap and availability

Team scope is current employees in the applicant's department AND posted office (same DPC, otherwise same RO, otherwise unassigned/HO office grouping). Included statuses: ACTIVE, ON_PROBATION, ON_LEAVE. Daily schedule comes from the existing shift/weekly-off resolver and applicable gazetted holidays. Approved and pending overlaps are deduplicated by employee and session. Half-days count as 0.5 person-days. Counts exclude the applicant; projected availability includes the applicant's requested leave. Pending requests are presented as a separate hypothetical scenario. Other attendance/absence categories and historical staffing changes are not represented.

The API discloses aggregate counts only, without colleagues' identities, leave types, reasons or documents. Warning threshold defaults to more than one other approved colleague per day. It is advisory, not a sanction rule. Configure via `hrms.leave.review.concurrent-leave-threshold` (environment: `HRMS_LEAVE_REVIEW_CONCURRENT_LEAVE_THRESHOLD`). Seven-day pages are bounded to within 366 days of the application span. The panel refreshes every 60 seconds and offers manual refresh.

## Prefix / suffix

Contiguous non-working days immediately before/after the leave period are derived from the applicant's roster and applicable state/national gazetted holidays. Restricted holidays do not automatically become days off. Each side is capped at 31 days, with a cap indicator. This is calendar context: it neither changes debitable days nor grants prefix/suffix or station permission.

## Applicant balance projection

Read-only snapshot of the start-year balance accounts. Uses the shared accounting rule for the reservation/sanction target: COMMUTED debits 2x requested days from HPL; NON_DEBIT and ADVANCE_HPL do not debit current balances. Unified pools include available buffer. Existing pending reservations are not deducted twice: sanction converts held days to used days, normally leaving available balance unchanged. Reconciliation-required, missing balance and detectable inconsistent-reservation states return unavailable projections rather than invented balances. Availability is a current snapshot, without future accrual assumptions; sanction still performs its existing authoritative checks.

## API and access

`GET /api/v1/leave-workbench/leaves/{id}/review-context?from=YYYY-MM-DD`

Restricted by the existing current-assignee check. Callers cannot choose an arbitrary applicant or department. Read-only repeatable-read snapshot, no new schema migrations or balance mutations.

## Verification and release

69 backend tests passed (review context service/security plus existing leave and commuted lifecycle tests). 18 frontend tests passed (context panels, live drawer, decision support and workbench). TypeScript, lint, isolated backend package and production frontend build passed. UAT backend restarted successfully; health UP and workbench HTTP 200. No real leave decision was submitted during validation. Authenticated visual acceptance requires an officer's UAT session.

Previous backend/frontend release: `backups/leave-review-context-20261103/`.
Current UAT backend: `backend/target/hrms-backend-0.1.0-SNAPSHOT.jar`.
Isolated release artifacts: `backend/target-review-context-release/` and `frontend/dist-review-context-release/`.
