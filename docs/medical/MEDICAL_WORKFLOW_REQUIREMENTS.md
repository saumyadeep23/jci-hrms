# Medical reimbursement: agreed workflow requirements

Recorded: 23 October 2026. Source: explicit user requirements in this chat. These requirements refine the proposed workflow in MEDICAL_REIMBURSEMENT_BASELINE.md. This is a specification, not a claim that implementation is complete.

## Workflow

1. Upload scanned prescriptions and invoices/supporting records. Generate an initial claim draft using document extraction and employee/beneficiary records. Flag uncertain or missing values rather than inventing them. Preserve this original system draft and extraction provenance.
2. Employee can modify the draft to their satisfaction before submission, including extracted values, expense classifications and documents. Retain the changes from the original draft. Recalculate references when relevant inputs change; employee edits do not change policy masters.
3. Employee submits the claim. Freeze a submitted version and generate a printable JCI-format claim for signature and physical submission with original invoices and copies of prescription/discharge summary as applicable. Print claim ID and version so the signed paper can be reconciled with its digital submission. Later corrections require a new version through return/resubmission, not silent edits to the submitted version.
4. Bill Section inspects the submitted claim and physical packet. Capture physical receipt, document inventory, original-invoice checks, missing documents and discrepancies. Authorized inspection roles: HR_ADMIN, HR_ADMIN_BILL, HR_MAKER_BILL.
5. Display database-driven reimbursable references to the checker, including source/rule, effective version, calculation basis, claimed amount and system-calculated eligibility. Checker may change the reimbursable amount. Preserve both system reference and reviewer decision, with a reason and actor/time for each override. Do not silently replace the system result or impose the reference ceiling as an absolute limit on the authorized override.
6. After first-level verification, HR approves and forwards to Finance. User-specified approvers: HR_Admin and Admin_Bill; proposed existing-role mapping is HR_ADMIN and HR_ADMIN_BILL (Admin_Bill is not a new role code). Inspection and approval are distinct actions.
7. Finance checks the complete trail: original system draft, employee changes, submitted version, system eligibility, HR approved reimbursable amount, supporting documents, physical checks and reasons for adjustments. Finance roles: FIN_ADMIN, FIN_ADMIN_DISB, FIN_MAKER_DISB. Return/clarification and resubmission must preserve earlier versions and decisions.
8. Finance chooses salary or supplementary-bill payment, records applicable TDS treatment, and submits the checked/sanctioned claim into the chosen payment path. Keep gross sanctioned amount, TDS, advance adjustment and net payable separately visible. Use existing authorized finance sanction/disbursement permissions; membership of a review role alone must not imply every payment authorization.
9. Every sanctioned medical reimbursement bill requires concurrence of Director Finance followed by approval of Managing Director before disbursement. This applies to both salary and supplementary-bill routes. Finance submission or sanction alone does not make a bill eligible for disbursement.
10. Retain complete claim history and supporting documents, through payment and reconciliation, including Director Finance concurrence and Managing Director approval.

## Mandatory concurrence and final approval

Sequence: Finance checking/sanction and proposed payment route/TDS -> Director Finance concurrence -> Managing Director approval -> payment readiness -> disbursement and reconciliation.

- Record each decision separately with the authorized official, designation/authority, timestamp, remarks and the exact sanctioned bill version reviewed. Do not equate a general Finance role with Director Finance concurrence or Managing Director approval.
- Preserve the amount, deductions, net payable, payment route and supporting-document manifest presented for concurrence/approval. Both authorities must be able to inspect the complete claim trail.
- Enforce both gates on the server in every payment route, including payroll pickup, supplementary-bill processing and final disbursement. Missing concurrence or approval blocks payment readiness and disbursement.
- A material revision to the sanctioned bill, including amounts, TDS/advance adjustments, payment route or supporting evidence, requires renewed concurrence and approval for the revised version. Earlier decisions remain in the history and do not authorize the revised bill.
- Returns or non-concurrence/non-approval must not advance the bill to payment. Record the decision and subsequent corrections without overwriting the previous submission.
- Detailed design must establish the authorized-user mapping and whether these decisions are recorded digitally or through verified signed physical orders. Neither method may treat ordinary Finance sanction as a substitute for these two decisions.

## Monthly approval gate

User requirement: medical bill approval has a monthly gate on the 25th. Record the cutoff in the monthly processing calendar and show its status on each claim.

Confirmed by the user: final Managing Director approval must be completed by the 25th, inclusive, to qualify for that monthly cycle. Bills receiving final MD approval after the 25th move to the next monthly cycle. Assess this using the final MD approval timestamp in Asia/Kolkata; preserve the assigned cycle in the audit trail. Earlier HR approval or Finance sanction does not satisfy this cutoff. Cycle eligibility is distinct from actual disbursement and does not itself mark a bill paid. Holiday treatment and any exceptional reopening authority remain unspecified; do not infer an automatic extension. The cutoff does not remove the mandatory Director Finance concurrence and Managing Director approval gates.

## Amount and version trail

Preserve separately: original extracted claim amounts; employee-edited submitted amounts; database-driven eligibility calculation; HR approved amounts; Finance sanctioned amounts; TDS; corporation advance adjustment; net payable; payment status/reference. Recalculations create versioned snapshots, including rate/rule version and inputs. Display differences and reasons side by side. Submitted documents must remain retrievable after replacements or resubmission.

An employee correction to a draft must not be interpreted as an entitlement override. Hospital deposits must remain separate from corporation advances. An automatic calculation or HR approval must not label a claim paid.

## Duplicate invoice prevention

- Enforce prevention on the server, across employees, dependents and both payment channels, not just within one browser session or claim.
- Exact file hashes detect repeated uploads; they are not sufficient for differently scanned copies of the same invoice.
- Maintain canonical invoice identities using verified issuer, normalized invoice number, date and corroborating patient/amount details. Low-confidence extraction requires reconciliation before submission/approval can bypass an unresolved duplicate warning.
- Represent multi-page invoices as one invoice with multiple pages, not multiple expenses. Prevent an invoice reused under different expense categories from being counted again.
- Reserve invoice identities transactionally when claims are submitted; concurrent submissions must not both acquire the same identity. Define explicit release/reuse handling for rejected or withdrawn claims, while retaining history. Paid invoice claims cannot be released for reuse.
- If partial invoice claims are needed, model allocation against a single invoice and prohibit duplicate expense lines or cumulative allocation above the supported amount. This is a future design decision, not an assumed exception allowing duplicates.
- Provide a documented review path for legitimate invoice-number collisions; retain evidence rather than silently overriding duplicate detection.

## Duplicate payment prevention

- One authoritative payment obligation per approved claim/version, with an exclusive channel reservation shared by salary and supplementary bills.
- Atomic database constraints/locking and idempotent processing must prevent simultaneous channel selection, repeated submissions, batch retries or duplicate disbursement records from creating a second payment.
- Reserving a salary batch or supplementary bill is distinct from settlement. Track reservation, approval, payment and reconciliation separately.
- Block switching channels while a live payment reservation exists. Release requires a recorded cancellation and reconciliation of the earlier route; never infer that a timeout means payment failed.
- Store settlement reference and payment linkage on the obligation. Supplementary and payroll processes must consult the same control. Reversals/corrections require explicit auditable records rather than clearing a paid flag.

## Acceptance scenarios

- Employee edits an extracted amount: draft history shows original and edited values; eligibility is recalculated with a new snapshot.
- Employee submits: printable version matches the frozen submission and includes a stable claim/version identifier.
- Physical packet has a missing original: inspector records discrepancy and it is visible before approval.
- HR changes a reference-based amount: Finance sees system amount, approved amount, actor and reason.
- Finance opens a claim: all versions and supporting pages are accessible subject to claim access permissions.
- Finance selects either channel and TDS treatment: gross, deductions and net reconcile, with no invented tax rate.
- A Finance-sanctioned bill without Director Finance concurrence or Managing Director approval cannot become payment-ready or be disbursed through either route.
- Managing Director approval cannot complete before Director Finance concurrence for the same bill version.
- A material change after concurrence/approval blocks payment until both decisions are renewed for the revised version; the old decisions remain auditable.
- Same invoice is rescanned or submitted concurrently in another claim: duplicate controls prevent double claiming or require identity resolution before proceeding.
- Two workers try to pick the claim for different payment routes: only one succeeds.
- Payment callback or batch processing is retried: no second payment obligation or settlement is created.
- Returned claim is resubmitted: previous submitted/approved versions and attachments remain in history.

## Items to resolve during detailed design

Confirm Admin_Bill means HR_ADMIN_BILL; establish maker/checker actor separation for HR and Finance; map Director Finance and Managing Director authorities and their decision-recording method; define TDS inputs and authorization, physical receipt gates, rounding, claim withdrawal/rejection invoice release and any partial-claim policy. Do not invent new roles or tax rules from these open items. User role labels otherwise map to existing uppercase application codes.

No application code or production records changed by recording these requirements.


## Additional workspace requirements

- Provide view and edit screens for medical policy/rate master data; restrict editing to authorized officials and preserve effective versions and source references.
- Employees can check eligibility using their HRMS scale/grade and search named tests, procedures or packages. Show applicable rate, unit, effective date, source and conditions. Employee reference lookup is distinct from claim approval.

## Department terminology — confirmed 24 October 2026

The user confirms that Finance and FINANCE & ACCOUNTS refer to the same department. For this workspace, Finance is the short display/business term for existing department code 20002 (FINANCE & ACCOUNTS). Do not create a separate Finance department or duplicate authority configuration. Resolve Director Finance through the existing department-scoped POST-08 authority and current incumbency; this terminology equivalence does not grant approval authority to other Finance employees.

## Employee claim navigation — implemented 25 October 2026

USER accounts see TA/DA Workspace, Medical Bill Workspace and Children Education Allowance under Employee Claims & Reimbursement. The group expands instead of linking to the staff-only overview. Self-service uses existing own-claim screens and server permissions; no new review, approval, payroll or disbursement permissions are granted. Staff overview/payroll remain permission-filtered. Four focused navigation tests and three CEA workspace tests passed; Vite production build passed. Broader validation encountered two existing navigation expectation mismatches and a MedicalWorkspacePage test import failure in the sandbox temporary cache; no claim of a full regression pass.

## Blank eligibility search — 25 October 2026

A blank or omitted search term must return all ACTIVE, currently effective rates within the selected category that apply to the authenticated employee: their designation-linked grade and universal rows. Self-service does not accept a browser-selected grade. If no grade is assigned, return universal rows only without guessing another grade. Named searches narrow the same applicable set. Effective-date checks use Asia/Kolkata.

## Document-to-draft generation — implemented 26 October 2026 (MED-12A), OCR evaluated but disabled by default (MED-12B)

Requirement 1's "generate an initial claim draft using document extraction" now has a real,
tested pipeline (MED-12A): select beneficiary → upload and identify documents → generate first
draft or prepare manually → review/accept/exclude each proposed expense line → submit. The
pipeline is engine-independent (fingerprinted, idempotent, bounded two-phase execution so a slow
real OCR call never holds the claim lock, immutable generation evidence kept separate from the
employee's own review decisions, per-line submission provenance). See
MEDICAL_WORKSPACE_IMPLEMENTATION_PLAN.md's MED-12 entry for the full design and
MEDICAL_DOCUMENT_EXTRACTION_PROVIDER.md for the extraction-provider seam itself.

A self-hosted OCR engine (PaddleOCR/PP-StructureV3, selected after a measured comparison against
Tesseract and docTR - see MEDICAL_DOCUMENT_EXTRACTION_PROVIDER.md) was evaluated, built as a
local, loopback-only service, and wired through the provider seam. It is **not enabled by
default** - `hrms.medical.extraction.local-ocr.enabled` stays `false` pending a resourcing
decision, since the measured cost on commodity hardware (~3.75GB RAM, 30-150+ seconds per page) is
real and needs dedicated infrastructure before enabling for real users. Until that decision is
made, "Generate First Draft" honestly reports automatic generation as unavailable and offers the
existing explicit "Prepare Manually" fallback - never a fabricated success.

## Draft deletion — implemented 26 October 2026

An employee may delete an own never-submitted draft after confirmation, including every supporting document attached to it. Submitted/returned historical bills are protected. Metadata and invoice reservations are removed transactionally; stored files are purged after commit with durable retries. A soft-deleted claim record retains the deletion audit. See MEDICAL_DRAFT_DELETION.md. V276 must be applied by backend deployment/restart.
