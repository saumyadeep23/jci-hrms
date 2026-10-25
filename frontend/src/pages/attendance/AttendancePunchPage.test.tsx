import { describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { AttendancePunchPage } from './AttendancePunchPage'
import type { LatePenaltyRow } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ employeeId: null, me: null, hasRole: () => false, hasPermission: () => false }) }))

const penaltyRow: LatePenaltyRow = {
  penaltyLedgerEntryId: 100, dailyAttendanceId: 7, employeeId: 5, employeeCode: 'EMP-5', employeeName: 'Asha Rao', attendanceDate: '2026-09-01', leaveTypeCode: 'CL', penaltyDays: 0.5,
  penaltyDescription: 'Auto-debited', requiresPayrollCorrection: false, requestId: null, requestType: null, status: 'NO_REQUEST', reason: null, requestedById: null, requestedByName: null,
  requestedAt: null, windowDeadline: '2026-09-04', windowOpen: true, decidedByName: null, decidedAt: null, decisionRemarks: null, reversalLedgerEntryId: null, reversalDays: null,
  balanceBefore: null, balanceAfter: null, canRequest: true, canDecide: false, canReverse: false, monthlyStatus: null, monthlyAuthority: null, monthlyDecisionRemark: null, monthlyPeriod: null,
}

describe('AttendancePunchPage - browser biometric restriction regression', () => {
  it('renders the restriction notice and the attendance log section without a runtime error', async () => {
    mockApi({
      'POST /attendance/aggregation/evaluate': [],
      'GET /leave-ledger-entries': [],
      'GET /v1/attendance/regularization/mine': [],
      'GET /v1/attendance/late-penalties/mine': [penaltyRow],
      'GET /v1/attendance/late-penalties/awaiting-my-decision': [],
      'GET /v1/attendance/late-condonation/authority/batches': [],
    })

    renderWithProviders(<AttendancePunchPage />)

    expect(screen.getByText('Biometric Attendance')).toBeInTheDocument()
    expect(screen.getByText('Biometric attendance is not available in a web browser')).toBeInTheDocument()

    expect(screen.getByText('Attendance History')).toBeInTheDocument()
    expect(await screen.findByText('My late-attendance leave deductions')).toBeInTheDocument()
  })
})
