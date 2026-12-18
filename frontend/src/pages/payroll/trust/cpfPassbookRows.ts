import type { CpfTrustLedgerEntryResponse as Entry } from '../../../types/api'

/** Prefer actual debits; older imports stored only sanction/diversion amounts. */
export function diversionHeads(e: Entry): [number, number, number] {
  if (e.eeShareDebit + e.erShareDebit + e.vpfDebit > 0) {
    return [e.eeShareDebit, e.erShareDebit, e.vpfDebit]
  }
  return [e.sancCpfLoan + e.sancNrwEe, e.sancNrwEr, e.sancNrwVpf]
}

/** Merge only recoveries proven to belong to the same salary record/batch.
 * Underlying receipts and recovery links remain available to the audit trail. */
export function salaryPassbookRows(entries: Entry[]): Entry[] {
  const rows = entries.map(e => ({ ...e }))
  const removed = new Set<number>()
  const matched = new Map<number, Entry[]>()
  for (const recovery of rows) {
    if (recovery.entryType !== 'LOAN_REPAYMENT') continue
    const source = recovery.referenceDocNo?.match(/^CPFSAL\d{2,4}-\d+-[PI]$/)
    const salaryReference = source ? recovery.referenceDocNo!.replace(/[PI]$/, 'C') : null
    const salary = rows.find(e => e.entryType === 'PAYROLL_MONTHLY'
      && e.employeeId === recovery.employeeId && e.salMonth === recovery.salMonth && e.salYear === recovery.salYear
      && ((source && e.referenceDocNo === salaryReference)
        || (recovery.payrollRunId != null && e.payrollRunId === recovery.payrollRunId)))
    if (!salary) continue
    // Contributions exclude loan repayments; repayments have dedicated columns.
    salary.loanRepayPrincipal += recovery.loanRepayPrincipal
    salary.loanRepayInterest += recovery.loanRepayInterest
    const group = matched.get(salary.id) ?? [entries.find(e => e.id === salary.id)!]
    group.push(recovery)
    matched.set(salary.id, group)
    const last = [...group]
      .sort((a, b) => a.valueDate.localeCompare(b.valueDate) || a.id - b.id).at(-1)
    if (last) {
      salary.runningTotalBalance = last.runningTotalBalance
      salary.runningLoanCpfBalance = last.runningLoanCpfBalance
    }
    removed.add(recovery.id)
  }
  return rows.filter(e => !removed.has(e.id))
}
