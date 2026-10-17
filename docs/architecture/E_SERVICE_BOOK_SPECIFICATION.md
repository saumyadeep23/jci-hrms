# e-Service Book — Legacy Service Book Replication Specification

**Document Status:** DRAFT — FUTURE IMPLEMENTATION SPECIFICATION
**Implementation Status:** NOT IMPLEMENTED
**Baseline:** Repository architecture inspected directly from source as of this exercise, against migration baseline B117, V1–V125 (frozen; untouched by this exercise).

CURRENT STATE / TARGET STATE / GAP / OPEN DECISION labels are used throughout. No proposed feature is described as operational.

---

## 1. Document Control

Repository: `E:\jci-hrms-dev-env`. Scope of this exercise: read-only architecture discovery + specification authoring. Files changed: exactly one (this file). Source template: `docs/Service book template.pdf` — unchanged, inspected only.

## 2. Purpose

Determine, from direct visual inspection of JCI's scanned physical Service Book and from direct inspection of current HRMS source, an evidence-based specification for a future **e-Service Book**: an on-screen view (six tabs matching the legacy Parts) and a downloadable PDF, both driven by one shared authoritative read model.

## 3. Scope

In scope: transcription of all 9 scanned pages; mapping each legacy field/column to an existing HRMS data source or flagging it as missing; a target architecture recommendation; RBAC/BOLA/security considerations; PDF design considerations. Not in scope: any implementation.

## 4. Non-Goals

Not building: backend services, DTOs, controllers, PDF renderer, React tabs, migrations, new tables, data migration, edit workflows, signature workflows. Not altering PIMS, CPF, ALMS, Payroll, Service Book Gate C, LTC (none exists), or RBAC.

## 5. Source Template

`E:\jci-hrms-dev-env\docs\Service book template.pdf`, 9 PDF pages, no embedded text layer (confirmed: `pdftotext` extraction yielded zero characters of body text — a pure image scan). No page-rendering tool (`pdftoppm`, `pdfimages`, Python) was available in this environment; pages were rendered to PNG via a locally-installed `mupdf` (WASM) Node script (see Appendix B) at 3×–7× scale and visually inspected, including targeted high-resolution crops of the two dense tables (Parts 3 and 6) to confirm exact wording. The rendering script and PNGs are scratch files outside the repository, not part of this deliverable.

## 6. Legacy Part Structure (confirmed against the actual scan)

| Part | PDF page(s) | Physical register page # (stamped) | Exact title as printed |
|---|---|---|---|
| Cover | 1 | (unnumbered) | "Service Book No." / "Employee Code" / "Provident Fund No." |
| 1 | 2–3 | 2 (page 2 unstamped), 1 | "PERSONAL PARTICULARS OF THE EMPLOYEE" (page 3); page 2 has no title, only labeled fields |
| 2 | 4 | 2 | "Details of Further Study of Incumbent During Service Tenure" |
| 3 | 5 | 4, 5 | no printed title found on the table itself — column table only |
| 4 | 6 | 34, 35 | "( RECORD OF POSTINGS )" |
| 5 | 7 | 38, 39 | "Particulars of Leave Travel Concession availed of by the employee." |
| 6 | 8–9 | 41, 42, 43 | "FORM OF LEAVE ACCOUNT" (See Rule 15) |

Note: the physical register's own stamped page numbers are non-contiguous (2→4→34→38→41) — this is a genuine multi-section bound register, not a simple 9-page booklet; large numeric gaps between Parts are consistent with intervening blank/ruled pages not included in this particular scan selection. This specification maps to the 9 **scanned PDF pages actually supplied**, per §0 of the task.

## 7. Template Transcription — Method

Every page was visually inspected at 3×–7× render scale (see §5). Where wording was ambiguous even at high zoom, it is recorded as `TEMPLATE_TEXT_UNCLEAR` below and in Appendix A, never guessed.

## 8. Current Service Book Architecture (CURRENT STATE)

- **Entity**: `EmployeeServiceBook` (table `employee_service_book`) — a single **flat, chronological event log**, one row per career event. `event_type` is a plain `VARCHAR` (legacy-migrated rows use free-form labels); new rows created via the modern endpoint are constrained to `CareerEventType`: `PROMOTION, TRANSFER, MACP, PAY_REVISION, PENALTY_WITHHOLD_INCREMENT, PENALTY_CENSUROUS, EOL_LWP, EARNED_LEAVE_ENCASHABLE, TRANSFER_RELEASE, TRANSFER_JOINING, TRANSFER_BENEFIT_EL_CREDIT, PAY_FIXATION`.
- **Controller**: `ServiceBookController` — `GET /api/service-book/{employeeId}/timeline`, secured by `@employeeSecurity.isSelf(...) or @rbac.hasPermissionInScope(authentication, 'SERVICE_BOOK_VIEW', #employeeId)` — the modern, **DB-backed** RBAC model (not a legacy role), REGION scope fails closed, SYSTEM_ADMIN has no implicit access.
- **Posting service**: `LeaveServiceBookPostingService` (Gate C, frozen) — owns leave-application sanction/cancellation entries and encashment/terminal reversal compensating entries; **exactly-once** via row lock + `existsBy...` check + DB unique index `uq_service_book_leave_source` (`leave_source_type, leave_source_id, COALESCE(leave_revision_id,0)`).
- **Frontend**: `ServiceBookPage.tsx` (ESS "My e-Service Book") — a **single chronological timeline** (`<ol>` of cards), not organized into Parts/tabs at all. `ServiceBookTab.tsx` (HR reports) is a similar read view for HR.
- **Conclusion**: the current Service Book is an **employment-history event log**, correctly treated by prior work (`docs/leave/SERVICE_BOOK_INTEGRATION.md`, Gate C) as authoritative for *that* purpose. It is **not** currently organized by Part, does not contain Personal Particulars, LTC, or the 33-column Leave Account structure, and its `event_type` vocabulary does not cover most of Part 3's or Part 4's granular legacy columns. The future e-Service Book is a **new presentation layer**, not a redesign of this event log — consistent with the brief's own framing (§15).

## 9. Current Source Systems (inventory)

| System | Key entities | Relevant fields |
|---|---|---|
| PIMS / Employee | `Employee` | `employeeCode`, `cpfAcNo`, salutation/first/middle/last/full name, `dateOfBirth`, `dateOfJoining`, `panNumber`, `aadhaarRefNumber` (already stored **masked**, `XXXX-XXXX-1234`), `phone`, `status`, department/designation/regionalOffice |
| PIMS / Address | `EmployeeAddress` | `AddressType.PERMANENT` (no separate "Hometown" qualifier) |
| PIMS / Family | `EmployeeFamilyDetails` | father's/husband's name and related family particulars |
| PIMS / Qualification | `EmployeeQualification` | degree, board/university, institution, passing year, division, verified flag |
| PIMS / Superannuation | `employee_superannuation_details` (DB-trigger `fn_calculate_jci_superannuation_date`) | authoritative retirement date |
| CPF | `Employee.cpfAcNo`, `cpf_balance_ledgers` | Provident Fund No. = `cpfAcNo` (confirmed in a prior identifier audit; `cpf_balance_ledgers` holds only balances, keyed by `employee_id`, no separate account-number PK) |
| Posting | `PostIncumbency`, `PostMaster` | post, employee, `assignmentType` (SUBSTANTIVE vs temporary), `startDate`, `endDate`, `orderReference` |
| Pay | `RegularPayFixation`, `GradeScaleMaster`, `DaRateHistory` | historical basic pay, scale, DA rate — all effective-dated |
| Leave / ALMS | `LeaveBalance` (unified EL/HPL pool), `LeaveEntitlementBalance` (legacy), `LeaveLedgerEntry`, `LeaveApplication`, `LeaveEncashmentApplication` | current and historical leave facts — V121/V122 frozen baseline |
| Service Book | `EmployeeServiceBook` | career-event log, incl. `PENALTY_WITHHOLD_INCREMENT`/`PENALTY_CENSUROUS` (directly relevant to Part 3 col 15) |
| LTC | **none found** | grep across the entire backend for LTC/"Leave Travel" entities returned nothing |

## 10. Source-of-Truth Principles

Per the brief's §45: every displayed field must have ONE authoritative source or ONE explicit historical-snapshot source. This specification never proposes a second Leave ledger, a second EL/HPL balance, a second Service Book, or a second posting-history table.

---

## 11. Part 1 — Personal Data (pages 1–3)

Cover fields: Service Book No. (see §18 — no current field), Employee Code (`Employee.employeeCode`), Provident Fund No. (`Employee.cpfAcNo`), Shri/Smt./Kumari + name (`Employee.salutation` + name fields).

Page 2 fields (bilingual labels, transcribed in Appendix A): Date of Birth, Date Of Joining, Aadhaar Card No., Pan Card No., Date of Retirement, Gratuity Send on, Leave Salary Send on, Remarks.

Page 3 ("PERSONAL PARTICULARS OF THE EMPLOYEE"), 14 numbered items — see Appendix A for the complete verbatim list, including the finger-impression sub-labels and the two closing notes about five-year re-attestation.

**Gratuity Send on / Leave Salary Send on**: no matching field found on `TerminalSettlement` or elsewhere — **MISSING_SOURCE**.
**Scheduled Caste/Tribe particulars, height, personal identification mark, medical-examination status, character/antecedents verification, fingerprint impressions, wet-ink signatures**: no digital equivalent found anywhere — these are manual, physical-register-only concepts. Classified **SERVICE_BOOK_MANAGED_FIELD_CANDIDATE** (§23 of the brief) pending an explicit decision on whether the e-Service Book should ever collect them at all, digitally.

## 12. Part 2 — Further Study (page 4)

Confirmed by direct visual inspection at two render scales (3× and a contrast-boosted 6×): the page contains **only** the title "Details of Further Study of Incumbent During Service Tenure" and plain, faint ruled writing lines — **no printed table, no column headings, no group headings, no numbered fields**. The faint marks visible in the scan are print bleed-through from the facing page, not content on this page. This is a genuine finding, not a rendering artifact.

`EmployeeQualification` exists as an authoritative PIMS source for education history (degree, institution, year, verification) and is the natural conceptual candidate to populate this tab, but there is **no template column structure to map it to** — the legacy page is free-form. Target: present `EmployeeQualification` rows in a reasonable tabular form under this tab's title, since it is the closest authoritative match, while flagging that the legacy template itself specifies no column contract here.

## 13. Part 3 — Service Records (page 5) — detailed mapping

Verified by high-resolution crop (7× scale, split left/right). **16 numbered columns**, spanning group headers "Leave taken" (cols 8–10), "Length of Service" (cols 12–13), "Credit of leave"/"LEAVE" is not present here (that's Part 6) — and on the right half, group header "LEAVE" (cols 12–13, "Nature and duration of leave taken" / "Period").

| Col | Exact heading (verbatim) | Likely source | Classification |
|---|---|---|---|
| 1 | Name of Post and Scale of Pay | `PostIncumbency.post` (→`PostMaster`) + `RegularPayFixation`/`GradeScaleMaster` | DERIVED_READ |
| 2 | Whether substantive of officiating/whether permanent or temporary *(sic — "of" as printed, likely a template typo for "or")* | `PostIncumbency.assignmentType` (SUBSTANTIVE vs temporary) + `Employee` employment category | DIRECT_READ |
| 3 | Pay in Substantive Post | `RegularPayFixation.basicPay` (historical) | HISTORICAL_SNAPSHOT |
| 4 | Additional pay for officiating | none found | MISSING_SOURCE |
| 5 | Other emoluments falling under the term "Pay" | none found | MISSING_SOURCE |
| 6 | Date of appointment | `PostIncumbency.startDate` | DIRECT_READ |
| 7 | Signature of employee | none — physical only | NO_CURRENT_SOURCE |
| 8 | Signature and Designation of the Head of the Office or other attesting officer in attestation of columns 1 to 7 | none — no generic "attested by" field on `PostIncumbency` | NO_CURRENT_SOURCE |
| 9 | Date of termination of appointment | `PostIncumbency.endDate` | DIRECT_READ |
| 10 | Reason of termination such as promotion, transfer, dismissal and resignation | partially — `CareerEventType.PROMOTION`/`TRANSFER` exist, but no generic "reason" field ties to `PostIncumbency` end | BUSINESS_CONFIRMATION_REQUIRED |
| 11 | Signature of the Head of the office or other attesting officer in attestation of columns 9 & 10 | none | NO_CURRENT_SOURCE |
| 12 | Nature and duration of leave taken *(under group "LEAVE")* | `LeaveApplication` rows (ALMS) filtered to the posting tenure | DERIVED_READ (Gate C boundary: reference, never duplicate) |
| 13 | Period *(under group "LEAVE")* | same | DERIVED_READ |
| 14 | Signature of the Head of the Office or other attesting officer in attestation of columns 12 & 13 | none | NO_CURRENT_SOURCE |
| 15 | Reference to any recorded punishment or reward given to the employee | `EmployeeServiceBook` events of type `PENALTY_WITHHOLD_INCREMENT`/`PENALTY_CENSUROUS` | DIRECT_READ (SERVICE_BOOK_EVENT) |
| 16 | REMARKS | `EmployeeServiceBook.remarks` on the relevant event | DERIVED_READ |

**Do not create a giant independent `ServiceRecord` table.** Every row of this Part should be assembled at read time from `PostIncumbency` + `EmployeeServiceBook` + `RegularPayFixation`, joined by employee and effective date — persistence is only justified for the columns marked MISSING_SOURCE/NO_CURRENT_SOURCE, and only after a business decision to collect them at all (§48).

## 14. Part 4 — Record of Postings (page 6)

Title "( RECORD OF POSTINGS )", repeated identically on the two-page spread. Columns (no numbers): **Place of Posting** | **Date** (group: **From** / **To**) | **No. and date of the Order** | **Remarks**.

| Column | Source | Classification |
|---|---|---|
| Place of Posting | `PostIncumbency.post` → `PostMaster` → office/department | DERIVED_READ |
| Date: From | `PostIncumbency.startDate` | DIRECT_READ |
| Date: To | `PostIncumbency.endDate` | DIRECT_READ |
| No. and date of the Order | `PostIncumbency.orderReference` (no separate order *date* field found — only the reference string) | DIRECT_READ (partial — order date not separately modeled) |
| Remarks | none on `PostIncumbency` itself; derivable from a linked `EmployeeServiceBook` TRANSFER event's remarks, if one exists for the same transition | DERIVED_READ / MISSING_SOURCE when no linked event exists |

`PostIncumbencyService`/`PostIncumbencyRepository` already exist and are the authoritative posting-history source — **reuse directly, do not duplicate.**

## 15. Part 5 — LTC (page 7)

Title: "Particulars of Leave Travel Concession availed of by the employee." Columns: **Block Year** | **Period of Leave availed of for purpose of enjoying LTC** | **No. of members of the family who enjoyed the concession** | **Amount of Reimbursement made** | **Remarks**.

| Column | Classification (per brief §10 vocabulary) |
|---|---|
| Block Year | NO_CURRENT_SOURCE |
| Period of Leave availed of for LTC | NO_CURRENT_SOURCE |
| No. of members of the family who enjoyed the concession | NO_CURRENT_SOURCE (`EmployeeFamilyDetails` exists but is not linked to any LTC concept) |
| Amount of Reimbursement made | NO_CURRENT_SOURCE |
| Remarks | NO_CURRENT_SOURCE |

**No LTC module, entity, table, controller or service exists anywhere in this codebase** — confirmed by an exhaustive grep for LTC/"Leave Travel". This entire Part is **LTC_SOURCE_GAPS = BUSINESS_CONFIRMATION_REQUIRED** for a future data model; this task does not build it.

## 16. Part 6 — Leave Account (pages 8–9) — detailed mapping

Page 8 (physical p.41) is the form header + 6 numbered NOTES (verbatim in Appendix A), referencing "Col. 11", "Col. 6", "31-12-1979", "Col. 12 to 16", "Col. 32" — confirming this is a **standard Government-of-India Form of Leave Account** (per "See Rule 15"), not a JCI-bespoke design. Page 9 (physical pp.42–43) is the table itself: **33 columns** (1–22, then 22A/22B/22C, then 23–33), under top group headers "EARNED LEAVE" (cols 1–16), "HALF-PAY LEAVE" (cols 17–22), and "(ON PRIVATE AFFAIRS AND ON MEDICAL CERTIFICATE INCLUDING COMMUTED LEAVE AND LEAVE NOT DUE)" (cols 22A–33). Full verbatim column list is in Appendix A.

**Critical finding**: this legacy accounting model (half-yearly EL credit tranches, `1/10th E.L. to be deducted from EOL in Col. 5`, separate "Against the earning on half-pay" vs "Commuted leave on Medical Certificate on Full pay" vs "Commuted leave without Medical Certificate" vs "Leave not due limited to 860 days") is **structurally different** from the current ALMS unified-pool model (`LeaveBalance`: permanent/buffer EL+HPL in one account, reserved/used/available days — see `docs/leave/LEAVE_ACCRUAL_ENGINE.md`, V121). The current engine does not track "1/10th EOL deduction," half-yearly credit tranches, or a separate "against earning on half-pay" ledger dimension at all.

| Column group | Example columns | Classification |
|---|---|---|
| Top-level current balance facts | col 7 (Total E.L. at credit), col 16 (Leave at Credit) | DETERMINISTIC_DERIVATION — a current EL/HPL balance as of a date IS derivable from `LeaveBalance`, but not in the exact half-yearly-tranche shape the template expects |
| Debit/credit event history | cols 8–10 (Leave taken from/to/days), col 11 (Balance on return) | DIRECT_LEDGER_FIELD via `LeaveLedgerEntry`, again not in half-yearly-tranche shape |
| Length-of-service / completed-years columns | cols 12–14 | DETERMINISTIC_DERIVATION from `Employee.dateOfJoining` |
| Half-yearly credit mechanics (1/10th EOL deduction, calendar half-year tranches) | cols 3–6 | LEGACY_TEMPLATE_FIELD_WITH_NO_CURRENT_SOURCE — the current engine does not compute or store this |
| Half-pay-leave sub-ledgers (against earning / commuted on medical certificate / commuted without medical certificate / leave-not-due) | cols 17–29 | BUSINESS_CONFIRMATION_REQUIRED — whether/how to present these given the unified-pool model has no equivalent breakdown |
| Totals/balances (cols 30–32) | — | DETERMINISTIC_DERIVATION in principle, but only once the component columns above are resolved |
| Other kinds of leave taken (col 33) | — | DERIVED_READ from `LeaveApplication` rows outside EL/HPL |

**Mandatory boundary (per the brief's §12, reaffirmed here): the e-Service Book must render this Part as a VIEW over the authoritative ALMS ledger — it must never compute or store a second EL/HPL balance, never independently calculate accrual, debit, opening balance, EOL reduction, or Commuted Leave accounting.** Where the legacy column shape cannot be faithfully derived without inventing a rule, the correct behavior is to say so (`LEGACY_TEMPLATE_FIELD_WITH_NO_CURRENT_SOURCE` or `BUSINESS_CONFIRMATION_REQUIRED`), never to fabricate a value.

---

## 17. Template-to-Data Mapping — see §11–16 and Appendix A. No field was mapped without direct source verification; every MISSING_SOURCE/NO_CURRENT_SOURCE finding was confirmed by grep or targeted file reads, not assumed.

## 18. Historical Snapshot Requirements

Current-master-data fields (name, designation, department) are **not** sufficient to reconstruct historical Part 3/Part 4 rows — e.g. an employee's designation at a 2015 posting is not the same as their current designation. `PostIncumbency` and `RegularPayFixation` are already effective-dated / start-end-dated, so **no new snapshotting mechanism is needed** for Parts 3–4; the existing historical rows already serve this purpose when read at the correct point in time. Part 6 would need snapshot-correct rendering only if/when the half-yearly-tranche gap (§16) is resolved.

## 19. Target UI

Header/employee summary, then six tabs matching the legacy Parts exactly (§21 of the brief), reusing `Card`/`Badge`/`EmptyState`/`LoadingState` UI primitives already used by `ServiceBookPage.tsx` and `LeaveFinancialProcessingPage.tsx`. Wide tables (Parts 3, 6) need sticky first column + sticky header + controlled horizontal scroll or a full-screen register mode — conceptual only, not designed here.

## 20. Target PDF

Orientation by content, decided from the actual template inspected: **Part 1 — Portrait** (label/value form); **Part 2 — Portrait** (title + free text, no wide table); **Part 3 — Landscape** (16 columns); **Part 4 — Landscape** (5 columns, wide "No. and date of the Order"/"Remarks" cells); **Part 5 — Landscape** (5 columns, moderate width — Portrait may also work but Landscape keeps consistency with the LTC concept's likely long text in "Period"); **Part 6 — Landscape, very likely multi-page/wide-format** (33 columns cannot fit one A4 landscape page without either a continuation scheme or a materially reduced font — recommend a continuation-page design, not column-dropping).

## 21. View/PDF Shared Read Model

Target: one `eServiceBookReadService` (conceptual name only) producing a canonical per-Part read model consumed by both the JSON API (UI) and the PDF renderer — no separate PDF-only calculation path, per the brief's §28.

## 22. Security / RBAC / BOLA

Current: `SERVICE_BOOK_VIEW` is already a DB-backed permission (`RbacSecurity.hasPermissionInScope`), scoped `SELF`/`OFFICE`/`HO`/`ALL_JCI` (`REGION` fails closed), granted to `HR_ADMIN`, `HR_ADMIN_PERS`, `HR_MAKER_PERS` (V124). Self-view is via a separate `@employeeSecurity.isSelf` check, independent of the permission grant. **Target for the e-Service Book: reuse this exact mechanism for every Part and for PDF download — no new permission code is obviously needed, since the existing `SERVICE_BOOK_VIEW` scope model already answers "who can view whose Service Book."** PDF download must enforce the identical `@employeeSecurity.isSelf(...) or @rbac.hasPermissionInScope(..., 'SERVICE_BOOK_VIEW', ...)` check, never a separate/weaker one.

## 23. Sensitive Data Handling

Aadhaar: **RESOLVED_BY_EXISTING_IMPLEMENTATION for normal display** — `Employee.aadhaarRefNumber` is already stored in **masked form** (`XXXX-XXXX-1234`) by the backend before persistence (confirmed in `frontend/src/types/api.ts`'s own comment and the onboarding masking helper `maskAadhaar()`); the system never retains the raw 12-digit number, so ordinary JSON/UI display of this field is already policy-safe by construction. **PDF retention is a separate, narrower open question** (§48): even the masked reference, once baked into a downloadable, offline-retainable PDF, may warrant a stricter decision than on-screen display — not resolved here.

## 24. Audit / Provenance

`EmployeeServiceBook` rows carry `AuditableEntityListener`; `PostIncumbency`/`RegularPayFixation` similarly audited. A future e-Service Book read model that only *reads* these sources inherits their existing audit trail — no new audit mechanism is required for REUSE_AS_IS fields. Fields with no current source (§11–16 MISSING_SOURCE/NO_CURRENT_SOURCE) would need their own provenance design only if a future decision brings them into scope.

## 25. Legacy Data Migration Gaps

| Field/Part | Classification |
|---|---|
| Service Book No. | BUSINESS_CONFIRMATION_REQUIRED (no field, no allocator) |
| Gratuity/Leave Salary "Send on" dates | MANUAL_TAKE_ON_CANDIDATE |
| Height, ID mark, medical exam, character verification, fingerprints, wet signatures | NOT_REQUIRED unless a future business decision says otherwise (see §11) |
| Part 2 (Further Study) | NOT_REQUIRED to migrate as a distinct structure — no template columns exist to migrate into |
| Part 3 cols 4, 5, 7, 8, 11, 14 (additional/other pay, all attestation signatures) | LEGACY_DATA_MIGRATION_CANDIDATE only if historically significant; otherwise NOT_REQUIRED |
| Part 5 (LTC), entire | BUSINESS_CONFIRMATION_REQUIRED — needs a data model decision before migration can even be scoped |
| Part 6 half-yearly-tranche mechanics (cols 3–6, 17–29) | BUSINESS_CONFIRMATION_REQUIRED — see §16 |

Any future migration must preserve `SOURCE = PHYSICAL_SERVICE_BOOK` provenance and maker-checker verification, per the brief's §44 — not designed further here.

## 26. Current-vs-Target Gap Matrix

| Capability | Current implementation | Source evidence | Target requirement | Classification | Future change |
|---|---|---|---|---|---|
| Personal Data (Part 1) | `Employee` + `EmployeeAddress` + `EmployeeFamilyDetails` + superannuation trigger | §11, §9 | Read model assembling all Part-1 fields in template order | EXTEND_EXISTING | New read-model, no new storage for existing fields |
| Further Study (Part 2) | none (blank template page) | §12 | Present `EmployeeQualification` under this tab | NEW_PRESENTATION | UI only |
| Service Records (Part 3) | none as a single view; sources scattered across `PostIncumbency`/`RegularPayFixation`/`EmployeeServiceBook` | §13 | Aggregated read model per posting/pay-fixation tenure | NEW_READ_MODEL | No new tables for mapped columns; MISSING_SOURCE columns need a separate decision |
| Postings (Part 4) | `PostIncumbency` (unpresented as a Part) | §14 | Tabular view of `PostIncumbency` rows | NEW_PRESENTATION | UI only |
| LTC (Part 5) | none | §15 | New data model + workflow (out of scope here) | NEW_CAPABILITY | Full future implementation, BUSINESS_CONFIRMATION_REQUIRED first |
| Leave Account (Part 6) | ALMS unified-pool ledger, structurally different shape | §16 | Best-effort derived view of top-level facts; BUSINESS_CONFIRMATION_REQUIRED for tranche-level columns | EXTEND_EXISTING + BUSINESS_CONFIRMATION_REQUIRED | No new leave accounting; possible read-model-only derivation |
| Service Book No. | none | §18 | New allocator | NEW_CAPABILITY | BUSINESS_CONFIRMATION_REQUIRED |
| Employee Code | `Employee.employeeCode`, advisory-lock MAX+1 allocator | prior identifier audit | Display only | REUSE_AS_IS | none |
| PF Account No. | `Employee.cpfAcNo` | prior identifier audit | Display only | REUSE_AS_IS | none |
| PIMS integration | `Employee` + related | §9 | Read-only consumption | REUSE_AS_IS | none |
| CPF integration | `Employee.cpfAcNo`, `cpf_balance_ledgers` | §9 | Display only | REUSE_AS_IS | none |
| Posting history | `PostIncumbency` | §14 | Display only | REUSE_AS_IS | none |
| Promotion history | `EmployeeServiceBook` (`PROMOTION`) | §8 | Display only | REUSE_AS_IS | none |
| Pay fixation history | `RegularPayFixation`, `EmployeeServiceBook` (`PAY_FIXATION`) | §8, §13 | Display only | REUSE_AS_IS | none |
| Leave ledger | `LeaveBalance`/`LeaveLedgerEntry` (V121-frozen) | §16 | View only, never a second ledger | REUSE_AS_IS (for what it covers) | none to the engine itself |
| Gate C events | `LeaveServiceBookPostingService` | §8 | Reuse for any Part needing a Leave-linked Service Book event | REUSE_AS_IS | none |
| PDF | none (no PDF export found anywhere in `ServiceBookController`/pages) | §8 | New PDF renderer sharing the read model | NEW_CAPABILITY | Full future implementation |
| Self-service | `ServiceBookPage.tsx` (flat timeline, not Part-organized) | §8 | Six-tab Part view | NEW_PRESENTATION | UI only |
| HR view | `ServiceBookTab.tsx` | §8 | Same read model, HR-scoped | EXTEND_EXISTING | UI only |
| RBAC | `SERVICE_BOOK_VIEW`, DB-backed, already modern | §22 | Reuse as-is | REUSE_AS_IS | none |
| BOLA | `@employeeSecurity.isSelf` / `hasPermissionInScope` | §22 | Reuse for every Part + PDF | REUSE_AS_IS | none |
| Audit | `AuditableEntityListener` on source entities | §24 | Inherited | REUSE_AS_IS | none |
| Historical snapshots | `PostIncumbency`/`RegularPayFixation` already effective-dated | §18 | Reuse | REUSE_AS_IS | none for Parts 3–4 |
| Signature/certification | none found anywhere | §30 (below) | Undecided | BUSINESS_CONFIRMATION_REQUIRED | see Open Decision Register |

## 27. Recommended Target Architecture

**e-Service Book as an AGGREGATED READ MODEL** over existing authoritative modules — confirmed appropriate by evidence, not assumed from the brief's wording: every genuinely-existing field traced in §11–16 already lives in an authoritative, effective-dated, already-audited entity (`Employee`, `PostIncumbency`, `RegularPayFixation`, `EmployeeServiceBook`, `LeaveBalance`/`LeaveLedgerEntry`). No Part requires a new master-data table for fields that already exist elsewhere. The only places persistence might genuinely be needed are the MISSING_SOURCE/NO_CURRENT_SOURCE fields identified per Part (§11: Gratuity/Leave Salary dispatch dates, various signature/attestation fields; §12: none, by definition; §13: additional/other pay, attestation signatures; §15: the entire LTC data model; §16: the half-yearly-tranche mechanics) — a genuine **hybrid**: aggregated read model for everything that already exists, plus new, narrowly-scoped persistence only for fields a future business decision confirms are needed and have no home elsewhere. This matches the brief's own §39 framing exactly.

```
eServiceBookReadService (conceptual)
        │
        ├── Employee/PIMS (Part 1)
        ├── EmployeeQualification (Part 2, best-effort)
        ├── PostIncumbency + RegularPayFixation + EmployeeServiceBook (Part 3)
        ├── PostIncumbency (Part 4)
        ├── [new, if confirmed] LTC source (Part 5)
        └── ALMS Leave ledger (Part 6, view only)
                │
                ↓
        Canonical per-Part Read Model
           /          \
         UI            PDF
```

## 28. Conceptual API Contract

Reuse `GET /api/service-book/{employeeId}/timeline`'s existing auth pattern as the template for new endpoints — conceptually: `GET /api/e-service-book/{employeeId}/summary`, `/part-1` … `/part-6`, `GET /api/e-service-book/{employeeId}/pdf`, plus an ESS-self-scoped alias and an HR-scoped variant, all behind the identical `isSelf or hasPermissionInScope(SERVICE_BOOK_VIEW)` check (§22). Do not duplicate `GET .../timeline` — Parts 3/4 can be seen as structured views *derived from* the same underlying sources that feed it, not a competing API.

## 29. Performance / Ordering

Part 2: n/a (no rows). Part 3: chronological by `PostIncumbency.startDate`/pay-fixation effective date. Part 4: `PostIncumbency.startDate`. Part 5: block year (once a source exists). Part 6: ledger/account chronology (existing `LeaveLedgerEntry` ordering conventions). PDF must render complete data (no pagination limits); UI may paginate long histories. Avoid N+1 by batch-loading `PostIncumbency`/`RegularPayFixation`/`EmployeeServiceBook` per employee, mirroring the batching pattern already used by `LeaveEncashmentService.listForAdminReview()` elsewhere in this codebase. No caching of the authoritative Leave Account view.

## 30. Open Decisions

See the Open Decision Register (§ below) — this section is folded into it to avoid duplication.

---

## Open Decision Register

| Item | Status | Evidence/Note |
|---|---|---|
| `SERVICE_BOOK_NUMBER_ALLOCATION` | BUSINESS_CONFIRMATION_REQUIRED | No `serviceBookNo` field, table, or allocator found anywhere |
| `AADHAAR_ESERVICEBOOK_DISPLAY` | RESOLVED_BY_EXISTING_IMPLEMENTATION for normal display (masked at storage); PDF-retention nuance remains open | §23 |
| `LEGACY_ONLY_FIELD_EDITING` | BUSINESS_CONFIRMATION_REQUIRED | Every `SERVICE_BOOK_MANAGED_FIELD_CANDIDATE` (§11, §13) needs an explicit edit-ownership decision before any editing is built |
| `PHYSICAL_SERVICE_BOOK_DATA_MIGRATION` | BUSINESS_CONFIRMATION_REQUIRED | §25 |
| `DIGITAL_CERTIFICATION`/signature requirement | BUSINESS_CONFIRMATION_REQUIRED | No digital-signature evidence found anywhere in this codebase for any Service Book concept |
| `PDF_PART_DOWNLOAD_REQUIREMENT` (single-Part PDF, beyond the mandatory complete PDF) | BUSINESS_CONFIRMATION_REQUIRED | Brief requires complete-PDF at minimum only |
| `LTC_SOURCE_GAPS` | BUSINESS_CONFIRMATION_REQUIRED | §15 — no module exists at all |
| `PART2_FURTHER_STUDY_SOURCE_GAPS` | BUSINESS_CONFIRMATION_REQUIRED (low stakes — no template columns to violate) | §12 |
| `PART3_SERVICE_RECORD_SOURCE_GAPS` | BUSINESS_CONFIRMATION_REQUIRED | §13, columns 4/5/7/8/10/11/14 |
| `PART6_LEGACY_LEAVE_COLUMN_MAPPING` | BUSINESS_CONFIRMATION_REQUIRED | §16 — half-yearly-tranche mechanics have no current-engine equivalent |
| `AADHAAR_ESERVICEBOOK_PDF_RETENTION` (new, split out of the Aadhaar item above) | BUSINESS_CONFIRMATION_REQUIRED | §23 |

---

## Future Implementation Phases (conceptual only)

1. Aggregated read model for Parts 1, 3, 4 (fields already REUSE_AS_IS/DERIVED_READ) — the bulk of real user-visible value, zero new storage.
2. Six-tab UI over that read model, with empty-state handling per Part (§43 of the brief).
3. Part 2 presentation (`EmployeeQualification`, best-effort).
4. PDF renderer sharing the same read model (§20–21), starting with Parts 1/3/4.
5. Business confirmations for Part 5 (LTC) and Part 6 tranche mechanics — resolve before building either.
6. Part 6 view (top-level derived facts only, pending §16's confirmations).
7. LTC module (net-new), only after `LTC_SOURCE_GAPS` is resolved.
8. Signature/certification and Service-Book-No. allocator, only after their respective decisions.
9. Integrated UAT.

## UAT Requirements (future, not executed)

Exact heading/column/order fidelity against Appendix A for every Part; six-tab structure; Part-by-part data accuracy against source systems; ESS self-view and HR view; BOLA (cross-employee access attempts); Aadhaar masking in both UI and PDF; complete PDF generation, page continuation for Parts 3/6, wide-table rendering; UI/PDF value consistency (same read model); historical-snapshot integrity at a past point in time; confirmation of **zero** duplicate Leave accounting and **zero** duplicate Service Book events.

## Acceptance Criteria

A future implementation is complete only when: every REUSE_AS_IS/DERIVED_READ field in the gap matrix renders correctly in both UI and PDF from the one shared read model; every MISSING_SOURCE/NO_CURRENT_SOURCE/BUSINESS_CONFIRMATION_REQUIRED item has been either resolved by the business or is still explicitly flagged (never silently fabricated); Gate C and V121–V125 remain byte-unchanged; RBAC/BOLA is proven equivalent for View and PDF Download; the six Parts always render (even empty) rather than being silently omitted.

---

## Appendix A — Exact Template Headings (verbatim transcription)

### Cover (PDF p.1)
सेवा-पुस्तिका: / **Service Book No.:**
कर्मचारी कोड: / **Employee Code:**
भविष्य निधि सं.: / **Provident Fund No.:**
श्री/श्रीमती/कुमारी:- / **Shri/Smt./Kumari** ___________

### Part 1 — Page 2 (no printed title)
जन्म तिथि / **Date of Birth :**
कार्यभार ग्रहण करने की तिथि / **Date Of Joining :**
आधार कार्ड नं. / **Aadhaar Card No. :**
पैन कार्ड नं. / **Pan Card No. :**
सेवानिवृत्ति की तिथि / **Date of Retirement :**
ग्रेच्युटी भेजें / **Gratuity Send on :**
छुट्टी वेतन भेजें / **Leave Salary Send on :**
टिप्पणी : / **Remarks:**

### Part 1 — Page 3 — "PERSONAL PARTICULARS OF THE EMPLOYEE" (कर्मचारी का व्यक्तिगत विवरण)
1. Full Name (in block letter) — पूरा नाम
2. Permanent address (in full): (at Hometown) — स्थायी पता (पूरा विवरण): (गृह नगर में)
3. Father's Name and address: (also husband's name in the case of a female employee) — पिता का नाम और पता
4. Date of Birth — जन्म तिथि
5. Telephone No: — टेलीफ़ोन नंबर
6. If a member of 'Scheduled Caste' Scheduled Tribe, Particulars of Caste/Tribe: — अनुसूचित जाति/जनजाति
7. Education Qualification: — शैक्षणिक योग्यता
8. Height by measurement: (Without Shoes) — माप से ऊंचाई (जुता के बिना)
9. Personal mark of identification: — व्यक्तिगत पहचान चिन्ह
10. Whether medically examined: — क्या चिकित्सीय जांच की गई है
11. Whether character & antecedents verified: — क्या चरित्र एवं पूर्ववृत्त सत्यापित किया गया है
12. Left hand thumb & finger impression for the concerned employee only: — Little finger, Ring finger, Thumb, Middle finger, Fore finger
13. Signature of the employee with date: — कर्मचारी के हस्ताक्षर दिनांक सहित
14. Signature and designation of the Head of the office or other attesting officer: — कार्यालय प्रमुख या अन्य सत्यापन अधिकारी के हस्ताक्षर

Note:- 1. The entries in this page should be renewed of re-attested at least once in five years and signature in lines 12 and 13 should be dated
2. Finger prints need not be taken afresh every five years under the rules.

### Part 2 — Page 4
Title only: "Details of Further Study of Incumbent During Service Tenure" — no table, no columns (confirmed by high-resolution re-inspection; faint marks are bleed-through from the facing page).

### Part 3 — Page 5 (16 numbered columns, verified at 7× crop)
1 Name of Post and Scale of Pay | 2 Whether substantive of officiating/whether permanent or temporary | 3 Pay in Substantive Post | 4 Additional pay for officiating | 5 Other emoluments falling under the term "Pay" | 6 Date of appointment | 7 Signature of employee | 8 Signature and Designation of the Head of the Office or other attesting officer in attestation of columns 1 to 7 | 9 Date of termination of appointment | 10 Reason of termination such as promotion, transfer, dismissal and resignation | 11 Signature of the Head of the office or other attesting officer in attestation of columns 9 & 10 | [group "LEAVE"] 12 Nature and duration of leave taken | 13 Period | 14 Signature of the Head of the Office or other attesting officer in attestation of columns 12 & 13 | 15 Reference to any recorded punishment or reward given to the employee | 16 REMARKS

### Part 4 — Page 6 — "( RECORD OF POSTINGS )"
Place of Posting | [group "Date"] From | To | No. and date of the Order | Remarks

### Part 5 — Page 7 — "Particulars of Leave Travel Concession availed of by the employee."
Block Year | Period of Leave availed of for purpose of enjoying LTC | No. of members of the family who enjoyed the concession | Amount of Reimbursement made | Remarks

### Part 6 — Page 8 (physical p.41) — "FORM OF LEAVE ACCOUNT" (See Rule 15)
"THE JUTE CORPORATION OF INDIA LTD. (A GOVERNMENT OF INDIA ENTERPRISE)"
Name of Government Employee..... Date of birth.....
Date of commencement of continuous service .....
Date of quasi permanent/permanent employment..... Date of retirement/resignation.....

NOTES:
1. The Earned Leave due should be expressed in days.
2. When a Government Employee is appointed during the course of a particular calendar half year, E. L. should be credited @ 2½ days for each employed year and the fraction of a day will be rounded to the nearest day.
3. The old leave account in respect of existing Government Employee has to be closed and the balance as on 31-12-1979 will have to be carried forward to the new account in col. 11. While doing to the balance at credit on 31-12-1979 may be rounded off to the nearest day.
4. The entries in col. 6 should be in complete days. Fraction of a day will be rounded to the nearest day.
5. Period of extra ordinary leave should be noted in red ink.
6. The entries in Col. 12 and 13 should indicate only the beginning and end of completed years of service at the time the half pay leave commences. Where a Government Employee completes another year of service while on half pay leave, the extra credit should be shown in Col. 12 to 16 by making suitable additional entries and this should be taken into account while completing Col. 32.

### Part 6 — Page 9 (physical pp.42–43) — the table (33 columns, verified at 7× crop)
**[group EARNED LEAVE]**
[group "Particulars of service in the calendar half-year"] 1 from | 2 to | 3 Completed monthly of service in the calendar half-year | 4 E. L. credited at the beginning of half-year | 5 No. of days of EOL availed of during the previous calendar half-year | 6 1/10th E. L. to be deducted from the period in Col. 5 | 7 Total E. L. at credit in days Col. 4, 11, 6 | [group "Leave taken"] 8 from | 9 to | 10 No. of days | 11 Balance of E. L. on return from leave (Col 7—10) | [group "Length of Service"] 12 from | 13 to | 14 No. of completed years | [group "Credit of leave"] 15 Leave earned (in days) | 16 Leave at Credit (Col. 15, 32)

**[group HALF-PAY LEAVE]**
[group "Against the earning on half-pay"] 17 from | 18 to | 19 No of days | [group "Leave" *(heading continues toward the page break — see TEMPLATE_TEXT_UNCLEAR below)*, sub-group "Commuted leave on Medical Certificate on Full pay"] 20 from | 21 to | 22 No. of days

**TEMPLATE_TEXT_UNCLEAR** — Page: 9 (right half / physical p.43); Column: top-left margin, above the "Commuted leave without Medical Certificate..." group; Approximate location: just below the main parenthetical title, above column 22A's group box; Best visible reading: the single word **"taken"**, isolated, appearing to be a continuation of a heading ("Leave ... taken") that began on the facing (left) page — its precise structural role (whether it is part of column 19's or column 22's group heading, or a stray page-break artifact) could not be confirmed with certainty even at 7× crop. Recorded here rather than guessed.

**[group "(ON PRIVATE AFFAIRS AND ON MEDICAL CERTIFICATE INCLUDING COMMUTED LEAVE AND LEAVE NOT DUE)."]**
[group "Commuted leave without Medical Certificate for studies certified to be in public interest (limited to 180 day if pay converted into 90 days commuted leave in entire service)"] 22A from | 22B to | 22C No. of days | 23 Commuted leave converted into half pay leave (twice of col. 22 and 22C) | [group "Leave not due limited to 860 days in entire service", sub-group "On Medical Certificate"] 24 from | 25 to | 26 No. of days | [sub-group "Otherwise than on Medical certificate limited to 180 days"] 27 from | 28 to | 29 No. of days | 30 Total leave not due (col. 26 and 29) | 31 Total of half-pay leave taken (col. 19,23,30) | 32 Balance of half-pay leave on return from leave (col. 16,31) | 33 Other kinds of leave taken

*(Note: "180 day" and "860 days" are transcribed exactly as printed, including the singular "day" in the first instance — not corrected.)*

## Appendix B — Existing Source Evidence

`backend/src/main/java/in/gov/jci/hrms/entity/EmployeeServiceBook.java`, `CareerEventType.java`, `Employee.java`, `PostIncumbency.java`, `EmployeeQualification.java`, `EmployeeFamilyDetails.java`; `controller/ServiceBookController.java`; `service/LeaveServiceBookPostingService.java`, `PostIncumbencyService.java`; `security/RbacSecurity.java`; migration `V124__service_book_view_permission.sql`, `V109__leave_financial_revisions_and_encashment_snapshot.sql`; `frontend/src/pages/ess/ServiceBookPage.tsx`, `components/reports/ServiceBookTab.tsx`, `components/employee/EditEmployeeModal.tsx`, `pages/hr/onboarding/steps/Step1Personal.tsx` (Aadhaar masking), `types/api.ts`; `docs/leave/SERVICE_BOOK_INTEGRATION.md`, `docs/leave/LEAVE_ACCRUAL_ENGINE.md`; grep confirmed the complete absence of any LTC-named entity/service/controller anywhere in `backend/src/main/java`. Source template: `docs/Service book template.pdf`, rendered via a local, non-repository `mupdf` (npm) + `sharp` (npm) Node script for visual inspection only.
