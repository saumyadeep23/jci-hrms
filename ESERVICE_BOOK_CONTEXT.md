# JCI e-Service Book — Authoritative Implementation Context

**Context Code:** JCI-ESB  
**Status:** BUSINESS REQUIREMENTS FROZEN  
**Scope:** ESB-1 through ESB-8  
**Module:** PIMS → e-Service Book  
**Organisation:** The Jute Corporation of India Limited  
**Last updated:** 06-10-2026  
**Repository branch inspected:** `main` (working tree contained unrelated uncommitted work)  
**Flyway migration head observed:** `V178__ltc_advance_requested_and_place_to_visit.sql`

This file is the implementation context for future Codex sessions. **Do not override a FROZEN BUSINESS RULE without explicit user instruction.**

Purpose: preserve the approved business direction, system boundaries, repository reality, and phased delivery plan for the complete e-Service Book programme. It is not an implementation and does not itself authorize schema, API, UI, or workflow changes.

## Reading This Context

- **FROZEN BUSINESS RULE** — user-approved requirement; implement exactly unless explicitly changed.
- **EXISTING REPOSITORY FACT** — observed in the inspected working tree; not a claim about production deployment.
- **IMPLEMENTATION TARGET** — intended ESB outcome.
- **REPOSITORY GAP / TO VERIFY** — absent, incomplete, conflicting, or requiring phase-time verification; do not infer that it already exists.

## Core Architecture and Boundaries

**FROZEN BUSINESS RULE:** e-Service Book is one PIMS sub-domain. It is **not** another Employee Master, document repository, Leave/Payroll/LTC engine, Post Management system, or audit store. It is the authoritative chronological/read-model representation of approved service history. Current facts remain owned by their authoritative HRMS modules.

**FROZEN BUSINESS RULE:** approved history is non-destructive. There is no silent edit or delete of approved Service Book history.

**IMPLEMENTATION TARGET — ingestion channels:**

1. **SYSTEM/AUTO:** future approved/final events from their authoritative HRMS workflows.
2. **LEGACY/MANUAL:** historical Service Book records entered through controlled HR workflow.

SYSTEM/AUTO posting must occur only after the source workflow reaches its applicable approved/final state. Do not recreate future authoritative events manually in the Service Book. All automatic posting must be idempotent.

**EXISTING REPOSITORY FACT:** the present `employee_service_book` table/entity is a flat chronological event log, not a six-Part e-Service Book. It already receives selected leave/financial, movement, and LTC hand-off events. Its existence does not mark any ESB phase complete.

## Six Official Parts

**FROZEN BUSINESS RULE:** the official Service Book has exactly these Parts:

| Part | Official content |
|---|---|
| I | Personal Data |
| II | Further Study / Higher Qualification |
| III | Service Records |
| IV | Postings |
| V | LTC |
| VI | Leave Account |

Presentation must maintain literal structural equivalence with the official Service Book template while using modern electronic UI and A4 PDF layout. Do **not** create six independent modules: Parts are viewer tabs/sections over one common Service Book domain.

## Service Book Identity

**FROZEN BUSINESS RULE:** Service Book number format is `<Numeric Sequence>/<Joining Year>`, for example `1042/2018`.

- Sequence is organisation-wide and continuous; it never restarts annually (`1042/2018` → `1043/2019`).
- `next numeric sequence = maximum existing organisation-wide numeric sequence + 1`; joining year is the suffix.
- Allocation must be concurrency-safe.
- Once assigned and locked, the number is immutable, never recycled, and never reassigned.
- Existing verified manual Service Book numbers must be preserved.

**EXISTING REPOSITORY FACT:** `V126` added `employees.service_book_number` as an integer with a unique index. This cannot directly represent the frozen slash/year identifier or its verified-manual preservation semantics.

**REPOSITORY GAP / TO VERIFY:** ESB-1 must decide a compatible migration/identity model and safe allocation strategy without breaking existing data or creating a second employee master.

## Common Event Envelope and Chronology

**IMPLEMENTATION TARGET:** every Service Book event must have a common envelope containing:

- Employee; Service Book; Part; Event Type; Effective Date; Event Priority.
- Office Order Reference and Office Order Date.
- Description and/or structured immutable event snapshot.
- Source Module; Source Transaction ID; Ingestion Type (`SYSTEM/AUTO` or `LEGACY/MANUAL`).
- Evidentiary Status; Workflow Status; Evidence Completeness; business/event status as distinct concepts.
- Created, submitted, and approved metadata; IST timestamps; correction/reversal relationships; and audit metadata.

**FROZEN BUSINESS RULE:** do not collapse workflow status, evidence status, and business/event status into one field.

**FROZEN BUSINESS RULE — primary chronology:** Effective Date ascending. For equal effective dates, rank in this order:

| Rank | Event group |
|---:|---|
| 1 | Reinstatement / Return from Suspension/Lien |
| 2 | Confirmation / Probation Completion |
| 3 | Promotion / Substantive Pay Fixation |
| 4 | Financial Upgradation (MACP) |
| 5 | Annual Increment |
| 6 | Transfer / Posting / Additional Charge |
| 7 | Disciplinary Penalty |
| 8 | Awards / Commendations |

Within a rank: Office Order Date ascending, then Office Order Reference ascending, then immutable technical event ID as the deterministic final tie-breaker. Office Order Date never replaces Effective Date as principal chronology.

## System/Auto Event Registry and Ownership

**FROZEN BUSINESS RULE:** the minimum SYSTEM/AUTO registry includes Annual Increment; Pay Fixation/Upgradation; Probation/Confirmation; Promotion; Transfer/Posting; Additional Charge/Officiating; Suspension/Reinstatement; EOL/Non-Qualifying Service; Disciplinary Penalty; Awards/Commendations; Deputation/Lien; Qualification Acquired; LTC; statutory/service-book-relevant Leave Account events; retirement/separation; and other qualifying lifecycle events supported by the repository.

**FROZEN BUSINESS RULE — target authoritative ownership:**

| Authoritative module | Owns |
|---|---|
| PIMS Employee Master | employee/current personal and service facts |
| Post Management | posting, transfer, and post occupancy |
| R&P/Cadre/Promotion | promotion, confirmation, and career events |
| Payroll/Pay workflow | increment, pay fixation, and upgradation events |
| ALMS | Service-Book-relevant leave and leave account |
| Attendance/ALMS/Payroll as actually implemented | approved late-attendance leave deduction |
| LTC | sanctioned/withdrawn LTC |
| Vigilance/CDA | final penalty only |
| HR qualification approval | approved Further Study/Higher Qualification |
| ePF/document infrastructure | documentary evidence |
| Retirement/Separation workflow | qualifying exit events |

If repository ownership differs, record it as an **EXISTING REPOSITORY FACT**; do not silently alter this frozen target architecture.

## Evidence and e-Personal File Linkage

**FROZEN BUSINESS RULE:** one Service Book event may have **many** evidence documents. Never model Service Book events as single-document-only. Documents are references to the authoritative ePF/source repository; do not duplicate binaries merely for Service Book. A correction/reversal never removes original evidence.

Applicable evidence can include sanction letters, office orders, leave applications and sanction orders, late-attendance leave-deduction memos, pay-fixation statements, promotion/transfer/posting orders, joining/relieving reports, LTC applications/sanctions/withdrawals, qualification permission and degree/certificate evidence, final disciplinary penalty orders, retirement/separation orders, and other authoritative evidence.

**FROZEN BUSINESS RULE — evidence completeness:** `COMPLETE`, `PARTIAL`, `MISSING_REQUIRED_EVIDENCE`, `NOT_REQUIRED`; reuse an equivalent repository convention if one exists.

**EXISTING REPOSITORY FACT:** `EmployeeDocument` / `employee_documents` supports S3-backed document metadata, verification, confidentiality, SHA-256, logical document IDs, version chains, retention, and legal hold. Personal File services/controllers and DB-backed permissions exist. There is no observed generic Service-Book-event-to-many-document association.

**REPOSITORY GAP / TO VERIFY:** ESB-1/4 must provide reference-only 1:N linkage, authorization, and source-document resolution without duplicating ePF binaries.

## Legacy / Manual Events

**FROZEN BUSINESS RULE — creators:** `HR_PERS_MAKER` and `HR_PERS_ADMIN`. Normal approver: `HR_ADMIN`.

**FROZEN BUSINESS RULE — conflict routing:** if the concerned employee is the relevant `HR_ADMIN` approver, route approval to `HR_PERS_ADMIN`. A creator must never approve their own entry. If an `HR_PERS_ADMIN` created the entry and `HR_PERS_ADMIN` is also the exceptional approver, another eligible `HR_PERS_ADMIN` must approve. If no independent approver exists, create/return an approval-routing exception; never self-approve.

**FROZEN BUSINESS RULE — lifecycle:** `DRAFT → SUBMITTED → (RETURNED → corrected → RESUBMITTED | REJECTED | APPROVED / LOCKED)`. Approved legacy history is immutable.

**FROZEN BUSINESS RULE — evidentiary status (not workflow state):**

1. `PHYSICAL_SB_VERIFIED`
2. `OFFICE_ORDER_VERIFIED`
3. `DATA_MIGRATED_UNVERIFIED`
4. `DISCREPANCY_FLAGGED`

**FROZEN BUSINESS RULE — legacy leave:** “Exempt from individual historic event-wise document uploads. The HR-approved and signed Opening Balance Sheet serves as the single authoritative evidence source for legacy leave balances.” Legacy EL/HPL opening balances link to the approved master **Opening Leave Balance Sheet PDF**. Do not require historic individual leave applications, medical certificates, joining reports, or event-wise leave documents.

**EXISTING REPOSITORY FACT:** `staging_legacy_service_book` is a PENDING/PROMOTED/REJECTED migration staging table, and `LegacyMigrationService` promotes rows into the flat event log. It does not provide the frozen legacy workflow, evidence state, approval routing, or lock model. Current role constants use `HR_MAKER_PERS` and `HR_ADMIN_PERS`, not the frozen names.

**REPOSITORY GAP / TO VERIFY:** map frozen role labels to repository roles/permissions deliberately in ESB-2; do not assume string renaming is safe.

## Parts II, V, and VI

### Part II — Further Study / Higher Qualification

**FROZEN BUSINESS RULE:** include only qualifications undertaken with prior written permission/approval of JCI Personnel Department. Future official posting requires JCI Office Order/Permission Reference and Approval Date. Legacy requires JCI Permission Letter/Order and Degree Certificate. Do not turn Part II into a duplicate general qualification master.

**EXISTING REPOSITORY FACT:** employee qualification records and ESS change requests exist; repository inspection did not establish a dedicated prior-JCI-permission workflow or Part-II publication model.

### Part V — LTC

**FROZEN BUSINESS RULE:** show sanctioned LTC history. If later withdrawn/cancelled, never delete original sanction history; display/retain `SANCTIONED - WITHDRAWN`, including withdrawal/cancellation order reference/date. Retain original application and sanction evidence, plus withdrawal/cancellation evidence.

**EXISTING REPOSITORY FACT:** LTC is implemented through migrations `V165`–`V178`, including application/sanction, withdrawal, register/audit, and `ltc_service_book_handoff` in `V173`. The exact event semantics/evidence linkage must be reconciled to this context during ESB-4.

### Part VI — Leave Account

**FROZEN BUSINESS RULE:** exclude Casual Leave and Restricted Holiday. Include EL, HPL, Commuted Leave, EOL, Maternity Leave, Paternity Leave, and CCL. ALMS auto-posts applicable summary credit/deduction entries on 1 January, 1 July, and employee exit. Service Book consumes ALMS results and must not independently calculate leave entitlement.

**EXISTING REPOSITORY FACT:** ALMS has leave balances, ledger entries, applications, accrual/reconciliation, leave financial/revision support, and existing Service Book leave trace fields/unique source index. Existing posting is selected-event/financial trace, not the frozen Part-VI account presentation.

## Discipline, Corrections, Dates, and Acknowledgement

**FROZEN BUSINESS RULE — disciplinary/vigilance:** pending vigilance inquiries and pending charge sheets are not Service Book entries. Only final official penalty orders under JCI CDA Rules are recorded; exonerated cases create no penal entry. The Service Book is not the restricted vigilance vault. Employee/applicable HR visibility of final entries follows RBAC; Vigilance Officer/HR Head restricted-source access remains in the source module/vault.

**EXISTING REPOSITORY FACT:** a `DisciplinaryCase` domain and HR tracker exist. Repository inspection did not establish final-CDA-only Service Book posting.

**FROZEN BUSINESS RULE — correction/reversal:** approved events cannot be silently edited/deleted. Use non-destructive correction/supersession or reversal/withdrawal, retaining original event/evidence, reason, new evidence, actor, approval, IST timestamp, and inter-record relationship.

**FROZEN BUSINESS RULE — timestamps:** business dates display `DD-MM-YYYY`; audit/workflow/PDF timestamps display `DD-MM-YYYY HH:MM:SS IST`; timezone is `Asia/Kolkata` (`UTC+05:30`). Store timestamps using the repository's timezone-aware temporal type, never as display strings.

**FROZEN BUSINESS RULE — annual acknowledgement:** employee gets 30 calendar days from notification to acknowledge or lodge formal query/dispute. No response becomes `ACKNOWLEDGEMENT_WINDOW_EXPIRED`; this has zero impact on approved-record validity. Audit meaning: “System auto-closed annual review window after 30 days without employee response.” Primary implementation is ESB-8.

## RBAC and Audit

**FROZEN BUSINESS RULE:** RBAC controls all viewer/workspace visibility and actions; backend authority enforcement is mandatory. No frontend-only RBAC, employee-specific hard-coding, or self-approval.

**EXISTING REPOSITORY FACT:** DB-backed scoped permissions exist. `SERVICE_BOOK_VIEW` permits viewing another employee’s timeline, with SELF access separately checked; roles seeded for that permission are `HR_ADMIN`, `HR_ADMIN_PERS`, and `HR_MAKER_PERS`. Scope behaviour must be reused/extended rather than replaced. Audit infrastructure includes `AuditLog`, `AuditableEntityListener`, and `AuditLogRecorder` with actor/IP and before/after JSON snapshots.

**IMPLEMENTATION TARGET:** introduce only the ESB-specific permissions/actions and approval-routing controls required by frozen rules, while reusing the existing RBAC/audit foundation where suitable.

## PDF and Certification

**FROZEN BUSINESS RULE:** each official Part (I–VI) is independently downloadable as A4 PDF, and a Complete e-Service Book PDF is available. Every routine downloaded page carries:

`Downloaded from JCI HRMS | Downloaded by: <Full_Name>, <Designation> | Downloaded at DD-MM-YYYY HH:MM:SS IST`

Downloader identity must be resolved server-side from the authenticated user; never trust frontend-supplied name/designation. Every download creates an immutable audit event. Routine downloaded copy and officially certified copy remain distinct. Certified output additionally supports named HR sign-off, designation, Employee ID, and DSC or Aadhaar eSign. Primary implementation is ESB-7.

**EXISTING REPOSITORY FACT:** PDFBox-based generators exist for selected documents (for example promotion, transfer, release order, LPC, and salary slips), with shared PDF helpers. No e-Service Book A4 generator, page watermark requirement, download-audit model, or certification/eSign implementation was observed.

## Principal UI Roadmap

**FROZEN BUSINESS RULE:** build these six principal UIs, with RBAC controlling access/actions:

1. **UI-1:** My e-Service Book
2. **UI-2:** HR Service Book Workspace
3. **UI-3:** Legacy Entry / Digitisation
4. **UI-4:** Approval & Reconciliation Workbench
5. **UI-5:** Service Book Administration
6. **UI-6:** Reports & Annual Verification

The six official Parts are tabs/sections inside the viewer, not six standalone pages/modules.

**EXISTING REPOSITORY FACT:** ESS `ServiceBookPage` and HR reports `ServiceBookTab` display a chronological event timeline. They are reusable read-view precedents but do not implement the six-Part UI roadmap.

## ESB Implementation Roadmap

| Phase | Frozen delivery scope |
|---|---|
| ESB-1 — Core Foundation & Service Book Identity | Service Book identity; organisation-wide numbering; six-Part foundation; common immutable event ledger; event taxonomy/ranking; chronology; source linkage; 1:N evidence architecture; foundational audit/RBAC |
| ESB-2 — Legacy Digitisation & Approval | manual legacy entry; HR creator/approver workflow; conflict routing; evidence; evidentiary status; legacy leave opening balance; locking |
| ESB-3 — Six-Part e-Service Book UI | complete Parts I–VI presentation; employee view; HR view; event/evidence drill-down |
| ESB-4 — SYSTEM/AUTO Event Integration | authoritative-module integrations; approved-event posting; idempotency; source transaction linkage; evidence linkage |
| ESB-5 — Correction, Reversal & Reconciliation | non-destructive correction; reversal/withdrawal; discrepancy queue; evidence completeness; migrated-data verification |
| ESB-6 — HR Workspace, Governance & RBAC | HR operational workspace; approval/reconciliation queues; administration; completeness/governance controls; backend authority enforcement |
| ESB-7 — A4 PDF, Certification & Digital Signature | each Part downloadable; complete book; watermark every page; immutable download audit; certification; DSC/eSign |
| ESB-8 — Annual Verification, Audit, Reports & UAT Readiness | annual acknowledgement; 30-day lifecycle; disputes/queries; expiry; reports; audit; integration/security/concurrency testing; UAT readiness |

**FROZEN DEPENDENCY:** `ESB-1 → ESB-2 → ESB-3 → ESB-4 → ESB-5 → ESB-6 → ESB-7 → ESB-8`.

## Implementation Guardrails

**FROZEN BUSINESS RULE:**

- No duplicate Employee Master, ePF/document repository, Leave engine, Payroll engine, LTC engine, Post Management, or reusable audit infrastructure.
- Human-facing employee search uses Employee Code; internal employee ID remains PK/FK.
- Approved history is non-destructive; source workflows remain authoritative.
- SYSTEM/AUTO posting is idempotent; evidence linkage is 1:N.
- No employee-specific hard-coding, frontend-only RBAC, self-approval, or destructive correction of official history.

## Repository Reality and Gap Register

| Capability | Existing implementation / reusable component | Gap, conflict, or ESB-phase verification |
|---|---|---|
| PIMS / Employee Master | `Employee`, employee code, personal/service fields, qualifications, family/address, retirement data | ESB must read these facts; confirm exact Part-I field mapping and historical snapshots in ESB-1/3. |
| Current Service Book | `EmployeeServiceBook`, `EmployeeServiceBookRepository`, `ServiceBookController`, legacy migration, ESS/HR timelines | Flat, soft-deletable event history lacks six Parts, immutable approval ledger, common envelope, event rank, and complete source/evidence relation model. |
| Service Book number | Integer `employees.service_book_number` in `V126` | Conflicts with required `sequence/joining-year` identity and needs compatibility assessment. |
| Legacy data | staging table and promote flow | Not ESB-2 controlled maker/checker/evidence/lock workflow. |
| ePF evidence | `EmployeeDocument`, Personal File governance/lifecycle/storage | No observed generic 1:N ESB event evidence join/reference policy. |
| Post Management / R&P | post/incumbency, movement, promotion, separation, R&P migrations `V157`–`V164` | Confirm approved/final hooks and source transaction/evidence references before automatic posting. |
| Payroll / pay | regular pay fixation and payroll services | Confirm increment/fixation/upgradation final-state events and idempotent source keys. |
| ALMS / attendance | leave ledger/balance/accrual/reconciliation and late-attendance capabilities | Must be consumed as source; Part-VI summaries, exit treatment, and late-deduction inclusion require ESB-4 verification. |
| LTC | full LTC feature set `V165`–`V178`; handoff `V173` | Align existing sanction/withdrawal handoff and evidence to Part-V requirements; preserve history rather than delete. |
| Discipline | `DisciplinaryCase` / HR tracker | Final-penalty-only CDA integration and restricted-source boundary not established for ESB. |
| Qualification | employee qualification and change-request facilities | No verified JCI prior-permission model for Part II observed. |
| Audit/RBAC | DB permissions/scopes, audit entity/listener/recorder | Add ESB action/audit requirements without duplicating infrastructure; frozen role label mapping required. |
| PDF | PDFBox generators/shared helpers | No six-Part/complete-book renderer, per-page download watermark, immutable download audit, certification, DSC/eSign. |
| Retirement/separation | separation and terminal settlement domains | Verify qualifying lifecycle events and approved-final trigger points in ESB-4. |
| Time | repository uses `Instant`/`TIMESTAMPTZ` in relevant models | Enforce frozen IST presentation consistently; no ESB-specific convention confirmed. |
| Flyway | head observed `V178` | New migrations are likely for ESB, but none are authorized by this context-authoring task. |

## ESB Implementation Status

| Phase | Status |
|---|---|
| ESB-1 | NOT STARTED |
| ESB-2 | NOT STARTED |
| ESB-3 | NOT STARTED |
| ESB-4 | NOT STARTED |
| ESB-5 | NOT STARTED |
| ESB-6 | NOT STARTED |
| ESB-7 | NOT STARTED |
| ESB-8 | NOT STARTED |

Reusable pre-existing Service Book, document, RBAC/audit, leave, post-management, LTC, retirement, and PDF functionality is recorded above separately. It must not be interpreted as implementation of any ESB phase.
