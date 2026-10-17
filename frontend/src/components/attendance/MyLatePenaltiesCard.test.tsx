import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { MyLatePenaltiesCard } from './MyLatePenaltiesCard'
import type { LatePenaltyRow } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ hasRole: () => false, hasPermission: () => false }) }))

const row = (over: Partial<LatePenaltyRow> = {}): LatePenaltyRow => ({
  penaltyLedgerEntryId: 100, dailyAttendanceId: 7, employeeId: 5, employeeCode: 'EMP-5', employeeName: 'Asha Rao', attendanceDate: '2026-09-01', leaveTypeCode: 'CL', penaltyDays: 0.5,
  penaltyDescription: 'Auto-debited', requiresPayrollCorrection: false, requestId: null, requestType: null, status: 'NO_REQUEST', reason: null, requestedById: null, requestedByName: null,
  requestedAt: null, windowDeadline: '2026-09-04', windowOpen: true, decidedByName: null, decidedAt: null, decisionRemarks: null, reversalLedgerEntryId: null, reversalDays: null,
  balanceBefore: null, balanceAfter: null, canRequest: true, canDecide: false, canReverse: false, monthlyStatus: null, monthlyAuthority: null, monthlyDecisionRemark: null, monthlyPeriod: null, ...over,
})

beforeEach(() => vi.clearAllMocks())

describe('ESS: my late-attendance leave deductions', () => {
  it('shows a link to the authority inbox only when a monthly batch is assigned to the officer', async () => {
    mockApi({ 'GET /v1/attendance/late-penalties/mine': [], 'GET /v1/attendance/late-penalties/awaiting-my-decision': [],
      'GET /v1/attendance/late-condonation/authority/batches': [{ batchId: 3, payrollLabel: 'September 2026', periodStart: '2026-08-26', periodEnd: '2026-09-25', cycleStatus: 'FORWARDED_TO_AUTHORITIES', authorityType: 'HOD', scope: 'Finance', routingRule: 'r', total: 3, decided: 1, outstanding: 2, approved: 1, retained: 0, returned: 0, forwardedAt: '' }] })
    renderWithProviders(<MyLatePenaltiesCard />)
    expect(await screen.findByText('Late attendance condonation assigned to you')).toBeInTheDocument()
    expect(screen.getByText(/2 case\(s\) outstanding for your decision/)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Review and decide' })).toHaveAttribute('href', '/leave/late-condonation')
  })

  it('renders nothing when the employee has no late-attendance penalties and nothing awaits their decision', async () => {
    mockApi({ 'GET /v1/attendance/late-penalties/mine': [], 'GET /v1/attendance/late-penalties/awaiting-my-decision': [], 'GET /v1/attendance/late-condonation/authority/batches': [] })
    const { container } = renderWithProviders(<MyLatePenaltiesCard />)
    await waitFor(() => expect(apiClient.get).toHaveBeenCalledTimes(3))
    expect(container).toBeEmptyDOMElement()
  })

  it('shows the automatic penalty and never asks the employee to request condonation - the monthly HR process handles it', async () => {
    mockApi({ 'GET /v1/attendance/late-penalties/mine': [row()], 'GET /v1/attendance/late-penalties/awaiting-my-decision': [], 'GET /v1/attendance/late-condonation/authority/batches': [] })
    renderWithProviders(<MyLatePenaltiesCard />)
    expect(await screen.findByText('My late-attendance leave deductions')).toBeInTheDocument()
    expect(screen.getByText('-0.5 CL')).toBeInTheDocument()
    expect(screen.getByText('Automatic penalty posted')).toBeInTheDocument()
    expect(screen.getByText(/you do not need to request anything/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /request condonation/i })).toBeNull()
  })

  it('shows the monthly governance status: under HR preparation, forwarded to the authority, approved, retained and posted', async () => {
    const monthly = (id: number, monthlyStatus: string, over: Partial<LatePenaltyRow> = {}) => row({ penaltyLedgerEntryId: id, canRequest: false, monthlyStatus, monthlyPeriod: '26-Aug-2026 to 25-Sep-2026', monthlyAuthority: 'Officer Kumar', ...over })
    mockApi({
      'GET /v1/attendance/late-penalties/mine': [
        monthly(1, 'UNDER_MONTHLY_HR_PREPARATION', { monthlyAuthority: null }), monthly(2, 'FORWARDED_FOR_AUTHORITY_DECISION'), monthly(3, 'APPROVED_FOR_CONDONATION'),
        monthly(4, 'PENALTY_RETAINED', { monthlyDecisionRemark: 'Repeated late arrival' }),
        monthly(5, 'CONDONATION_POSTED', { status: 'APPROVED', reversalLedgerEntryId: 55, reversalDays: 0.5, balanceBefore: 7.5, balanceAfter: 8 }),
      ],
      'GET /v1/attendance/late-penalties/awaiting-my-decision': [], 'GET /v1/attendance/late-condonation/authority/batches': [],
    })
    renderWithProviders(<MyLatePenaltiesCard />)
    expect(await screen.findByTestId('monthly-1')).toHaveTextContent(/Under monthly HR preparation/)
    expect(screen.getByTestId('monthly-2')).toHaveTextContent(/Forwarded for authority decision.*Officer Kumar/)
    expect(screen.getByTestId('monthly-3')).toHaveTextContent(/Approved for condonation/)
    expect(screen.getByTestId('monthly-4')).toHaveTextContent(/Penalty retained.*Repeated late arrival/)
    expect(screen.getByTestId('monthly-5')).toHaveTextContent(/26-Aug-2026 to 25-Sep-2026.*Condonation posted/)
    expect(within(screen.getByTestId('penalty-row-5')).getByText('Ledger #55 reverses #5')).toBeInTheDocument()
    expect(screen.queryByRole('button')).toBeNull()
  })

  it('shows the status of each request: pending, rejected (deduction stands) and approved (linked reversal)', async () => {
    mockApi({
      'GET /v1/attendance/late-penalties/mine': [
        row({ penaltyLedgerEntryId: 1, status: 'PENDING', requestId: 1, requestType: 'CONDONATION', requestedByName: 'Asha Rao', canRequest: false }),
        row({ penaltyLedgerEntryId: 2, status: 'REJECTED', requestId: 2, requestType: 'CONDONATION', requestedByName: 'Asha Rao', decidedByName: 'Officer Kumar', decisionRemarks: 'No evidence', canRequest: false }),
        row({ penaltyLedgerEntryId: 3, status: 'APPROVED', requestId: 3, requestType: 'CONDONATION', requestedByName: 'Asha Rao', decidedByName: 'Officer Kumar', reversalLedgerEntryId: 33, reversalDays: 0.5, balanceBefore: 7.5, balanceAfter: 8, canRequest: false }),
      ],
      'GET /v1/attendance/late-penalties/awaiting-my-decision': [], 'GET /v1/attendance/late-condonation/authority/batches': [],
    })
    renderWithProviders(<MyLatePenaltiesCard />)
    expect(await within(await screen.findByTestId('penalty-row-1')).findByText('Condonation pending')).toBeInTheDocument()
    expect(within(screen.getByTestId('penalty-row-1')).queryByRole('button')).toBeNull()      // no self-decision, nothing to click
    expect(within(screen.getByTestId('penalty-row-2')).getByText('Condonation rejected')).toBeInTheDocument()
    expect(within(screen.getByTestId('penalty-row-2')).getByText(/No evidence/)).toBeInTheDocument()
    expect(within(screen.getByTestId('penalty-row-3')).getByText('Ledger #33 reverses #3')).toBeInTheDocument()
    expect(within(screen.getByTestId('penalty-row-3')).getByText('-0.5 CL')).toBeInTheDocument()
  })

  it('a reporting / forwarding authority sees requests routed to them and can approve', async () => {
    const user = userEvent.setup()
    mockApi({
      'GET /v1/attendance/late-penalties/mine': [],
      'GET /v1/attendance/late-condonation/authority/batches': [],
      'GET /v1/attendance/late-penalties/awaiting-my-decision': [row({ penaltyLedgerEntryId: 5, requestId: 21, requestType: 'CONDONATION', status: 'PENDING', requestedByName: 'Asha Rao', reason: 'Bus', canRequest: false, canDecide: true })],
      'PATCH /v1/attendance/late-penalties/condonation-requests/21/decision': {},
    })
    renderWithProviders(<MyLatePenaltiesCard />)
    expect(await screen.findByText(/awaiting your decision/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Approve' }))
    await user.type(screen.getByLabelText(/Approval remarks/), 'Verified with attendance')
    await user.click(screen.getByRole('button', { name: 'Approve and reverse penalty' }))
    await waitFor(() => expect(apiClient.patch).toHaveBeenCalledWith('/v1/attendance/late-penalties/condonation-requests/21/decision', { approve: true, remarks: 'Verified with attendance' }))
  })
})
