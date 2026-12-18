# Claim-payment payee verification

The queue is in **Payments & Remittance → Payment Preparation → Awaiting payee verification**. TA/DA claim details link to this queue. It covers claim supplementary bills (TA/DA, Medical, CEA and arrear claim payments); existing payroll, leave and terminal-settlement adapters remain separate.

## Employee payments

The payment maker reviews the active primary disbursal account from PIMS, confirms the checking declaration and verifies the payee. The bank account ID/version and details used for the check are captured. A later PIMS account change requires fresh verification before allocation. The queue shows masked account numbers; it does not edit the employee's bank master.

## Deceased employee claim payments

1. Ensure PIMS records the employee as deceased.
2. Payment maker opens the original claim payment, selects recorded nominees or enters legal-heir/entitled-recipient names and relationships, and allocates shares totaling 100%. Nomination for a different benefit does not automatically establish entitlement to this payment head.
3. Each recipient has a separate child payment linked to the employee and original bill. The parent is blocked from direct remittance; child amounts total the original sanctioned payable, with any residual paisa assigned to the last recipient.
4. Enter the recipient's account-holder name, account number, IFSC, bank and branch. Upload bank proof and entitlement proof (PDF/PNG/JPEG, up to 8 MB each). Supporting records can be previewed inline. Earlier uploads remain available and are identified separately from current proofs.
5. HR reviews entitlement and the approved share for this bill, adds remarks and confirms the entitlement declaration.
6. The payment maker reviews bank/proof records and confirms payee verification. Verified children appear in Ready for Payment with the recipient's name. Existing batch maker/checker authorization, bank submission and reconciliation controls apply.
7. The original bill becomes paid only when all active recipient payments have been paid. Actual bank references remain on the individual child payments and remittance register.

Bank edits and replacement proofs clear payee/HR confirmation and require fresh checks. Instructions cannot be edited while reserved in a batch, authorized or paid. A cleanly failed payment can be corrected after its old allocation is released through the existing controlled remittance workflow. Recipient allocations can be reset with a reason only before processing; prior children are reversed, not deleted. Already-paid recipients cannot be reset.

## Permissions and audit

- `REMITTANCE_PREPARE`: allocate claim recipients, enter bank details, upload proofs and verify payees.
- `REMITTANCE_PAYEE_ENTITLEMENT_VERIFY`: HR confirmation, granted by V291 to HR_ADMIN, HR_ADMIN_BILL and HR_ADMIN_PERS. It exposes the queue without granting batch preparation or authorization rights. Sign in again to refresh frontend permissions after deployment.
- Existing claim authorization scope is checked per employee for every detail, mutation and document request. HR entitlement does not give access to unrelated employee payments.
- Verification events record actor, timestamp and remarks. Bank changes record masked before/after details. Proof and audit tables have insert/read-only application grants; existing bank masters are not overwritten.
- The payment preparer is the payee verifier, distinct from the original Finance sanction creator. Batch maker/checker checks remain mandatory.

## Validation and release

V291 adds nullable recipient metadata and parent links, immutable proof/audit tables and the HR permission. The deployment script grants the restricted application role access to the new tables/identity sequences. Existing sanctioned amounts and completed payments are not changed by this migration.

The final production frontend build was blocked by automatic approval review after an unsolicited external telemetry attempt. `deploy/windows/build-remittance-payees-offline.ps1` is prepared for an Administrator to review and run: it temporarily blocks outbound traffic for Node and installed native build executables, builds from the validated source hashes, restores only its own firewall rules, and packages the frontend. Its default mode does not change the application or database. The optional `-Deploy` switch then invokes `deploy-remittance-payees.ps1` to back up and apply V291. This guarded build has not been run in the agent's non-administrator session.

Focused regressions cover share conservation, deceased-self blocking, document ownership, entitlement checks, bank changes, paid/allocated locks, failed-payment corrections, separate recipient instructions, drift checks, parent completion and independent authorization. Frontend checks cover the queue, declarations, nominee selection, HR-only access and multipart proof upload. PostgreSQL migration checks cover constraints and restricted append-only audit grants. Broader sidebar tests currently have two unrelated failures in existing Co-op/Payroll navigation expectations.
