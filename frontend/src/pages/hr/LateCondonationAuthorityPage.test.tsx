import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { LateCondonationAuthorityPage } from './LateCondonationAuthorityPage'
import type { LateCondonationBatchDetail, LateCondonationBatchSummary, LateCondonationCase } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ hasRole: () => false, hasPermission: () => false }) }))

const summary: LateCondonationBatchSummary = { batchId: 3, payrollLabel: 'September 2026', periodStart: '2026-08-26', periodEnd: '2026-09-25', cycleStatus: 'FORWARDED_TO_AUTHORITIES', authorityType: 'HOD',
  scope: 'Finance', routingRule: 'Head Office -> HoD of Department', total: 3, decided: 1, outstanding: 2, approved: 1, retained: 0, returned: 0, forwardedAt: '2026-09-26T05:00:00Z' }
const c = (over: Partial<LateCondonationCase>): LateCondonationCase => ({ recordId: 1, employeeCode: 'EMP-1', employeeName: 'Asha Rao', designation: 'Manager', department: 'Finance', posting: 'Head Office', region: 'Head Office',
  attendanceDate: '2026-09-01', lateInstance: 1, leaveHead: 'CL', penaltyDays: 0.5, penaltyLedgerRef: 500, preparationRemarks: 'Device offline', preparationFlagged: false, status: 'PENDING_DECISION',
  decisionRemark: null, clarificationResponse: null, selfCase: false, canDecide: true, ...over })
const detail = (over: Partial<LateCondonationBatchDetail> = {}): LateCondonationBatchDetail => ({
  summary, authorityName: 'Officer Kumar', authorityDesignation: 'General Manager',
  employees: [
    { employeeCode: 'EMP-1', employeeName: 'Asha Rao', designation: 'Manager', department: 'Finance', posting: 'Head Office', region: 'Head Office', cases: [c({ recordId: 1 }), c({ recordId: 2, attendanceDate: '2026-09-04', lateInstance: 2 })] },
    { employeeCode: 'EMP-9', employeeName: 'Officer Kumar', designation: 'General Manager', department: 'Finance', posting: 'Head Office', region: 'Head Office', cases: [c({ recordId: 3, employeeCode: 'EMP-9', selfCase: true })] },
  ], ...over })
const base = { 'GET /v1/attendance/late-condonation/authority/batches/3/history': [], 'GET /v1/attendance/late-condonation/authority/batches/3': detail(), 'GET /v1/attendance/late-condonation/authority/batches': [summary] }

async function review(user: ReturnType<typeof userEvent.setup>) { await user.click(await screen.findByRole('button', { name: 'Review' })) }

beforeEach(() => vi.clearAllMocks())

describe('Authority inbox - Late Attendance Condonation', () => {
  it('lists only the batches assigned to the signed-in officer, with the payroll attendance period and outstanding count', async () => {
    mockApi(base)
    renderWithProviders(<LateCondonationAuthorityPage />)
    expect(await screen.findByText('September 2026')).toBeInTheDocument()
    expect(screen.getByText(/Attendance period 26-08-2026 to 25-09-2026/)).toBeInTheDocument()
    expect(screen.getByText(/2 outstanding/)).toBeInTheDocument()
    expect(screen.getByText(/separate from leave sanction applications/)).toBeInTheDocument()
  })

  it('says so when nothing is assigned - and offers no free-form authority selector', async () => {
    mockApi({ 'GET /v1/attendance/late-condonation/authority/batches': [] })
    renderWithProviders(<LateCondonationAuthorityPage />)
    expect(await screen.findByText(/No late-attendance condonation batch is assigned to you/)).toBeInTheDocument()
    expect(screen.queryByRole('combobox')).toBeNull()
  })

  it('groups the cases by employee and shows the original penalty, late instance and preparation remark', async () => {
    const user = userEvent.setup()
    mockApi(base)
    renderWithProviders(<LateCondonationAuthorityPage />)
    await review(user)
    const asha = within(await screen.findByTestId('employee-EMP-1'))
    expect(asha.getByText(/Asha Rao/)).toBeInTheDocument()
    expect(asha.getAllByText('-0.5 CL')).toHaveLength(2)
    expect(asha.getAllByText(/HR: Device offline/)).toHaveLength(2)
    expect(screen.queryByText('EMP-1', { selector: 'p.font-mono' })).toBeNull()             // business code shown, never an internal id
  })

  it('expands the employee-specific recent late-attendance history on demand (factual, no labels)', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/attendance/late-condonation/authority/batches/3/history/EMP-1': [
      { date: '2026-08-30', kind: 'AUTOMATIC_PENALTY', head: 'CL', days: -0.5, status: null, detail: 'Auto-debited 0.5 CL' },
      { date: '2026-08-12', kind: 'REVERSAL', head: 'CL', days: 0.5, status: null, detail: 'Reversal' },
      { date: '2026-07-20', kind: 'REGULARIZATION', head: null, days: null, status: 'APPROVED', detail: 'FORGOT_PUNCH' },
    ], ...base })
    renderWithProviders(<LateCondonationAuthorityPage />)
    await review(user)
    await user.click(within(await screen.findByTestId('employee-EMP-1')).getByRole('button', { name: 'Recent late-attendance history' }))
    const h = await screen.findByTestId('history-EMP-1')
    expect(within(h).getByText(/Automatic penalty · CL/)).toBeInTheDocument(); expect(within(h).getByText(/Reversal · CL/)).toBeInTheDocument(); expect(within(h).getByText(/Regularization · APPROVED/)).toBeInTheDocument()
    expect(screen.queryByText(/habitual|frequent|good employee/i)).toBeNull()
  })

  it('approves the selected cases (optional remark) and sends one decision for exactly those cases', async () => {
    const user = userEvent.setup()
    mockApi({ ...base, 'POST /v1/attendance/late-condonation/authority/decisions': { decided: 2, approved: 2, retained: 0, returned: 0, cycleStatus: 'PARTIALLY_DECIDED' } })
    renderWithProviders(<LateCondonationAuthorityPage />)
    await review(user)
    expect(await screen.findByRole('button', { name: 'Approve selected' })).toBeDisabled()                   // nothing selected yet
    await user.click(screen.getByLabelText('Select all cases of Asha Rao'))
    await user.click(screen.getByRole('button', { name: 'Approve selected' }))
    expect(screen.getByText(/recorded only/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Approve for condonation' }))                         // remark optional
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/attendance/late-condonation/authority/decisions', { recordIds: [1, 2], decision: 'APPROVE', remarks: null }))
    expect(apiClient.post).toHaveBeenCalledTimes(1)
  })

  it('record-wise retain needs a reason', async () => {
    const user = userEvent.setup()
    mockApi({ ...base, 'POST /v1/attendance/late-condonation/authority/decisions': {} })
    renderWithProviders(<LateCondonationAuthorityPage />)
    await review(user)
    await user.click((await screen.findAllByLabelText(/Select case of 04-09-2026/))[0])
    await user.click(screen.getByRole('button', { name: 'Retain penalty' }))
    const confirm = screen.getAllByRole('button', { name: 'Retain penalty' }).at(-1)!
    expect(confirm).toBeDisabled()
    await user.type(screen.getByLabelText(/Reason for retaining the penalty/), 'Repeated late arrival')
    await user.click(confirm)
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/attendance/late-condonation/authority/decisions', { recordIds: [2], decision: 'RETAIN', remarks: 'Repeated late arrival' }))
  })

  it('return for clarification needs a reason', async () => {
    const user = userEvent.setup()
    mockApi({ ...base, 'POST /v1/attendance/late-condonation/authority/decisions': {} })
    renderWithProviders(<LateCondonationAuthorityPage />)
    await review(user)
    await user.click(await screen.findByLabelText('Select all cases of Asha Rao'))
    await user.click(screen.getByRole('button', { name: 'Return for clarification' }))
    const confirm = screen.getAllByRole('button', { name: 'Return for clarification' }).at(-1)!
    expect(confirm).toBeDisabled()
    await user.type(screen.getByLabelText(/What needs clarification/), 'Which device recorded the punch?')
    await user.click(confirm)
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/attendance/late-condonation/authority/decisions', { recordIds: [1, 2], decision: 'RETURN', remarks: 'Which device recorded the punch?' }))
  })

  it('a designated HoD sees their own case marked as such and may decide it', async () => {
    const user = userEvent.setup()
    mockApi(base)
    renderWithProviders(<LateCondonationAuthorityPage />)
    await review(user)
    const own = within(await screen.findByTestId('employee-EMP-9'))
    expect(own.getByText(/Your own case - you decide it as the designated HoD/)).toBeInTheDocument()
    expect(own.getByLabelText('Select all cases of Officer Kumar')).toBeEnabled()
  })

  it('decided cases offer no checkbox and show the recorded status', async () => {
    const user = userEvent.setup()
    mockApi({ ...base, 'GET /v1/attendance/late-condonation/authority/batches/3': detail({ employees: [{ employeeCode: 'EMP-1', employeeName: 'Asha Rao', designation: 'Manager', department: 'Finance', posting: 'Head Office', region: 'Head Office',
      cases: [c({ recordId: 1, status: 'APPROVED_FOR_CONDONATION', canDecide: false, decisionRemark: 'Verified' }), c({ recordId: 2, status: 'RETURNED_FOR_CLARIFICATION', canDecide: false })] }] }) })
    renderWithProviders(<LateCondonationAuthorityPage />)
    await review(user)
    const block = within(await screen.findByTestId('employee-EMP-1'))
    expect(block.getByText('Approved for condonation')).toBeInTheDocument(); expect(block.getByText('Returned for clarification')).toBeInTheDocument()
    expect(block.queryByRole('checkbox')).toBeNull()
  })
})
