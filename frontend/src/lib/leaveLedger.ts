import type { LeaveLedgerSource } from '../types/api'

/** Business labels for every statutory ledger source the backend can post (shared by the Leave Account modal and the Workbench track record). */
export const SOURCE_LABELS: Record<LeaveLedgerSource, string> = {
  AUTO_LATE_DEDUCTION: 'Late Attendance Deduction',
  COMMUTED_LEAVE_HPL_DEBIT: 'Commuted Leave (HPL Debit)',
  BASELINE_TAKEON: 'Baseline Take-On',
  EL_SEMI_ANNUAL_ACCRUAL: 'Semi-Annual Accrual',
  EL_EOL_LAPSE_DEDUCTION: 'EOL Lapse Deduction',
  EL_ENCASHMENT_DEBIT: 'Encashment Debit',
  ATTENDANCE_PENALTY_REFUND: 'Attendance Penalty Refund',
  TRANSFER_JT_CONVERSION: 'Unavailed Joining Time (Transfer)',
  TERMINAL_ENCASHMENT: 'Terminal Settlement Encashment',
  MIGRATION_OPENING_BALANCE: 'Opening Balance (Migration)',
  EL_AVAILMENT_DEBIT: 'EL Availed (Leave Debit)',
  HPL_AVAILMENT_DEBIT: 'HPL Availed (Leave Debit)',
  EL_AVAILMENT_REVERSAL: 'EL Leave Reversal',
  HPL_AVAILMENT_REVERSAL: 'HPL Leave Reversal',
  COMMUTED_LEAVE_HPL_REVERSAL: 'Commuted Leave Reversal (HPL restored)',
  HPL_SEMI_ANNUAL_ACCRUAL: 'HPL Semi-Annual Credit',
  EL_BUFFER_RECONCILIATION: 'EL Buffer Reconciliation',
  EL_BUFFER_LAPSE: 'EL Buffer Lapse',
  COMMUTED_LEAVE_CLAWBACK_RECLASSIFICATION: 'Commuted Leave Reclassification (no balance change)',
  EL_ENCASHMENT_REVERSAL: 'Encashment Reversal (linked correction)',
  TERMINAL_EL_ENCASHMENT: 'Terminal EL Encashment',
  TERMINAL_HPL_ENCASHMENT: 'Terminal HPL Encashment',
  TERMINAL_EL_ENCASH_REVERSAL: 'Terminal EL Reversal (linked correction)',
  TERMINAL_HPL_ENCASH_REVERSAL: 'Terminal HPL Reversal (linked correction)',
}
