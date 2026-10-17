# Employee Personal Details, Disability, Qualifications & Past Service — V146

Scope: **Employee Onboarding** and **Edit Employee** only. Employee Self-Service, Profile, HR administration, e-Personal File and reporting screens were not changed. Shared backend validation, DTOs, entities, schema and master data were changed only so both forms enforce the same rules.

Status: implemented in the working tree; **V146 is NOT applied to the operational `jcihrms` database** (still Flyway V145). Applying it needs explicit release approval (Flyway applies it automatically on the next normal application start). The `schema-validation` profile is pinned to 145 and must be raised to 146 with that release — until then Hibernate validation of this tree against a V145 database fails by design.

## Migration

`backend/src/main/resources/db/migration/V146__employee_personal_disability_qualification_pastservice_options.sql` — the next safe version after V145. No historical migration was edited; nothing is deleted or rewritten except one additive backfill (below).

| Change | Detail |
|---|---|
| Last name optional | `employees.last_name` drops NOT NULL. `full_name` (was a generated column) becomes a trigger-maintained column: `concat_ws(' ', first, middle, last)` of the non-blank parts — identical to the old value whenever all parts exist. |
| Gender / marital status | `ck_employees_gender` + `TRANSGENDER`; `ck_employees_marital_status` + `LEGALLY_SEPARATED`; `ck_employee_dependents_gender` + `TRANSGENDER` (no dependents UI change). |
| Disability types | `disability_type_master`: new `superseded_by_code`; inserts `VH`, `HH`, `OH`, `MH` with the exact labels; the 7 earlier codes are **deactivated, not deleted**; suggestions only: Visual→VH, Hearing / Hearing Impairment→HH, Multiple→MH. Locomotor and the specific-illness entries get no suggestion (HR review). |
| Band + UDID | `employee_social_profiles`: `disability_percentage_band` (`BELOW_40`/`AT_LEAST_40`), `udid varchar(18)`; checks for band values, UDID format `^[A-Z]{2}[0-9]{16}$`, and "band/UDID only when PwBD"; unique partial index `uq_esp_udid`. The numeric `disability_percentage` column is untouched. **Additive backfill:** band set from the certified percentage where NULL (0/1/39→`BELOW_40`, 40/100→`AT_LEAST_40`). |
| Qualification | level check + `CA_CMA_CS`; course type check + `PRIVATE`. |
| Past service / incoming fund transfers | organisation-type checks + `PSB`, `PSI`. |
| Deliberately unchanged | Blood-group check (no `UNKNOWN` ever existed as a value — it was the empty option) and recruitment-mode check (`PROMOTION` stays legal in the DB for legacy rows; the API rejects new writes). |

## Business rules implemented

1. **Names** — first name mandatory; middle/last optional; trimmed, internal whitespace collapsed; each part must be Unicode letters/marks with single spaces (rejects digits, hyphens, dots, apostrophes, symbols). Same regex/message on frontend (`lib/employeeOptions.ts`) and backend (`PersonNameRules`). On **edit**, only name parts that actually changed are checked strictly, so legacy names never block unrelated edits. Errors are field-level (`fieldErrors`, HTTP 400).
2. **Blood group** — `Unknown` option removed; optional placeholder "Select blood group"; null/blank historical values displayed "Not recorded"; no mass update.
3. **Disability** — type ∈ {VH, HH, OH, MH}, band, UDID all required only when disability is declared; un-declaring clears all three. UDID uppercase-normalised, unique per employee, never written to audit values (SHA-256 fingerprint only) and returned only on the single-employee HR read.
4. **Double TA** — `DoubleTaEligibilityService`: eligible iff the (stored or percentage-derived) band is `AT_LEAST_40`; fail-closed; `assertEligible` rejects `BELOW_40`/unknown. **Eligibility flag + guard only — the Double TA payroll calculation was not built or changed.**
5. **Recruitment mode** — `PROMOTION` not selectable; draft upsert and finalize reject it with a field-level message (promotions belong to the Post Movement workflow). Legacy rows are preserved and still display.
6. **Qualifications** — `CA/CMA/CS`, `Private`; division/class list has no `FCD` (none existed in code or data); history preserved.
7. **Past service** — `PSBs`, `PSIs`.
8. **Leave** — `TRANSGENDER` is treated as `OTHER` for existing gender-restricted leave rules until HR issues a separate rule (`LeaveGenderEligibilityTest`).
9. **Self-service** — process/UI unchanged; where shared validation processes those records the band is derived server-side from the percentage.

## Data model / API payload fields

- `SocialProfileRequest` / `OnboardingSocialProfileRequest`: **new** `disabilityBand` (`BELOW_40`|`AT_LEAST_40`), `udid`; legacy `disabilityPercentage` still accepted but **ignored** on these forms.
- `SocialProfileResponse`: **new** `disabilityBand`, `doubleTaEligible` (read-only, derived), `udid` (single-employee read only), `legacyPercentageConflict`, `disabilityTypeActive`, `suggestedDisabilityTypeCode`, `udidMissing`.
- `EmployeeRequest` / `OnboardingPersonalDetailsRequest`: `lastName` optional. `EmployeeResponse.lastName` may be `null`.
- New enum values: `Gender.TRANSGENDER`, `MaritalStatus.LEGALLY_SEPARATED`, `QualificationLevel.CA_CMA_CS`, `CourseType.PRIVATE`, `PastServiceOrganizationType.PSB|PSI`. `GET /v1/master/disability-types` returns the 4 active types in fixed order.
- `Employee.firstAndLastName()` replaces `first + " " + last` in payroll-reporting/CPF/leave-reconciliation name printing (avoids "null") — no calculation changed.

## Changed / new files

**Backend (main):** `db/migration/V146__…sql`; entities `Employee`, `EmployeeSocialProfile`, `DisabilityTypeMaster`, `DisabilityBand` (new); enums `Gender`, `MaritalStatus`, `QualificationLevel`(+Converter), `CourseType`, `PastServiceOrganizationType`; `exception/FieldValidationException` (new) + `GlobalExceptionHandler`; services `PersonNameRules`, `UdidSupport`, `DisabilityProfileRules`, `DoubleTaEligibilityService` (all new), `EmployeeService`, `EmployeeSocialProfileService`, `EmployeeOnboardingService`; DTOs `EmployeeRequest`, `OnboardingPersonalDetailsRequest`, `SocialProfileRequest/Response`, `OnboardingSocialProfileRequest`; repositories `DisabilityTypeMasterRepository`, `EmployeeSocialProfileRepository`; `DisabilityTypeMasterController`; null-safe name printing in `LeaveReconciliationAdminController`, `CpfInterestRunService`, `PayrollReportingService`, `CpfDisputeSummaryResponse`, `CpfDisputeAdminResponse`, `PimsDataVerificationService`; `application-schema-validation.yml` (comment).
**Backend (tests):** `PersonNameRulesTest`, `DisabilityBandTest`, `UdidSupportTest`, `DisabilityProfileRulesTest`, `DoubleTaEligibilityServiceTest`, `EmployeeSocialProfileServiceTest`, `EmployeeOptionEnumsTest`, `LeaveGenderEligibilityTest`, `EmployeeV146IT` (real PostgreSQL), additions to `EmployeeServiceTest` / `EmployeeOnboardingServiceTest`, `testsupport/SchemaValidationProfileIT` (see note).
**Frontend:** `lib/employeeOptions.ts` (new shared lists + name/UDID rules), `types/api.ts`, `pages/hr/onboarding/{onboardingTypes,mappers}.ts`, `steps/{Step1Personal,Step4Qualifications,Step5PastService,Step6Employment,Step8Review}.tsx`, `components/employee/{EditEmployeeModal,EmployeeQualificationsPanel,EmployeePastServicePanel}.tsx`. Tests: `lib/employeeOptions.test.ts`, `Step1Personal.employeeFields.test.tsx`, `EditEmployeeModal.employeeFields.test.tsx`, `EmployeeQualificationsAndPastServicePanels.options.test.tsx`.

## Test commands and results

```
mvn -B -f backend/pom.xml test                         # unit suite
mvn -B -f backend/pom.xml test -Dtest=EmployeeV146IT   # real PostgreSQL (Testcontainers)
node frontend/node_modules/typescript/bin/tsc --noEmit -p frontend/tsconfig.app.json
node frontend/node_modules/vitest/vitest.mjs run --root frontend
```

| Suite | Result |
|---|---|
| `EmployeeV146IT` | 17 / 17 pass |
| Frontend `tsc --noEmit` | 0 errors |
| Frontend full vitest | 329 / 329 pass (41 files; +21 tests in 4 new files) |
| Backend `mvn test` (2,443 tests) | 2,404 pass; **39 fail (12 failures + 27 errors)**. All Task C suites pass (`PersonNameRulesTest`, `DisabilityBandTest`, `UdidSupportTest`, `DisabilityProfileRulesTest`, `DoubleTaEligibilityServiceTest`, `EmployeeSocialProfileServiceTest`, `EmployeeOptionEnumsTest`, `LeaveGenderEligibilityTest`, `EmployeeServiceTest`, `EmployeeOnboardingServiceTest`). The 39 are in CPF withdrawal/application/interest (`Unknown purpose code …`, "current ledger span"), `IncrementProcessingServiceIntegrationTest` (employee 2913), `SeparatedEmployeeDirectoryServiceIntegrationTest` (a named legacy employee), `Manpower4TierReportServiceIntegrationTest`, `AuditLogRepositoryTest`, `StateMasterRepositoryTest`, `CpfSelfServicePassbookServiceTest` — tests that expect seeded dev-database rows ("Dev DB has …", "seed cpf_s…"). None touches code changed here, but a clean-baseline run was **not** done to prove they fail without this change. |
| `SchemaValidationProfileIT` | **not re-run** — see note |

**`SchemaValidationProfileIT` note.** Its disposable database is now migrated to 146 (the schema the entities map) instead of 145, and the "database stays at exactly 145" case was replaced by "the profile leaves the history untouched". That edit changes a security-relevant test, so it needs your review before it is trusted; it has not been executed since the change (the first run before it failed only because the entities need V146 columns).

## Legacy values preserved / HR data-cleansing actions

- Legacy non-alphabetic names (3 known): kept; not blocked on unrelated edits; HR to correct when convenient.
- Retired disability types: kept, shown "(retired – HR review)" with the suggested VH/HH/MH replacement, never auto-applied. Locomotor and specific-illness entries need HR to pick a current type.
- The existing Hearing Impairment record is preserved and shows the HH suggestion until HR confirms.
- Missing UDID on declared disabilities: flagged (`udidMissing`); does not block unrelated edits.
- Band vs. certified-percentage disagreements: flagged (`legacyPercentageConflict`); never auto-corrected.
- Null/blank blood groups display "Not recorded".
- **Optional-last-name compatibility fix (follow-up, 2026-09-28, authorised):** `EmployeeResponse.lastName` is now `lastName?: string | null`; names are composed only through `lib/employeeName.ts` (`formatEmployeeName`, `employeeInitials`). Fixed display paths: `ess/ProfilePage` (`data.lastName[0]` crashed → initials helper), `ess/LeavePage` (name cell and ledger label, both printed "null"/"undefined"), `hr/OnboardingDraftsPage` (candidate name template string), `hr/onboarding/steps/Step8Review` (now uses the formatter). Displays for people who have both names are unchanged (LeavePage and the drafts list still show first + last, not middle). No backend, migration or business-rule change.
