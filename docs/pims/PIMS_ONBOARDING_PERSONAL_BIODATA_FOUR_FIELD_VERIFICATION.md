# PIMS onboarding Personal & Bio-Data — four-field verification

## Executive summary

Religion and Mother Language were already implemented end-to-end. Height and Personal Mark of Identification existed in the canonical Employee model and Edit Employee form but were absent from onboarding. This run adds only those missing onboarding DTO, state, UI and finalization mappings. No migration is required.

## Repository trace

Route/page: `frontend/src/App.tsx` → `frontend/src/pages/hr/onboarding/OnboardingWizardPage.tsx` → `frontend/src/pages/hr/onboarding/steps/Step1Personal.tsx`. Draft state/type: `frontend/src/pages/hr/onboarding/onboardingTypes.ts` and `frontend/src/types/api.ts`. Backend finalization: `backend/src/main/java/in/gov/jci/hrms/service/EmployeeOnboardingService.java` → `OnboardingPersonalDetailsRequest` → `EmployeeRequest` → `EmployeeService` → `Employee`.

The equivalent HR editor is `frontend/src/components/employee/EditEmployeeModal.tsx`; canonical persistence/readback is `backend/src/main/java/in/gov/jci/hrms/entity/Employee.java` and `EmployeeResponse`.

## Pre-change audit matrix

| Field | Visible/input/bound/finalized | Canonical model | Status before run |
|---|---|---|---|
| Religion | Yes | `religion_master` → `Employee.religion` | ALREADY_IMPLEMENTED |
| Mother Language | Yes | `language_master` → `Employee.motherLanguage` | ALREADY_IMPLEMENTED |
| Height | No | `heightFeet` + `heightInches` | MISSING |
| Personal Mark of Identification | No | `personalMarkOfIdentification` | MISSING |

## Architecture and validation

- Religion is an optional controlled select from `/v1/master/religions`; `EmployeeService` resolves the selected identifier to `ReligionMaster`. National Minority remains derived/read-only and uses its established three-state behavior.
- Mother Language is an optional controlled select from `/v1/master/languages`; it maps only to `Employee.motherLanguage`. The legacy `motherTongue` field remains non-editable, non-authoritative, and is not written or synthesized.
- Height uses the existing feet/inches representation. Both values are optional, but when recorded they must be supplied together; inches is backend-validated as 0–11. No unsupported business height range was introduced.
- Personal Mark of Identification uses the existing optional 255-character descriptive field.
- Controls have visible associated labels, keyboard-native inputs/selects, loading disabled states and visible master-load errors.

## Final mapping matrix

| Field | Personal & Bio-Data UI | Form binding | Final payload | Backend DTO | Entity mapping | Persistence/readback | Tests |
|---|---|---|---|---|---|---|---|
| Religion | PASS | PASS | PASS (`religionId`) | PASS | PASS (`religion`) | PASS | PASS |
| Mother Language | PASS | PASS | PASS (`motherLanguageId`) | PASS | PASS (`motherLanguage`) | PASS | PASS |
| Height | PASS | PASS | PASS (`heightFeet`, `heightInches`) | PASS | PASS | PASS | PASS |
| Personal Mark of Identification | PASS | PASS | PASS (`personalMarkOfIdentification`) | PASS | PASS | PASS | PASS |

## Verification evidence

- `Step1Personal.controlledMasters.test.tsx` exercises all four UI controls and the actual saved-draft payload; it also proves no legacy mother-tongue or caller-controlled minority value is sent.
- `EmployeeOnboardingServiceTest` captures finalization’s `EmployeeRequest`, including all four values, and rejects a one-sided height pair.
- `PimsPersonalParticularsIT` runs against isolated PostgreSQL 16/Testcontainers and verifies Religion derivation, Mother Language persistence, height persistence/readback and Personal Mark persistence/readback.
- `EmployeeServiceTest` retains the 7 protected generic-update negative tests and allowed-field/legacy-preservation positive control. `EmployeeAddressControllerTest` retains the 3 address boundary cases.

## Files changed

- `OnboardingPersonalDetailsRequest.java`
- `EmployeeOnboardingService.java`
- `EmployeeOnboardingServiceTest.java`
- `EmployeeOnboardingControllerTest.java`
- `frontend/src/types/api.ts`
- `frontend/src/pages/hr/onboarding/onboardingTypes.ts`
- `frontend/src/pages/hr/onboarding/steps/Step1Personal.tsx`
- `frontend/src/pages/hr/onboarding/steps/Step1Personal.controlledMasters.test.tsx`

## Safety and classification

New migration: NOT_REQUIRED. Existing migrations V127–V130 were not rewritten. Tests use local isolated Testcontainers only; shared `jcihrms` automated writes and Employee 2801 writes are ZERO. No commit, push or deployment was performed.

Final execution: backend compile PASS; focused backend suite 78/78 passing (0 failed, 0 errors, 0 skipped); EmployeeService mass-assignment regression 24/24; address regression 3/3. Frontend production build/typecheck PASS; four-field interaction/payload coverage 2/2; complete Vitest suite 147/147; lint PASS with 0 errors and 17 pre-existing warnings.

`PIMS ONBOARDING PERSONAL & BIO-DATA FOUR-FIELD COVERAGE = VERIFIED`
