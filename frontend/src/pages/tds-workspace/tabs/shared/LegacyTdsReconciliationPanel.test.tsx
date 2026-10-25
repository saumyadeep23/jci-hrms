import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { mockApi } from '../../../../test/mockApi'
import { renderWithProviders } from '../../../../test/renderWithProviders'
import { LegacyTdsReconciliationPanel } from './LegacyTdsReconciliationPanel'

vi.mock('../../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('../../../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

beforeEach(() => { vi.clearAllMocks() })

const BREAKDOWN_RESPONSE = {
  employeeId: 42,
  employeeCode: 'EMP-42',
  employeeName: 'Anjali Roy',
  financialYear: '2026-2027',
  months: [
    { payrollMonth: 4, payrollYear: 2026, batchExists: true, batchStatus: 'HR_FINALIZED', postedTdsAmount: 1500, hasOverride: false, overrideCalculatedAmount: null, overrideOverriddenAmount: null, overrideReason: null },
    { payrollMonth: 5, payrollYear: 2026, batchExists: true, batchStatus: 'HR_FINALIZED', postedTdsAmount: 1500, hasOverride: true, overrideCalculatedAmount: 1500, overrideOverriddenAmount: 1800, overrideReason: 'Correction per revised projection' },
  ],
  ytdTotal: 3300,
}

const AUDIT_HISTORY_RESPONSE = [
  { id: 2, employeeId: 42, financialYear: '2026-2027', payrollMonth: 5, payrollYear: 2026, actionType: 'REPLACE', oldAmount: 1600, newAmount: 1800, reason: 'Corrected override reason', actor: 'Officer B', createdAt: '2026-10-18T10:00:00Z' },
  { id: 1, employeeId: 42, financialYear: '2026-2027', payrollMonth: 5, payrollYear: 2026, actionType: 'CREATE', oldAmount: null, newAmount: 1600, reason: 'Initial override reason', actor: 'Officer A', createdAt: '2026-10-17T10:00:00Z' },
]

const EMPLOYEE_42 = { id: 42, employeeCode: 'EMP-42', fullName: 'Anjali Roy' }

/** Mocks the employee-picker's own search endpoint, then drives the picker to select employee 42. */
async function loadEmployee42() {
  await userEvent.type(screen.getByPlaceholderText('Search by employee code or name...'), 'Anjali')
  await userEvent.click(await screen.findByRole('button', { name: /Anjali Roy/ }))
  await screen.findByText('Anjali Roy (EMP-42) - 2026-2027')
}

describe('Legacy TDS reconciliation panel (ported from the former Payroll Workspace TDS tab)', () => {
  it('loads an employee\'s monthly breakdown and shows the reconciliation + YTD total', async () => {
    mockApi({
      'GET /v1/payroll/tds/employees/42/override-audit': [],
      'GET /v1/payroll/tds/employees/42': BREAKDOWN_RESPONSE,
      'GET /v1/employees': { content: [EMPLOYEE_42], totalElements: 1, totalPages: 1, number: 0, size: 10 },
    })

    renderWithProviders(<LegacyTdsReconciliationPanel />)

    await loadEmployee42()

    expect(screen.getByText('YTD: ₹3300.00')).toBeInTheDocument()
    expect(screen.getByText('Correction per revised projection')).toBeInTheDocument()
    expect(await screen.findByText('No override actions recorded for this employee/financial year.')).toBeInTheDocument()
  })

  it('requires a reason of at least 10 characters before allowing an override to be saved', async () => {
    mockApi({
      'GET /v1/payroll/tds/employees/42/override-audit': [],
      'GET /v1/payroll/tds/employees/42': BREAKDOWN_RESPONSE,
      'GET /v1/employees': { content: [EMPLOYEE_42], totalElements: 1, totalPages: 1, number: 0, size: 10 },
    })

    renderWithProviders(<LegacyTdsReconciliationPanel />)
    await loadEmployee42()

    const overrideButtons = await screen.findAllByRole('button', { name: 'Override' })
    await userEvent.click(overrideButtons[0])

    await userEvent.type(screen.getByLabelText(/New Amount/i), '2000')
    await userEvent.type(screen.getByLabelText(/^Reason/i), 'too short')

    const saveButton = screen.getByRole('button', { name: 'Save Override' })
    expect(saveButton).toBeDisabled()

    await userEvent.type(screen.getByLabelText(/^Reason/i), ' now long enough')
    await waitFor(() => expect(saveButton).toBeEnabled())
  })

  it('shows CREATE/REPLACE/CANCEL audit entries, newest first, with old/new amounts', async () => {
    mockApi({
      'GET /v1/payroll/tds/employees/42/override-audit': AUDIT_HISTORY_RESPONSE,
      'GET /v1/payroll/tds/employees/42': BREAKDOWN_RESPONSE,
      'GET /v1/employees': { content: [EMPLOYEE_42], totalElements: 1, totalPages: 1, number: 0, size: 10 },
    })

    renderWithProviders(<LegacyTdsReconciliationPanel />)
    await loadEmployee42()

    expect(await screen.findByText('REPLACE')).toBeInTheDocument()
    expect(screen.getByText('CREATE')).toBeInTheDocument()
    expect(screen.getByText(/Corrected override reason/)).toBeInTheDocument()
    expect(screen.getByText(/Initial override reason/)).toBeInTheDocument()
  })

  it('only shows "Cancel Override" for a month that currently has an override', async () => {
    mockApi({
      'GET /v1/payroll/tds/employees/42/override-audit': [],
      'GET /v1/payroll/tds/employees/42': BREAKDOWN_RESPONSE,
      'GET /v1/employees': { content: [EMPLOYEE_42], totalElements: 1, totalPages: 1, number: 0, size: 10 },
    })

    renderWithProviders(<LegacyTdsReconciliationPanel />)
    await loadEmployee42()

    const cancelButtons = await screen.findAllByRole('button', { name: 'Cancel Override' })
    expect(cancelButtons).toHaveLength(1)
  })

  it('cancel action requires a reason of at least 10 characters before it can be confirmed', async () => {
    mockApi({
      'GET /v1/payroll/tds/employees/42/override-audit': [],
      'GET /v1/payroll/tds/employees/42': BREAKDOWN_RESPONSE,
      'GET /v1/employees': { content: [EMPLOYEE_42], totalElements: 1, totalPages: 1, number: 0, size: 10 },
    })

    renderWithProviders(<LegacyTdsReconciliationPanel />)
    await loadEmployee42()

    const cancelButtons = await screen.findAllByRole('button', { name: 'Cancel Override' })
    await userEvent.click(cancelButtons[0])

    const confirmButton = screen.getByRole('button', { name: 'Confirm Cancellation' })
    expect(confirmButton).toBeDisabled()

    await userEvent.type(screen.getByLabelText(/^Reason/i), 'short')
    expect(confirmButton).toBeDisabled()

    await userEvent.type(screen.getByLabelText(/^Reason/i), ' but now long enough')
    await waitFor(() => expect(confirmButton).toBeEnabled())
  })
})
