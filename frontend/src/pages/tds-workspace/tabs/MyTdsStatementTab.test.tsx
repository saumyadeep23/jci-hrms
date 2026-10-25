import { beforeEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { mockApi } from '../../../test/mockApi'
import { renderWithProviders } from '../../../test/renderWithProviders'
import { apiClient } from '../../../api/client'
import { MyTdsStatementTab } from './MyTdsStatementTab'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), put: vi.fn(), patch: vi.fn() } }))
vi.mock('../TdsWorkspaceContext', () => ({ currentFinancialYear: () => '2026-2027' }))
vi.mock('recharts', () => ({ ResponsiveContainer: ({ children }: { children: React.ReactNode }) => <div>{children}</div>, ComposedChart: () => <div>Trend chart</div>, Bar: () => null, Line: () => null, XAxis: () => null, YAxis: () => null, Tooltip: () => null, Legend: () => null, CartesianGrid: () => null }))
const pdfSave = vi.hoisted(() => vi.fn())
vi.mock('jspdf', () => ({ jsPDF: class { setFontSize() {} text() {} splitTextToSize() { return [] } save = pdfSave } }))

beforeEach(() => {
  vi.clearAllMocks()
  mockApi({
    'GET /self-service/tds-statement': { employeeId: 1, employeeName: 'Employee', employeeCode: 'EMP-1', financialYear: '2026-2027', ytdTotal: 11000, months: [{ payrollMonth: 4, payrollYear: 2026, batchExists: true, batchStatus: 'DISBURSED', postedTdsAmount: 11000 }] },
    'GET /ess/salary-slips/101': { employeeName: 'Employee', month: 4, year: 2026, grossAmount: 100000, totalDeductions: 11000, netAmount: 89000, headLines: [] },
    'GET /ess/salary-slips': [{ tranId: 101, month: 4, year: 2026, grossAmount: 100000 }],
  })
})

describe('My TDS Statement interactions', () => {
  it('renders twelve months and disables actions for missing payslips', async () => {
    renderWithProviders(<MyTdsStatementTab />)
    const table = await screen.findByRole('table')
    expect(within(table).getAllByRole('row')).toHaveLength(13)
    await waitFor(() => expect(screen.getByRole('button', { name: 'View payslip for Apr 2026' })).toBeEnabled())
    expect(screen.getByRole('button', { name: 'View payslip for May 2026' })).toBeDisabled()
  })
  it('updates hypothetical tax impact locally without saving to payroll', async () => {
    renderWithProviders(<MyTdsStatementTab />)
    await screen.findByRole('slider')
    fireEvent.change(screen.getByRole('slider'), { target: { value: '100000' } })
    expect(screen.getByText('+₹20,000')).toBeInTheDocument()
    expect(apiClient.post).not.toHaveBeenCalled()
  })
  it('requests a different financial year', async () => {
    renderWithProviders(<MyTdsStatementTab />)
    fireEvent.change(screen.getByRole('combobox', { name: 'Financial year' }), { target: { value: '2025-2026' } })
    await waitFor(() => expect(apiClient.get).toHaveBeenCalledWith('/v1/self-service/tds-statement', { params: { financialYear: '2025-2026' } }))
  })
  it('loads the selected employee-owned payslip', async () => {
    renderWithProviders(<MyTdsStatementTab />)
    const button = await screen.findByRole('button', { name: 'View payslip for Apr 2026' })
    await waitFor(() => expect(button).toBeEnabled())
    fireEvent.click(button)
    expect(await screen.findByRole('region', { name: 'Payslip details' })).toBeInTheDocument()
    await waitFor(() => expect(apiClient.get).toHaveBeenCalledWith('/v1/ess/salary-slips/101'))
  })
  it('exports a PDF with the selected financial year', async () => {
    renderWithProviders(<MyTdsStatementTab />)
    const button = screen.getByRole('button', { name: 'Download Statement' })
    await waitFor(() => expect(button).toBeEnabled())
    fireEvent.click(button)
    await waitFor(() => expect(pdfSave).toHaveBeenCalledWith('tds-statement-2026-2027.pdf'))
  })
  it('generates a real Excel workbook rather than a renamed CSV', async () => {
    const createUrl = vi.fn(() => 'blob:test')
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL: createUrl, revokeObjectURL: vi.fn() }))
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    try {
      renderWithProviders(<MyTdsStatementTab />)
      const button = screen.getByRole('button', { name: 'Download Statement' })
      await waitFor(() => expect(button).toBeEnabled())
      fireEvent.change(screen.getByRole('combobox', { name: 'Export format' }), { target: { value: 'xlsx' } })
      fireEvent.click(button)
      await waitFor(() => expect(createUrl).toHaveBeenCalled(), { timeout: 15000 })
      expect((createUrl.mock.calls[0] as unknown as [Blob])[0].type).toBe('application/vnd.openxmlformats-officedocument.spreadsheetml.sheet')
      expect((createUrl.mock.calls[0] as unknown as [Blob])[0].size).toBeGreaterThan(1000)
      expect(click).toHaveBeenCalled()
    } finally { click.mockRestore(); vi.unstubAllGlobals() }
  }, 20000)
})

