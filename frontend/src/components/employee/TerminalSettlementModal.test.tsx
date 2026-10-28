import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { TerminalSettlementModal } from './TerminalSettlementModal'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))
let permissions: string[] = []
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)), hasRole: () => false }) }))

const settlement = (over: Record<string, unknown> = {}) => ({
  id: 4, employeeId: 1, separationType: 'SUPERANNUATION', separationDate: '2027-06-30', lastBasicPay: 60000, daRatePercentage: 10, daAmount: 6000, monthlyEmoluments: 66000,
  qualifyingServiceYears: 30, qualifyingServiceMonths: 0, roundedQualifyingYears: 30, elBalanceAtRetirement: 250, hplBalanceAtRetirement: 80, elDaysEncashed: 250, hplDaysEncashed: 50,
  leaveEncashmentElAmount: 550000, leaveEncashmentHplAmount: 55000, totalLeaveEncashment: 605000, gratuityAmount: 0, isDeathGratuity: false, cpfEmployeeBalance: 0, cpfEmployerBalance: 0,
  cpfVpfBalance: 0, cpfAccruedInterest: 0, totalCpfPayable: 0, grossTerminalDues: 605000, totalRecoveriesDeductions: 0, netTerminalPayable: 605000, status: 'DRAFT',
  beneficiaries: [{ id: 1, beneficiaryType: 'SELF', beneficiaryName: 'Self', relationship: 'SELF', sharePercentage: 100, allocatedAmount: 605000, bankAccountNo: '1', bankIfsc: 'X', bankName: 'B', panNumber: null }], ...over })
const cert = (status: string) => ({ id: 1, status, verifierEmployeeId: 3, verifierDesignation: 'Accounts Officer', competentVerifierRule: 'REQUIRES_BUSINESS_CONFIRMATION', boundaryLedgerEntryId: 42, verifiedElDays: 250, verifiedHplDays: 50 })

async function openSaved(user: ReturnType<typeof userEvent.setup>, savedStatus: string, certs: unknown[]) {
  mockApi({
    'GET /v1/settlements/preview/1': settlement({ id: null, status: null, beneficiaries: [] }),
    'POST /v1/settlements/generate/1': settlement({ status: 'DRAFT' }),
    'GET /v1/settlements/4/leave-verification': certs,
    'GET /v1/settlements/4': settlement({ status: savedStatus }),
    'POST /v1/settlements/4/leave-verification': {},
    'POST /v1/settlements/4/approve': {},
  })
  renderWithProviders(<TerminalSettlementModal employeeId={1} employeeName="Asha Rao" separationType="SUPERANNUATION" separationDate="2027-06-30" onClose={() => {}} />)
  await user.click(await screen.findByRole('button', { name: 'Generate Settlement' }))
  await screen.findByText(/Leave Account verification & payment/i)
}

beforeEach(() => { vi.clearAllMocks(); permissions = [] })

describe('Terminal settlement modal - Leave Account verification gate', () => {
  it('shows the frozen EL-first / HPL-shortfall days within the 300-day aggregate before it is saved', async () => {
    mockApi({ 'GET /v1/settlements/preview/1': settlement({ id: null, status: null, beneficiaries: [] }) })
    renderWithProviders(<TerminalSettlementModal employeeId={1} employeeName="Asha Rao" separationType="SUPERANNUATION" separationDate="2027-06-30" onClose={() => {}} />)
    expect(await screen.findByRole('button', { name: 'Generate Settlement' })).toBeInTheDocument()
    expect(screen.getAllByText(/250/).length).toBeGreaterThan(0)
  })

  it('keeps Approve disabled until a Leave Account verification certificate exists, and offers Verify', async () => {
    const user = userEvent.setup()
    await openSaved(user, 'DRAFT', [])
    expect(screen.getByRole('button', { name: 'Approve Settlement' })).toBeDisabled()
    expect(screen.getByText('No certificate yet.')).toBeInTheDocument()
    expect(screen.getByText(/at most 300 days/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Verify Leave Account' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/settlements/4/leave-verification', {}))
  })

  it('enables Approve once a live VERIFIED certificate is present and shows its verifier and boundary', async () => {
    const user = userEvent.setup()
    await openSaved(user, 'DRAFT', [cert('VERIFIED')])
    expect(await screen.findByText(/Verified by employee 3 \(Accounts Officer\)/)).toBeInTheDocument()
    expect(screen.getByText(/competent-verifier rule not yet configured/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Approve Settlement' })).toBeEnabled()
    expect(screen.queryByRole('button', { name: 'Verify Leave Account' })).toBeNull()
  })

  it('a REVOKED (stale) certificate does not unlock approval and Verify is offered again', async () => {
    const user = userEvent.setup()
    await openSaved(user, 'DRAFT', [cert('REVOKED')])
    expect(await screen.findByText('REVOKED')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Approve Settlement' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Verify Leave Account' })).toBeInTheDocument()
  })

  it('after approval the leave amount is shown as a Supplementary Disbursement matter, and links to the Payments & Remittance Workspace for a user who may view it', async () => {
    const user = userEvent.setup()
    permissions = ['REMITTANCE_VIEW']
    await openSaved(user, 'APPROVED', [cert('CONSUMED')])
    expect(await screen.findByText(/paid through/)).toHaveTextContent(/Supplementary Disbursement/)
    expect(screen.getByRole('link', { name: /Payments & Remittance Workspace/ })).toHaveAttribute('href', '/remittance-workspace?tab=ready')
    // Disburse/Reverse are retired from this modal - payment now happens per-beneficiary in Remittance.
    expect(screen.queryByRole('button', { name: 'Disburse' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Reverse' })).toBeNull()
  })

  it('hides the Payments & Remittance Workspace link from a user without REMITTANCE_VIEW', async () => {
    const user = userEvent.setup()
    await openSaved(user, 'APPROVED', [cert('CONSUMED')])
    await screen.findByText(/paid through/)
    expect(screen.queryByRole('link', { name: /Payments & Remittance Workspace/ })).toBeNull()
  })
})
