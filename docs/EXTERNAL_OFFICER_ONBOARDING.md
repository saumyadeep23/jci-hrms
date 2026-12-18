# External officers on additional charge

Use **Onboard Employee → External Officer / Reporting Authority**.

1. Record the officer's identity, parent organisation, substantive designation and verified official email. Both an individual JCI email and a verified parent-organisation official email are supported. Personal email providers cannot be approved as official accounts.
2. Upload the charge order, record its actual issue date separately from charge commencement, and select either an additional-charge post or a functional appointment such as CVO. No sanctioned CVO post is required.
3. Configure the authorised TA/DA scale and verified reimbursement bank details with supporting proof. No salary fixation, CPF, leave initialization or biometric registration is created.
4. Use **User Onboarding and Biometric Registration → Access** to invite the officer, then **Manage Roles** to grant authorised application access. Invitations are sent only by the existing authorised administrator action. The officer sets their own password.
5. Under **Reporting Authority**, map the VO to **Functional Role → CVO**. Effective-dated mappings support a reporting post or a functional role, with optional jurisdiction via the API. Missing, ambiguous and self-referential mappings fail closed. APAR suggestions, leave routes, attendance regularization and normal supervisor resolution use these mappings. Existing final sanction rules remain applicable.
6. For an external officer's own tours, create a separate **External Officer Tour Sanction Authority** mapping. A reporting mapping alone does not grant tour sanction authority.
7. Review and arrange pending approval work before relinquishment. Close the charge through **Charge Register**; privileged role assignments and sessions are revoked, while the personnel identity, appointment ledger and historical actions remain. Optional limited access to the officer's own TA/DA claims may continue until an authorised date. Current request checks also block old JWTs from administrative work after charge closure.
8. For a later appointment of the same officer, use **Record a new tenure**. The personnel reference and existing login are reused; authorised access roles must be assigned again.

## Eligibility and controls

- External personnel use `EXTERNAL_OFFICER` and `EXT-` references, outside the numeric employee-code sequence.
- Payroll computation and attendance finalisation exclude these records. Database guards reject salary, pay fixation, CPF ledger, employee loan, arrear, leave, biometric and employee-benefit writes where the relevant table uses an employee foreign key. Internal employees retain the mandatory CPF constraint.
- TA/DA calculation and the self-service entitlement view use the authorised external entitlement scale, independently of salary/designation scale.
- External officers can hold posts only as additional charge. Assignment periods must fit within their authorised engagement period.
- Charge orders and subsequent tenures are retained in `external_officer_tenures`. Historical reporting uses effective dates and the tenure ledger; current access uses the live charge.
- Pending-work reassignment is an administrative step before closure; the closure action does not rewrite previously snapshotted approval routes.

## Release and verification

Deployed to UAT on **18-12-2026 at 18:03 IST**. The deployment receipt confirms migration **V295**, backend **UP**, and frontend **VERIFIED**. Verification before deployment passed **328 backend tests**, **77 frontend tests**, the production frontend build, and the isolated PostgreSQL migration checks.

Publish the backend, frontend and Flyway **V295** together. No existing employee is reclassified by the migration. The earlier functional-role/post-authority separation is included in the same working tree.

Use `deploy/windows/deploy-external-officers-20261218.ps1` from Administrator PowerShell. It verifies the prepared release, takes application/database backups, applies only V295, grants the application account access to the new tables and sequences, and checks backend health and the published frontend. Preparation and JAR/frontend publication were rehearsed in an isolated workspace under Windows PowerShell 5.1.

`prepare-external-officers-20261218.py` checks project-local binary dependencies against the installed backend baseline. The deployed leave service differs from the current source notification API, so `PrepareExternalLeaveGuard.java` inlines only the external-officer leave check into that installed class. Existing notification behaviour and unchanged classes are preserved; Byte Buddy is used only during preparation. Generated releases, backups and machine-specific deployment receipts are excluded from Git.

`deploy/windows/test-external-officer-isolated.ps1` validates the migration and benefit guards in a disposable local PostgreSQL instance and stops it afterward. It does not connect to UAT. `test-external-officer-schema.ps1` can additionally check against copies of the configured UAT table definitions inside a transaction which is rolled back; it requires access to the service connection settings.

The implementation does not publish UAT or send invitations by itself. UAT should verify both email options, CVO without a sanctioned post, VO reporting, Director/MD additional charge, tour approval and reimbursement, charge closure and reappointment.
