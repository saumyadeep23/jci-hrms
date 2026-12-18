import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import { mockApi } from '../../../../test/mockApi'
import { renderWithProviders } from '../../../../test/renderWithProviders'
import { SalaryRegisterTab } from './SalaryRegisterTab'
import { PayrollWorkspaceContext, type PayrollWorkspaceContextValue } from '../PayrollWorkspaceContext'
import type { Page, SalaryRegisterRowResponse } from '../../../../types/api'

vi.mock('../../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
beforeEach(() => vi.clearAllMocks())
const context: PayrollWorkspaceContextValue = { selection: { cycleYear: 2026, cycleMonth: 6, regionalOfficeId: null, batchId: null }, setSelection: vi.fn(), batches: [], batchesLoading: false, selectedBatch: null }
const page = (content: SalaryRegisterRowResponse[]): Page<SalaryRegisterRowResponse> => ({ content, totalElements: content.length, totalPages: 1, number: 0, size: 50 } as Page<SalaryRegisterRowResponse>)
const row = (): SalaryRegisterRowResponse => ({ tranId: 1, batchId: 10, employeeId: 77, batchNo: 'BATCH-1', empCode: 'EMP-001', employeeName: 'Ananya Roy', regionalOfficeName: 'Kolkata Regional Office', salMonth: 6, salYear: 2026, financialYear: '2026-2027', batchStatus: 'DISBURSED', grossAmount: 50000, totalDeductions: 5000, netAmount: 45000, selectedHeadAmount: null })
function renderTab() { return renderWithProviders(<PayrollWorkspaceContext.Provider value={context}><SalaryRegisterTab /></PayrollWorkspaceContext.Provider>) }
function routes(result: Page<SalaryRegisterRowResponse> = page([])) { return { 'GET /v1/offices': { content: [{ id: 1, code: 'RO-KOL-01', name: 'Head Office Kolkata' }] }, 'POST /v1/payroll/salary-register/query': result } }

describe('Salary Register tab', () => {
  it('renders the requested business filters and exports', () => {
    mockApi(routes()); renderTab()
    expect(screen.getByText('Financial Year')).toBeInTheDocument()
    expect(screen.getByText('From Month / Year')).toBeInTheDocument()
    expect(screen.getByText('To Month / Year')).toBeInTheDocument()
    expect(screen.getByText('Regional Office / Location')).toBeInTheDocument()
    expect(screen.getByText('Salary Head')).toBeInTheDocument()
    expect(screen.getByText('Export CSV')).toBeInTheDocument()
  })

  it('submits the documented filter payload', async () => {
    const query = vi.fn((_body: unknown) => page([]))
    mockApi({ ...routes(), 'POST /v1/payroll/salary-register/query': (_config: unknown, body: unknown) => { query(body); return page([]) } })
    renderTab()
    await waitFor(() => expect(query).toHaveBeenCalled())
    expect(query.mock.calls[0][0]).toMatchObject({ financial_year: expect.any(String), from_month_year: expect.any(String), to_month_year: expect.any(String), regional_office_ids: [], salary_head_components: ['ALL'], batch_status: 'DISBURSED', page: 1, limit: 50 })
  })

  it('renders result rows with a standard badge and PDF action', async () => {
    mockApi(routes(page([row()]))); renderTab()
    expect(await screen.findByText('EMP-001')).toBeInTheDocument()
    expect(screen.getAllByText('DISBURSED')).toHaveLength(1)
    expect(screen.getByRole('button', { name: /PDF/ })).toBeInTheDocument()
  })
})
