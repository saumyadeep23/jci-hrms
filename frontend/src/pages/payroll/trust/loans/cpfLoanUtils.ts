import type { CpfLoanApplicationResponse, CpfLoanApplicationStatus, CpfLoanRecoveryStatus } from '../../../../types/api'
import { formatInr } from '../members/cpfMemberUtils'
import { DEFAULT_LOAN_FILTERS } from './cpfLoanTypes'
import type { CpfLoanFilters, CpfLoanQuickFilter } from './cpfLoanTypes'

export { formatInr }

/** April-March FY label ("2026-2027") matching the app-wide convention (IncomingFundTransferService.financialYearFor). */
export function currentFinancialYear(): string {
  const now = new Date()
  const startYear = now.getMonth() >= 3 ? now.getFullYear() : now.getFullYear() - 1
  return `${startYear}-${startYear + 1}`
}

/** The calendar month payroll recovery is currently running for - a display label only, not a query parameter (no per-loan "recovery month" field exists on the backend; see CpfLoanRecoveryStatus's own javadoc). */
export function activeRecoveryMonthLabel(): string {
  return new Date().toLocaleDateString('en-IN', { month: 'long', year: 'numeric' })
}

export const LOAN_STATUS_LABELS: Record<CpfLoanApplicationStatus, string> = {
  APPLIED: 'Applied',
  SANCTIONED: 'Sanctioned',
  DISBURSED: 'Disbursed',
  CLOSED: 'Closed',
  REJECTED: 'Rejected',
}

export function loanStatusTone(status: CpfLoanApplicationStatus): 'warning' | 'success' | 'neutral' | 'danger' {
  switch (status) {
    case 'APPLIED':
    case 'SANCTIONED':
      return 'warning'
    case 'DISBURSED':
      return 'success'
    case 'REJECTED':
      return 'danger'
    default:
      return 'neutral'
  }
}

export const RECOVERY_STATUS_LABELS: Record<CpfLoanRecoveryStatus, string> = {
  NOT_APPLICABLE: 'Not Applicable',
  RECOVERED: 'Recovered',
  CURRENT: 'Current',
  DUE_THIS_MONTH: 'Due This Month',
  OVERDUE: 'Overdue',
  RECONCILIATION_REQUIRED: 'Reconciliation required',
}

export function recoveryStatusTone(status: CpfLoanRecoveryStatus): 'neutral' | 'success' | 'warning' | 'danger' {
  switch (status) {
    case 'RECONCILIATION_REQUIRED':
      return 'warning'
    case 'RECOVERED':
    case 'CURRENT':
      return 'success'
    case 'DUE_THIS_MONTH':
      return 'warning'
    case 'OVERDUE':
      return 'danger'
    default:
      return 'neutral'
  }
}

/** "DISBURSED (Principal Phase)" / "DISBURSED (Interest Phase)" / plain status otherwise - Head 30 then Head 31 payroll recovery, see CpfLedgerSyncService. */
export function loanStatusLabel(loan: CpfLoanApplicationResponse): string {
  if (loan.status === 'DISBURSED') {
    return loan.recoveryPhase === 'INTEREST' ? 'Disbursed (Interest Phase)' : 'Disbursed (Principal Phase)'
  }
  return LOAN_STATUS_LABELS[loan.status]
}

/** There is no per-loan "next recovery date" field in the backend (payroll recovery runs on whichever date the Payroll Computation Engine's next batch posts, not a date stored on the loan) - this is a generic, honest label, not a fabricated date. */
export function nextRecoveryLabel(loan: CpfLoanApplicationResponse): string {
  if (loan.recoveryStatus === 'CURRENT' || loan.recoveryStatus === 'DUE_THIS_MONTH' || loan.recoveryStatus === 'OVERDUE') {
    return 'Next payroll cycle'
  }
  return '—'
}

/** Reconciliation-flavoured relabeling of the same recoveryStatus signal, for the Monthly Recovery Register's audience - this is not a second, independently-tracked reconciliation state; the backend has no per-month expected-vs-actual ledger (see CpfLoanRecoveryStatus's own javadoc), so "Reconciled"/"Missed Deduction" are read directly off recoveryStatus rather than invented. */
export function reconciliationStatusLabel(status: CpfLoanApplicationResponse['recoveryStatus']): string {
  switch (status) {
    case 'CURRENT':
    case 'RECOVERED':
      return 'Reconciled'
    case 'DUE_THIS_MONTH':
      return 'Pending Reconciliation'
    case 'OVERDUE':
      return 'Missed Deduction'
    default:
      return 'Not Applicable'
  }
}

export function reconciliationStatusTone(status: CpfLoanApplicationResponse['recoveryStatus']): 'neutral' | 'success' | 'warning' | 'danger' {
  switch (status) {
    case 'CURRENT':
    case 'RECOVERED':
      return 'success'
    case 'DUE_THIS_MONTH':
      return 'warning'
    case 'OVERDUE':
      return 'danger'
    default:
      return 'neutral'
  }
}

/** Matches the register's "CPF A/c No., employee name, employee code, loan reference" search spec. */
export function matchesLoanSearch(loan: CpfLoanApplicationResponse, search: string): boolean {
  if (!search.trim()) return true
  const needle = search.trim().toLowerCase()
  return [loan.employeeCpfAcNo, loan.employeeName, loan.employeeCode, loan.loanApplicationNo]
    .filter((v): v is string => Boolean(v))
    .some((v) => v.toLowerCase().includes(needle))
}

/** All filtering is local (client-side) - /loans/all has no server-side text-search param, and the full loan list is already loaded once for the KPI cards. */
export function applyLoanFilters(loans: CpfLoanApplicationResponse[], filters: CpfLoanFilters): CpfLoanApplicationResponse[] {
  return loans.filter((loan) => {
    if (!matchesLoanSearch(loan, filters.search)) return false
    if (filters.status && loan.status !== filters.status) return false
    if (filters.loanType && loan.loanType !== filters.loanType) return false
    if (filters.purpose && loan.purpose !== filters.purpose) return false
    if (filters.recoveryStatus && loan.recoveryStatus !== filters.recoveryStatus) return false
    if (filters.department.trim() && !loan.employeeDepartmentName.toLowerCase().includes(filters.department.trim().toLowerCase())) return false
    return true
  })
}

export function filtersForLoanQuickFilter(filter: CpfLoanQuickFilter): CpfLoanFilters {
  switch (filter) {
    case 'activeLoans':
      return { ...DEFAULT_LOAN_FILTERS, status: 'DISBURSED' }
    case 'pendingSanction':
      return { ...DEFAULT_LOAN_FILTERS, status: 'APPLIED' }
    case 'pendingDisbursement':
      return { ...DEFAULT_LOAN_FILTERS, status: 'SANCTIONED' }
    case 'recoveryDueThisMonth':
      return { ...DEFAULT_LOAN_FILTERS, status: 'DISBURSED', recoveryStatus: 'DUE_THIS_MONTH' }
    case 'overdueRecovery':
      return { ...DEFAULT_LOAN_FILTERS, status: 'DISBURSED', recoveryStatus: 'OVERDUE' }
    default:
      return DEFAULT_LOAN_FILTERS
  }
}

/** The reverse of filtersForLoanQuickFilter - derives "which KPI card (if any) matches the current filters" so the card can show its selected state, mirroring CpfMembersListPage's own quickFilterFor. */
export function quickFilterForLoanFilters(filters: CpfLoanFilters): CpfLoanQuickFilter {
  if (filters.recoveryStatus === 'OVERDUE') return 'overdueRecovery'
  if (filters.recoveryStatus === 'DUE_THIS_MONTH') return 'recoveryDueThisMonth'
  if (filters.status === 'APPLIED') return 'pendingSanction'
  if (filters.status === 'SANCTIONED') return 'pendingDisbursement'
  if (filters.status === 'DISBURSED') return 'activeLoans'
  return 'all'
}

function csvCell(value: string | number | null | undefined): string {
  const text = value === null || value === undefined ? '' : String(value)
  return /[",\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text
}

/** Client-side CSV export of the currently loaded/filtered register rows - same rationale as cpfMemberUtils.exportMembersCsv (no dedicated server-side report for this table). */
export function exportLoansCsv(rows: CpfLoanApplicationResponse[], filename = 'cpf-loan-register.csv') {
  const headers = [
    'CPF A/C No', 'Member Name', 'Employee Code', 'Loan Reference', 'Type', 'Purpose', 'Sanctioned Amount',
    'EMI (Principal)', 'EMI (Interest)', 'Installments Paid', 'Installments Total', 'Principal Outstanding',
    'Interest Outstanding', 'Current Cycle Due', 'Status', 'Recovery Status', 'Department',
  ]
  const lines = [headers.join(',')]
  for (const row of rows) {
    lines.push([
      csvCell(row.employeeCpfAcNo ?? 'MISSING'), csvCell(row.employeeName), csvCell(row.employeeCode),
      csvCell(row.loanApplicationNo), csvCell(row.loanType), csvCell(row.purpose), csvCell(row.sanctionedAmount),
      csvCell(row.monthlyRecoveryPrincipal), csvCell(row.monthlyRecoveryInterest), csvCell(row.recoveredInstallments),
      csvCell(row.totalInstallments), csvCell(row.outstandingBalance), csvCell(row.outstandingInterest),
      csvCell(row.currentCycleDue), csvCell(LOAN_STATUS_LABELS[row.status]), csvCell(RECOVERY_STATUS_LABELS[row.recoveryStatus]),
      csvCell(row.employeeDepartmentName),
    ].join(','))
  }
  const blob = new Blob([lines.join('\n')], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  link.click()
  URL.revokeObjectURL(url)
}
