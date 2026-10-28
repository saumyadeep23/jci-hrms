# HRMS manual source register

Prepared 25 October 2026 from the current workspace source. Runtime/deployed configuration and individual assignments were not exercised. No live employee data or screenshots are included.

MD means Managing Director; D(F) means Director (Finance). These are authority designations, not new role codes.

## all
- frontend/src/App.tsx
- frontend/src/components/layout/nav-config.ts
- backend/src/main/java/in/gov/jci/hrms/security/ApplicationRole.java

## USER
- frontend/src/pages/attendance/AttendancePunchPage.tsx
- frontend/src/pages/ess/LeavePage.tsx
- frontend/src/pages/ess/TravelClaimPortalPage.tsx
- frontend/src/pages/medical/MyMedicalClaimsPage.tsx
- docs/pims/LTC_PORTAL_AND_WORKBENCH.md

## HR_ADMIN
- docs/pims/PIMS_USER_MANUAL.md
- docs/pims/PIMS_ROLE_BASED_USER_MANUAL.md
- frontend/src/components/pims/pims-navigation.ts
- frontend/src/pages/hr/OfficeAttendanceConcessionPage.tsx
- docs/security/MEDICAL_CEA_AUTHORIZATION_REVIEW.md
- backend/src/main/resources/db/migration/V272__remittance_rbac_permissions.sql

## MD
- frontend/src/pages/medical/MedicalAuthorityWorkspacePage.tsx
- frontend/src/pages/hr/LeaveSanctionQueuePage.tsx
- frontend/src/pages/hr/LateCondonationAuthorityPage.tsx
- docs/security/MEDICAL_CEA_AUTHORIZATION_REVIEW.md

## DF
- frontend/src/pages/medical/MedicalAuthorityWorkspacePage.tsx
- frontend/src/pages/hr/LeaveSanctionQueuePage.tsx
- frontend/src/pages/hr/LateCondonationAuthorityPage.tsx
- docs/security/MEDICAL_CEA_AUTHORIZATION_REVIEW.md
