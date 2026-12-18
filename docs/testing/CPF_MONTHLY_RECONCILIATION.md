# CPF monthly contribution reconciliation

The read-only command compares a legacy contribution extract and a reviewed employee/period mapping with the existing CPF Trust ledger. It can read a PostgreSQL archive offline or query a libpq service inside a repeatable-read, read-only transaction. Use a new output directory for each run. The report includes individual financial amounts and should be handled as restricted HRMS data.

```powershell
python -B tools/cpf_reconciliation.py --psql 'C:/Program Files/PostgreSQL/18/bin/psql.exe' --live-service cpf-ledger-readonly --source-csv <source.csv> --review-csv <review.csv> --output-dir <new-output-directory>
```

For offline inspection, replace `--psql ... --live-service ...` with `--pg-restore ... --ledger-snapshot <archive>`. The source CSV requires `EMP_ID,YEAR,MONTH,EMP,JCPF,VPF` and accepts an optional authoritative `SOURCE_RECORD_ID`. The staging schema has no dedicated source record ID. The report preserves the extract's legacy employee ID and data row number when no source reference is available. The review CSV requires `EMP_ID,YEAR,MONTH,EMPLOYEE_CODE,ELIGIBLE,MONTHLY_CONTRIBUTION,EVIDENCE`. A candidate requires affirmative `YES` values and review evidence for that period. Employee codes are matched exactly, including leading zeros. Establish the review mapping from the authoritative export of `JCI_EMPLOYEE_MASTER` and the HRMS employee register. An absent period is reported as incomplete. Source rows alone cannot establish full month coverage.

## Accounting mapping

| Legacy field | Existing CPF accounting |
| --- | --- |
| `EMP_ID` | Resolve through the reviewed employee mapping to `employees.employee_code`, then use `employees.id` as the ledger member key. The original employee master join remains to be verified against the export. |
| `MONTH`, `YEAR` | Compare to ledger `sal_month`, `sal_year` and `PAYROLL_MONTHLY`. The current payroll path uses month-end as the value date. |
| `EMP`, `JCPF`, `VPF` | Proposed comparison mapping to `ee_share_credit`, `er_share_credit`, `vpf_credit`. Current payroll posts these components from CPF, JCPF and VPF heads. Confirm the historical source semantics against matching legacy rows before approval. |
| `SANC_CPF` | CPF loan sanction, corresponding to `sanc_cpf_loan` and CPF loan accounting. |
| `CPF_INST`, `CPF_INT` | Loan principal and interest recovery. The current loan sync records these in separate principal and interest fields on `LOAN_REPAYMENT` rows. |
| `SANC_NRW_EMP`, `SANC_NRW_JCI`, `SANC_NRW_VPF` | Withdrawal sanctions by EE, ER and VPF source. Existing ledger fields track the three sanction heads independently. |
| `NRW_*_INST`, `NRW_*_INT` | Legacy withdrawal installment and interest columns by head. Per-row interpretation and previous posting require separate loan and withdrawal reconciliation. |

`CpfContributionBreakdownService` reads EPS from payroll statutory head 4. Ledger ER credit is current payroll JCPF, statutory head 3, after EPS diversion. The historical `EMP - JCPF` interpretation requires payroll evidence. The report compares and totals exactly the EE, ER and VPF components. Loan, withdrawal and recovery columns appear as evidence only.

Legacy ledger rows use the shared reference `LEGACY_IMPORT`, so the command places no weight on it as a row identifier. Multiple rows for one member and salary period or conflicts with a supplied authoritative reference require review. A component mismatch can exist even when the total difference is zero.

## Import plan and dependencies

1. Obtain the source extract and employee master evidence. Verify September and October coverage against authoritative source counts without extrapolating missing employees. Re-run the dry-run against a current ledger using authorized read-only access. Review the proposed rows individually and obtain explicit approval before executing any import.
2. Implement a contribution-only entry point within `CpfLedgerSyncService` that shares contribution posting logic with payroll. The batch disbursement entry point also runs loan recovery and is unsuitable for this operation. Bind approval to the source file and row identity, member, period and amounts. Revalidate the source, eligibility, dependencies and same-period candidates inside the posting transaction.
3. Serialize posting against current payroll, loan and settlement ledger writers and annual interest posting. The reviewed schema has no general unique constraint on a member's monthly contribution period. Use a stable source identity with a database uniqueness guarantee and shared synchronization for the member's accounting changes. Recheck under the lock and return the prior successful transaction on retry. On conflict, roll back and reconcile again.
4. Locate the predecessor in ledger value-date and ID order. Where finalized accounting permits insertion, reuse `CpfInterestComputationService.cascadeRunningBalanceOffset` and `CpfTrustMemberLedgerEntry.applyRunningBalanceCascadeOffset` for later rows. A new row on an existing value date follows the existing rows for that date by ID. Verify EE + ER + VPF equals the running total across the affected range. Preserve opening entries, transaction amounts, loan and withdrawal balances, and settlement and interest history. Passbook and future accrued interest consume these running balances.
5. Route any affected annual interest or settlement dependency to accounting review. Record each attempt through `AuditLogService` with batch, source, operator, member, period, prior and final status, amounts and result. Commit a successful audit with its ledger transaction and persist failure details after rollback. Exercise idempotency, concurrency, rollback, passbook consistency, opening balance preservation and audit behavior on disposable PostgreSQL before any approved execution.

The November 5, 2026 archive contains an all-member posted FY 2025–26 interest run (157). The command conservatively sends affected November 2025 candidates to accounting review whenever this run is present. The archive has no FY 2026–27 run listed. Recheck current interest status and any settlement activity on the authoritative target before using any proposal.
