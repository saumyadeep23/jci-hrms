import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { LeaveFinancialProcessingPage, payrollPeriodLabel } from './LeaveFinancialProcessingPage'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

let roles: string[] = []
let permissions: string[] = []
vi.mock('../../auth/AuthContext', () => ({
  useAuth: () => ({ hasRole: (...r: string[]) => r.some((x) => roles.includes(x)), hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)) }),
}))

const rev = (over: Record<string, unknown>) => ({ id: 1, sourceType: 'IN_SERVICE_EL_ENCASHMENT', sourceId: 7, payeeEmployeeId: 1, arrearType: 'DA_REVISION', revisionRef: 'DA-1', originalEntitlement: 33000, priorArrears: 0,
  revisedCumulativeEntitlement: 33600, arrearAmount: 600, status: 'CALCULATED', financialEventId: null, payeeName: 'Asha Rao', payeeEmploymentStatus: 'ACTIVE', payeeDetailsVerified: false, ...over })
const supp = (over: Record<string, unknown>) => ({ id: 5, sourceType: 'TERMINAL_LEAVE_ARREAR', sourceId: 3, payeeEmployeeId: 2, employmentStatusSnapshot: 'RETIRED', amount: 600, status: 'PENDING_AUTHORIZATION', paymentReference: null,
  attempts: 0, sourceReference: 'TSE-4/DA-1', payeeVerified: true, makerEmployeeId: 9, authorizerEmployeeId: null, payeeName: 'Ravi Kumar', ...over })

beforeEach(() => { vi.clearAllMocks(); roles = []; permissions = [] })

describe('Leave Financial Processing - authorization', () => {
  it('SUPER_ADMIN has no implicit financial shortcut: no tab and no data call is offered', () => {
    roles = ['SUPER_ADMIN']
    mockApi({})
    renderWithProviders(<LeaveFinancialProcessingPage />)
    expect(screen.queryByRole('button', { name: 'Arrears' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Supplementary Disbursement' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Payroll Leave Payments' })).toBeNull()
    expect(apiClient.get).not.toHaveBeenCalled()
  })

  it('FINANCE_ADMIN sees Arrears and Payroll payments; Supplementary needs a disbursement permission', async () => {
    roles = ['FINANCE_ADMIN']
    mockApi({ 'GET /v1/admin/leave/financial-revisions': [] })
    renderWithProviders(<LeaveFinancialProcessingPage />)
    expect(await screen.findByRole('button', { name: 'Arrears' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Payroll Leave Payments' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Supplementary Disbursement' })).toBeNull()
  })
})

describe('Arrears: maker / verifier / approver and payment route', () => {
  it('walks CALCULATED -> Verify, and VERIFIED -> Approve; a separated payee needs payee-details verification first', async () => {
    const user = userEvent.setup()
    roles = ['FINANCE_ADMIN']
    mockApi({
      'GET /v1/admin/leave/financial-revisions': [rev({ id: 1, status: 'CALCULATED' }), rev({ id: 2, status: 'CALCULATED', payeeEmploymentStatus: 'RETIRED', payeeName: 'Retired Person' }), rev({ id: 3, status: 'VERIFIED' })],
      'PATCH /v1/admin/leave/financial-revisions/1/verify': {}, 'PATCH /v1/admin/leave/financial-revisions/3/approve': {},
    })
    renderWithProviders(<LeaveFinancialProcessingPage />)
    await screen.findAllByText(/Asha Rao/)
    const verifyButtons = screen.getAllByRole('button', { name: 'Verify' })
    expect(verifyButtons[1]).toBeDisabled()                                       // retired payee: details not yet ticked
    await user.click(screen.getByRole('checkbox', { name: /Payee details verified/ }))
    expect(verifyButtons[1]).toBeEnabled()
    await user.click(verifyButtons[0])
    await waitFor(() => expect(apiClient.patch).toHaveBeenCalledWith('/v1/admin/leave/financial-revisions/1/verify', { payeeDetailsVerified: false }))
    await user.click(screen.getByRole('button', { name: 'Approve' }))
    await waitFor(() => expect(apiClient.patch).toHaveBeenCalledWith('/v1/admin/leave/financial-revisions/3/approve', undefined))
  })

  it('states the payment route: Payroll for an active employee, Supplementary for a separated one - and that an arrear never debits leave', async () => {
    roles = ['FINANCE_ADMIN']
    mockApi({ 'GET /v1/admin/leave/financial-revisions': [rev({ id: 1, status: 'DISBURSEMENT_PENDING' }), rev({ id: 2, status: 'DISBURSEMENT_PENDING', payeeEmploymentStatus: 'RETIRED' })] })
    renderWithProviders(<LeaveFinancialProcessingPage />)
    expect(await screen.findByText(/Paid via Payroll \(active employee\)/)).toBeInTheDocument()
    expect(screen.getByText(/Paid via Supplementary Disbursement \(separated payee\)/)).toBeInTheDocument()
    expect(screen.getByText(/NEVER debits Earned\/Half-Pay Leave again/)).toBeInTheDocument()
  })
})

describe('Payroll Leave Payments tab', () => {
  it('shows the pay period exactly as the backend Payroll run reports it (26th to 25th), never a calendar month', async () => {
    const user = userEvent.setup()
    roles = ['FINANCE_ADMIN']
    mockApi({
      'GET /v1/admin/leave/financial-revisions': [rev({ id: 4, status: 'DISBURSED' }), rev({ id: 5, status: 'DISBURSED', payeeEmploymentStatus: 'RETIRED' })],
      'GET /v1/admin/leave/encashment': [{ id: 7, employeeCode: 'EMP-1', financeApprovalStatus: 'APPROVED', payrollEligible: true, elDaysClaimed: 15, grossAmount: 45000, payrollCycleYear: 2026, payrollCycleMonth: 9, payrollProcessed: false }],
      'GET /payroll/runs': { content: [{ id: 1, cycleYear: 2026, cycleMonth: 9, startDate: '2026-08-26', endDate: '2026-09-25', status: 'DRAFT' }] },
    })
    renderWithProviders(<LeaveFinancialProcessingPage />)
    await user.click(await screen.findByRole('button', { name: 'Payroll Leave Payments' }))
    expect(await screen.findByText(/26-08-2026 to 25-09-2026/)).toBeInTheDocument()
    expect(screen.queryByText(/01-09-2026/)).toBeNull()
    expect(screen.getByText('QUEUED IN PAYROLL')).toBeInTheDocument()
    expect(screen.getByText(/Arrear #4/)).toBeInTheDocument()
    expect(screen.queryByText(/Arrear #5/)).toBeNull()                            // the retired payee is a Supplementary matter, not a Payroll one
  })

  it('never invents a period: without a backend run only the cycle number is shown', () => {
    expect(payrollPeriodLabel(undefined, 2026, 9)).toBe('payroll cycle 09/2026')
    expect(payrollPeriodLabel({ startDate: '2026-08-26', endDate: '2026-09-25' }, 2026, 9)).toContain('26-08-2026 to 25-09-2026')
    expect(payrollPeriodLabel(undefined, null, null)).toMatch(/not yet queued/)
  })
})

describe('Supplementary Disbursement - permission-driven actions and status', () => {
  it('a preparer (DISBURSEMENT_PREPARE) can verify the payee but cannot authorize or pay', async () => {
    permissions = ['DISBURSEMENT_PREPARE']
    mockApi({ 'GET /v1/admin/supplementary-disbursements': [supp({ payeeVerified: false })] })
    renderWithProviders(<LeaveFinancialProcessingPage />)
    expect(await screen.findByText(/Ravi Kumar/)).toBeInTheDocument()
    expect(screen.getAllByText(/retired/).length).toBeGreaterThan(0)                        // employment status is always visible
    expect(screen.getByRole('button', { name: 'Verify payee' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Authorize' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Reverse' })).toBeNull()
  })

  it('an authorizer cannot authorize until the payee is verified, then can record payment; reversal needs the reverse permission', async () => {
    const user = userEvent.setup()
    permissions = ['DISBURSEMENT_AUTHORIZE']
    mockApi({
      'GET /v1/admin/supplementary-disbursements': [supp({ id: 5, payeeVerified: false }), supp({ id: 6, status: 'AUTHORIZED', payeeName: 'Paid Soon' })],
      'PATCH /v1/admin/supplementary-disbursements/6/pay': {},
    })
    renderWithProviders(<LeaveFinancialProcessingPage />)
    await screen.findByText(/Ravi Kumar/)
    expect(screen.getByRole('button', { name: 'Authorize' })).toBeDisabled()
    expect(screen.queryByRole('button', { name: 'Reverse' })).toBeNull()
    await user.click(screen.getByRole('button', { name: 'Record payment' }))
    await user.type(screen.getByLabelText('Payment reference'), 'UTR-9')
    await user.type(screen.getByLabelText('Payment date'), '2026-09-30')
    await user.click(screen.getAllByRole('button', { name: 'Record payment' }).at(-1)!)
    await waitFor(() => expect(apiClient.patch).toHaveBeenCalledWith('/v1/admin/supplementary-disbursements/6/pay', { paymentReference: 'UTR-9', paymentDate: '2026-09-30' }))
  })

  it('offers re-authorization after a failed payment and explains that separated payees are never reactivated or routed through salary payroll', async () => {
    permissions = ['DISBURSEMENT_AUTHORIZE', 'DISBURSEMENT_REVERSE']
    mockApi({ 'GET /v1/admin/supplementary-disbursements': [supp({ status: 'FAILED', attempts: 1 })] })
    renderWithProviders(<LeaveFinancialProcessingPage />)
    expect(await screen.findByRole('button', { name: 'Re-authorize' })).toBeEnabled()
    expect(screen.getByRole('button', { name: 'Reverse' })).toBeInTheDocument()
    expect(screen.getByText(/does not reactivate the employee/)).toBeInTheDocument()
    expect(screen.getByText(/1 attempt\(s\)/)).toBeInTheDocument()
  })
})
