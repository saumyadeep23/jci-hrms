# Annual IPR module

Implemented in the repository; not deployed to the running UAT services. No operational cycle has been created and no employee email has been sent by this implementation task.

## Reference and form mapping

Reference: `IPR 2026.pdf`, eight pages, SHA-256 `94198A960191D4C3B80FF490C9F4E353029B4546EFD134EC0DD1C80E02F41AF0`.
The first two pages are the circular. Pages 3–8 contain Appendix I, Form I, Form II (two pages), Form III and Form IV.

| Source | Screen / output |
| --- | --- |
| Appendix I | Personal details, organisation / service identification and declaration cover sheet |
| Form I | Read-only self, spouse and dependent children from current HR records |
| Form II | Cash, bank / institutional / co-operative deposits, securities and mutual funds, postal / insurance investments, PF / NPS, personal advances / receivables, vehicles, jewellery, bullion and other movable assets |
| Form III | Property type and identification, precise address, district/state, area/unit, nature of land, extent of interest, ownership share, HR-sourced owner, date/mode of acquisition, seller/address/relationship, acquisition cost, source of funds, present value / valuation explanation, income, permission reference and remarks |
| Form IV | HR-sourced debtor, amount, creditor name/address, liability date, transaction and remarks |

The downloadable PDF recreates these sections as readable, expanding tables. Form III uses landscape A4; other sections use portrait A4. Long entries paginate with repeated table headings. This is a generated return, not an overlay on the scanned circular or a certificate-based digital signature.

Form II retains all **nine** numbered category rows (i)–(ix), even for an entirely NIL declaration. Self, Spouse and the first three dependent columns remain visible; additional dependent columns are continued when required. Unreported category/owner combinations show **NIL**. Jewellery and bullion share category (viii); individual declared assets retain their supporting particulars below the matrix. The same nine-category matrix is visible during entry and in submitted-return previews. The revised filled specimen is six pages; the all-NIL specimen is five pages. Four PDF tests and thirteen frontend tests passed after this correction, and the deployment payload was rebuilt without publishing it.

## Entry points

- **IPR Workspace > My IPR** is available in the sidebar for every authenticated account; the dashboard also retains **Immovable Property Return > My IPR**. Neither entry depends on HR administrator roles or the baseline USER role. Collection & Compliance and Confidential Analytics remain separately permission-gated. Employee identity, annual collection membership and return ownership are still checked by the API.
- Employee dashboard → **Immovable Property Return → My IPR**: `/self-service/ipr`.
- **IPR Workspace → Collection & Compliance**: `/hr/ipr`.
- **IPR Workspace → Confidential Analytics**: `/vigilance/ipr`.
- API prefix: `/api/ipr`.

The screens reuse the existing HRMS cards, buttons, badges, dialogs, loading/error states, corporate palette and responsive tables.

## Permissions

| Capability | Granted roles |
| --- | --- |
| Own form, own submitted versions, PDF and access history | Authenticated employee, restricted by employee identity and annual collection membership |
| Annual collection, notifications, compliance and mail status | `HR_ADMIN`, `HR_ADMIN_PERS` through `IPR_COLLECTION_MANAGE` |
| Other employees' submitted returns, PDFs and analytics | `HR_ADMIN`, `VIGILANCE_OFFICER`, `CVO` through `IPR_ANALYTICS_VIEW` |

Organisation-wide dashboards require an **ALL_JCI** permission assignment, enforced on the server. The new vigilance RBAC role definitions are seeded without assigning them to any employee. Technical or Finance administrators receive no implicit access. `HR_ADMIN_PERS` collection access does not expose property declarations.

## Collection and submission

1. HR creates a unique reporting-year cycle, deadline (IST), approved email subject/body. The body uses `{year}` and `{deadline}` placeholders. Creating a cycle captures all active, genuine employees at that time. It does not send mail.
2. HR previews the email and explicitly sends the collection notification. Queue keys prevent duplicate campaign queuing.
3. Employees complete six tabs: personal details; spouse/dependent children; movable assets; immovable property; liabilities; declaration/preview. Each asset section requires entries or an explicit Nil selection. Save Draft accepts incomplete business fields.
4. Initial submission is accepted once per employee/reporting year. Later changes use **Submit amendment**, preserving each previously submitted revision. Saving another draft does not overwrite the official submitted version.
5. The server enforces the deadline and uses row locks, a unique annual-return constraint and expected-version checks for concurrent changes. No employee editing, submission or amendment is accepted after the deadline. Deadline extension/reopening is not currently exposed.
6. The first receipt email is queued atomically with submission. Its body is:

   `Your IPR for the year <Year> has been received in the HRMS on <DD-MM-YYYY HH:mm:ss IST>.`

   `This is for your information and record.`

7. The submitted revision stores an HR snapshot, declaration, original receipt timestamp and revision timestamp. Prior PDFs are generated from that revision's data, not current HR records or unsent drafts.

## HR source rules

Names and identities of self, spouse and dependent children are not accepted in the save DTO. Owners/debtors must match the current HR record at submission. Children are existing dependent `SON`/`DAUGHTER` records; parent dependents are outside the supplied Form I.

Public position and separate-return status for spouse/children are displayed as **Not recorded** when not maintained in HR records. Existing HR records do not currently provide dedicated edit controls for these two particulars. The IPR form does not invent values or provide a separate personal-details entry route. Other missing HR particulars are likewise shown explicitly.

Template reporting-threshold notes are displayed for movable assets, receivables and liabilities. The application does not invent historical basic pay, automatically exclude entries based on current pay, or assess misconduct.

## History, access evidence and analytics

- Employees see their annual status, original submission, last amendment, versions, PDFs and access history. Earlier particulars can be carried into an empty new draft after deliberate selection; current HR details remain authoritative.
- Individual submitted-return views and PDF downloads append the viewer's employee identity, name, designation, active roles, action, version and timestamp. This includes opening declarations from analytics. Employees can only read their own access logs.
- Database triggers prohibit updates/deletes to submitted revision and access-evidence rows. No product API edits those logs.
- Directory results contain metadata only; individual declaration details are fetched and logged when opened. Compliance trends contain counts, not asset declarations.
- Comparisons cover additions, omissions, ownership/share, declared values (amount or percentage threshold), income, acquisition changes, all changed fields and unchanged holdings. Movable assets and liabilities can be compared side by side. Search/filter by employee, year, department and posting.
- Stable property IDs are retained through carry-forward. Independently re-entered properties can appear as an addition and omission; the UI explains this limitation. Findings say **Requires review**.
- Nil return, non-submission and unavailable previous-year data are distinct. Before the deadline incomplete returns are pending/draft; default is shown after expiry.
- A separate clarification / employee-response case workflow is not included in this change.

## Email delivery

`IprEmailDispatcher` uses the existing SMTP service and a durable outbox with bounded retries and row locking. Logging-only mail configuration leaves messages pending. Failed and missing-address counts are visible. **Retry failed** also picks up previously missing addresses after HR has corrected them. As with ordinary SMTP outboxes, a crash after SMTP acceptance and before the queue commit can cause repeat delivery.

Both collection and receipt messages are rendered through `IprEmailTemplate` at delivery, with a JCI HRMS header, standard font, readable paragraphs, preserved line breaks and a simple footer. The approved plain-text wording remains in the outbox. All text is HTML-escaped before rendering. This prevents plain-text newlines being collapsed by the existing HTML SMTP sender. The prepared 18-12-2026 backend payload includes this formatting correction; no live email was sent while testing it.

## Migration and validation

New migration: `V294__ipr_annual_returns.sql`. It adds IPR tables, append-only evidence triggers and permissions without rewriting employee/payroll records.

Backend checks: `IprServiceTest`, `IprPdfServiceTest`, `IprWorkflowIT`. The workflow test uses an explicitly disposable PostgreSQL database, a fresh schema and transaction boundaries; it verifies the actual migration/queries, submission/amendment, unchanged prior versions, draft separation, receipt wording, access denials, immutable evidence and deadline locking. It does not represent a full-application deployment smoke test.

Frontend checks: `src/pages/ipr` tests and TypeScript build. Production assets are built into an isolated scratch directory, leaving the running frontend distribution untouched.

The broader existing navigation suite has two failures involving co-operative/payroll menu expectations. The IPR navigation permission tests are separate and pass.

Validation completed on 17-12-2026: **13 backend tests passed**, including the real PostgreSQL workflow/outbox test; **11 frontend tests passed**; TypeScript and the isolated production build passed. The generated five-page specimen was rendered and visually reviewed, including its landscape property table.

Deployment should use the normal complete backend/frontend release process with database backup, migration and authenticated UAT. No live service restart, database migration or collection-email dispatch was performed by this implementation task.

## Deployment package prepared on 18-12-2026

`deploy/windows/deploy-ipr-20261218.ps1` and `RunIprMigration.java` are prepared. The additive backend payload is under `backend/releases/ipr-20261218`; the freshly built frontend is under `frontend/releases/ipr-20261218`. Backend classes were compiled against the candidate installed release's own dependencies. Manifests and the PowerShell parser checks pass; `-PrepareOnly` validates the package without live changes.

The execution attempt stopped at the Administrator check. This agent session cannot access the service registry or Service Control Manager. No live backup, migration, publication or restart occurred. Run from Administrator PowerShell:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "E:\jci-hrms-dev-env\deploy\windows\deploy-ipr-20261218.ps1"
```

The script prompts securely for the PostgreSQL administrator password. It verifies the actual service JAR against the compatibility baseline, waits for business operations to become idle, backs up application/database, permits only V294 to migrate from V293, grants IPR-only table/sequence access to the existing application account, and restores the previous application if startup/publication fails. An applied additive schema is retained on rollback, with the migration resource preserved for Flyway validation. Authenticated role-based UAT remains necessary after deployment; no collection is opened or employee mail sent by the script.

Windows PowerShell 5.1 compatibility fix: the manifest reader now assigns `ConvertFrom-Json -InputObject` directly, rather than wrapping its pipeline result in `@(...)`. The latter created a nested JSON array under 5.1 and passed an array of paths to `Join-Path -ChildPath`. The reported failure was reproduced at `Verify-Manifest` before live changes. Preparation/checksum verification now passes in both Windows PowerShell 5.1 and PowerShell 7, and the deployment-tools checksum manifest has been refreshed.

The schema preflight accepts the reviewed versions **293, 293.1 and 293.2**. Versions 293.1/293.2 are the existing attendance punch-protection corrections. Their original SQL resources are bundled as compatibility files and copied into the staged JAR, rollback JAR and Flyway validation directory **only when database history says they were already applied**. Flyway must validate their checksums, and only V294 may be pending. This preserves the existing attendance guard rather than replaying or reverting it. No Flyway repair or migration-history rewrite is performed.

## Employee navigation correction - 18-12-2026

Removed dashboard-only placement of My IPR and nested it within IPR Workspace. Universal authenticated visibility applies only to the employee action, matching the protected employee route/API, while privileged sibling links retain their existing individual permission checks. Regression coverage includes USER, EMPLOYEE, specialist, custom and unresolved role sets, permission isolation and duplicate dashboard links. Two older navigation assertions were aligned with the existing consolidated JCIECCS menu and empty claims-group behavior; those modules were not changed.

Validation: TypeScript build, 68 navigation/dashboard tests and production Vite/PWA build passed. Published the frontend-only release `frontend/releases/ipr-navigation-20261218` using `deploy/windows/deploy-ipr-navigation-20261218.ps1`. Served index and JavaScript entrypoint verified over local Caddy HTTP; installed files match the release checksum manifest. Backup: `backups/ipr-navigation-20261218-20261218-103904-363`. Existing hashed assets were retained for open tabs. No backend restart or database operation was performed. The initial publication attempt rolled back safely after a Windows PowerShell File.Replace null-backup-path error; using an explicit backup path corrected it. Final publication succeeded. Actual employee/admin browser sessions remain to be checked after refresh.
