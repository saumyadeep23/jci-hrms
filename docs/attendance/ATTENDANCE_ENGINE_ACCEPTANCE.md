# Attendance Engine Acceptance — Attendance / Leave / Payroll Boundary

Migration: **V120** (forward-only; V1–V119 and B117 untouched). Evidence: disposable `jcihrms_it_*` Testcontainers only; the shared `jcihrms` database received no migration, punch, fixture or cleanup write.

**Ownership rule (unchanged, now enforced in code).** Attendance decides the authoritative daily result and its pay consequence. Leave decides entitlement, sanction, pay consequence and debit/credit. Payroll consumes the finalised snapshot and never reinterprets punches, shifts, lateness, holidays, weekly offs, leave eligibility/debit, condonation or regularization.

**Payroll attendance period = the 26th of the previous month through the 25th of the payroll month** (August 2026 = 26-Jul-2026..25-Aug-2026), derived only by `PayrollAttendancePeriod` (`PayrollComputationService.deriveCycleDates` delegates to it).

---

## 1. Identity (authenticated principal)
A punch, an offline batch, a face enrolment and an identity-cache request take the employee **only** from the JWT `employee_id` claim. `MobilePunchRequest.employeeId` is not identity: a value that differs from the principal's is refused **403 for every role** (HR_ADMIN, SYSTEM_ADMIN and SUPER_ADMIN included — there is no on-behalf path); a principal with no employee identity gets 400. The service re-checks the same rule (defence in depth). Regression: `MobilePunchControllerTest` (17), `MobilePunchServiceTest`, `AttendanceEngineSecurityIT`.

## 2. Facial identity — ENGINE CONTRACT COMPLETE; EXTERNAL BIOMETRIC PROVIDER / MODEL ACCEPTANCE PENDING
Flow: enrolment (`POST /api/attendance/identity/face/enrol`, own template only) → template storage (`employee_face_templates`, float32 embedding, versioned, one ACTIVE per employee, previous versions REVOKED not deleted) → capture (on device) → comparison (cosine similarity of the submitted probe embedding with the enrolled template) → threshold (`FACE_MATCH_THRESHOLD`, DB policy, default 0.85) → accept / reject → audit. No raw face image is received, stored or logged; the server keeps only the template. Malformed base64, wrong length/dimension (32..2048), non-finite or all-zero vectors, dimension mismatch, or a missing template **fail safe** (never MATCHED). `FACE_VERIFICATION_REQUIRED` (default `false`) makes a missing probe / missing template a rejection; a probe that is supplied must always match. Nothing biometric appears in ordinary API responses, punch rows, audit events or logs (asserted in `PunchPipelineIT`). HR can only revoke (`ATTENDANCE_FACE_REVOKE`, by employee code) — nobody can view a template.
*Not accepted here:* the embedding model's accuracy, liveness / anti-spoofing and FAR/FRR — provider concern (see §23). Template-at-rest protection is the database/KMS encryption of the deployment (infra), not application-level.

## 3. Registered device identity
`registered_devices` (existing: PENDING_APPROVAL → APPROVED → REVOKED, unique per employee + identifier) is now consulted on every punch. A device is trusted only when it is registered to **this** authenticated employee **and** APPROVED (`registered_device_id` is stored on the punch). REVOKED → always `DEVICE_REVOKED`. PENDING / unknown / another employee's identifier → `DEVICE_NOT_APPROVED` / `DEVICE_NOT_REGISTERED` when `DEVICE_BINDING_REQUIRED` (default `false`), otherwise the punch is accepted but **FLAGGED_FOR_REVIEW** (`UNREGISTERED_DEVICE` / `DEVICE_PENDING_APPROVAL`) — never trusted. Nothing reveals that another employee's device exists. The web punch page now sends the registered browser identifier and a per-attempt `clientUuid`.

## 4. Local identity cache
`GET /api/attendance/identity/cache?deviceId=` (the only endpoint returning template bytes; no-store; audited). Key = (authenticated employee, own APPROVED device, template version) → `cacheVersion` `t<version>-d<deviceRow>`; minimum data (template, version, expiry — no employee id/code, no image); expiry `IDENTITY_CACHE_TTL_HOURS` (72); refresh = new template version → new key; invalidation = revoked/unapproved device, revoked template or employee not in service → refusal, and the sync response carries `cacheAction` `WIPE` (revoked device / inactive employee) or `REFRESH` (face problems); sign-out / device reassignment = client wipes, another employee needs their own registration + approval. The server stays authoritative: **every punch is re-verified server-side at sync**.

## 5. Offline punch queue
Event = stable client UUID (idempotency key), captured timestamp, client UTC offset, punch type, coordinates/accuracy, device identifier + device sequence, optional face probe. No employee field, no secret, no image. Stored server-side as immutable evidence (`mobile_punches`: `client_uuid`, `client_captured_at`, `server_received_at`, `clock_skew_seconds`, `client_utc_offset_minutes`, `device_sequence`, `source`, `verification_result/score`, `suspicion_flags`, `rejection_code`); a trigger forbids DELETE and any change of the evidence columns.

## 6. Synchronisation and idempotency
`POST /api/attendance/punch/sync` — at-least-once transport, idempotent processing, one transaction per event (`PunchSubmissionService`): duplicate retry / retry after a timeout that succeeded → `DUPLICATE_IGNORED` with the **original** punch; out-of-order and old-after-new events are attributed by their own captured time; partial batch failure never blocks neighbours; rejected events are stored (`REJECTED`, stable code) and returned, never dropped; stale/revoked device, inactive employee, impossible clock → stable codes; a batch larger than `MAX_BATCH_SYNC_SIZE` is refused. `PROCESSING_ERROR` is the only retryable rejection (event stays queued on the device). Punches landing in a finalised period are accepted as evidence and raise the canonical correction requirement (§16). Tested in `PunchPipelineIT`.

## 7. Clock trust
Client timestamp, server receipt, skew and device sequence are recorded; suspicious events are **flagged, never rewritten**: `CLOCK_SKEW` (online, > `CLOCK_SKEW_FLAG_SECONDS` = 300), `FUTURE_TIMESTAMP`, `SEQUENCE_REGRESSION` (a later sequence captured earlier). A punch captured more than `FUTURE_PUNCH_REJECT_SECONDS` (3600) ahead of receipt is rejected `CLIENT_CLOCK_AHEAD`. All thresholds live in `attendance_engine_policy`.

## 8. Duplicate protection
Database, not front-end: `uq_mobile_punches_client_uuid` (employee + client key) and `uq_mobile_punches_natural` (employee + type + instant, non-rejected). Same-type repeat inside `DUPLICATE_PUNCH_WINDOW_SECONDS` (60) is ignored. A lost unique-index race is converted to `DUPLICATE_IGNORED` (no 500). Simultaneous retries of one key → exactly one row (tested with 4 threads).

## 9. First-In / Last-Out
Not MIN/MAX of a calendar day. Punches are selected by their **shift-attributed `attendance_date`** (rejected punches excluded); First-In = earliest IN; Last-Out = latest OUT **after** First-In. An OUT before every IN is an orphan (missed punch). Duplicates and lunch punches do not change the headline. Threshold comparisons use seconds from the shift date's midnight, so overnight shifts compare correctly.

## 10. Shift / roster
`PunchAttributionService` decides the business date once, at write time: a punch belongs to the shift instance whose `[start − margin, end + margin]` window contains it (`SHIFT_ATTRIBUTION_MARGIN_MINUTES` = 240); an overnight shift belongs to the date it **started**. Shift resolution stays `ShiftResolutionService` (explicit `employee_shift_schedule` override, else the office-type default). The daily result stores `shift_code`, `scheduled_start/end`, `posting_ro_id/dpc_id`, so history is reproducible; a roster change after finalisation is a *change of evidence* and raises the correction requirement — never a silent rewrite.

## 11. Weekly off / holiday
The daily result already carries the consequence (`WEEKOFF`/`HOLIDAY` → payable); Payroll never looks up calendars. A leave whose counted days (Leave's `total_days`) are fewer than its calendar span excluded its non-working days, so a holiday/weekly-off inside it is evaluated as the calendar day, not as leave (Attendance neither re-debits nor re-decides admissibility). Restricted holiday counts only when used through Leave.

## 12. Late arrival / early departure / missed punch
One authoritative late result per day (existing Circular 53 pipeline: grace, concession window, monthly concessions, V114/V115 penalty lifecycle), now with `late_minutes` and `early_departure_minutes`. Early departure keeps its existing policy: an attendance status only — **no deduction is invented**. **Missed punch**: IN without a later OUT (or an orphan OUT) on a closed day is the new status `MISSED_PUNCH` — no time is fabricated, the day is *unresolved*, Payroll cannot guess; approved regularization → `PRESENT`, **rejected** regularization → the absence stands (unpaid).

## 13. Regularization
Lifecycle: request (own, principal-bound; corrected OUT must be after IN — new validation; `MISSED_PUNCH` now regularizable) → PENDING makes the day unresolved and blocks finalisation → decision only by the designated approver (never self) → recomputation → audit. An **approved regularization is honoured by every later re-evaluation** (previously a re-run could overwrite it). Inside a finalised period the recomputation raises the correction requirement. Existing V115 rule preserved: a penalty that fell to LWP is refused (`PAYROLL_CORRECTION_REQUIRED`) rather than rewriting salary through the leave ledger.

## 14. Official Duty / Tour
Existing `TourRequest` architecture reused: an approved tour is `ON_TOUR` (the existing equivalent of ON_OFFICIAL_DUTY) → fully payable, never ABSENT/LWP. A tour overlapping a sanctioned leave, two overlapping sanctions, or a punch on a full-day leave are **contradictions**: reported as unresolved (`LEAVE_TOUR_CONFLICT`, `LEAVE_OVERLAP`, `PUNCH_ON_FULL_DAY_LEAVE`) and block finalisation instead of being silently resolved.

## 15. Attendance ↔ Leave interaction
Approved leave feeds Attendance authoritatively (`ON_LEAVE`, half-day `HALF_DAY_*`); the pay consequence is Leave's (`PAID` / `SPECIAL_PAID` / `HALF_PAY` / `UNPAID`; `PAY_TREATMENT_UNCONFIRMED` or a missing one → unresolved; a legacy application without one takes the single documented default LWP→UNPAID, HPL→HALF_PAY, else PAID). Cancelled and converted leave publish through `LeaveApplicationService` → correction requirement + recomputation. The CL→EL→LWP cascade stays in `AttendanceLeaveDeductionService`; only its **NET** outcome (an un-reversed LWP debit = half a day unpaid) is consumed — gross + reversal is never counted twice, and an authority decision alone restores nothing (V115 unchanged).

## 16. Authoritative daily result
`daily_attendance` was extended (no parallel table): office/posting, shift, scheduled start/end, First-In/Last-Out, working minutes, `detail_status`, late/early minutes, `result_source` (PUNCH/LEAVE/TOUR/CALENDAR/REGULARIZATION/NONE), `payable_days`, `unpaid_days`, `half_pay_days`, `paid_absence_days` (one day is split exactly across payable / half-pay / unpaid; DB CHECK), `unresolved_reason`, `result_revision`, `finalised_version`. Precedence (deterministic): sanctioned leave → tour → approved regularization → calendar (holiday/weekly off, only when no punches) → punch evaluation; contradictions are reported, not merged. Derivation of one employee-day is serialised by an advisory lock so simultaneous punches never lose an update.

## 17. 26th–25th period and finalisation
`AttendancePeriodService`: `prepare` (maker) re-derives every in-window day and lists exceptions; `finalise` (checker) refuses while any day is unresolved, otherwise — under a period advisory lock — publishes the **immutable snapshot** (`attendance_period_snapshot_days`, DB triggers forbid UPDATE/DELETE) with a version, freezes `attendance_payroll_cutoff` (also protecting holiday master edits), and audits. Scope = every non-deleted employee whose employment overlaps the period; days outside the window are `NOT_EMPLOYED` zeros (**no absence is manufactured** before joining or after the last day of service = `target_release_date` of an issued release order; a separated employee without one is reported `SEPARATION_DATE_UNKNOWN`). Payroll-consumable figures per employee/period: payable, unpaid/LWP, half-pay, authorised paid absence, unresolved (none by construction), version. No money is calculated.

## 18. Correction, reopen, re-finalise
After finalisation the snapshot is never touched. A late offline punch, regularization, cancelled/converted leave (or roster correction) whose recomputed amounts differ from the snapshot creates **one** `attendance_correction_requirements` row per (finalisation, employee, date) — further causes append to `reasons`; back to the frozen amounts → `NO_LONGER_REQUIRED`. Status `ADJUSTMENT_REQUIRED` (period not consumed) / `PAYROLL_CORRECTION_REQUIRED` (consumed; upgraded at consumption). Reopen (only unconsumed): `ATTENDANCE_PERIOD_REOPEN_REQUEST` requester + mandatory reason (≥10 chars) → a **different** holder of `ATTENDANCE_PERIOD_REOPEN_APPROVE` decides (also a DB CHECK) → old version `SUPERSEDED` and retained, cutoff unfrozen, Payroll fails closed until re-finalised → new version linked (`supersedes_id`), superseded corrections `RESOLVED_BY_REFINALISATION`. Employees cannot reopen; SYSTEM_ADMIN / SUPER_ADMIN hold no attendance-period permission.

## 19. Payroll contract (audit of Payroll code)
| Payroll code | Classification | Action |
|---|---|---|
| `PayrollComputationService.computeLopDays` (counted ABSENT/HALF_DAY raw rows) | DUPLICATE BUSINESS RULE | replaced by `PayrollAttendanceGateway.lossOfPayDays` (finalised snapshot) |
| `PayrollBatchComputationService.computeLopDays` (same, **calendar-month**) | DUPLICATE BUSINESS RULE + wrong period | replaced; batch asks for the 26th–25th period of the salary month |
| `deriveCycleDates` | duplicated period arithmetic | delegates to `PayrollAttendancePeriod` |
| Proration by payable days, rates, DA/HRA, statutory, encashment | VALID PAYROLL CONSUMPTION | unchanged |
| `PayrollReportingService.attendanceBreakdown` (payslip display counts of daily statuses) | VALID (display of Attendance's own status; no rule) | unchanged |
| `AlmsReportService.generatePayrollFeed` | preliminary reporting estimate, not a Payroll input | documented; `isLocked` now meaningful |

**Fail closed:** no active finalised snapshot for a period touched, or a missing employee/day → `AttendancePeriodNotFinalisedException` (`ATTENDANCE_PERIOD_NOT_FINALISED`, HTTP 409); the batch computes nothing. `finalizeBatch` / `finalizeRun` mark the snapshot consumed (`payroll_consumed_at`).

## 20. Boundary scenarios (all in `AttendancePeriodFinalisationIT` / `PayrollAttendancePeriodTest`)
* Leave 22–28 May: May consumes 22–25, June 26–28, date-level; June's days are evaluated but belong to June (not finalised → fail closed for a range spanning both).
* 25th and 26th belong to different periods; an offline punch **captured** on the 25th and synced later stays in the earlier period.
* Late change after finalisation before/after consumption: `ADJUSTMENT_REQUIRED` vs `PAYROLL_CORRECTION_REQUIRED`; consumed period cannot be reopened.
* Late penalty condoned after cut-off: CL/EL-debited penalties have no salary effect (no correction); an LWP-debited penalty is refused by V115 (`LWP_PENALTY_REQUIRES_PAYROLL_CORRECTION`) — unchanged.
* Regularization / cancelled leave after cut-off → the same single canonical requirement.
* Separated employee: `NOT_EMPLOYED` days after 10-May, `unpaid = 0`.
* Year boundary (Jan), February, leap year (29-Feb-2028), December, 25th vs 26th: `PayrollAttendancePeriodTest`.
* **HALF_PAY:** Leave publishes it; the snapshot carries `half_pay_days`; Payroll receives it separately. **Monetary HALF_PAY is not implemented** (which components halve is an undecided Payroll rule); Payroll continues to pay those days as it did before (they are not loss of pay). Exact remaining gap: Payroll must apply the half-pay rule to `PayrollAttendanceGateway.Figures.halfPayDays`.
* **Leave-conversion adjustment:** conversion publishes to the canonical boundary (correction requirement for finalised days + recompute); the Leave-owned `leave_payroll_adjustment_requirements` (`PAYROLL_INTEGRATION_PENDING`) is unchanged.
* **LND recovery** stays `PAYROLL_INTEGRATION_PENDING` with the existing safe final-clearance guard — no recovery rule invented.

## 21. `MobilePunchControllerTest` — root cause
Original failure (isolated run): 15 tests, 6 failures + 1 error (400 instead of 201/404/403; NPE on `created.id()`). **Classification C — auth/RBAC contract change** (with a stale-test element): the punch endpoint had been (deliberately) made principal-bound with no on-behalf path, while the tests still used `@WithMockUser` (no `employee_id`, so 400) and still expected an HR_ADMIN on-behalf 201. **Not** a production defect, D or E. Fix without weakening anything: tests authenticate with a JWT carrying `employee_id`; the HR-on-behalf case now asserts **403 and the service never invoked**; added tests for the principal-only service call and the no-employee-identity 400; the mismatch check was also added to the controller and service (previously a mismatching body id was silently overridden). Final: 17/17 pass. SEC-002 regression: `AttendanceEngineSecurityIT`.

## 22. Security summary
Principal-bound identity everywhere (§1); DB-backed RBAC only (`ATTENDANCE_PERIOD_VIEW/PREPARE/FINALISE/REOPEN_REQUEST/REOPEN_APPROVE`, `ATTENDANCE_FACE_REVOKE`; none to SYSTEM_ADMIN/SUPER_ADMIN); maker-checker; immutable evidence/snapshot/audit (triggers); no biometric in APIs/logs; internal ids not exposed in the new APIs (employee code only); geofence unchanged (server-side, outside = FLAGGED, no new policy); append-only `attendance_audit_events` (punch accepted/rejected/duplicate, offline sync, face enrol/revoke, cache issued, regularization requested/approved/rejected, period assessed/finalised/refinalised/reopen requested/reopened/blocked, correction raised) with the authenticated actor, or the SYSTEM process for aggregation. Concurrency: advisory locks (day, period), unique indexes, single-winner tests for finalise ×2, reopen approval ×2, simultaneous retries/punches.

## 23. Tests
| Area | Suite |
|---|---|
| Identity/device/face/cache/offline/clock/duplicate | `PunchPipelineIT` (8), `PunchAttributionAndFaceTest`, `MobilePunchServiceTest` (19), `MobilePunchControllerTest` (17) |
| First-In/Last-Out, calendar, status, consequence | `AttendanceAggregationServiceTest` (46), `DailyConsequenceTest`, `PayrollAttendancePeriodTest` |
| Finalisation/snapshot/correction/reopen/boundary/concurrency | `AttendancePeriodFinalisationIT` (3) |
| RBAC / SEC-002 | `AttendanceEngineSecurityIT` (3) |
| Payroll fail-closed | `PayrollComputationServiceTest`, `PayrollBatchComputationServiceTest` (+2) |
| Clean bootstrap + V119→V120 advance | `CleanDatabaseBootstrapIT` (2): EMPTY PG16 → B117 → V118 → V119 → V120, Flyway + Hibernate validate + Spring context |
| Frontend | `AttendancePeriodPage.test.tsx` (5) |

## 24. Deferred — real-device UAT and external dependencies
* **COMPLETE_WITH_REAL_DEVICE_UAT_DEFERRED:** camera capture, on-device embedding, offline queue on a real handset with network loss, real geolocation, identity-cache wipe on sign-out — the server contract is automated; the client/device behaviour is not.
* **EXTERNAL_DEPENDENCY_PENDING:** biometric provider/model (accuracy, liveness, FAR/FRR, template format agreement).
* Configuration decisions for HR: `FACE_VERIFICATION_REQUIRED` and `DEVICE_BINDING_REQUIRED` ship **false** (compatible with the current browser flow); switching them on is a DB policy change once the mobile app enrols templates/devices.
* Known boundary limitation: the payroll **batch** prorates by calendar-month slices while attendance is 26th–25th, so for an employee with several slices in a month (mid-month promotion/transfer) the period's loss-of-pay days are allocated to slices **pro rata by days** (single-slice employees are exact).
* Events still queued on a device at finalisation cannot be detected server-side; they arrive later and are handled by the correction requirement.
