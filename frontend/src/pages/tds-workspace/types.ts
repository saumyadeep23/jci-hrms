/**
 * Shared types for the TDS Workspace. The legacy Bill-Section reconciliation types
 * (TdsMonthlyRow/TdsYtdResponse/TdsOverrideAuditResponse) mirror the ones that used to live inline in
 * payroll-workspace/tabs/TdsTab.tsx - that tab moved into LegacyTdsReconciliationPanel here, see
 * tabs/shared/LegacyTdsReconciliationPanel.tsx.
 */

export interface TdsMonthlyRow {
  payrollMonth: number
  payrollYear: number
  batchExists: boolean
  batchStatus: string | null
  postedTdsAmount: number
  hasOverride: boolean
  overrideCalculatedAmount: number | null
  overrideOverriddenAmount: number | null
  overrideReason: string | null
}

export interface TdsYtdResponse {
  employeeId: number
  employeeCode: string
  employeeName: string
  financialYear: string
  months: TdsMonthlyRow[]
  ytdTotal: number
}

export interface TdsOverrideAuditResponse {
  id: number
  employeeId: number
  financialYear: string
  payrollMonth: number
  payrollYear: number
  actionType: 'CREATE' | 'REPLACE' | 'CANCEL'
  oldAmount: number | null
  newAmount: number | null
  reason: string
  actor: string
  createdAt: string
}

// --- Salary TDS Review (governed maker/checker workflow) ---

export type SalaryTdsEntryStatus = 'PREPARED' | 'APPROVED'

export interface SalaryTdsEntryResponse {
  id: number
  payrollBatchId: number
  batchRunVersion: number
  employeeId: number
  employeeCode: string
  employeeName: string
  financialYear: string
  payrollMonth: number
  payrollYear: number
  regime: 'OLD' | 'NEW'
  defaultRegime: boolean
  calculatedTds: number
  finalTds: number
  adjustmentReason: string | null
  cumulativeGrossYtd: number | null
  cumulativeTdsYtd: number | null
  status: SalaryTdsEntryStatus
  preparedByName: string | null
  preparedAt: string | null
  approvedByName: string | null
  approvedAt: string | null
}

/** One row per employee actually produced by the batch's current run - entries without a prepared SalaryTdsEntry yet carry entry: null. */
export interface SalaryTdsBatchEntryRow {
  employeeId: number
  employeeCode: string
  employeeName: string
  entry: SalaryTdsEntryResponse | null
}

export interface SalaryTdsEntriesResponse {
  payrollBatchId: number
  batchRunVersion: number
  batchStatus: string
  rows: SalaryTdsBatchEntryRow[]
}

export interface SalaryTdsEntryAuditResponse {
  actionType: 'PREPARE' | 'RE_PREPARE' | 'APPROVE' | 'REOPEN'
  actorName: string
  actorAt: string
  oldFinalTds: number | null
  newFinalTds: number | null
  reason: string | null
}

export interface ConfirmUnchangedResponse {
  confirmedCount: number
  skippedCount: number
}

// --- Employee Declarations (HR/Finance compliance) ---

export type DeclarationComplianceBucket = 'OLD' | 'SUBMITTED_NEW' | 'PENDING' | 'DEFAULTED_NEW'

export interface DeclarationComplianceRow {
  employeeId: number
  employeeCode: string
  employeeName: string
  bucket: DeclarationComplianceBucket
}

export interface DeclarationComplianceResponse {
  financialYear: string
  oldCount: number
  submittedNewCount: number
  pendingCount: number
  defaultedNewCount: number
  rows: DeclarationComplianceRow[]
}

// --- Dashboard ---
// NOTE: backend DTO for GET /tds-workspace/dashboard is being built in parallel and this shape is a
// reasonable best guess kept isolated here (and re-checked at the top of tabs/DashboardTab.tsx) so it's
// trivial to adjust once the real response lands - do not assume every field below is final.

export interface TdsWorkspaceFinanceSummary {
  batchesAwaitingPreparation: number
  batchesAwaitingApproval: number
  batchesAwaitingFinalisation: number
  batchesRequiringRevalidation: number
  monthlyTdsTotal: number
  oldCount: number
  submittedNewCount: number
  pendingCount: number
  defaultedNewCount: number
  notificationFailures: number
}

export interface TdsWorkspaceHrSummary {
  oldCount: number
  submittedNewCount: number
  pendingCount: number
  defaultedNewCount: number
  salaryTdsPendingInScope: number
  salaryTdsApprovedInScope: number
}

export interface TdsWorkspaceEmployeeSummary {
  financialYear: string
  assessmentYear: string
  selectedRegime: 'OLD' | 'NEW'
  declared: boolean
  declarationsOpen: boolean
  deadline: string
  ytdTds: number
}

export interface TdsWorkspaceDashboardResponse {
  financeSummary: TdsWorkspaceFinanceSummary | null
  hrSummary: TdsWorkspaceHrSummary | null
  employeeSummary: TdsWorkspaceEmployeeSummary | null
}
