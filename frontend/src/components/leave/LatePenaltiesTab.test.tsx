import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi, apiError } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { LatePenaltiesTab } from './LatePenaltiesTab'
import { LeaveAdministrationPage } from '../../pages/hr/LeaveAdministrationPage'
import type { LatePenaltyRow } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
let permissions: string[] = []
let roles: string[] = []
vi.mock('../../auth/AuthContext', () => ({
  useAuth: () => ({ hasRole: (...r: string[]) => r.some((x) => roles.includes(x)), hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)) }),
}))

const row = (over: Partial<LatePenaltyRow> = {}): LatePenaltyRow => ({
  penaltyLedgerEntryId: 100, dailyAttendanceId: 7, employeeId: 5, employeeCode: 'EMP-5', employeeName: 'Asha Rao', attendanceDate: '2026-09-01', leaveTypeCode: 'CL', penaltyDays: 0.5,
  penaltyDescription: 'Auto-debited', requiresPayrollCorrection: false, requestId: null, requestType: null, status: 'NO_REQUEST', reason: null, requestedById: null, requestedByName: null,
  requestedAt: null, windowDeadline: '2026-09-04', windowOpen: true, decidedByName: null, decidedAt: null, decisionRemarks: null, reversalLedgerEntryId: null, reversalDays: null,
  balanceBefore: null, balanceAfter: null, canRequest: false, canDecide: false, canReverse: false, monthlyStatus: null, monthlyAuthority: null, monthlyDecisionRemark: null, monthlyPeriod: null, ...over,
})
const pending = row({ penaltyLedgerEntryId: 101, employeeName: 'Pending Person', employeeCode: 'EMP-6', requestId: 11, requestType: 'CONDONATION', status: 'PENDING', reason: 'Bus breakdown', requestedByName: 'Pending Person', requestedAt: '2026-09-02T04:00:00Z', canDecide: true })
const reversed = row({ penaltyLedgerEntryId: 102, employeeName: 'Reversed Person', employeeCode: 'EMP-7', requestId: 12, requestType: 'CONDONATION', status: 'APPROVED', reason: 'Medical', requestedByName: 'Reversed Person', decidedByName: 'Officer Kumar',
  decidedAt: '2026-09-03T05:00:00Z', decisionRemarks: 'Verified', reversalLedgerEntryId: 150, reversalDays: 0.5, balanceBefore: 7.5, balanceAfter: 8 })
const standing = row({ penaltyLedgerEntryId: 103, employeeName: 'Standing Person', employeeCode: 'EMP-8', canReverse: true })

beforeEach(() => { vi.clearAllMocks(); permissions = []; roles = [] })

describe('Leave Administration - permission visibility', () => {
  it('SYSTEM_ADMIN / SUPER_ADMIN by role name alone see nothing and make no data call', () => {
    roles = ['SYSTEM_ADMIN', 'SUPER_ADMIN', 'HR_ADMIN']
    mockApi({})
    renderWithProviders(<LeaveAdministrationPage />)
    expect(screen.getByText(/do not hold a permission for Leave Administration/)).toBeInTheDocument()
    expect(screen.queryByRole('tab')).toBeNull()
    expect(apiClient.get).not.toHaveBeenCalled()
  })

  it('a holder of the view permission gets the Late Attendance / CL Penalties tab and the queue', async () => {
    permissions = ['ATTENDANCE_LATE_CONDONATION_VIEW']
    mockApi({ 'GET /v1/attendance/late-penalties/queue': [standing] })
    renderWithProviders(<LeaveAdministrationPage />)
    expect(await screen.findByRole('tab', { name: 'Individual penalties & administrative correction' })).toBeInTheDocument()
    expect(screen.getByText('Late Attendance / CL Penalties')).toBeInTheDocument()
    expect(screen.queryByRole('tab', { name: 'Monthly condonation cycle' })).toBeNull()
    expect(await screen.findByText('Standing Person')).toBeInTheDocument()
  })
})

describe('Late Attendance / CL Penalties queue', () => {
  it('shows the original penalty and, beside it, the linked reversal with the balance before and after', async () => {
    permissions = ['ATTENDANCE_LATE_CONDONATION_VIEW']
    mockApi({ 'GET /v1/attendance/late-penalties/queue': [reversed, pending] })
    renderWithProviders(<LatePenaltiesTab />)
    const r = within(await screen.findByTestId('penalty-row-102'))
    expect(r.getByText('-0.5 CL')).toBeInTheDocument()                                  // the original deduction stays visible
    expect(r.getByText('+0.5 CL')).toBeInTheDocument()                                  // and so does its reversal
    expect(r.getByText('Ledger #150 reverses #102')).toBeInTheDocument()
    expect(r.getByText('Balance 7.5 → 8')).toBeInTheDocument()
    expect(r.getByText('Reversed')).toBeInTheDocument()
    expect(r.getByText(/Approved by Officer Kumar/)).toBeInTheDocument()
    expect(r.queryByRole('button')).toBeNull()                                          // nothing further can be done to a reversed penalty
  })

  it('passes the period / status / type filters to the backend and filters employees by code or name', async () => {
    const user = userEvent.setup()
    permissions = ['ATTENDANCE_LATE_CONDONATION_VIEW']
    mockApi({ 'GET /v1/attendance/late-penalties/queue': [standing, pending] })
    renderWithProviders(<LatePenaltiesTab />)
    await screen.findByText('Standing Person')
    await user.selectOptions(screen.getByLabelText('Status'), 'PENDING')
    await waitFor(() => expect(apiClient.get).toHaveBeenCalledWith('/v1/attendance/late-penalties/queue', { params: { from: undefined, to: undefined, status: 'PENDING', type: undefined } }))
    await user.type(screen.getByLabelText('Employee'), 'EMP-6')
    expect(screen.queryByText('Standing Person')).toBeNull()
    expect(screen.getByText('Pending Person')).toBeInTheDocument()
  })

  it('approving asks for confirmation with a mandatory reason, then sends exactly one decision', async () => {
    const user = userEvent.setup()
    permissions = ['ATTENDANCE_LATE_CONDONATION_APPROVE']
    mockApi({ 'GET /v1/attendance/late-penalties/queue': [pending], 'PATCH /v1/attendance/late-penalties/condonation-requests/11/decision': { status: 'APPROVED' } })
    renderWithProviders(<LatePenaltiesTab />)
    await user.click(await screen.findByRole('button', { name: 'Approve' }))
    expect(screen.getByText(/posts ONE linked \+0\.5 reversal/)).toBeInTheDocument()
    const confirm = screen.getByRole('button', { name: 'Approve and reverse penalty' })
    expect(confirm).toBeDisabled()                                                      // no reason yet
    await user.type(screen.getByLabelText(/Approval remarks/), 'Evidence verified')
    await user.click(confirm)
    await waitFor(() => expect(apiClient.patch).toHaveBeenCalledWith('/v1/attendance/late-penalties/condonation-requests/11/decision', { approve: true, remarks: 'Evidence verified' }))
    expect(apiClient.patch).toHaveBeenCalledTimes(1)
  })

  it('rejecting needs a reason and leaves the penalty message clear', async () => {
    const user = userEvent.setup()
    permissions = ['ATTENDANCE_LATE_CONDONATION_APPROVE']
    mockApi({ 'GET /v1/attendance/late-penalties/queue': [pending], 'PATCH /v1/attendance/late-penalties/condonation-requests/11/decision': {} })
    renderWithProviders(<LatePenaltiesTab />)
    await user.click(await screen.findByRole('button', { name: 'Reject' }))
    expect(screen.getByText(/deduction remains in force/)).toBeInTheDocument()
    await user.type(screen.getByLabelText(/Reason for rejection/), 'abc')
    expect(screen.getByRole('button', { name: 'Reject request' })).toBeDisabled()       // fewer than 5 characters
    await user.type(screen.getByLabelText(/Reason for rejection/), 'de fg')
    await user.click(screen.getByRole('button', { name: 'Reject request' }))
    await waitFor(() => expect(apiClient.patch).toHaveBeenCalledWith('/v1/attendance/late-penalties/condonation-requests/11/decision', { approve: false, remarks: 'abcde fg' }))
  })

  it('administrative reversal needs the reverse permission, a mandatory reason and a confirmation', async () => {
    const user = userEvent.setup()
    permissions = ['ATTENDANCE_CL_PENALTY_REVERSE']
    mockApi({ 'GET /v1/attendance/late-penalties/queue': [standing], 'POST /v1/attendance/late-penalties/103/administrative-correction': { status: 'APPROVED' } })
    renderWithProviders(<LatePenaltiesTab />)
    await user.click(await screen.findByRole('button', { name: 'Administrative reversal' }))
    expect(screen.getByText(/cannot be undone or repeated/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Post administrative reversal' })).toBeDisabled()
    await user.type(screen.getByLabelText(/Reason for administrative correction/), 'Device clock fast')
    await user.click(screen.getByRole('button', { name: 'Post administrative reversal' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/attendance/late-penalties/103/administrative-correction', { reason: 'Device clock fast' }))
  })

  it('offers no reversal button without the reverse permission even if a row were flagged reversible', async () => {
    permissions = ['ATTENDANCE_LATE_CONDONATION_VIEW']
    mockApi({ 'GET /v1/attendance/late-penalties/queue': [standing] })
    renderWithProviders(<LatePenaltiesTab />)
    await screen.findByText('Standing Person')
    expect(screen.queryByRole('button', { name: 'Administrative reversal' })).toBeNull()
  })

  it('protects against a double click: the confirm button is disabled while pending and only one request is sent', async () => {
    const user = userEvent.setup()
    permissions = ['ATTENDANCE_CL_PENALTY_REVERSE']
    let release: (v: unknown) => void = () => {}
    mockApi({ 'GET /v1/attendance/late-penalties/queue': [standing], 'POST /v1/attendance/late-penalties/103/administrative-correction': () => new Promise((resolve) => { release = resolve }) })
    renderWithProviders(<LatePenaltiesTab />)
    await user.click(await screen.findByRole('button', { name: 'Administrative reversal' }))
    await user.type(screen.getByLabelText(/Reason for administrative correction/), 'Device clock fast')
    const confirm = screen.getByRole('button', { name: 'Post administrative reversal' })
    await user.dblClick(confirm)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Working...' })).toBeDisabled())
    expect(apiClient.post).toHaveBeenCalledTimes(1)
    release({})
  })

  it('a backend refusal (e.g. already reversed by someone else) is shown and the dialog stays open', async () => {
    const user = userEvent.setup()
    permissions = ['ATTENDANCE_CL_PENALTY_REVERSE']
    mockApi({ 'GET /v1/attendance/late-penalties/queue': [standing], 'POST /v1/attendance/late-penalties/103/administrative-correction': apiError(400, 'PENALTY_ALREADY_REVERSED: this penalty has already been reversed') })
    renderWithProviders(<LatePenaltiesTab />)
    await user.click(await screen.findByRole('button', { name: 'Administrative reversal' }))
    await user.type(screen.getByLabelText(/Reason for administrative correction/), 'Second attempt here')
    await user.click(screen.getByRole('button', { name: 'Post administrative reversal' }))
    expect(await screen.findByText(/already been reversed/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Post administrative reversal' })).toBeEnabled()
  })

  it('states that a Leave-Without-Pay penalty is a payroll correction, with no reversal action', async () => {
    permissions = ['ATTENDANCE_CL_PENALTY_REVERSE']
    mockApi({ 'GET /v1/attendance/late-penalties/queue': [row({ penaltyLedgerEntryId: 104, leaveTypeCode: 'LWP', requiresPayrollCorrection: true, employeeName: 'Lwp Person', employeeCode: 'EMP-9' })] })
    renderWithProviders(<LatePenaltiesTab />)
    expect(await screen.findByText(/salary matter, reversible only by payroll correction/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Administrative reversal' })).toBeNull()
  })
})
