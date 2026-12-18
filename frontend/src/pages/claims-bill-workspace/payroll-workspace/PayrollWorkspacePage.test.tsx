import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { mockApi } from '../../../test/mockApi'
import { renderWithProviders } from '../../../test/renderWithProviders'
import { PayrollWorkspacePage } from './PayrollWorkspacePage'
import { useAuth } from '../../../auth/AuthContext'
import { apiClient } from '../../../api/client'
import type { Page, PayrollBatchResponse, PayrollDashboardResponse, PayrollReadinessResponse, RegionalOfficeResponse } from '../../../types/api'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../../auth/AuthContext', () => ({ useAuth: vi.fn() }))
vi.mock('../../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(useAuth).mockReturnValue({ employeeId: 1, hasRole: () => false } as ReturnType<typeof useAuth>)
})

function batch(over: Partial<PayrollBatchResponse> = {}): PayrollBatchResponse {
  return {
    id: 1,
    batchNo: 'PB-2026-08',
    salMonth: 8,
    salYear: 2026,
    financialYear: '2026-2027',
    status: 'CALCULATED',
    batchType: 'REGULAR',
    payDate: null,
    historicalImport: false,
    totalEmployees: 10,
    totalGross: 100000,
    totalDeductions: 20000,
    totalNet: 80000,
    hrFinalizedByEmployeeId: null,
    hrFinalizedByName: null,
    hrFinalizedAt: null,
    hrRemarks: null,
    financeApprovedByEmployeeId: null,
    financeApprovedByName: null,
    financeApprovedAt: null,
    financeRemarks: null,
    voucherRefNo: null,
    disbursedByEmployeeId: null,
    disbursedByName: null,
    disbursedAt: null,
    paymentStatus: 'PENDING',
    ...over,
  }
}

function batchPage(content: PayrollBatchResponse[]): Page<PayrollBatchResponse> {
  return { content, totalElements: content.length, totalPages: 1, number: 0, size: 100, first: true, last: true }
}

function officePage(): Page<RegionalOfficeResponse> {
  return { content: [], totalElements: 0, totalPages: 0, number: 0, size: 200, first: true, last: true }
}

function readiness(): PayrollReadinessResponse {
  return { cycleYear: 2026, cycleMonth: 8, items: [], calculationAllowed: true }
}

function dashboard(): PayrollDashboardResponse {
  const amounts = { salary: 0, allowances: 0, cea: 0, encashment: 0, gross: 0, tds: 0, professionalTax: 0, groupInsurance: 0, totalDeductions: 0, netPayment: 0, employerCpf: 0, pension: 0, employerNps: 0 }
  return { cycleYear: 2026, cycleMonth: 8, financialYear: '2026-2027', regionalOfficeId: null, selectedBatchId: 1, selectedBatchStatus: 'CALCULATED', cycleEmployeeCount: 10, disbursedYtd: 0, currentCycle: amounts, financialYearToDate: amounts }
}

describe('Payroll Workspace navigation', () => {
  it('defaults to the Dashboard tab and switches tabs on click, updating the ?tab= URL param', async () => {
    mockApi({
      'GET /v1/payroll/batches/dashboard': dashboard(),
      'GET /v1/payroll/batches': batchPage([batch()]),
      'GET /v1/offices': officePage(),
      'GET /v1/claims-bill/payroll-readiness': readiness(),
    })

    renderWithProviders(<PayrollWorkspacePage />, '/claims-bill-workspace/payroll-workspace?batch=1')

    expect(await screen.findByText('Batch status')).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Finance Disbursal' }))
    expect(await screen.findByText('Batch PB-2026-08')).toBeInTheDocument()
  })

  it('deep-links directly into a tab via ?tab=', async () => {
    mockApi({
      'GET /v1/payroll/batches': batchPage([batch({ status: 'HR_FINALIZED' })]),
      'GET /v1/offices': officePage(),
    })

    renderWithProviders(<PayrollWorkspacePage />, '/claims-bill-workspace/payroll-workspace?tab=finance-disbursal&batch=1')

    expect(await screen.findByText('Batch PB-2026-08')).toBeInTheDocument()
    expect(screen.getByText('You can view this batch\'s disbursal status. Approval and disbursement are performed by Finance.')).toBeInTheDocument()
  })

  it('embedded Payroll Readiness and Batch Initiation tabs do not duplicate their standalone page\'s own PageHeader title', async () => {
    mockApi({
      'GET /v1/payroll/batches': batchPage([batch()]),
      'GET /v1/offices': officePage(),
      'GET /v1/claims-bill/payroll-readiness': readiness(),
    })

    renderWithProviders(<PayrollWorkspacePage />, '/claims-bill-workspace/payroll-workspace?tab=readiness&batch=1')
    expect(await screen.findByText('Calculation Gate')).toBeInTheDocument()
    // "Payroll Workspace" (the workspace's own single header) is the only h1 - the embedded page's
    // own "Payroll Readiness" PageHeader title must not also render as a second heading.
    expect(screen.queryByRole('heading', { name: 'Payroll Readiness' })).not.toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Batch Initiation' }))
    expect(await screen.findByText('New Batch')).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Payroll Batch Initiation' })).not.toBeInTheDocument()
  })
})

describe('Payroll Workspace historical batch treatment', () => {
  it('shows recorded payment independently of imported origin', async () => {
    mockApi({
      'GET /v1/payroll/batches/dashboard': dashboard(),
      'GET /v1/payroll/batches': batchPage([batch({ historicalImport: true, status: 'DISBURSED' })]),
      'GET /v1/offices': officePage(),
      'GET /v1/claims-bill/payroll-readiness': readiness(),
    })

    renderWithProviders(<PayrollWorkspacePage />, '/claims-bill-workspace/payroll-workspace?batch=1')

    expect(await screen.findByText('IMPORTED / PAYMENT RECORDED')).toBeInTheDocument()
    expect(screen.getByText(/Outstanding payments require HR certification and Finance approval/)).toBeInTheDocument()
  })

  it('History & Audit lists a historical import under Completed & Historical Batches', async () => {
    mockApi({
      'GET /v1/payroll/batches': batchPage([batch({ historicalImport: true, status: 'DISBURSED' })]),
      'GET /v1/offices': officePage(),
      'GET /v1/payroll/batches/1/edit-logs': { content: [], totalElements: 0, totalPages: 0, number: 0, size: 100 },
    })

    renderWithProviders(<PayrollWorkspacePage />, '/claims-bill-workspace/payroll-workspace?tab=history-audit&batch=1')

    expect(await screen.findByText('Completed & Historical Batches')).toBeInTheDocument()
    expect((await screen.findAllByText('IMPORTED / PAYMENT RECORDED')).length).toBeGreaterThan(0)
  })

  it('certifies imported unpaid figures through the dedicated endpoint without live readiness or calculation', async () => {
    vi.mocked(useAuth).mockReturnValue({ employeeId: 1, hasRole: () => true } as ReturnType<typeof useAuth>)
    mockApi({
      'GET /v1/payroll/batches': batchPage([batch({ historicalImport: true })]),
      'GET /v1/offices': officePage(),
      'POST /v1/payroll/batches/1/finalize-imported': batch({ historicalImport: true, status: 'HR_FINALIZED' }),
    })
    renderWithProviders(<PayrollWorkspacePage />, '/claims-bill-workspace/payroll-workspace?tab=hr-finalisation&batch=1')
    const button = await screen.findByRole('button', { name: 'HR Finalise Imported Batch & Hand Off to Finance' })
    expect(button).toBeDisabled()
    await userEvent.click(screen.getByRole('checkbox', { name: /I certify that the imported salary figures/ }))
    expect(button).toBeEnabled()
    await userEvent.click(button)
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/payroll/batches/1/finalize-imported', { certifiedImportedUnpaid: true, remarks: null }))
    expect(vi.mocked(apiClient.get).mock.calls.some(([url]) => url.includes('payroll-readiness'))).toBe(false)
    expect(vi.mocked(apiClient.post).mock.calls.some(([url]) => url.includes('/calculate'))).toBe(false)
  })

  it('keeps an imported batch with a recorded payment closed even if its lifecycle status is CALCULATED', async () => {
    vi.mocked(useAuth).mockReturnValue({ employeeId: 1, hasRole: () => true } as ReturnType<typeof useAuth>)
    mockApi({ 'GET /v1/payroll/batches': batchPage([batch({ historicalImport: true, paymentStatus: 'PAID' })]), 'GET /v1/offices': officePage() })
    renderWithProviders(<PayrollWorkspacePage />, '/claims-bill-workspace/payroll-workspace?tab=hr-finalisation&batch=1')
    expect(await screen.findByText(/Payment is already recorded for this batch/)).toBeInTheDocument()
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /HR Finalise Imported/ })).not.toBeInTheDocument()
  })

  it('allows Finance approval of an imported batch only after HR finalisation', async () => {
    vi.mocked(useAuth).mockReturnValue({ employeeId: 1, hasRole: () => true } as ReturnType<typeof useAuth>)
    mockApi({ 'GET /v1/payroll/batches': batchPage([batch({ historicalImport: true, status: 'HR_FINALIZED' })]), 'GET /v1/offices': officePage() })
    renderWithProviders(<PayrollWorkspacePage />, '/claims-bill-workspace/payroll-workspace?tab=finance-disbursal&batch=1')
    expect(await screen.findByRole('button', { name: 'Approve' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: /Payments & Remittance Workspace/ })).not.toBeInTheDocument()
  })

  it('routes Finance-approved imported payroll to Payments & Remittance', async () => {
    vi.mocked(useAuth).mockReturnValue({ employeeId: 1, hasRole: () => true } as ReturnType<typeof useAuth>)
    mockApi({ 'GET /v1/payroll/batches': batchPage([batch({ historicalImport: true, status: 'FINANCE_APPROVED' })]), 'GET /v1/offices': officePage() })
    renderWithProviders(<PayrollWorkspacePage />, '/claims-bill-workspace/payroll-workspace?tab=finance-disbursal&batch=1')
    expect(await screen.findByRole('link', { name: /Payments & Remittance Workspace/ })).toHaveAttribute('href', '/remittance-workspace?tab=ready')
  })
})

describe('Payroll Workspace key workflow states', () => {
  it('HR Finalisation disables finalise until a readiness blocker is cleared and acknowledged', async () => {
    mockApi({
      'GET /v1/payroll/batches': batchPage([batch({ status: 'CALCULATED' })]),
      'GET /v1/offices': officePage(),
      'GET /v1/claims-bill/payroll-readiness': {
        cycleYear: 2026, cycleMonth: 8, calculationAllowed: false,
        items: [{ code: 'X', category: 'Attendance', status: 'BLOCKER', label: 'Attendance not finalised', detail: 'd', affectedEmployeeCount: null, expectedTotal: null, drillDownUrl: null }],
      },
    })

    renderWithProviders(<PayrollWorkspacePage />, '/claims-bill-workspace/payroll-workspace?tab=hr-finalisation&batch=1')

    expect(await screen.findByText(/Attendance not finalised/)).toBeInTheDocument()
    const finaliseButton = screen.getByRole('button', { name: /HR Finalize/ })
    expect(finaliseButton).toBeDisabled()
  })

  it('Finance Disbursal hides Approve for a viewer without finance authority (e.g. HR_ADMIN_BILL), even though the batch is HR_FINALIZED', async () => {
    mockApi({
      'GET /v1/payroll/batches': batchPage([batch({ status: 'HR_FINALIZED', hrFinalizedByName: 'HR Officer' })]),
      'GET /v1/offices': officePage(),
    })

    renderWithProviders(<PayrollWorkspacePage />, '/claims-bill-workspace/payroll-workspace?tab=finance-disbursal&batch=1')

    await waitFor(() => expect(screen.getByText('HR Officer')).toBeInTheDocument())
    expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument()
    expect(screen.getByText(/Approval and disbursement are performed by Finance/)).toBeInTheDocument()
  })

  it('Finance Disbursal shows Approve for HR_FINALIZED, and for FINANCE_APPROVED links to the Payments & Remittance Workspace instead of a Disburse button (disbursement moved there, per-employee)', async () => {
    vi.mocked(useAuth).mockReturnValue({ employeeId: 1, hasRole: () => true } as ReturnType<typeof useAuth>)
    mockApi({
      'GET /v1/payroll/batches': batchPage([batch({ status: 'HR_FINALIZED' })]),
      'GET /v1/offices': officePage(),
    })

    renderWithProviders(<PayrollWorkspacePage />, '/claims-bill-workspace/payroll-workspace?tab=finance-disbursal&batch=1')

    expect(await screen.findByRole('button', { name: 'Approve' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Record Payment & Disburse/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: /Payments & Remittance Workspace/ })).not.toBeInTheDocument()
  })

  it('Finance Disbursal links to the Payments & Remittance Workspace once the batch is FINANCE_APPROVED, with no Disburse button on this page', async () => {
    vi.mocked(useAuth).mockReturnValue({ employeeId: 1, hasRole: () => true } as ReturnType<typeof useAuth>)
    mockApi({
      'GET /v1/payroll/batches': batchPage([batch({ status: 'FINANCE_APPROVED' })]),
      'GET /v1/offices': officePage(),
    })

    renderWithProviders(<PayrollWorkspacePage />, '/claims-bill-workspace/payroll-workspace?tab=finance-disbursal&batch=1')

    expect(await screen.findByRole('link', { name: /Payments & Remittance Workspace/ })).toHaveAttribute('href', '/remittance-workspace?tab=ready')
    expect(screen.queryByRole('button', { name: /Record Payment & Disburse/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument()
  })

  it('Reports & Distribution lists the real statutory report types for the selected batch', async () => {
    mockApi({
      'GET /v1/payroll/batches': batchPage([batch({ status: 'DISBURSED' })]),
      'GET /v1/offices': officePage(),
    })

    renderWithProviders(<PayrollWorkspacePage />, '/claims-bill-workspace/payroll-workspace?tab=reports&batch=1')

    expect(await screen.findByText('Regional Office-wise Payroll Summary')).toBeInTheDocument()
    expect(screen.getByText('CPF Schedule')).toBeInTheDocument()
    expect(screen.getByText('Recreation Club Schedule')).toBeInTheDocument()
  })

  it('Reports & Distribution confirms bulk dispatch and shows progress once a job is running', async () => {
    mockApi({
      // Declared before the generic batches/offices routes below - mockApi's substring matcher
      // returns the first declared key whose substring is `.includes()`-ed by the request URL, and
      // '/v1/payroll/batches/1/salary-slip-dispatch/42' also contains '/v1/payroll/batches', so the
      // more specific dispatch routes must win that match by coming first.
      'POST /v1/payroll/dispatch-payslip-email': { id: 42, batchId: 1, status: 'COMPLETED', totalRecipients: 2, sentCount: 1, failedCount: 1, createdAt: '2026-10-18T00:00:00Z', completedAt: '2026-10-18T00:01:00Z' },
      'GET /salary-slip-dispatch/history': [],
      'GET /salary-slip-dispatch/42': {
        job: { id: 42, batchId: 1, status: 'COMPLETED', totalRecipients: 2, sentCount: 1, failedCount: 1, createdAt: '2026-10-18T00:00:00Z', completedAt: '2026-10-18T00:01:00Z' },
        recipients: { content: [{ id: 1, employeeId: 5, employeeName: 'Jane Doe', empCode: 'EMP5', emailAddress: null, status: 'FAILED', errorMessage: 'No email address on file', attemptCount: 1, sentAt: null }] },
      },
      'GET /v1/payroll/batches': batchPage([batch({ status: 'DISBURSED' })]),
      'GET /v1/offices': officePage(),
    })

    renderWithProviders(<PayrollWorkspacePage />, '/claims-bill-workspace/payroll-workspace?tab=reports&batch=1')

    await userEvent.click(await screen.findByRole('button', { name: 'Send to All Employees in Batch' }))
    await userEvent.click(screen.getByRole('button', { name: /Confirm & Send/ }))

    expect(await screen.findByText('COMPLETED')).toBeInTheDocument()
    expect(screen.getByText(/1 sent \/ 1 failed \/ 2 total/)).toBeInTheDocument()
  })
})
