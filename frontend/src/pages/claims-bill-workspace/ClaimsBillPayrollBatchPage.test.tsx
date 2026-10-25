import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { ClaimsBillPayrollBatchPage } from './ClaimsBillPayrollBatchPage'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ employeeId: 1 }) }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

beforeEach(() => { vi.clearAllMocks() })

describe('Claims & Bill Workspace payroll batch initiation', () => {
  it('prefills Cycle Year/Month from ?cycleYear=&cycleMonth= (preserving the cycle selected on the Payroll Readiness checklist)', async () => {
    mockApi({ 'GET /v1/payroll/batches': { content: [], totalElements: 0, totalPages: 0, number: 0, size: 24 } })

    renderWithProviders(<ClaimsBillPayrollBatchPage />, '/claims-bill-workspace/payroll-batches?cycleYear=2026&cycleMonth=8')

    const [yearInput, monthInput] = await screen.findAllByRole('spinbutton')
    expect(yearInput).toHaveValue(2026)
    expect(monthInput).toHaveValue(8)
  })

  it('recalculating an already-CALCULATED batch requires a mandatory reason before it can be confirmed', async () => {
    mockApi({
      'GET /v1/payroll/batches': {
        content: [{ id: 9, batchNo: 'B-9', salMonth: 9, salYear: 2026, financialYear: '2026-2027', status: 'CALCULATED', batchType: 'REGULAR', payDate: null, historicalImport: false, totalEmployees: 2, totalGross: 0, totalDeductions: 0, totalNet: 0 }],
        totalElements: 1, totalPages: 1, number: 0, size: 24,
      },
    })

    renderWithProviders(<ClaimsBillPayrollBatchPage />)
    await userEvent.click(await screen.findByText('B-9'))

    await userEvent.click(await screen.findByRole('button', { name: 'Recalculate' }))
    expect(screen.getByText(/starts a new run, invalidates any previously/)).toBeInTheDocument()

    const confirmButton = screen.getByRole('button', { name: 'Confirm Recalculation' })
    expect(confirmButton).toBeDisabled()

    await userEvent.type(screen.getByLabelText(/^Reason/i), 'Correction per revised projection')
    expect(confirmButton).toBeEnabled()
  })
})
