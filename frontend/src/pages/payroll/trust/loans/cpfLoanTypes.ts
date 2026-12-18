import { CPF_LOAN_PURPOSES } from '../../../../types/api'
import type { CpfLoanApplicationStatus, CpfLoanRecoveryStatus, CpfLoanType } from '../../../../types/api'

/**
 * The filter-driving KPI cards resolve to one of these - a single source of truth for "what filter is
 * currently applied", mirroring CpfMemberQuickFilter's own pattern in the Members screen. "Settlement
 * Queue" is deliberately NOT one of these: there is no settlement-request/separation-triggered-settlement
 * entity or workflow in the backend yet (only an instant maker cash-settlement action), so that KPI card
 * is rendered as a plain "Not available" tile rather than a clickable filter - see CpfLoanKpiCards.
 */
export type CpfLoanQuickFilter =
  | 'all'
  | 'activeLoans'
  | 'pendingSanction'
  | 'pendingDisbursement'
  | 'recoveryDueThisMonth'
  | 'overdueRecovery'

export interface CpfLoanFilters {
  search: string
  status: CpfLoanApplicationStatus | ''
  loanType: CpfLoanType | ''
  purpose: string
  recoveryStatus: CpfLoanRecoveryStatus | ''
  department: string
}

export const DEFAULT_LOAN_FILTERS: CpfLoanFilters = {
  search: '',
  status: '',
  loanType: '',
  purpose: '',
  recoveryStatus: '',
  department: '',
}

export const LOAN_STATUS_OPTIONS: { value: CpfLoanApplicationStatus | ''; label: string }[] = [
  { value: '', label: 'All Statuses' },
  { value: 'APPLIED', label: 'Applied' },
  { value: 'SANCTIONED', label: 'Sanctioned' },
  { value: 'DISBURSED', label: 'Disbursed' },
  { value: 'CLOSED', label: 'Closed' },
  { value: 'REJECTED', label: 'Rejected' },
]

export const LOAN_TYPE_OPTIONS: { value: CpfLoanType | ''; label: string }[] = [
  { value: '', label: 'All Types' },
  { value: 'REFUNDABLE_LOAN', label: 'Refundable Loan' },
  { value: 'NON_REFUNDABLE_WITHDRAWAL', label: 'Non-Refundable Withdrawal' },
]

export const LOAN_PURPOSE_OPTIONS: { value: string; label: string }[] = [
  { value: '', label: 'All Purposes' },
  ...CPF_LOAN_PURPOSES.map((p) => ({ value: p, label: p.charAt(0) + p.slice(1).toLowerCase() })),
]

export const RECOVERY_STATUS_OPTIONS: { value: CpfLoanRecoveryStatus | ''; label: string }[] = [
  { value: '', label: 'All Recovery Status' },
  { value: 'CURRENT', label: 'Current' },
  { value: 'DUE_THIS_MONTH', label: 'Due This Month' },
  { value: 'OVERDUE', label: 'Overdue' },
  { value: 'RECONCILIATION_REQUIRED', label: 'Reconciliation required' },
  { value: 'RECOVERED', label: 'Recovered' },
  { value: 'NOT_APPLICABLE', label: 'Not Applicable' },
]
