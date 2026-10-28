import { afterEach, describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { apiError, mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { AttendancePeriodPage } from './AttendancePeriodPage'
import type { AttendancePeriodStatus } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
let granted: string[] = []
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ hasRole: () => false, hasPermission: (p: string) => granted.includes(p) }) }))

const period = { cycleYear: 2026, cycleMonth: 8, start: '2026-07-26', end: '2026-08-25' }
const status = (over: Partial<AttendancePeriodStatus> = {}): AttendancePeriodStatus => ({ period, finalised: false, version: null, finalisationId: null, finalisedAt: null, payrollConsumed: false,
  openCorrections: 0, reopenPending: false, supersededVersions: 0, pendingReopenRequestId: null, ...over })

beforeEach(() => { vi.clearAllMocks(); granted = []; vi.useFakeTimers({ toFake: ['Date'] }); vi.setSystemTime(new Date(2026, 8, 21)) })
afterEach(() => { vi.useRealTimers() })

/** Routes are substring-matched in order, and the status URL is a prefix of its siblings - so it goes last. */
const api = (st: AttendancePeriodStatus, extra: Record<string, unknown> = {}) => mockApi({ ...extra, 'GET /attendance/periods/2026/8': st })

describe('Payroll attendance period workbench', () => {
  it('shows the 26th-to-25th period, reports unresolved days by employee code, and keeps finalisation disabled until a clean check', async () => {
    const user = userEvent.setup()
    granted = ['ATTENDANCE_PERIOD_VIEW', 'ATTENDANCE_PERIOD_PREPARE', 'ATTENDANCE_PERIOD_FINALISE']
    api(status(), {
      'POST /attendance/periods/2026/8/prepare-jobs': { jobId: 'period-check-1' },
      'GET /attendance/periods/prepare-jobs/period-check-1': { state: 'COMPLETED', completedDays: 62, totalDays: 62, completedPercent: 100, pendingPercent: 0, stage: 'Complete', error: null,
        assessment: { period, employees: 2, days: 62, ready: false, exceptions: [{ employeeCode: 'EMP-7', date: '2026-08-11', code: 'MISSED_PUNCH', detail: null }] } },
    })
    renderWithProviders(<AttendancePeriodWorkbench />)
    expect(await screen.findByTestId('period-range')).toHaveTextContent(/31 days/)
    expect(screen.getByTestId('period-status')).toHaveTextContent('Not finalised')
    expect(screen.getByRole('button', { name: 'Finalise period' })).toBeDisabled()
    await user.click(screen.getByRole('button', { name: 'Re-evaluate and check' }))
    const table = await screen.findByTestId('exceptions')
    expect(table).toHaveTextContent('EMP-7')
    expect(table).toHaveTextContent(/Missed punch - IN without OUT/)
    expect(table).toHaveTextContent('(MISSED_PUNCH)')
    expect(screen.getByRole('status')).toHaveTextContent('1 unresolved attendance item')
    expect(screen.getByRole('button', { name: 'Finalise period' })).toBeDisabled()
  })

  it('enables finalisation only after a clean check and confirms when the immutable snapshot is published', async () => {
    const user = userEvent.setup()
    granted = ['ATTENDANCE_PERIOD_VIEW', 'ATTENDANCE_PERIOD_PREPARE', 'ATTENDANCE_PERIOD_FINALISE']
    api(status(), {
      'POST /attendance/periods/2026/8/prepare-jobs': { jobId: 'period-check-2' },
      'GET /attendance/periods/prepare-jobs/period-check-2': { state: 'COMPLETED', completedDays: 62, totalDays: 62, completedPercent: 100, pendingPercent: 0, stage: 'Complete', error: null,
        assessment: { period, employees: 2, days: 62, ready: true, exceptions: [] } },
      'POST /attendance/periods/2026/8/finalise': status({ finalised: true, version: 1, finalisationId: 4, finalisedAt: '2026-09-21T10:00:00Z' }),
    })
    renderWithProviders(<AttendancePeriodWorkbench />)
    const finalise = await screen.findByRole('button', { name: 'Finalise period' })
    expect(finalise).toBeDisabled()
    await user.click(screen.getByRole('button', { name: 'Re-evaluate and check' }))
    await waitFor(() => expect(finalise).toBeEnabled())
    expect(screen.getByRole('status')).toHaveTextContent('ready to finalise')
    await user.click(finalise)
    expect(await screen.findByRole('status')).toHaveTextContent('finalised successfully')
  })

  it('re-evaluates a listed day only through the authoritative daily-attendance pipeline', async () => {
    const user = userEvent.setup()
    granted = ['ATTENDANCE_PERIOD_VIEW', 'ATTENDANCE_PERIOD_PREPARE']
    const unresolved = { period, employees: 1, days: 30, ready: false, exceptions: [{ employeeCode: '2801', date: '2026-10-20', code: 'DAY_NOT_EVALUATED', detail: 'calendar projection failed' }] }
    api(status(), {
      'POST /attendance/periods/2026/8/prepare-jobs': { jobId: 'period-check-day' },
      'GET /attendance/periods/prepare-jobs/period-check-day': { state: 'COMPLETED', completedDays: 30, totalDays: 30, completedPercent: 100, pendingPercent: 0, stage: 'Complete', error: null, assessment: unresolved },
      'POST /attendance/periods/2026/8/exceptions/re-evaluate': { ...unresolved, ready: true, exceptions: [] },
    })
    renderWithProviders(<AttendancePeriodWorkbench />)
    await user.click(await screen.findByRole('button', { name: 'Re-evaluate and check' }))
    await user.click(await screen.findByRole('button', { name: 'Re-evaluate day' }))
    await waitFor(() => expect(vi.mocked(apiClient.post)).toHaveBeenCalledWith('/attendance/periods/2026/8/exceptions/re-evaluate', {
      employeeCode: '2801', attendanceDate: '2026-10-20',
    }))
    expect(await screen.findByText(/period is now ready to finalise/i)).toBeInTheDocument()
  })

  it('a viewer without the finalise / prepare permissions sees no action buttons (the backend is the authority)', async () => {
    granted = ['ATTENDANCE_PERIOD_VIEW']
    api(status())
    renderWithProviders(<AttendancePeriodWorkbench />)
    await screen.findByTestId('period-status')
    expect(screen.queryByRole('button', { name: 'Finalise period' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Re-evaluate and check' })).not.toBeInTheDocument()
  })

  it('deep-links a specific cycle via ?year=&month= (e.g. from the Payroll Readiness checklist) instead of defaulting to the most recent payroll month', async () => {
    granted = ['ATTENDANCE_PERIOD_VIEW']
    mockApi({ 'GET /attendance/periods/2026/5': status({ period: { ...period, cycleMonth: 5 } }) })
    renderWithProviders(<AttendancePeriodWorkbench />, '/attendance/periods?year=2026&month=5')
    expect(await screen.findByTestId('period-status')).toHaveTextContent('Not finalised')
  })

  it('a finalised, unconsumed period shows totals and corrections and lets a maker request a reopen only with a reason of 10+ characters', async () => {
    const user = userEvent.setup()
    granted = ['ATTENDANCE_PERIOD_VIEW', 'ATTENDANCE_PERIOD_REOPEN_REQUEST']
    api(status({ finalised: true, version: 1, finalisationId: 4, openCorrections: 1 }), {
      'GET /attendance/periods/2026/8/totals': [{ employeeCode: 'EMP-7', payableDays: 29, unpaidDays: 1, halfPayDays: 1, paidAbsenceDays: 2, days: 31 }],
      'GET /attendance/periods/2026/8/corrections': [{ employeeCode: 'EMP-7', attendanceDate: '2026-08-11', reasons: 'LATE_PUNCH', status: 'ADJUSTMENT_REQUIRED', snapshotPayable: 0, snapshotUnpaid: 1, snapshotHalfPay: 0,
        currentPayable: 1, currentUnpaid: 0, currentHalfPay: 0, payrollConsumed: false }],
      'POST /attendance/periods/2026/8/reopen-requests': { requestId: 9 },
    })
    renderWithProviders(<AttendancePeriodWorkbench />)
    expect(await screen.findByTestId('totals')).toHaveTextContent('EMP-7')
    expect(screen.getByTestId('corrections')).toHaveTextContent('LATE_PUNCH')
    expect(screen.getByTestId('period-status')).toHaveTextContent('Finalised v1')
    const send = screen.getByRole('button', { name: 'Request reopen' })
    expect(send).toBeDisabled()
    await user.type(screen.getByLabelText('Reopen reason'), 'late punches to include')
    expect(send).toBeEnabled()
    await user.click(send)
    await waitFor(() => expect(vi.mocked(apiClient.post)).toHaveBeenCalledWith('/attendance/periods/2026/8/reopen-requests', { reason: 'late punches to include' }))
  })

  it('a checker sees the pending request decision; a consumed period cannot be reopened; business errors are shown', async () => {
    const user = userEvent.setup()
    granted = ['ATTENDANCE_PERIOD_VIEW', 'ATTENDANCE_PERIOD_REOPEN_APPROVE']
    api(status({ finalised: true, version: 2, finalisationId: 5, reopenPending: true, pendingReopenRequestId: 11 }), {
      'GET /attendance/periods/2026/8/totals': [], 'GET /attendance/periods/2026/8/corrections': [],
      'POST /attendance/periods/reopen-requests/11/decision': apiError(403, 'MAKER_CHECKER_VIOLATION: the requester of a reopen cannot decide it'),
    })
    renderWithProviders(<AttendancePeriodWorkbench />)
    await user.click(await screen.findByRole('button', { name: 'Approve reopen' }))
    expect(await screen.findByText(/requester of a reopen cannot decide it/)).toBeInTheDocument()
  })

  it('a period consumed by Payroll offers no reopen', async () => {
    granted = ['ATTENDANCE_PERIOD_VIEW', 'ATTENDANCE_PERIOD_REOPEN_REQUEST', 'ATTENDANCE_PERIOD_REOPEN_APPROVE']
    api(status({ finalised: true, version: 1, finalisationId: 4, payrollConsumed: true }), { 'GET /attendance/periods/2026/8/totals': [], 'GET /attendance/periods/2026/8/corrections': [] })
    renderWithProviders(<AttendancePeriodWorkbench />)
    expect(await screen.findByText(/cannot be reopened/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Request reopen' })).not.toBeInTheDocument()
  })
})

function AttendancePeriodWorkbench() { return <AttendancePeriodPage /> }
