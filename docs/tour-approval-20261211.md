# Tour approval implementation — 11 December 2026

## User entry points

Under the existing Leave Management group:

- **Apply & My Tours** (`/tours`): apply, save drafts, preview, upload optional documents, submit, edit returned requests, withdraw pending requests, inspect the route/history, and create/open the linked TA/DA claim.
- **Tour Approval / Forwarding** (`/tour-approvals`): Awaiting My Action and All Routed Requests; review the complete application and documents, recommend/forward, approve at the final stage, return for correction, or reject.

The screens use the existing HRMS PageHeader, Card, Badge, DatePicker, Modal and button components. Approval is an actual server workflow, rather than a client-only status change.

## Rules implemented

- Local and outstation tours; first half, second half, full day and multiple days. Multiple-day applications retain departure/return session boundaries. Local multiple-day requests represent successive local visits; they do not permit overnight accommodation claims.
- Mandatory purpose, destination, origin and journey transport dropdown. Other transport requires a description.
- Independent vehicle requirement rows for airport/station pickup/drop, local duty and outstation duty. Outstation vehicle duty requires an expected return. Vehicle allocation is separate and is not performed by this module.
- Supporting documents are optional; PDF/JPG/PNG, up to 10 MB each and ten documents per tour. Existing signature/MIME validation and document storage are reused. Only the owner can alter documents in draft/returned status; the owner and snapshotted route participants can download them.
- Post facto submission is permitted through **completion date + 5 calendar days**, inclusive. The reason for delayed submission is mandatory. The deadline is rechecked on submission, including resubmission, rather than only when the draft is created. Requests with a start date before the current IST business date are identified as post facto, including ongoing tours.
- Submission resolves the official's current leave approval route using LeaveSanctionAuthorityResolver, then snapshots that route. Only the current assigned official can act; intermediate officials forward and only the final authority approves. Return/rejection require remarks. Revision checks and row locks prevent stale or duplicate actions. The deadline controls employee submission; it does not expire an already-submitted approval queue item.
- Active leave and tour conflicts are checked by session. Leave and tour submissions use the same employee workflow lock. A complementary half-day leave and tour can coexist.
- Final approval reevaluates elapsed attendance dates using the existing attendance/correction pipeline. Half-day tours do not grant a full paid day without evidence for the other half. Raw punches remain intact; holiday/week-off classifications and tour references are retained. Future dates are picked up by normal attendance evaluation.
- One linked principal guided TA/DA claim per tour, created after approval and completion. Reference, approval date, purpose, period, tour nature and vehicle-request information carry forward. Native approval substitutes for a duplicate approval-document upload. Approval fields remain protected; actual journeys, expenses and bills are entered through the existing claim workflow. Existing manual/external-approval claims retain their evidence requirements.

## Persistence and API

Migration: `backend/src/main/resources/db/migration/V293__tour_approval_workflow.sql`.

The migration extends existing tour_requests, stores the validated application and immutable route/action snapshots, adds assignment/version columns and indexes, and adds the unique travel_claims.tour_request_id link. Legacy records are retained; an old record without a session snapshot continues to cover full days.

Main endpoints under `/api/tours`:

| Method | Path | Purpose |
| --- | --- | --- |
| GET | /mine, /inbox, /participated | Self register, assigned inbox, routed history |
| GET | /route-preview | Current leave-derived route |
| POST | / | Create draft |
| GET / PUT | /{id} | Read / update with revision |
| POST | /{id}/submit | Validate and start approval |
| POST | /{id}/decision | Forward, approve, return or reject |
| POST | /{id}/withdraw | Owner withdrawal before sanction |
| POST | /{id}/documents | Optional multipart upload |
| GET / DELETE | /{id}/documents/{doc} | Authorised download / draft removal |
| POST | /{id}/travel-claim | Create or return the linked TA/DA claim |

Legacy `/api/reimbursements/tours` reads/writes are also restricted to the owner or approval-route participant as applicable; legacy list access is self-scoped.

## Validation and release status

- Frontend type check and production build passed.
- Focused tour and TA/DA component tests: 37 passed.
- Focused backend routing, controller, attendance, overlap and claim regression tests: 106 passed.
- A broader navigation check found two existing expectations failing in Co-op/Payroll navigation; these are unrelated to the two tour navigation entries.
- Frontend build output: `frontend/releases/tour-approval-20261211`.

No live database migration, Windows service replacement or frontend/dist publication has been performed. Deployment must include migration and backend changes together with the frontend. Database migration execution and a real multi-account UAT walkthrough remain deployment checks.

Approved-tour amendment/cancellation and vehicle allocation are not exposed by this initial implementation. Approved sanction fields cannot be silently edited or withdrawn.

## Deployment package prepared

Run in Administrator PowerShell:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "E:\jci-hrms-dev-env\deploy\windows\deploy-tour-approval-20261211.ps1"
```

The script prompts securely for the postgres password. It validates the active release and Flyway history, refuses unrelated pending migrations or a version collision, verifies the database backup archive, patches only tour-related backend classes, applies V293, grants the application's tour-reference sequence access, checks backend health and publishes the staged frontend. Existing hashed frontend assets are retained for open browser sessions.

Release manifests verified: 33 Java class files plus one migration, 226 frontend files and two deployment tools. PowerShell syntax validation and migration-runner compilation passed.

The current execution session could not see the Windows service, was denied access to its registry configuration, and could not reach the local health endpoint. Consequently no live database migration, service restart or frontend publication was executed from this session. The Administrator command above is the remaining host-side action.
