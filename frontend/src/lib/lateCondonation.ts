import type { LateCondonationCaseStatus, LateCondonationCycleStatus } from '../types/api'

export const LC_ENDPOINT = '/v1/attendance/late-condonation'
export const LC_KEY = 'late-condonation'
export const LC_MIN_TEXT = 5

export const CYCLE_STATUS_LABEL: Record<LateCondonationCycleStatus, string> = {
  OPEN: 'Open - Maker preparing', SUBMITTED_TO_HR_ADMIN: 'Submitted to HR Personnel Admin', RETURNED_TO_MAKER: 'Returned to Maker', READY_FOR_AUTHORITY: 'Accepted - ready to forward',
  FORWARDED_TO_AUTHORITIES: 'Forwarded to competent authorities', PARTIALLY_DECIDED: 'Partially decided', DECISION_COMPLETE: 'All decisions received', CONDONATION_POSTED: 'Condonations posted', CLOSED: 'Closed',
}
export const CYCLE_STATUS_TONE: Record<LateCondonationCycleStatus, 'neutral' | 'success' | 'warning' | 'danger' | 'brand'> = {
  OPEN: 'neutral', SUBMITTED_TO_HR_ADMIN: 'warning', RETURNED_TO_MAKER: 'danger', READY_FOR_AUTHORITY: 'warning', FORWARDED_TO_AUTHORITIES: 'warning',
  PARTIALLY_DECIDED: 'warning', DECISION_COMPLETE: 'brand', CONDONATION_POSTED: 'success', CLOSED: 'success',
}
export const CASE_STATUS_LABEL: Record<LateCondonationCaseStatus, string> = {
  PREPARED: 'Prepared', PENDING_DECISION: 'Pending authority decision', APPROVED_FOR_CONDONATION: 'Approved for condonation', PENALTY_RETAINED: 'Penalty retained',
  RETURNED_FOR_CLARIFICATION: 'Returned for clarification', CLARIFICATION_PROVIDED: 'Clarification provided', POSTED: 'Condonation posted', NOT_POSTED_ALREADY_REVERSED: 'Already reversed',
}
export const CASE_STATUS_TONE: Record<LateCondonationCaseStatus, 'neutral' | 'success' | 'warning' | 'danger'> = {
  PREPARED: 'neutral', PENDING_DECISION: 'warning', APPROVED_FOR_CONDONATION: 'success', PENALTY_RETAINED: 'danger', RETURNED_FOR_CLARIFICATION: 'warning',
  CLARIFICATION_PROVIDED: 'warning', POSTED: 'success', NOT_POSTED_ALREADY_REVERSED: 'neutral',
}
export const AUTHORITY_TYPE_LABEL: Record<string, string> = {
  HOD: 'Head of Department', CVO: 'Chief Vigilance Officer', REGIONAL_MANAGER: 'Regional Manager', HOD_OPERATIONS_MARKETING: 'HoD (Operations / Marketing)',
}
export const MONTHLY_STATUS_LABEL: Record<string, string> = {
  UNDER_MONTHLY_HR_PREPARATION: 'Under monthly HR preparation', FORWARDED_FOR_AUTHORITY_DECISION: 'Forwarded for authority decision', RETURNED_FOR_CLARIFICATION: 'Returned for clarification',
  APPROVED_FOR_CONDONATION: 'Approved for condonation', PENALTY_RETAINED: 'Penalty retained', CONDONATION_POSTED: 'Condonation posted', ALREADY_REVERSED: 'Already reversed',
}
export const HISTORY_KIND_LABEL: Record<string, string> = {
  AUTOMATIC_PENALTY: 'Automatic penalty', REVERSAL: 'Reversal', MONTHLY_CASE: 'Monthly condonation case', EARLIER_CONDONATION_REQUEST: 'Earlier condonation request',
  ADMINISTRATIVE_CORRECTION: 'Administrative correction', REGULARIZATION: 'Regularization',
}

/** DB-backed permissions of the HR Personnel side of the monthly cycle (Maker / Admin). */
export const MONTHLY_PERMISSIONS = ['LATE_CONDONATION_VIEW', 'LATE_CONDONATION_PREPARE', 'LATE_CONDONATION_SUBMIT', 'LATE_CONDONATION_HR_REVIEW', 'LATE_CONDONATION_RETURN_TO_MAKER',
  'LATE_CONDONATION_FORWARD', 'LATE_CONDONATION_COMPILE', 'LATE_CONDONATION_POST_REVERSAL', 'LATE_CONDONATION_CLOSE_CYCLE', 'LATE_CONDONATION_REPORT']
