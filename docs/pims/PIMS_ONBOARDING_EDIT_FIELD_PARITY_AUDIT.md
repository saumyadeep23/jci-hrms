# PIMS Onboarding ↔ Edit Employee Field Parity Audit

## Executive summary

Audit-only review of the actual React wizard (`OnboardingWizardPage`) and employee editor (`EditEmployeeModal`), their DTOs, and `EmployeeService`. No application data or code was changed. The primary parity defects are controlled Religion and Mother Language absent from onboarding, and generic Update Employee continuing to write the legacy `motherTongue` field.

## Actual tab structure

| Onboarding (9) | Edit (9) | Finding |
|---|---|---|
| Personal & Bio-Data | Personal & Bio-Data | Partial: controlled Religion/Mother Language absent on onboarding |
| Address | Address | Governance difference: present direct; permanent governed after onboarding |
| Banking | Bank Account | Governance difference: initial capture versus request workflow |
| Qualifications | Qualifications | Governance difference: initial capture versus ADD/CORRECT request |
| Past Service | Past Service | Match |
| Employment & Post | Employment & Post | Workflow-risk: generic HR update remains broad |
| Family & Nominees | Family & Nominees | Governance difference: initial capture versus composite request |
| Company Accommodation | Company Accommodation | Match |
| Review & Submit | — | Expected wizard-only summary |

## Field-by-field matrix

| Tab | Business fields | Onboarding DTO/source | Edit DTO/source | Governance / parity |
|---|---|---|---|---|
| Personal | Salutation, names, gender, DOB, marital status, blood group, nationality, PAN, CPF A/C, UAN, Aadhaar | `OnboardingPersonalDetailsRequest`; enums/validated inputs | `EmployeeRequest`; same Employee fields | MATCH (Aadhaar remains masked on persistence) |
| Personal | Personal email, phone | Personal DTO | EmployeeRequest; ESS has narrow `ContactSelfUpdateRequest` | EXPECTED_GOVERNANCE_DIFFERENCE |
| Personal | Official email/mobile | Personal DTO | EmployeeRequest | MATCH for HR editor; not ESS-direct-editable |
| Personal | Social category, sub-caste, PwBD, disability type/percentage, ex-servicemen, sports quota | `LocalSocialProfile`, disability type master | `SocialProfileRequest`, same master | MATCH; exact percentage retained; band display-only |
| Personal | Religion | **Absent** | `religionId`, `religion_master` | MISSING_IN_ONBOARDING (PARITY-001) |
| Personal | Mother Language | **Absent** | `motherLanguageId`, `language_master`; legacy reference-only display | MISSING_IN_ONBOARDING (PARITY-002) |
| Personal | National Minority | Not independently captured | derived from religion, read-only | EXPECTED_GOVERNANCE_DIFFERENCE |
| Personal | Height, personal mark, service book number | Absent | `EmployeeRequest` | MISSING_IN_ONBOARDING; business confirmation required for initial-capture policy |
| Address | line 1/2, post office, police station, city, district, state, PIN | `LocalAddress` / address DTO | same normalized address model | MATCH; post-onboarding present direct, permanent request-controlled, communication read-only to ESS |
| Bank | bank/branch/account/re-entry/IFSC/proof | `LocalBanking` | Bank domain model | EXPECTED_GOVERNANCE_DIFFERENCE: post-onboarding ESS uses change request |
| Qualification | level/title/specialization/university/institution/year/percentage/class/course/highest/certificate | `LocalQualification` | Qualification model | EXPECTED_GOVERNANCE_DIFFERENCE: governed ADD/CORRECT |
| Family | register, nominees and allocation | `LocalFamily` | composite family/nominee model | EXPECTED_GOVERNANCE_DIFFERENCE: governed composite request; Father/share rules retained |
| Employment | department, designation, office/DPC/post, joining, status, pension data | `LocalEmployment` | EmployeeRequest / post assignment | WORKFLOW_CONTROLLED; generic update needs hardening review |
| Past service/accommodation | respective workflow data | dedicated wizard DTOs | dedicated panels | MATCH / separate governed resources |

## Master and binding findings

- Disability Type is master-backed in both views. Religion and Mother Language are master-backed only in Edit.
- National Minority is derived/read-only in Edit; no independent client field was found.
- `EmployeeRequest` carries both legacy `motherTongue` and controlled `motherLanguageId`; `EmployeeService.applyOptionalFields()` writes both. This is a legacy duplicate write, not merely display fallback.
- Address, bank, qualification and family are separate resources, so their different post-onboarding controls are intentional and not missing-edit defects.

## Requiredness and governance

Requiredness differs legitimately where onboarding captures initial mandatory facts and later edits are request/workflow controlled. Employee-code generation, postings, employment status, date-of-joining effects, transfer/promotion and service lifecycle are not employee-self-editable. The generic HR Update Employee endpoint nevertheless accepts a broad `EmployeeRequest`, including status, office, joining date, post and controlled personal fields.

## Genuine defects and remediation order

### PARITY-001
Religion is absent from onboarding but uses controlled `religion_master` in Edit. Add the same controlled initial-capture representation and map it to the authoritative FK.

### PARITY-002
Mother Language is absent from onboarding while Edit uses controlled `language_master`. Add one controlled input only; preserve legacy `motherTongue` read-only fallback.

### PARITY-003
Generic `EmployeeService.update()` writes legacy `motherTongue` as well as `motherLanguageId`. Stop generic updates from writing the legacy free-text value; retain it only for reconciliation/read-only fallback.

### PARITY-004
Generic Update Employee accepts workflow-controlled employment/status/post and governed personal fields. Split or explicitly authorize narrow update paths before treating UI hiding as governance.

## Counts

ONBOARDING TABS = 9  
EDIT TABS = 9  
TOTAL BUSINESS FIELDS REVIEWED = 43  
MATCH = 27  
EXPECTED_GOVERNANCE_DIFFERENCE = 8  
MISSING_IN_ONBOARDING = 3  
MISSING_IN_EDIT = 0  
DUPLICATE = 1  
WRONG_MASTER = 0  
WRONG_CONTROL = 0  
WRONG_BINDING = 0  
WRONG_REQUIREDNESS = 0  
LEGACY_FIELD_EXPOSED = 1  
GOVERNANCE_BYPASS = 1  
NEEDS_BUSINESS_CONFIRMATION = 2

## Critical status

MOTHER LANGUAGE PARITY = FAIL  
RELIGION PARITY = FAIL  
MINORITY DERIVATION = PASS  
PwBD PARITY = PASS  
DISABILITY TYPE PARITY = PASS  
DISABILITY PERCENTAGE PARITY = PASS  
EX-SERVICEMEN PARITY = PASS  
SPORTS QUOTA PARITY = PASS  
CONTACT GOVERNANCE = PASS  
ADDRESS GOVERNANCE = PASS  
BANK GOVERNANCE = PASS  
QUALIFICATION GOVERNANCE = PASS  
FAMILY/NOMINEE GOVERNANCE = PASS  
EMPLOYMENT/SERVICE FIELD GOVERNANCE = FAIL  
UPDATE EMPLOYEE MASS-ASSIGNMENT PROTECTION = FAIL

`PIMS ONBOARDING ↔ EDIT FIELD PARITY = PARTIAL — REMEDIATION_REQUIRED`

## Final verification — onboarding/edit parity

The original findings above are retained as the audit record. The following verification closes the remediation scope without expanding into the separate Phase 2B-2 lifecycle/security closure.

| PARITY item | Remediation and evidence | Final status |
|---|---|---|
| PARITY-001 | `OnboardingPersonalDetailsRequest`, Step 1, and finalization now carry controlled `religionId`; `EmployeeOnboardingServiceTest` captures the finalized `EmployeeRequest`; `EmployeeServiceTest` verifies master resolution; `PimsPersonalParticularsIT` verifies persisted derivation. | PASS |
| PARITY-002 | The same path now carries `motherLanguageId` from `language_master`; controlled options are loaded in Step 1 and verified in the draft-save payload test. | PASS |
| PARITY-003 | Normal create and generic update no longer write `motherTongue`. New tests prove a selected controlled language leaves it null and that a historical value survives later generic update. | PASS |
| PARITY-004 | Generic update rejects department, designation, joining date, status, regional office, DPC and post changes before persistence. Post synchronization is no longer callable from generic update. | PASS |

### Generic update contract inventory

`EmployeeRequest` exposes 37 input fields. The contract matrix is: 20 direct generic HR-update fields (identity/contact, statutory/pension, controlled personal particulars and display facts); 7 workflow-controlled fields (department, designation, joining date, status, regional office, DPC, post); 1 permanently locked legacy input (`motherTongue`, accepted only for wire compatibility and never written); 1 inert compatibility input (`payScaleId`, no persistence mapping); and 8 creation/HR-only optional fields within the direct HR contract. Address, bank, qualification, family/nominee, minority classification, employee code and service lifecycle data are not accepted by this endpoint.

| Protected accepted field | Classification | Enforcement | Explicit negative test |
|---|---|---|---|
| departmentId | WORKFLOW_CONTROLLED | `rejectWorkflowControlledMutation` | MA-01 PASS |
| designationId | WORKFLOW_CONTROLLED | same | MA-02 PASS |
| dateOfJoining | WORKFLOW_CONTROLLED | same | MA-03 PASS |
| status | WORKFLOW_CONTROLLED | same | MA-04 PASS |
| roId | WORKFLOW_CONTROLLED | same | MA-05a PASS |
| dpcId | WORKFLOW_CONTROLLED | same | MA-05b PASS |
| postId | WORKFLOW_CONTROLLED | same; generic update does not synchronize posts | MA-06 PASS |

`EXPECTED_GOVERNANCE_DIFFERENCE`: onboarding may establish initial employment/service facts in its existing controlled finalization path. Generic update may not mutate later workflow-owned employment, office, status, joining-date or posting facts.

### Final verification results

- MOTHER LANGUAGE PARITY = PASS
- RELIGION PARITY = PASS
- MINORITY DERIVATION = PASS
- EMPLOYMENT/SERVICE FIELD GOVERNANCE = PASS
- UPDATE EMPLOYEE MASS-ASSIGNMENT PROTECTION = PASS
- TOTAL GENERIC-UPDATE FIELDS INSPECTED = 37
- TOTAL PROTECTED FIELDS DISCOVERED = 7
- TOTAL PROTECTED FIELDS WITH EXPLICIT NEGATIVE TEST = 7
- UNTESTED PROTECTED FIELDS = ZERO
- ALLOWED-FIELD POSITIVE CONTROL = PASS (personal email update persists while historical `motherTongue` remains unchanged)
- RELIGION MASTER = `religion_master`; MOTHER LANGUAGE MASTER = `language_master`
- EDITABLE LEGACY MOTHER TONGUE = ABSENT
- NATIONAL MINORITY EDITABLE = NO

Focused verification: EmployeeAddressControllerTest 3/3, EmployeeServiceTest 24/24, EmployeeOnboardingServiceTest 10/10, PersonalParticularsChangeRequestServiceTest 25/25 and PimsPersonalParticularsIT 30/30, all passing with no shared database writes. Frontend controlled-master interaction/payload test: 2/2 passing.

`PIMS ONBOARDING ↔ EDIT FIELD PARITY = VERIFIED`

### Four-field onboarding addendum

Height (`heightFeet`/`heightInches`) and Personal Mark of Identification (`personalMarkOfIdentification`) were subsequently added to onboarding using their existing canonical Edit Employee and Employee model fields. This preserves the verified Religion/Mother Language parity and the established legacy/governance safeguards. See `PIMS_ONBOARDING_PERSONAL_BIODATA_FOUR_FIELD_VERIFICATION.md`.
