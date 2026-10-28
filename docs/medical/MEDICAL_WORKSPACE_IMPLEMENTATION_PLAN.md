# Medical Bill Workspace: phased implementation plan

Updated: 24 October 2026 (independent verification of MED-1 through MED-10, plus MED-11 frontend
build - see "Part A" and the revised MED-11 entry below). Originally recorded 24 October 2026.
Supersedes nothing in MEDICAL_REIMBURSEMENT_BASELINE.md,
MEDICAL_SAMPLE_CLAIM_MAPPING.md or MEDICAL_WORKFLOW_REQUIREMENTS.md - this is the engineering
decomposition of those three documents into buildable, independently testable phases, following
the same MED-n / LTC-n / TA-n numbering convention already used in this repository (see
docs/medical/MEDICAL_REIMBURSEMENT_BASELINE.md's "Proposed engineering scope" for the untyped
version of this list).

Each phase ships its own Flyway migration, is additive (no existing applied behaviour is removed
or rewritten), and is independently testable. Phases are built and reported on on their own
session, exactly like LTC-1..LTC-9 and TA1..TA5 were.

## Known pre-existing defect this plan must resolve

`MedicalClaimController` (api/reimbursements/medical) is currently gated off in every environment
(`hrms.features.medical-claims.enabled=false`) because `MedicalClaimService` has no
ownership/scope check on `create`/`getById`/`list` - any authenticated EMPLOYEE could read or
create another employee's medical reimbursement claims (see the controller's own Javadoc). That
flag stays `false` until the workspace below is far enough along to formally re-enable it with the
scoping defect fixed and verified; MED-2 fixes the defect for the new employee-portal endpoints,
but the flag itself is only flipped once the full chain through MED-9 is in place.

## Phases

- **MED-1 - Policy & Rate Master Foundation** (requirement 4's schema half). Effective-dated,
  versioned, source-referenced rate masters for Consultation / Accommodation / Investigation /
  Procedure / Package / Ayurveda / Spectacles, maker-checker (submit/approve, maker != checker),
  `PENDING_REVIEW`/`ACTIVE`/`INACTIVE`/`REJECTED`/`SUPERSEDED` status. No real approved rate is
  seeded - per the baseline doc, full visual transcription of the source PDFs is still pending.
  Employee-facing eligibility lookup by scale/grade is a separate, broadly-granted capability from
  admin maintenance. **Status: implemented this session.**
- **MED-2 - Claims Portal Foundation + Document Capture + Extraction-Provider Boundary**
  (requirements 1's ownership fix, 2's capture half). Fixes the ownership-scoping defect above by
  adding new, `MEDICAL_CLAIM_SUBMIT`-gated (SELF-scope, mirrors `TRAVEL_CLAIM_SUBMIT`) employee
  portal endpoints to create a claim shell and list/view only the caller's own claims. Adds
  `MedicalClaimDocument` (mirrors `TravelClaimDocument`: links an already-uploaded
  `EmployeeDocument` to a claim) with document type, page-range identification for combined
  packets, and manual provider/date/invoice-number/amount capture. Adds the
  `MedicalDocumentExtractionProvider` seam (mirrors `LivenessProvider`): a fail-closed
  `UnavailableMedicalDocumentExtractionProvider` is the only implementation shipped - there is no
  OCR/document-AI vendor wired anywhere in this codebase or `infra/`, and none should be added
  without an explicit data-handling/vendor decision given the Aadhaar-adjacent compliance posture
  in CLAUDE.md. Extraction is surfaced to the UI as unavailable; all fields are manually entered.
  **Status: implemented this session.**
- **MED-3 - Treatment Episode & Itemized Bill Rebuild.** Extends `MedicalClaim` with treatment-episode
  fields (description, illness location, start/completion dates, continuing-treatment indicator) and
  adds `MedicalClaimBillLine` (category matches MED-1's `MedicalRateCategory`, not the legacy
  `MedicalClaimItem`/`ExpenseType`, so MED-4 can join directly) plus `MedicalClaimBillLineDocument`
  (many-to-many link to `MedicalClaimDocument` rows, with its own per-link page range). `submit()`
  freezes the live bill lines into an immutable, versioned `MedicalClaimSubmission`/
  `MedicalClaimSubmissionLine` pair (version increments on every submit, never overwritten - the
  mechanism return/resubmission in MED-5 will rely on) and the printable JCI-format claim renders
  only that frozen version via PDFBox (`MedicalClaimPrintService`, mirroring `TravelClaimBillService`
  exactly - no hand-authored JasperReports `.jrxml` template exists for this new form, unlike salary
  slips, which reuse an imported legacy one). Claim number and frozen version are printed on the PDF
  for physical-packet reconciliation. **Status: implemented this session.**
- **MED-4 - Admissibility Calculation Engine.** `MedicalClaimAdmissibilityService.computeForSubmission`
  joins each MED-3 frozen submission line against MED-1 rate masters by (category, itemCode,
  employee's current grade scale via `employee.getDesignation().getGradeScale()`), called once from
  inside `MedicalClaimSubmissionService.submit()`'s own transaction - never recomputed later against
  a newer rate. Produces claimed/ceiling/allowed/disallowed with a reason on `MedicalClaimAdmissibilityLine`
  (one row per submission line, `UNRESOLVED_NO_ITEM_CODE`/`NO_RATE_MASTER_MATCH`/`MATCHED`). **Documented,
  unconfirmed assumption**: ceiling = rateAmount x quantity (default 1) - a reasonable default per the
  unit/rate/quantity shape, but not yet policy-confirmed; no rounding or recurrence-window (e.g.
  spectacles once per N months) enforcement is performed. **Status: implemented this session.**
- **MED-5 - Bill Section Scrutiny & HR Approval.** `MedicalClaimBillSectionService` mirrors TA4
  (`TravelClaimPhysicalBillReceiptService`)'s physical-receipt custody checkpoint on `MedicalClaim`
  itself (independent of status), plus a genuinely new piece TA4 has no equivalent of: a per-line
  HR-allowed-amount override directly on `MedicalClaimAdmissibilityLine` (`hrAllowedAmount`/
  `hrDecisionReason`/`hrDecidedBy`/`At`) clamped only to the claimed amount, never the system
  ceiling - "the reference is not an absolute ceiling on the override". Also adds "return to
  employee" (SUBMITTED -> DRAFT, a transition TA4 has no equivalent of either) and the shared,
  INSERT-only `medical_claim_actions` audit trail MED-6/7 both write into too. Collapsed to 3
  permissions (`_VIEW`/`_RECORD`/`_DECIDE`) rather than TA4's 5, a deliberate scoping choice that
  still preserves maker (HR_MAKER_BILL, inspection only) vs checker (HR_ADMIN_BILL/HR_ADMIN,
  every approval action). **Status: implemented this session.**
- **MED-6 - Finance Examination, Sanction & TDS.** `MedicalClaimFinanceService` mirrors TA5
  (`TravelClaimFinanceApprovalService`)'s examine/return/approve shape, but sanction is a new,
  versioned `MedicalClaimFinanceSanction` row (not flat columns) - a resubmission AND a same-version
  correction (Finance re-sanctioning an already-APPROVED_BY_FINANCE claim directly, with no new
  submission) both create a new row, because MED-7's DF/MD gate is tied to the exact sanction, not
  the claim or submission version. Net payable is always computed server-side (gross - tds -
  advance), never client-supplied - TDS itself is Finance's own entered figure, never a hardcoded
  rate. Hands off to the existing `ClaimSupplementaryBill` route unchanged (no new payment table).
  **Status: implemented this session.**
- **MED-7 - Mandatory DF Concurrence + MD Approval Gate.** `MedicalClaimAuthorityGateService` uses
  the existing POST-08 `PostAuthorityResolver` - `resolve(DIRECTOR, ScopeKey.department(financeDeptId), date)`
  for Director Finance (department resolved by a configurable `hrms.medical.finance-department-code`,
  looked up by `DepartmentRepository.findByCode` at call time, unset by default - fails closed with a
  clear error rather than guessing, since no Finance department is seeded anywhere in this codebase),
  `resolve(HEAD_OF_ORGANISATION, ScopeKey.NONE, date)` for the Managing Director - chained for the
  first time in this codebase. **No RBAC permission is granted to any role for either decision** - the
  controller gates on `isAuthenticated()` only; the real authorization is "does the caller's own
  employee id match the post holder `PostAuthorityResolver` currently resolves", exactly so no role
  can ever be mistaken for DF/MD. Decisions are tied to the exact `MedicalClaimFinanceSanction` (via
  two partial-unique indexes, one DF-family and one MD-family decision per sanction) - MD approval is
  refused unless a DF concurrence already exists for that same sanction. Both MED-3's resubmit() and
  MED-6's sanction() reset `payment_ready_from_authority_gate` to false, so any material revision
  correctly requires renewal without an extra trigger. The gate is enforced structurally in both
  existing payment routes: a one-line addition to `ClaimsBillWorkspaceService.decideMedicalClaimChannel`,
  and a repository-query-name change (`...AndPaymentReadyFromAuthorityGateTrue`) in
  `PayrollBatchComputationService`'s medical sweep - not a parallel check easy to forget to call.
  **Status: implemented this session.**
- **MED-8 - Monthly Approval Cutoff.** Reuses `PayrollAttendancePeriod.containing(date)` directly,
  unmodified - its existing date-bucketing math (day <= 25 stays in the current `YearMonth`, day >= 26
  rolls to the next) already matches the user's literal rule exactly, so no inversion or new period
  type was needed. Computed once, inside `MedicalClaimAuthorityGateService.managingDirectorDecision`,
  from the MD-approval instant in Asia/Kolkata; stored on both the `MD_APPROVAL` decision row and
  (denormalized, for dashboard queries) `medical_claims.cutoff_cycle_year/month`. **Status: implemented
  this session.**
- **MED-9 - Duplicate Invoice Prevention.** `MedicalInvoiceIdentityService` reserves a canonical
  invoice identity (normalized issuer + normalized invoice number + document date + amount - not a
  file hash) the moment those fields become known, via `MedicalClaimDocumentService.identify()`
  (never at `upload()`, since no extraction provider exists). Enforced by a partial unique index on
  `canonical_key` (`WHERE released_at IS NULL`) - system-wide, across every employee and claim, not
  just within one claim. A document with no recorded invoice number is deliberately left unreserved
  (a documented gap, not a silent exception - MEDICAL_WORKFLOW_REQUIREMENTS.md itself leaves "partial
  invoice claims" as a future decision). Released explicitly (never inferred) when a document is
  removed from a DRAFT claim or a claim is rejected by Bill Section/Finance - never once a claim
  reaches APPROVED_BY_FINANCE. **"Unified payment obligation" is intentionally not a new ledger** -
  the existing `pickedUpForPayment`/`paymentChannel` guard plus `ClaimSupplementaryBillService.createFor`'s
  idempotent reservation, now additionally gated by MED-7, already are the single authoritative
  payment obligation the requirement describes; building a parallel ledger would duplicate working,
  tested infrastructure. **Status: implemented this session** (duplicate-invoice half only).
- **MED-10 - Role-Specific Dashboards.** `MedicalClaimDashboardService` + one controller: read-only
  counts for Employee (own claims by status), Bill Section (pending receipt/awaiting decision/
  returned-by-Finance), Finance (pending/under examination/returned), Director Finance (claims
  awaiting concurrence) and Managing Director (awaiting approval + current cutoff cycle + claims
  approved in it) - kept separate from the operational screens. The DF/MD dashboards reuse MED-7's
  exact identity check (`requireCurrentDirectorFinance`/`requireCurrentManagingDirector`) before
  returning anything, for the same reason MED-7 never grants a role permission for the decision
  itself. **Status: implemented this session** (backend only - see MED-11).
- **MED-11 - Frontend Workspace.** `MedicalWorkspacePage` (tab composite, mirrors
  `TadaWorkspacePage`'s pattern) hosting: `MedicalDashboardPage` (role dashboards, DF/MD refusal
  rendered honestly rather than faked), `MyMedicalClaimsPage` (draft creation, beneficiary selection,
  treatment episode, document upload/identify, itemized expense lines with document linking, submit
  with a confirmation modal, submitted-version history with per-version admissibility review and
  print download), `MedicalEligibilityLookupPage` (DB-only reference lookup, explicit "not a sanction
  decision" disclaimer), `MedicalRateMasterAdminPage` (maker-checker submit/approve/reject/deactivate/
  history), `MedicalBillSectionWorkspacePage` (custody checklist kept visually and functionally
  separate from HR decision actions, per-line override with mandatory reason), `MedicalFinanceWorkspacePage`
  (examine/sanction/TDS with a server-authoritative net-payable preview, return/reject, no payment
  action exposed), and `MedicalAuthorityWorkspacePage` (DF/MD queues driven only by the backend's own
  identity-resolved dashboards - a user who is not the resolved authority sees the backend's refusal
  message, never a fabricated empty/zero queue). Routed at `/medical-claims/workspace`; reachable from
  every employee's dashboard (`nav-config.ts`) and from the Employee Claims & Bill Workspace sidebar
  group for Bill Section/Finance/Policy roles. Uses only the existing design system, auth, API client,
  and permission conventions - no new patterns introduced. The design mockup at `medical-workspace.html`
  was read as illustrative reference only; none of its sample data or rates were copied in.
  **Status: implemented this session.** 36 frontend tests added across 8 files (permission gating,
  navigation, validation, confirmation modals, version selection, override-reason requirements, and
  the DF/MD honest-refusal rendering); `tsc -b` introduces zero new errors against this repo's
  pre-existing 10-error baseline (unrelated files, not touched); `vite build` succeeds. **Not done**:
  no OCR/extraction vendor exists so "Upload and Identify" is always manual entry (by design, mirrors
  MED-2's fail-closed boundary); no automated browser/visual walkthrough was performed in this
  session (only `tsc -b`, `vitest`, and `vite build` were run) - a manual desktop/narrow-width check
  is still recommended before this is considered UI-complete.

## Part A - independent verification of MED-1 through MED-10 (this session)

Before building MED-11, every MED-1..MED-10 claim in this document was re-checked against the
actual current source (not the prior session's own completion report). Four substantive defects
were found and fixed, all via additive migrations (V261, V262 - nothing previously applied to real
`jcihrms` was rewritten):

- **MED-4 effective-dating gap (fixed)**: `MedicalRateMasterRepository.findActiveExact` matched any
  `ACTIVE` row regardless of its `effectiveFrom`/`effectiveTo`, so a not-yet-effective or already-
  expired rate could be matched against a claim's service date. Fixed by adding the service date as
  a real filter; the pre-existing partial unique index (one `ACTIVE` row per category/item/grade)
  means this fix can only turn a wrong match into a correct no-match, never introduce ambiguity.
  Claims with no service date now resolve to a new, explicit `UNRESOLVED_NO_SERVICE_DATE` status
  (V261 widens the status check constraint) rather than silently matching on identity alone.
- **MED-3 mutable-record leak (fixed)**: `MedicalClaimSubmission` never actually captured the
  treatment episode or beneficiary at submission time; `MedicalClaimPrintService` read those fields
  live off the mutable `MedicalClaim`/`EmployeeDependent`, so a later DRAFT edit after a return could
  silently rewrite history that had already been reviewed. V262 adds the missing snapshot columns;
  the print service and a new `admissibilityForVersion` now read exclusively from the frozen
  submission. A specific historical version's PDF and admissibility are now independently
  retrievable (`GET .../submissions/{version}/print` and `/admissibility`), not only the latest.
- **Payment-channel race (fixed)**: `ClaimsBillWorkspaceService.decideMedicalClaimChannel` read the
  claim with a plain (unlocked) `findById`, so two concurrent callers could both observe
  `pickedUpForPayment=false` and race onto different channels. Fixed with `findByIdForUpdate`; proven
  with a new real two-thread `MedicalClaimPaymentConcurrencyTest` (SALARY_BATCH vs
  SUPPLEMENTARY_BILL) asserting exactly one winner.
- **MED-9 duplicate-detection bypass (fixed)**: the canonical invoice-identity key included the
  claimed `amount`, so altering the amount on a resubmitted invoice silently produced a different key
  and bypassed duplicate detection entirely - exactly the bypass this session's instructions called
  out explicitly. Fixed: the key is now issuer + invoice number + document date only; the amount is
  corroborating evidence surfaced in the collision message (naming both amounts when they differ).
  A genuine same-document amount correction (no new invoice) remains an in-place update, not a new
  identity.

Everything else checked in Part A - the monthly cutoff's 25th/26th boundary math
(`PayrollAttendancePeriod.containing`), the MED-7 authority gate's identity-only access control, the
MED-9 partial-unique-index reservation/release lifecycle, and the "unified payment obligation" via
the existing `pickedUpForPayment` guard plus `ClaimSupplementaryBillService` - was read and found to
already match this document's claims; no further backend change was made for those areas. Full
regression after the four fixes: 109 `Medical*` backend tests, 0 failures/errors.

## Unresolved policy decisions carried forward from this session

- **Ceiling-by-quantity convention (MED-4)**: `ceiling = rateAmount x quantity` is this codebase's
  assumption, not a confirmed JCI policy. Confirm before relying on it for real disallowances.
- **No recurrence-window enforcement (MED-4)**: a rate master's `recurrenceMonths` (e.g. spectacles
  once per N months) is stored but never checked against the employee's claim history - needs a
  reliable "approved claim history" query, which is only fully meaningful once payment data settles.
- **Finance department identity (MED-7)**: `hrms.medical.finance-department-code` must be set, and a
  real Finance department + its POST-08 DIRECTOR authority configuration + post incumbency must exist,
  before Director Finance concurrence can ever succeed in a real deployment. Nothing is seeded.
- **No holiday/exception handling for the monthly cutoff (MED-8)**: the 25th-inclusive rule is
  applied literally, with no automatic extension for a holiday falling on/near the 25th - per the
  explicit instruction not to infer one.
- **Partial invoice claims (MED-9)**: allocating part of one invoice across multiple expense lines is
  out of scope, as the baseline requirements themselves flag it as a future design decision.

## What is explicitly NOT done (this session)

- No real approved rate values. MED-1 ships the schema and admin workflow only.
- No OCR/extraction vendor. MED-2 ships the fail-closed boundary only.
- No recurrence-window (e.g. spectacles-once-per-N-months) enforcement in MED-4's admissibility
  engine, and its quantity-multiplies-ceiling convention is a documented assumption, not a
  confirmed policy.
- No rounding-rule implementation anywhere in MED-4/5/6 - amounts are carried exactly as entered/
  computed; MEDICAL_SAMPLE_CLAIM_MAPPING.md itself flags rounding convention as unverified.
- The Director Finance concurrence gate (MED-7) cannot actually succeed in any real environment
  yet - it requires `hrms.medical.finance-department-code` to be set AND a real Finance department
  AND its POST-08 DIRECTOR authority configuration AND post incumbency to exist, none of which are
  seeded by this session.
- Partial invoice allocation (claiming part of one invoice across several lines) is out of scope
  for MED-9, as the baseline requirements document itself defers this to future design.
- The old `MedicalClaimController`/`MedicalClaimService` (DRAFT -> SUBMITTED -> VERIFIED_BY_HR ->
  APPROVED_BY_FINANCE) is untouched and stays feature-flagged off; every new portal/workspace
  endpoint built in MED-2 through MED-10 is additive, under new paths, and does not re-enable it.
- No deployment, no live payment execution, and no authority/rate seeding was performed for MED-11
  or any earlier phase - the Finance department/DIRECTOR authority configuration, post incumbency,
  and real approved rate values all remain genuinely unconfigured, and MED-11's own screens surface
  that honestly (the backend's own refusal messages, not a fabricated success state).
- Next Flyway migration number after this session's V261/V262 is **V263**.

## Rate data import update — 24 October 2026

Supersedes earlier statements that no rate data has been loaded: four user-specified charts are now stored in local jcihrms, with 2,285 source entries and 2,633 PENDING_REVIEW application master rows after grade expansion. Maker: employee 2827 / BITAN BISWAS. Undated chart effective date: 2026-10-01, confirmed by user; spectacles retains 2022-11-16. No imported rates are ACTIVE. See RATE_CHART_DATABASE_IMPORT.md for verification, source ambiguities, reproducible scripts and approval prerequisites. This update does not resolve recurrence, OCR or other production blockers.

## Finance authority configuration correction — 24 October 2026

The earlier assumption that a Finance department/authority did not exist was incorrect for local jcihrms. Verified FINANCE & ACCOUNTS, department code 20002, effective DIRECTOR configuration from 2026-09-01, and active substantive incumbent employee 2930 / KAUSHIK RAKSHIT from 2026-09-05. Medical configuration previously defaulted to blank and failed before POST-08 resolution. application.yml now defaults HRMS_MEDICAL_FINANCE_DEPARTMENT_CODE to 20002; explicit environment overrides remain supported. This selects the department scope, not the approver; existing POST-08 incumbent checks remain unchanged. Backend restart/redeployment required to load the configuration; live UI not verified.

## MED-12 — Document-to-draft generation pipeline + self-hosted OCR evaluation — 26 October 2026

Remediates the exact gaps this document's own MED-2/MED-11 entries called out: the employee flow
showed a blank itemized form as the default first step, `MedicalDocumentExtractionProvider` was
never actually called with real bytes, and no itemized/multi-line extraction contract existed.
Split and reported honestly as two halves, per the session's own instructions:

### MED-12A — preparation workflow and generation infrastructure (operational, engine-independent)

- **New flow**: Select beneficiary → Upload & Identify → **Generate First Draft** (new) or
  **Prepare Manually** (new, explicit, never mislabels a manual entry as system-generated) →
  Review & Edit (existing panels, now showing per-line provenance) → Submit & Print (unchanged).
  `MedicalClaim.draftPreparationStatus` (`DOCUMENT_INTAKE`/`GENERATION_PENDING`/`GENERATED`/
  `GENERATION_REQUIRES_REVIEW`/`GENERATION_UNAVAILABLE`/`MANUAL`) is a new, independent checkpoint
  column, the same shape as the existing `physicalBillStatus`/`financeBillStatus` columns.
- **Extraction contract fixed and widened**: `MedicalDocumentExtractionProvider.ExtractionRequest`
  now actually carries real stored bytes/MIME type/page range (the pre-remediation code passed
  `null, null`); `ExtractionResult` gained itemized `lines`, `patientNameOnDocument`,
  `documentWarningCodes`, `providerVersion`, `treatmentInfo`.
- **Real document-to-draft pipeline** (`MedicalClaimDraftGenerationService`): a canonical SHA-256
  input fingerprint (schema version + provider identity + employee + beneficiary + every
  document's byte-hash/identification fields) drives a status-dependent idempotency rule
  (`COMPLETED` + unchanged fingerprint → return unchanged; `UNAVAILABLE`/`FAILED` → always
  retryable, the OCR-recovery path; `PENDING` → reject, one in-flight run per claim, DB-enforced
  by a partial unique index). Three-phase execution (locked validate/fingerprint/decide → unlocked
  bounded provider call → re-locked re-validate/write) means a slow real OCR call never holds the
  claim row lock, and a discarded/submitted/changed claim's late results are detected and
  discarded, not written. A scheduled sweep reaps `PENDING` runs past their own deadline (a
  process-crash recovery path).
- **Immutable evidence vs. mutable review, kept apart on purpose**: `medical_claim_draft_generations`
  (run), `..._document_results` (complete per-document header/treatment/confidence snapshot,
  never updated after insert), `..._lines` (candidate expense lines, never updated after insert),
  `..._line_decisions` (the employee's re-decidable ACCEPT/EXCLUDE/RECONCILE_* outcome per line -
  a separate table, not a mutation of the evidence).
- **Category mapping, not invented**: a new `MEDICINE` `MedicalRateCategory` (pharmacy expenses no
  longer forced into an unrelated category); deterministic mapping only where unambiguous
  (`CONSULTATION_RECEIPT→CONSULTATION`, `DIAGNOSTIC_INVOICE→INVESTIGATION`,
  `PHARMACY_INVOICE→MEDICINE`); `HOSPITAL_BILL` and anything else ambiguous requires the employee
  to pick explicitly at accept time - never guessed to satisfy a non-null column. Admissibility
  rate-master matching stays a fully separate concept (a `MEDICINE` line will typically resolve
  `NO_RATE_MASTER_MATCH` today, honestly, since no medicine rate chart exists).
- **Reconciliation, never silently resolved**: header-total-vs-line-sum (`ARITHMETIC_DISCREPANCY`),
  same provider+invoice-number+net-amount on a different document
  (`POSSIBLE_DUPLICATE_ACROSS_DOCUMENTS`), document-vs-beneficiary name mismatch
  (`PATIENT_NAME_MISMATCH`), provider-flagged possible deposits. Any of these (or confidence <
  0.6) sets `requiresReview`, which `apply()` server-enforces as a blocking condition - a line
  cannot be accepted without an explicit `reviewConfirmed` on the decision.
- **Cross-run duplicate prevention, corrected**: `expense_identity_key` is **positional**
  (source document + line ordinal), not content-based - a provider+item+amount+date key would
  have merged legitimate repeated purchases and treated a routine invoice correction as a new
  expense. A DB unique index on `(claim_id, expense_identity_key)` backs the no-duplicate-insert
  guarantee structurally; a changed proposal at the same position requires an explicit
  `RECONCILE_KEEP_EXISTING`/`RECONCILE_REPLACE`/`RECONCILE_ADD_SEPARATE` decision, never a silent
  relink.
- **Submission provenance is per-line**, not one claim-level field (live bill lines, and therefore
  submitted lines, can originate from several generation runs plus manual additions):
  `MedicalClaimSubmissionLine.sourceGenerationLine` is frozen at submit time; `MedicalClaimSubmission.sourceGenerationIds`
  is a derived, non-authoritative convenience view.
- **Deletion retention stated explicitly** (not left implicit): generation evidence/decisions are
  retained on a discarded draft for audit, the same class as bill lines already were - see
  MEDICAL_DRAFT_DELETION.md's own MED-12A update.
- Migration **V277** (additive only; V253-V276 untouched) - **not yet applied to the operational
  `jcihrms` database**, consistent with every other unapplied MED-n migration already noted in
  this document. Next migration number after this session is **V278**.

### MED-12B — self-hosted OCR: evaluated, built, wired, disabled by default

PaddleOCR/PP-StructureV3 was evaluated against Tesseract and docTR on the actual development
machine (measured specs and results in MEDICAL_DOCUMENT_EXTRACTION_PROVIDER.md's MED-12B section)
and selected as the only candidate that measurably produces correct structured line items. A
self-hosted service (`ocr-service/`, FastAPI, models baked into the Docker image at build time, no
network access needed at runtime, loopback-only, bounded forked-process inference with a real,
verified `SIGKILL`-on-timeout) was built and wired through `RealMedicalDocumentExtractionProviderImpl`.
`hrms.medical.extraction.local-ocr.enabled` stays **`false` by default** - the measured resource
cost (~3.75GB RAM; every real request observed in this session took well over 150s, eventually
over 400s, not the eval script's 30-40s "warm" figure - see the MED-12B correction in that
document) is a genuine production blocker requiring a hardware/hosting decision, not something
this codebase should default into. **Honestly reported, not overstated**: the service, its
cancellation safety net, and the full Java pipeline are real and independently verified (including
two genuine timeout/SIGKILL events against the live container), but no single real document
completed an extraction within this session's available time - automatic first-draft generation
from a real upload is therefore not claimed complete. See that document for the full measured
comparison table, the exact remaining decisions, and `RealOcrServiceLiveWalkthroughIT` (written,
CI-excluded, ready to run with more time/host headroom).

### What is explicitly NOT done this session

- No recurrence-window/rounding changes (still MED-4's long-standing open items).
- No change to Bill Section/Finance/DF/MD/payment logic beyond the additive per-line submission
  provenance field.
- The OCR service's table-header parsing is a narrow, documented heuristic proven only against
  synthetic fixtures - not validated against real-world invoice layouts/wording.
- Provider/issuer name extraction from the real OCR service is not implemented (always `null`) -
  left honestly unavailable rather than guessed.
- No rate/finance/authority data changed; no real claim submitted; nothing deployed to shared
  infrastructure.

### 2026-10-26 MED-12B execution follow-up

Implemented a single pre-warmed spawned worker with bounded reuse (20 requests),
400-second hard inference deadline, terminate/kill-before-replace, and responsive
health checks. Seven supervisor tests pass. Two real synthetic pharmacy-invoice
extractions completed in 18.01 / 9.55 seconds on the same worker, each yielding
three lines and INR 185 total. This supersedes the earlier per-request cold-start
blocker and report of no completed extraction. See `ocr-service/README.md`.

The local Docker service was rebuilt and restarted. Full authenticated backend
draft generation and real prescription-field accuracy are still not established;
no financial policy or claim data changed in this follow-up.
