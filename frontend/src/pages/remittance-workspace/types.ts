// Payments & Remittance Workspace - mirrors RemittanceWorkspaceController's DTOs.

export type RemittanceSourceType =
  | 'PAYROLL_NET'
  | 'CLAIM_SUPPLEMENTARY_BILL'
  | 'LEAVE_SUPPLEMENTARY_DISBURSEMENT'
  | 'TERMINAL_SETTLEMENT_BENEFICIARY'

export const SOURCE_TYPE_LABELS: Record<RemittanceSourceType, string> = {
  PAYROLL_NET: 'Salary (net pay)',
  CLAIM_SUPPLEMENTARY_BILL: 'Claim supplementary bill',
  LEAVE_SUPPLEMENTARY_DISBURSEMENT: 'Leave supplementary disbursement',
  TERMINAL_SETTLEMENT_BENEFICIARY: 'Terminal settlement beneficiary',
}

export type RemittanceBatchStatus =
  | 'DRAFT' | 'SUBMITTED_FOR_AUTHORIZATION' | 'AUTHORIZED' | 'RETURNED'
  | 'BANK_SUBMITTED' | 'PARTIALLY_COMPLETED' | 'COMPLETED' | 'CANCELLED'

export type RemittanceItemStatus =
  | 'ALLOCATED' | 'AUTHORIZED' | 'SUBMITTED' | 'PAID' | 'FAILED' | 'UNDER_INVESTIGATION' | 'CANCELLED'

export type RemittancePostingStatus = 'NOT_REQUIRED_YET' | 'PENDING' | 'POSTED' | 'POSTING_FAILED'

export type RemittancePaymentMethod = 'NEFT' | 'RTGS' | 'CHEQUE' | 'MANUAL'

export type RemittanceOutcome = 'SUCCESS' | 'FAILURE' | 'UNKNOWN'

export type RemittanceExceptionStatus = 'OPEN' | 'RESOLVED_SINGLE_PAYMENT' | 'RESOLVED_DOUBLE_PAYMENT'

export interface ReadyItem {
  recipientName?: string | null
  sourceType: RemittanceSourceType
  sourceId: number
  employeeId: number
  employeeCode: string
  employeeName: string
  officeId: number | null
  amount: number
  statusName: string
}

export interface BatchResponse {
  id: number
  batchNo: string
  officeId: number | null
  officeName: string | null
  paymentMethod: RemittancePaymentMethod
  status: RemittanceBatchStatus
  makerEmployeeId: number
  authorizerEmployeeId: number | null
  bankAdviceReference: string | null
  totalAmount: number
}

export interface ItemResponse {
  id: number
  batchId: number
  sourceType: RemittanceSourceType
  sourceId: number
  employeeId: number | null
  employeeCode: string | null
  employeeName: string | null
  amount: number | null
  status: RemittanceItemStatus
  underInvestigation: boolean
  postingStatus: RemittancePostingStatus
  postingError: string | null
  beneficiaryName: string | null
  beneficiaryAccountNoMasked: string | null
  beneficiaryIfsc: string | null
}

export interface ExceptionResponse {
  id: number
  itemId: number
  batchId: number | null
  sourceType: RemittanceSourceType
  sourceId: number
  status: RemittanceExceptionStatus
  detectedAt: string | null
  resolutionEvidence: string | null
}

export const BATCH_STATUS_LABELS: Record<RemittanceBatchStatus, string> = {
  DRAFT: 'Draft',
  SUBMITTED_FOR_AUTHORIZATION: 'Submitted for authorization',
  AUTHORIZED: 'Authorized',
  RETURNED: 'Returned to maker',
  BANK_SUBMITTED: 'Bank submitted',
  PARTIALLY_COMPLETED: 'Partially completed',
  COMPLETED: 'Completed',
  CANCELLED: 'Cancelled',
}

export const ITEM_STATUS_TONE: Record<RemittanceItemStatus, 'neutral' | 'success' | 'warning' | 'danger'> = {
  ALLOCATED: 'neutral',
  AUTHORIZED: 'neutral',
  SUBMITTED: 'warning',
  PAID: 'success',
  FAILED: 'danger',
  UNDER_INVESTIGATION: 'danger',
  CANCELLED: 'neutral',
}
