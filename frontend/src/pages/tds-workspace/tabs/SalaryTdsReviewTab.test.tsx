import type { ReactElement } from 'react'
import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiError, mockApi } from '../../../test/mockApi'
import { renderWithProviders } from '../../../test/renderWithProviders'
import { SalaryTdsReviewTab } from './SalaryTdsReviewTab'
import { TdsWorkspaceContext, type TdsWorkspaceContextValue } from '../TdsWorkspaceContext'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('../../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

let permissions: string[] = []
vi.mock('../../../auth/AuthContext', () => ({
  useAuth: () => ({
    me: { employeeCode: 'EMP-1', employeeId: 1, permissions },
    hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)),
  }),
}))

beforeEach(() => { vi.clearAllMocks(); permissions = [] })

function withContext(ui: ReactElement, overrides: Partial<TdsWorkspaceContextValue['selection']> = {}) {
  const value: TdsWorkspaceContextValue = {
    selection: { financialYear: '2026-2027', batchId: 7, ...overrides },
    setSelection: vi.fn(),
  }
  return <TdsWorkspaceContext.Provider value={value}>{ui}</TdsWorkspaceContext.Provider>
}

const BATCHES = { content: [{ id: 7, batchNo: 'B-7', salMonth: 9, salYear: 2026, financialYear: '2026-2027', status: 'CALCULATED', batchType: 'REGULAR', payDate: null, historicalImport: false, totalEmployees: 2, totalGross: 0, totalDeductions: 0, totalNet: 0 }] }

const ENTRIES_UNPREPARED = {
  payrollBatchId: 7, batchRunVersion: 1, batchStatus: 'CALCULATED',
  rows: [{ employeeId: 42, employeeCode: 'EMP-42', employeeName: 'Anjali Roy', entry: null }],
}

const ENTRIES_PREPARED = {
  payrollBatchId: 7, batchRunVersion: 1, batchStatus: 'CALCULATED',
  rows: [{
    employeeId: 42, employeeCode: 'EMP-42', employeeName: 'Anjali Roy',
    entry: {
      id: 100, payrollBatchId: 7, batchRunVersion: 1, employeeId: 42, employeeCode: 'EMP-42', employeeName: 'Anjali Roy',
      financialYear: '2026-2027', payrollMonth: 9, payrollYear: 2026, regime: 'NEW', defaultRegime: true,
      calculatedTds: 1500, finalTds: 1500, adjustmentReason: null, cumulativeGrossYtd: null, cumulativeTdsYtd: null,
      status: 'PREPARED', preparedByName: 'Officer A', preparedAt: '2026-10-01T00:00:00Z',
      approvedByName: null, approvedAt: null,
    },
  }],
}

const ENTRIES_APPROVED = {
  payrollBatchId: 7, batchRunVersion: 1, batchStatus: 'CALCULATED',
  rows: [{
    employeeId: 42, employeeCode: 'EMP-42', employeeName: 'Anjali Roy',
    entry: {
      id: 100, payrollBatchId: 7, batchRunVersion: 1, employeeId: 42, employeeCode: 'EMP-42', employeeName: 'Anjali Roy',
      financialYear: '2026-2027', payrollMonth: 9, payrollYear: 2026, regime: 'NEW', defaultRegime: true,
      calculatedTds: 1500, finalTds: 1500, adjustmentReason: null, cumulativeGrossYtd: null, cumulativeTdsYtd: null,
      status: 'APPROVED', preparedByName: 'Officer A', preparedAt: '2026-10-01T00:00:00Z',
      approvedByName: 'Officer A', approvedAt: '2026-10-02T00:00:00Z',
    },
  }],
}

describe('Salary TDS Review tab', () => {
  it('shows no Prepare/Approve/Reopen actions without any TDS_SALARY_* permission', async () => {
    mockApi({ 'GET /payroll/batches': BATCHES, 'GET /tds-workspace/salary-review/batches/7/entries': ENTRIES_UNPREPARED })
    renderWithProviders(withContext(<SalaryTdsReviewTab />))

    await screen.findByText('(EMP-42)')
    expect(screen.queryByRole('button', { name: 'Prepare' })).toBeNull()
  })

  it('a maker can prepare an entry; a reason is only required when adjusting the amount', async () => {
    permissions = ['TDS_SALARY_PREPARE']
    mockApi({
      'GET /payroll/batches': BATCHES,
      'GET /tds-workspace/salary-review/batches/7/entries': ENTRIES_UNPREPARED,
      'POST /tds-workspace/salary-review/batches/7/employees/42/prepare': { ok: true },
    })
    renderWithProviders(withContext(<SalaryTdsReviewTab />))

    await userEvent.click(await screen.findByRole('button', { name: 'Prepare' }))
    const saveButton = screen.getByRole('button', { name: /Save/ })
    expect(saveButton).toBeEnabled()

    await userEvent.type(screen.getByLabelText(/Adjusted Amount/i), '1800')
    expect(saveButton).toBeDisabled()

    await userEvent.type(screen.getByLabelText(/^Reason/i), 'Correction per revised projection')
    await waitFor(() => expect(saveButton).toBeEnabled())
  })

  it('a checker can approve a PREPARED entry, including self-approval (no identity check in the UI)', async () => {
    permissions = ['TDS_SALARY_APPROVE']
    mockApi({
      'GET /payroll/batches': BATCHES,
      'GET /tds-workspace/salary-review/batches/7/entries': ENTRIES_PREPARED,
      'POST /tds-workspace/salary-review/entries/100/approve': { ok: true },
    })
    renderWithProviders(withContext(<SalaryTdsReviewTab />))

    const approveButton = await screen.findByRole('button', { name: 'Approve' })
    expect(approveButton).toBeEnabled()
    await userEvent.click(approveButton)
  })

  it('reopen requires a reason of at least 10 characters before it can be confirmed', async () => {
    permissions = ['TDS_SALARY_REOPEN']
    mockApi({
      'GET /payroll/batches': BATCHES,
      'GET /tds-workspace/salary-review/batches/7/entries': ENTRIES_APPROVED,
    })
    renderWithProviders(withContext(<SalaryTdsReviewTab />))

    await userEvent.click(await screen.findByRole('button', { name: 'Reopen' }))
    const confirmButton = screen.getByRole('button', { name: 'Confirm Reopen' })
    expect(confirmButton).toBeDisabled()

    await userEvent.type(screen.getByLabelText(/^Reason/i), 'too short')
    expect(confirmButton).toBeDisabled()

    await userEvent.type(screen.getByLabelText(/^Reason/i), ' but now long enough')
    await waitFor(() => expect(confirmButton).toBeEnabled())
  })

  it('shows a calculation-in-progress message when the entries list returns 409', async () => {
    permissions = ['TDS_SALARY_VIEW']
    mockApi({
      'GET /payroll/batches': BATCHES,
      'GET /tds-workspace/salary-review/batches/7/entries': () => apiError(409, 'A calculation is in progress'),
    })
    renderWithProviders(withContext(<SalaryTdsReviewTab />))

    expect(await screen.findByText('A calculation is currently in progress for this batch - try again shortly.')).toBeInTheDocument()
  })
})
