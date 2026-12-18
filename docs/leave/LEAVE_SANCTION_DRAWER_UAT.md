# Integrated leave sanction review — 3 November 2026

The Sanction / Forwarding Workbench now opens the two-column LeaveApprovalDrawer from View details and the leave Forward, Reject, and Sanction entry points. The existing server APIs remain authoritative for assignment, permissions, routing, Link Officer requirements, policy/evidence verification, and decisions.

Included: applicant context, dates and session, expandable reason, outstation details, Link Officer selection/acknowledgement, chronological audit events, frozen route, existing evidence and statutory ledger support, editable remark chips, rejection validation, confirmation dialog, submission protection, preserved remarks after failures, and refreshed inbox/counts/outbox/audit caches after success. The dialog manages focus, Escape, inert background, and scroll locking.

Unsupported server features remain unavailable: departmental overlap, approver access to applicant balance projections, prefix/suffix classification, generic attachment previews, and send-back transitions. No mock information or demo actions are connected to the live workflow.

Validation: 27 targeted tests passed across the drawer, workbench, Link Officer, decision-support, and prototype suites. TypeScript, lint, and production frontend build passed. UAT page and referenced assets returned HTTP 200. Browser inspection of the actual inbox requires UAT sign-in; no real application was actioned during verification.

Published frontend build: frontend/dist. Previous build: backups/leave-sanction-ui-20261103/dist. Backend and database were not changed by this integration.

UAT: https://10.0.11.100/leave-approvals
