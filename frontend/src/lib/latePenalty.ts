import type { LatePenaltyRow, LatePenaltyStatus } from '../types/api'

export const LATE_PENALTY_ENDPOINT = '/v1/attendance/late-penalties'
export const LATE_PENALTY_KEY = 'late-penalties'
export const MIN_REASON = 5

export const PERM_VIEW = 'ATTENDANCE_LATE_CONDONATION_VIEW'
export const PERM_APPROVE = 'ATTENDANCE_LATE_CONDONATION_APPROVE'
export const PERM_REVERSE = 'ATTENDANCE_CL_PENALTY_REVERSE'
export const PERM_REQUEST = 'ATTENDANCE_LATE_CONDONATION_REQUEST'

export const STATUS_LABEL: Record<LatePenaltyStatus, string> = {
  NO_REQUEST: 'Penalty standing', PENDING: 'Condonation pending', APPROVED: 'Reversed', REJECTED: 'Condonation rejected',
}
export const STATUS_TONE: Record<LatePenaltyStatus, 'neutral' | 'success' | 'warning' | 'danger'> = {
  NO_REQUEST: 'neutral', PENDING: 'warning', APPROVED: 'success', REJECTED: 'danger',
}

/** How the reversal (if any) came about, in words - regularization approvals post the same linked reversal without a condonation request. */
export function reversalRoute(row: LatePenaltyRow): string | null {
  if (row.reversalLedgerEntryId == null) return null
  if (row.requestType === 'CONDONATION') return 'Condonation approved'
  if (row.requestType === 'ADMIN_CORRECTION') return 'Administrative correction'
  return 'Attendance regularization approved'
}

export const signed = (v: number | null | undefined) => (v == null ? '--' : `${v > 0 ? '+' : ''}${v}`)
