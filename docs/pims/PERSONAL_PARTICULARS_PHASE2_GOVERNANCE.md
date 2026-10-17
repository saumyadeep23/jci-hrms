# PIMS Personal Particulars Phase 2 — Sports Quota, Ex-Servicemen & Disability Particulars

Governance/UI-boundary correction for three Personal & Bio-Data attributes, per the Phase 2 change request. Migration `V127__personal_particulars_governance.sql`.

## 1. Discovery summary

| Question | Sports Quota | Ex-Servicemen | Disability (employee-level) |
|---|---|---|---|
| Physically persisted | `employee_social_profiles.is_sports_quota` (V31) | `employee_social_profiles.is_ex_serviceman` (V31) | `employee_social_profiles.is_pwbd` / `disability_type` (free text) / `disability_percentage` (exact, V31) |
| Employee-level already? | **Yes** | **Yes** | **Yes** |
| Family & Nominee merely a UI placement issue? | Yes — DB was already correct | Yes — DB was already correct | N/A — was already under Personal & Bio-Data |
| Incorrectly tied to family/nominee in the DB? | No | No | No |
| Reports | Not consumed anywhere (not in `vw_jci_employee_master_360`, not in Ad-Hoc/Reservation Roster) | Same — not consumed anywhere | `is_pwbd`/`disability_type` in the 360 view; `disability_percentage` was not |
| Onboarding capture | Yes, but on the wrong wizard step (Family, Step 7) | Same | Yes, correct step (Personal, Step 1) |
| ESS view/edit (pre-Phase 2) | **Not reachable at all** — `SocialProfileRequest`/`Response` omitted both fields; no write path existed post-onboarding | Same defect | View: yes (self-or-HR_ADMIN GET). Edit: HR_ADMIN only, no ESS path |
| Historical values | Preserved — boolean flags, no migration needed | Preserved | Preserved — exact percentage was already authoritative, never a band |

**Conclusion:** the schema was never wrong. The defects were (a) UI placement (onboarding Family step instead of Personal & Bio-Data), (b) a DTO gap that made Sports Quota/Ex-Servicemen unmaintainable after onboarding finalized, and (c) `disability_type` being unconstrained free text with no governance/change-control on any of the three fields. No data migration of existing values was required or performed; V127 is purely additive.

## 2. What changed

- **UI relocation**: Sports Quota/Ex-Servicemen moved from the onboarding wizard's Family step to the Personal step, alongside Disability, under "Personal & Bio-Data." Not duplicated anywhere in Family & Nominee (they were never actually rendered there post-onboarding — the defect was onboarding-only).
- **DTO gap closed**: `SocialProfileRequest`/`SocialProfileResponse` now carry `isExServiceman`/`isSportsQuota` — HR can maintain these fields after onboarding via the existing HR_ADMIN-only `PUT /api/employees/{id}/social-profile` endpoint (unchanged permission model).
- **Disability Type control**: new `disability_type_master` table (7 seeded categories, same pattern as `religion_master`/`language_master` from V126). `employee_social_profiles.disability_type_id` is the new authoritative FK; the legacy free-text `disability_type` column is untouched and preserved for historical/unmatched values (best-effort case-insensitive backfill only maps exact label matches — no value is fabricated or force-reclassified).
- **Disability Percentage Band**: derived only (`DisabilityPercentageBand.forExact`), never stored. A percentage below 40% derives to no band (never folded into 40–49%).
- **Disability coherence (DIS23/24)**: every write path that sets `isPwbd=false` now force-clears type/percentage in the same call (`EmployeeSocialProfileService.applyDisabilityState`), both for direct HR edits and for change-request approval.
- **New governance framework — `PersonalParticularsChangeRequest`** (mirrors the existing `CpfTransactionDispute` self-raise/HR-adjudicate pattern): employees self-raise a correction request for Sports Quota, Ex-Servicemen, or the composite Disability group; HR approves/rejects. Composite atomicity for Disability (status+type+percentage always move together). A staleness check at approval time (structural snapshot comparison) refuses to apply a request if the authoritative record changed after it was raised.

## 3. Field governance table (Spec Section 100)

| Field | Authoritative Source | PIMS HR Mode | ESS Mode | Evidence Requirement | Composite Group | Owning Service | List Exposure | Notes |
|---|---|---|---|---|---|---|---|---|
| Religion | `religion_master` FK | Direct edit | View only (no ESS write path found) | — | — | `EmployeeService` | Suppressed on broad directory (`includeRestrictedParticulars`) | V126, unchanged this phase |
| National Minority Classification | Derived from Religion | Read-only (derived) | Read-only | — | — | `Employee.deriveNationalMinorityClassification()` | Same gate as Religion | V126, unchanged |
| Height | `employees.height_feet/inches` | Direct edit | View only | — | — | `EmployeeService` | Suppressed on broad directory | V126, unchanged |
| Mother Language | `language_master` FK | Direct edit | View only | — | — | `EmployeeService` | Suppressed on broad directory | V126, unchanged |
| Personal Mark of Identification | `employees.personal_mark_of_identification` | Direct edit | View only | — | — | `EmployeeService` | Suppressed on broad directory | V126, unchanged |
| Service Book Number | `employees.service_book_number` | Direct edit | View only | — | — | `EmployeeService` | Suppressed on broad directory | V126, unchanged |
| **Sports Quota** | `employee_social_profiles.is_sports_quota` | Direct edit (`PUT .../social-profile`) | **RESTRICTED_CHANGE_REQUEST** | Optional at submission | — (single field) | `EmployeeSocialProfileService` / `PersonalParticularsChangeRequestService` | Not in any report/list today | Newly maintainable post-onboarding (V127) |
| **Ex-Servicemen** | `employee_social_profiles.is_ex_serviceman` | Direct edit | **RESTRICTED_CHANGE_REQUEST** | Optional at submission | — (single field) | Same | Not in any report/list today | Newly maintainable post-onboarding (V127) |
| **Disability Status** | `employee_social_profiles.is_pwbd` | Direct edit | **RESTRICTED_CHANGE_REQUEST** | **Mandatory** at submission | Disability Particulars (status+type+%) | Same | `is_pwbd` in Employee 360 view / Reservation Roster (aggregate %) only | Distinct from the separate `PWBD_CERT` document-verification signal used by leave eligibility (unchanged, deliberately) |
| **Disability Type** | `disability_type_master` FK (`disability_type_id`) | Direct edit | **RESTRICTED_CHANGE_REQUEST** (part of composite) | Mandatory (with Status) | Disability Particulars | Same | `disability_type` (legacy text) in Employee 360 view; `disability_type_id` not yet wired into reporting | Controlled dropdown, 7 categories |
| **Disability Percentage / Band** | `employee_social_profiles.disability_percentage` (exact, authoritative); band derived | Direct edit | **RESTRICTED_CHANGE_REQUEST** (part of composite) | Mandatory (with Status) | Disability Particulars | Same | Not in Employee 360 view or Ad-Hoc report today | Band never independently stored |

## 4. Business confirmations (Spec Section 102)

| Confirmation | Value | Decided by |
|---|---|---|
| `SPORTS_QUOTA_ESS_CHANGE_POLICY` | `RESTRICTED_CHANGE_REQUEST` | User, this phase |
| `EX_SERVICEMEN_ESS_CHANGE_POLICY` | `RESTRICTED_CHANGE_REQUEST` | User, this phase |
| `EX_SERVICEMEN_EVIDENCE_POLICY` | `OPTIONAL_AT_SUBMISSION` | User, this phase |
| `DISABILITY_EVIDENCE_POLICY` | `MANDATORY_AT_SUBMISSION` | User, this phase |
| `DISABILITY_EXACT_PERCENTAGE_STORAGE` | `PRESENT` (pre-existing since V31 — exact percentage, not a band) | Discovery, confirmed by user |
| `DISABILITY_BELOW_40_UI_POLICY` | `EXACT_ONLY_NO_BAND` — display the certified percentage with no band badge below 40% | User, this phase |

## 5. Deferred / not in scope this phase

- **Reporting wiring**: `disability_type_id`, `disability_percentage`, `isExServiceman`, `isSportsQuota` are not yet added to `vw_jci_employee_master_360`, `Employee360Response`, or `AdHocReportService.ALLOWED_COLUMNS`. Per Spec Section 97 ("do not redesign all statutory reporting in this phase"), this was deliberately not expanded — adding new fields to a report surface is itself a privacy-exposure decision (Section 96) that deserves its own explicit authorization pass, not a drive-by addition. `ReservationRosterReportService`'s existing `is_pwbd`-based 4% statutory count is untouched and still correct.
- **Onboarding wizard**: only `disabilityTypeId` was wired into `Step1Personal`'s onboarding UI; a dedicated evidence-upload flow at onboarding time was not added (evidence for a *correction request* is handled by the new ESS change-request flow, which is a post-onboarding concept).
- **Dependent-level disability** (`employee_dependents.is_divyang`, CEA eligibility) is a different attribute of a different person (an employee's child) for a different purpose (Children Education Allowance) and was intentionally not touched.

## 6. Acceptance matrix (Spec Section 101)

| ID | Item | Status |
|---|---|---|
| P2-83 | Sports Quota persistence discovered | PASS |
| P2-84 | Ex-Servicemen persistence discovered | PASS |
| P2-85 | Sports Quota moved to Personal & Bio-Data UI | PASS |
| P2-86 | Ex-Servicemen moved to Personal & Bio-Data UI | PASS |
| P2-87 | Sports Quota removed from Family & Nominee UI | PASS |
| P2-88 | Ex-Servicemen removed from Family & Nominee UI | PASS |
| P2-89 | Existing Sports Quota data preserved | PASS (no migration touched existing boolean values) |
| P2-90 | Existing Ex-Servicemen data preserved | PASS |
| P2-91 | Family/Nominee domain unaffected | PASS (`EmployeeDependent`/`EmployeeFamilyNomineeCompositeService` untouched) |
| P2-92 | Existing disability model audited | PASS (this report, §1) |
| P2-93 | Existing disability data profiled safely | PASS — legacy free text preserved, only exact-label matches backfilled |
| P2-94 | Disability Type controlled dropdown implemented | PASS |
| P2-95 | 7 approved Disability Type options available | PASS (seeded in V127) |
| P2-96 | Disability Percentage controlled presentation implemented | PASS (exact input + derived band display) |
| P2-97 | 5 approved percentage bands available | PASS (`DisabilityPercentageBand`) |
| P2-98 | Exact certified percentage preserved where existing | PASS — never replaced by a band |
| P2-99 | Percentage band derived where exact percentage is authoritative | PASS |
| P2-100 | Below-40 data protected from false classification | PASS (`DisabilityPercentageBandTest.belowFortyDerivesToNoBand`) |
| P2-101 | Disability state/type/percentage consistency enforced | PASS (`EmployeeSocialProfileService.applyDisabilityState`, DIS23/24 tests) |
| P2-102 | Disability composite change request implemented | PASS (`PersonalParticularsChangeRequest`) |
| P2-103 | ESS direct disability mutation blocked | PASS (`EmployeeSocialProfileController` PUT remains HR_ADMIN-only; no other write path) |
| P2-104 | HR disability approval controlled | PASS (`hasRole('HR_ADMIN')` on the admin controller) |
| P2-105 | Disability BOLA verified | PASS (`getMine_anotherEmployeesRequest_isRejected_idorProtection`) |
| P2-106 | Disability scope enforcement verified | PASS (same IDOR test + role gate) |
| P2-107 | Disability audit verified | PASS (`EmployeeSocialProfile`/`PersonalParticularsChangeRequest` both implement `Auditable`) |
| P2-108 | Disability broad-list leakage blocked | DEFERRED — not newly exposed to any list/report this phase (see §5); pre-existing `is_pwbd`/legacy `disability_type` exposure on the Employee 360 single-employee view is unchanged, not a broad list |
| P2-109 | Disability frontend implemented | PASS (`EditEmployeeModal`, onboarding `Step1Personal`, ESS `PersonalParticularsPage`) |
| P2-110 | Disability frontend tests passed | PARTIAL — `tsc -b` and the existing 139-test Vitest suite pass; no new frontend unit tests were added for the new pages this phase |
| P2-111 | Sports/Ex-Servicemen frontend tests passed | PARTIAL — same as above |
| P2-112 | Legacy data preserved without fabrication | PASS |

## 7. Backend tests added

- `DisabilityPercentageBandTest` (8 tests) — band derivation, DIS11–21.
- `PersonalParticularsChangeRequestServiceTest` (14 tests, `@SpringBootTest` against a real Postgres via Testcontainers, migration V127 applied) — duplicate-pending rejection, no-mutation-on-submit/reject, composite atomicity, staleness guard (DIS29), IDOR protection (DIS31), evidence/required-field validation, direct-edit coherence (DIS23/24).
- Full backend suite (1921 tests) run after these changes: no new failures. 12 failures / 32 errors present in the full run are pre-existing and reproduce identically on the unmodified baseline (confirmed via `git stash`) — unrelated CPF Trust seed-data/interest-rate fixtures and one `@WebMvcTest` bean-wiring issue (`CookieBearerTokenResolver`), none touching this phase's code.

## 8. New API surface

- `GET /api/v1/master/disability-types` — any authenticated user.
- `GET/POST /api/v1/ess/personal-particulars/change-requests`, `GET/POST .../{id}`, `.../{id}/withdraw` — self-service, IDOR-safe (employee ID from JWT only).
- `GET /api/v1/hr/personal-particulars/change-requests`, `GET/POST .../{id}/approve`, `.../{id}/reject` — `HR_ADMIN`.
- `PUT /api/employees/{id}/social-profile` — unchanged endpoint, extended request/response DTOs (`isExServiceman`, `isSportsQuota`, `disabilityTypeId`, derived `disabilityPercentageBand`).
