# LTC employee portal and HR workbench

The application and processing screens are under **PIMS Workspace → Leave Travel Concession**.

## Employee flow

1. Open **My LTC / Apply** (`/pims/ltc/my`). Requires `LTC_APPLICATION_SUBMIT` for the employee's own scope.
2. Review recorded entitlement, block/sub-block, validity and carry-forward. If no entitlement exists, HR must provision it through the established entitlement process; this screen does not generate entitlements automatically.
3. Select entitlement, journey, business date, mode/category, approved PIMS dependants and the employee's ALMS leave. Home Town is read from approved PIMS data.
4. Use **Check travel entitlement**. Travel class is returned from TA/DA configuration, never inferred by the browser.
5. Save a draft, then **Submit to HR**. The existing backend validates the three-calendar-month application window and reserves entitlement.
6. For `RETURNED`, open **Edit**, save corrections, then **Resubmit**. View application history and, once sanctioned, the sanction reference.

## HR flow

1. Open **Scrutiny & Sanction** (`/pims/ltc/workbench`). Requires `LTC_APPLICATION_VIEW`.
2. Select a submitted application and **Take up scrutiny**; inspect journey, travellers, PIMS/TA/DA validation and history.
3. **Return for correction** with a mandatory reason, or **Recommend**.
4. The routed sanctioning officer reviews a `RECOMMENDED` application and chooses **Sanction LTC** or **Reject**. Rejection requires a reason in the screen.
5. Sanction revalidates the existing eligibility/entitlement/integration services, consumes through the existing sanction ledger and records the sanction reference in immutable action history.

| Routing | Scrutiny/recommendation | Sanction/rejection |
| --- | --- | --- |
| NORMAL | HR_ADMIN_PERS | HR_ADMIN |
| Applicant holds HR_ADMIN_PERS | HR_MAKER_PERS | HR_ADMIN |
| Applicant holds HR_ADMIN | HR_MAKER_PERS | HR_ADMIN_PERS |

UI permissions and role codes come from `/auth/me`. Backend permissions and persisted routing remain authoritative. Applicants cannot process their own applications. SYSTEM_ADMIN is not automatically a sanctioning officer.

## Deployment and boundaries

Deploy/restart the updated backend and frontend together. The TA/DA compatibility changes require V175; no additional migration was added for these screens. Operational migrations are not executed by this implementation task.

Existing register, reports, government rules and audit remain available. Reimbursement, ticket validation and EL encashment are not added. Existing withdrawal/handoff implementations are not redesigned.
