import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen } from '@testing-library/react'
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
})
