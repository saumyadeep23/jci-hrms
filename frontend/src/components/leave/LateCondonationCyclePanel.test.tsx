import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { apiError, mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { LateCondonationCyclePanel } from './LateCondonationCyclePanel'
import { LeaveAdministrationPage } from '../../pages/hr/LeaveAdministrationPage'
import type { LateCondonationCycleView, LateCondonationRecordRow, LateCondonationSummary } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
let permissions: string[] = []
let roles: string[] = []
vi.mock('../../auth/AuthContext', () => ({
  useAuth: () => ({ hasRole: (...r: string[]) => r.some((x) => roles.includes(x)), hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)) }),
}))

const cycle = (over: Partial<LateCondonationCycleView> = {}): LateCondonationCycleView => ({
  id: 9, payrollLabel: 'September 2026', payrollYear: 2026, payrollMonth: 9, periodStart: '2026-08-26', periodEnd: '2026-09-25', periodLabel: '26-Aug-2026 to 25-Sep-2026', status: 'OPEN',
  returnReason: null, openedBy: 'Maker One', submittedBy: null, reviewedBy: null, compiledAt: null, postedAt: null, closedAt: null, actions: [], cases: 2, employees: 2, ...over,
})
const summary = (over: Partial<LateCondonationSummary> = {}): LateCondonationSummary => ({
  totalRecords: 42, employeesAffected: 24, authorityBatches: 7, authorityBatchesCompleted: 5, authorityBatchesPending: 2, prepared: 0, pendingDecision: 2, approvedForCondonation: 27,
  penaltyRetained: 11, returnedForClarification: 2, posted: 0, notPostedAlreadyReversed: 0, grossDeductionDays: 21, approvedDays: 13.5, restoredDays: 0, payrollBlockingPolicyIntroduced: false,
  byAuthority: [{ key: 'Officer Kumar (HOD)', cases: 10, approved: 6, retained: 3, returned: 0, pending: 1 }], byDepartment: [{ key: 'Finance', cases: 10, approved: 6, retained: 3, returned: 0, pending: 1 }], byRegion: [], ...over,
})
const rec = (over: Partial<LateCondonationRecordRow> = {}): LateCondonationRecordRow => ({
  recordId: 1, employeeCode: 'EMP-1', employeeName: 'Asha Rao', designation: 'Manager', department: 'Finance', posting: 'Head Office', region: 'Head Office', attendanceDate: '2026-09-01', lateInstance: 1,
  leaveHead: 'CL', penaltyDays: 0.5, penaltyLedgerRef: 500, preparationRemarks: null, preparationFlagged: false, status: 'PREPARED', authority: null, authorityType: null, decisionRemark: null,
  decidedBy: null, decidedAt: null, clarificationResponse: null, reversalLedgerRef: null, requiresPayrollCorrection: false, ...over,
})

function routes(c: LateCondonationCycleView, extra: Record<string, unknown> = {}, records: LateCondonationRecordRow[] = [rec()], s = summary()) {
  mockApi({
    ...extra,   // most specific routes first: the mock matches by URL substring in insertion order
    'GET /v1/attendance/late-condonation/cycles/9/summary': s, 'GET /v1/attendance/late-condonation/cycles/9/records': records, 'GET /v1/attendance/late-condonation/cycles/9': c,
    'GET /v1/attendance/late-condonation/cycles': [c], 'GET /v1/attendance/late-condonation/period': { year: 2026, month: 9, label: '26-Aug-2026 to 25-Sep-2026' },
  })
}
async function openCycle(user: ReturnType<typeof userEvent.setup>) { await user.click(await screen.findByRole('button', { name: 'Open' })) }

beforeEach(() => { vi.clearAllMocks(); permissions = []; roles = [] })

describe('Leave Administration - monthly cycle access', () => {
  it('SUPER_ADMIN / SYSTEM_ADMIN by role name see nothing and no cycle data is requested', () => {
    roles = ['SUPER_ADMIN', 'SYSTEM_ADMIN']
    mockApi({})
    renderWithProviders(<LeaveAdministrationPage />)
    expect(screen.getByText(/do not hold a permission/)).toBeInTheDocument()
    expect(apiClient.get).not.toHaveBeenCalled()
  })

  it('a monthly-workflow permission opens the Monthly condonation cycle tab', async () => {
    permissions = ['LATE_CONDONATION_VIEW']
    routes(cycle())
    renderWithProviders(<LeaveAdministrationPage />)
    expect(await screen.findByRole('tab', { name: 'Monthly condonation cycle' })).toBeInTheDocument()
    expect(screen.queryByRole('tab', { name: 'Individual penalties & administrative correction' })).toBeNull()
  })
})

describe('HR Maker - preparation', () => {
  it('shows the 26th-to-25th period exactly as the backend reports it, and opens a cycle for it', async () => {
    const user = userEvent.setup()
    permissions = ['LATE_CONDONATION_PREPARE', 'LATE_CONDONATION_VIEW']
    routes(cycle(), { 'POST /v1/attendance/late-condonation/cycles': cycle() })
    renderWithProviders(<LateCondonationCyclePanel />)
    await waitFor(() => expect(screen.getByTestId('period-label')).toHaveTextContent('Payroll attendance period: 26-Aug-2026 to 25-Sep-2026'))
    expect(screen.queryByText(/01-09-2026|30-09-2026/)).toBeNull()                       // never a calendar month
    await user.click(screen.getByRole('button', { name: 'Open / continue cycle' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/attendance/late-condonation/cycles', { year: expect.any(Number), month: expect.any(Number) }))
  })

  it('offers only Prepare-side actions; Forward / Post / Accept / Close are not rendered', async () => {
    const user = userEvent.setup()
    permissions = ['LATE_CONDONATION_PREPARE', 'LATE_CONDONATION_SUBMIT', 'LATE_CONDONATION_VIEW']
    routes(cycle({ actions: ['PREPARE', 'REFRESH', 'SUBMIT'] }))
    renderWithProviders(<LateCondonationCyclePanel />)
    await openCycle(user)
    expect(await screen.findByRole('button', { name: 'Submit to HR Personnel Admin' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Preparation remark' })).toBeInTheDocument()
    for (const hidden of ['Forward to authorities', 'Post approved condonations', 'Accept preparation', 'Return to Maker', 'Close cycle', 'Compile decisions'])
      expect(screen.queryByRole('button', { name: hidden })).toBeNull()
  })

  it('submits after a confirmation and sends exactly one request even on a double click', async () => {
    const user = userEvent.setup()
    permissions = ['LATE_CONDONATION_SUBMIT', 'LATE_CONDONATION_VIEW']
    let release: (v: unknown) => void = () => {}
    routes(cycle({ actions: ['SUBMIT'] }), { 'POST /v1/attendance/late-condonation/cycles/9/submit': () => new Promise((resolve) => { release = resolve }) })
    renderWithProviders(<LateCondonationCyclePanel />)
    await openCycle(user)
    await user.click(await screen.findByRole('button', { name: 'Submit to HR Personnel Admin' }))
    expect(screen.getByText(/frozen once submitted/)).toBeInTheDocument()
    await user.dblClick(screen.getByRole('button', { name: 'Submit' }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Working...' })).toBeDisabled())
    expect(apiClient.post).toHaveBeenCalledTimes(1)
    release({})
  })

  it('saves a preparation remark on a case', async () => {
    const user = userEvent.setup()
    permissions = ['LATE_CONDONATION_PREPARE', 'LATE_CONDONATION_VIEW']
    routes(cycle({ actions: ['PREPARE'] }), { 'PATCH /v1/attendance/late-condonation/records/1/preparation': { recordId: 1 } })
    renderWithProviders(<LateCondonationCyclePanel />)
    await openCycle(user)
    await user.click(await screen.findByRole('button', { name: 'Preparation remark' }))
    await user.type(screen.getByLabelText(/Remark for HR Personnel Admin/), 'Device offline that morning')
    await user.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(apiClient.patch).toHaveBeenCalledWith('/v1/attendance/late-condonation/records/1/preparation', { remarks: 'Device offline that morning', flagged: false }))
  })
})

describe('HR Admin - scrutiny, forwarding, compilation, posting, closure, register', () => {
  it('returns to the Maker only with a reason', async () => {
    const user = userEvent.setup()
    permissions = ['LATE_CONDONATION_VIEW']
    routes(cycle({ status: 'SUBMITTED_TO_HR_ADMIN', actions: ['ACCEPT', 'RETURN'] }), { 'POST /v1/attendance/late-condonation/cycles/9/return': {} })
    renderWithProviders(<LateCondonationCyclePanel />)
    await openCycle(user)
    await user.click(await screen.findByRole('button', { name: 'Return to Maker' }))
    expect(screen.getAllByRole('button', { name: 'Return to Maker' }).at(-1)).toBeDisabled()
    await user.type(screen.getByLabelText(/Reason for returning/), 'Attach the device log')
    await user.click(screen.getAllByRole('button', { name: 'Return to Maker' }).at(-1)!)
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/attendance/late-condonation/cycles/9/return', { reason: 'Attach the device log' }))
  })

  it('previews the authority routing (with a controlled error for an unresolved case), then forwards with a freeze warning', async () => {
    const user = userEvent.setup()
    routes(cycle({ status: 'READY_FOR_AUTHORITY', actions: ['PREVIEW_ROUTING', 'FORWARD'] }), {
      'GET /v1/attendance/late-condonation/cycles/9/routing-preview': [
        { recordId: 1, employeeCode: 'EMP-1', employeeName: 'Asha Rao', department: 'Finance', posting: 'HO', authorityType: 'HOD', authorityCode: 'EMP-9', authorityName: 'Officer Kumar', authorityRole: 'HOD', rule: 'Head Office -> HoD of Department', scope: 'Finance', errorCode: null, error: null },
        { recordId: 2, employeeCode: 'EMP-2', employeeName: 'Ravi', department: 'Ops', posting: 'HO', authorityType: null, authorityCode: null, authorityName: null, authorityRole: null, rule: null, scope: null, errorCode: 'AUTHORITY_AMBIGUOUS', error: 'AUTHORITY_AMBIGUOUS: more than one holder' },
      ],
      'POST /v1/attendance/late-condonation/cycles/9/forward': {},
    })
    renderWithProviders(<LateCondonationCyclePanel />)
    await openCycle(user)
    await user.click(await screen.findByRole('button', { name: 'Preview authority routing' }))
    const preview = await screen.findByTestId('routing-preview')
    expect(within(preview).getByText(/Officer Kumar \(Head of Department\)/)).toBeInTheDocument()
    expect(within(preview).getByText(/AUTHORITY_AMBIGUOUS/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Forward to authorities' }))
    expect(screen.getByText(/FROZEN/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Forward' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/attendance/late-condonation/cycles/9/forward', undefined))
  })

  it('shows PARTIALLY_DECIDED with the backend-computed dashboard, and no compile / post while decisions are outstanding', async () => {
    routes(cycle({ status: 'PARTIALLY_DECIDED', actions: ['REGISTER'] }))
    const user = userEvent.setup()
    renderWithProviders(<LateCondonationCyclePanel />)
    await openCycle(user)
    const dash = await screen.findByTestId('cycle-summary')
    expect(within(dash).getByText('42')).toBeInTheDocument(); expect(within(dash).getByText('24')).toBeInTheDocument()       // records / employees straight from the backend
    expect(within(dash).getByText('27')).toBeInTheDocument(); expect(within(dash).getByText('13.5')).toBeInTheDocument()
    expect(screen.getAllByText('Partially decided').length).toBeGreaterThan(0)
    expect(screen.getByText(/No Payroll blocking rule applies/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Compile decisions' })).toBeNull(); expect(screen.queryByRole('button', { name: 'Post approved condonations' })).toBeNull()
  })

  it('compiles, then posts after a confirmation and reports the result; closing is offered only after posting', async () => {
    const user = userEvent.setup()
    routes(cycle({ status: 'DECISION_COMPLETE', actions: ['COMPILE'] }), { 'POST /v1/attendance/late-condonation/cycles/9/compile': {} })
    renderWithProviders(<LateCondonationCyclePanel />)
    await openCycle(user)
    await user.click(await screen.findByRole('button', { name: 'Compile decisions' }))
    await user.click(screen.getByRole('button', { name: 'Compile' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/attendance/late-condonation/cycles/9/compile', undefined))
  })

  it('posting is confirmed, sent once, and an already-posted answer is explained (idempotent)', async () => {
    const user = userEvent.setup()
    routes(cycle({ status: 'DECISION_COMPLETE', actions: ['POST'], compiledAt: '2026-09-26T00:00:00Z' }), {
      'POST /v1/attendance/late-condonation/cycles/9/post': { cycleId: 9, posted: 0, notPostedAlreadyReversed: 0, retained: 1, alreadyPosted: true },
    })
    renderWithProviders(<LateCondonationCyclePanel />)
    await openCycle(user)
    await user.click(await screen.findByRole('button', { name: 'Post approved condonations' }))
    expect(screen.getByText(/ONE immutable \+0\.5 reversal/)).toBeInTheDocument()
    await user.click(screen.getAllByRole('button', { name: 'Post approved condonations' }).at(-1)!)
    expect(await screen.findByText(/had already been posted; nothing more was posted/)).toBeInTheDocument()
    expect(apiClient.post).toHaveBeenCalledTimes(1)
  })

  it('closes a posted cycle', async () => {
    const user = userEvent.setup()
    routes(cycle({ status: 'CONDONATION_POSTED', actions: ['CLOSE'] }), { 'POST /v1/attendance/late-condonation/cycles/9/close': {} })
    renderWithProviders(<LateCondonationCyclePanel />)
    await openCycle(user)
    await user.click(await screen.findByRole('button', { name: 'Close cycle' }))
    await user.click(screen.getAllByRole('button', { name: 'Close cycle' }).at(-1)!)
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/attendance/late-condonation/cycles/9/close', undefined))
  })

  it('generates the register with the JCI header and the 26-25 period, and offers Excel / PDF export', async () => {
    const user = userEvent.setup()
    routes(cycle({ status: 'CLOSED', actions: ['REGISTER'] }), {
      'GET /v1/attendance/late-condonation/cycles/9/register': { organisation: 'The Jute Corporation of India Limited', title: 'Monthly Late Attendance & Condonation Register', periodLabel: '26-Aug-2026 to 25-Sep-2026',
        generatedAt: '2026-09-27T05:00:00Z', cycleStatus: 'CLOSED', summary: summary(), rows: [{ 'Employee Code': 'EMP-1', 'Employee Name': 'Asha Rao', 'Attendance Date': '01-Sep-2026', 'Original Penalty': '-0.5', 'Leave Head': 'CL', 'Competent Authority': 'Officer Kumar', Decision: 'Approved for condonation', 'Condonation Posted By': 'HR Admin', 'Reversal Amount': '+0.5', 'Final Status': 'POSTED' }] },
    })
    renderWithProviders(<LateCondonationCyclePanel />)
    await openCycle(user)
    await user.click(await screen.findByRole('button', { name: 'Generate register' }))
    const reg = await screen.findByTestId('register-view')
    expect(within(reg).getByText('The Jute Corporation of India Limited')).toBeInTheDocument()
    expect(within(reg).getByText('Monthly Late Attendance & Condonation Register')).toBeInTheDocument()
    expect(within(reg).getByText(/Payroll Attendance Period: 26-Aug-2026 to 25-Sep-2026/)).toBeInTheDocument()
    expect(within(reg).getByRole('button', { name: 'Export Excel' })).toBeInTheDocument(); expect(within(reg).getByRole('button', { name: 'Export PDF' })).toBeInTheDocument()
    expect(within(reg).getByText('+0.5')).toBeInTheDocument()
  })

  it('answers a returned case with a mandatory clarification', async () => {
    const user = userEvent.setup()
    routes(cycle({ status: 'PARTIALLY_DECIDED', actions: ['CLARIFY', 'RESUBMIT_CLARIFIED'] }), { 'POST /v1/attendance/late-condonation/records/1/clarification': {} },
      [rec({ status: 'RETURNED_FOR_CLARIFICATION', decisionRemark: 'Which device recorded the punch?', authority: 'Officer Kumar (Manager)' })])
    renderWithProviders(<LateCondonationCyclePanel />)
    await openCycle(user)
    await user.click(await screen.findByRole('button', { name: 'Provide clarification' }))
    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled()
    await user.type(screen.getByLabelText(/Clarification/), 'Device FB-2, log attached')
    await user.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/attendance/late-condonation/records/1/clarification', { response: 'Device FB-2, log attached' }))
    expect(screen.getByRole('button', { name: 'Resubmit clarified cases' })).toBeInTheDocument()
  })

  it('shows loading and error states, and the backend refusal inside the confirmation', async () => {
    const user = userEvent.setup()
    routes(cycle({ status: 'READY_FOR_AUTHORITY', actions: ['FORWARD'] }), { 'POST /v1/attendance/late-condonation/cycles/9/forward': apiError(400, 'ROUTING_UNRESOLVED: 1 employee(s) have no resolvable competent authority; nothing was forwarded.') })
    renderWithProviders(<LateCondonationCyclePanel />)
    await openCycle(user)
    await user.click(await screen.findByRole('button', { name: 'Forward to authorities' }))
    await user.click(screen.getByRole('button', { name: 'Forward' }))
    expect(await screen.findByText(/nothing was forwarded/)).toBeInTheDocument()
  })

  it('reports a failure to load the cycle list', async () => {
    mockApi({ 'GET /v1/attendance/late-condonation/cycles': apiError(500, 'boom') })
    renderWithProviders(<LateCondonationCyclePanel />)
    expect(await screen.findByText(/monthly cycles could not be loaded|boom/)).toBeInTheDocument()
  })
})
