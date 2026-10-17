# PIMS Navigation & Dashboard UX Consolidation Report

## Executive summary

The PIMS workspace now uses a single frontend function registry to drive its command-centre dashboard, capability-filtered quick actions, function finder, and PIMS sidebar entries. No backend endpoint, domain rule, database migration, or authorization decision was changed.

## Route and discoverability inventory

| Function | Existing route | Status before | Proposed group |
|---|---|---|---|
| PIMS Dashboard | `/pims` | IMPLEMENTED_NAVIGATION_POOR | Overview |
| Employee Directory & 360 | `/employees` | IMPLEMENTED_AND_ROUTABLE | Overview |
| Onboarding / Drafts | `/onboarding/new`, `/onboarding/drafts` | IMPLEMENTED_NAVIGATION_POOR | Employee Management |
| Post Master | `/admin/posts` | IMPLEMENTED_AND_ROUTABLE | Organisation & Career |
| Career movements | `/admin/pims/movements` | IMPLEMENTED_NAVIGATION_POOR | Organisation & Career |
| APAR / PIMS masters | `/apar-cycles`, `/admin/masters` | IMPLEMENTED_NAVIGATION_POOR | Organisation & Career |
| e-Service Book | `/service-book` | IMPLEMENTED_ROUTE_NOT_NAVIGABLE for HR workspace | e-Service Book |
| Migrated Data Verification | `/admin/pims/data-verification` | IMPLEMENTED_NAVIGATION_POOR | Records & Verification |
| HR e-Personal File | `/employees` → employee file | PARTIAL_UI | Records & Verification |
| ePF Configuration | `/admin/personal-file/configuration` | IMPLEMENTED_ROUTE_NOT_NAVIGABLE | Records & Verification |
| PIMS Reporting Hub | `/reports/pims` | IMPLEMENTED_AND_ROUTABLE | Reports & Administration |

The employee self-service e-Personal File remains separately labelled as **My e-Personal File**. No standalone HR document-verification queue or records-retention/hold/disposition route was found; these are documented route/function gaps and were not fabricated.

## Navigation and dashboard

`PIMS_FUNCTIONS` is the canonical registry. It carries label, description, route, icon, group, RBAC visibility metadata and search keywords. The sidebar compactly exposes registry functions under PIMS Workspace; labels include their six functional group names. The dashboard provides a function finder, quick action launchers and the six workspace cards. Search is strictly client-side and filters already-authorized registry entries.

The finder distinguishes migrated-data verification from e-Personal File functions. It finds service-book, migration/take-on/discrepancy, document/ePF, and report-related functions from their labels, descriptions and keywords.

## Capability and safety behaviour

Visibility uses existing role and server-provided permission metadata. It is discoverability only: all routes remain protected by their existing route guards and backend authorization. No local history storing employee data was added, and no counts are invented where a safe existing summary endpoint is absent.

## Accessibility and responsive behaviour

The existing keyboard-accessible sidebar buttons and links remain in use. The function finder uses a labelled input, and dashboard actions remain native buttons. Existing responsive sidebar/mobile navigation behaviour is unchanged.

## Source-diff safety review

Changed frontend files are the PIMS registry, PIMS command-centre page, and App route import. No backend source, tests, Flyway migration, V137, or V138 was changed. PIMS business logic, take-on/locking/discrepancy semantics, ePF verification, retention, privacy, RBAC and scope behavior were not modified.

## Classification

- PIMS route inventory: COMPLETE for navigable PIMS-related frontend routes surfaced by this consolidation.
- e-Service Book: PASS for existing self-service Service Book; HR launch is routed to the existing Service Book page and remains subject to existing admission.
- Migrated Data Verification: PASS.
- ePF employee: PASS; HR: PARTIAL_EXISTING_FUNCTIONALITY; governance: PARTIAL_EXISTING_FUNCTIONALITY.
- Major orphan routes: none introduced. Existing backend-only/partial functions remain route/function gaps.
- P7 boundary: no P7, P8, or P9 function was implemented.
