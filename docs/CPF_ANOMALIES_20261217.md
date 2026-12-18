# CPF passbook correction — 17 December 2026

Prepared changes:

- Passbook and CSV show EMP/JCI/VPF actual debits. Legacy generic CPF diversion maps to EMP only when actual debit fields are absent.
- Salary-linked principal and interest receipts appear in their salary row, with contributions and repayments in distinct columns. Separate cash receipts remain separate. Original posting records and audit links remain intact.
- Interest card states its calculation cutoff, shows the latest salary contribution period, and no longer silently substitutes zero for failed directory calculations.
- All-member read-only audit independently recomputes the live projection from monthly opening balances, reports the rate and cutoff, and checks September–November imported CPF contributions against payroll.
- Santu Mondal (2811): actual payment date confirmed by user as 15 October 2026. Correction retains ₹2,44,800 VPF allocation, rebuilds later running balances and loan principal snapshots, links the withdrawal to the loan, and retains original action timestamps in audit. No new payment or withdrawal is generated.
- CP-5044 has 22 continuous imported salary recoveries from December 2024 through September 2026; CP-5037 has 41 from May 2023 through September 2026. Guarded correction sets commencement to these first documented recoveries only after verifying October and November recovery links. Principal and recovered instalment counters remain unchanged. In December both should be Due This Month rather than Overdue.
- Other calendar/counter discrepancies with evidence of last month's salary recovery are shown as Reconciliation Required rather than asserted to be missed deductions.

Validation: 14 selected frontend tests, TypeScript build, production frontend build, Java 21 compilation, standalone backend recovery evidence checks, and isolated PostgreSQL fixture covering 200 members. Fixture tests apply/rollback, idempotency and chronology reconstruction. Live data still requires execution under the local service account configuration.

Run locally in Administrator PowerShell, stopping if any step reports an error:

```powershell
# Preview: changes roll back. The accompanying interest CSV reflects unchanged data.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "E:\jci-hrms-dev-env\deploy\windows\resolve-cpf-anomalies-20261217.ps1"
# Apply guarded date/commencement corrections and generate the all-member interest audit.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "E:\jci-hrms-dev-env\deploy\windows\resolve-cpf-anomalies-20261217.ps1" -Apply
# Publish the checked backend classes and frontend.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "E:\jci-hrms-dev-env\deploy\windows\deploy-cpf-anomalies-20261217.ps1"
```

The data script requires the September–November posting completion audit, refuses changed inspected amounts/history, records before/after data, and is safe to repeat. The deployment checks baseline/payload hashes, waits for active payroll work, backs up the JAR and restores it on backend health failure. If baseline checks fail, stop and inspect the installed release; do not bypass the checks.

The interest audit is a live projection, not an annual-interest credit. Verify 2811 after correction using the new CSV; the previously displayed ₹76,926 has not been accepted as a reconciled final amount.
