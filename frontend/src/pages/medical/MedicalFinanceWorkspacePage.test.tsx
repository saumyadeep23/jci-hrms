import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { MedicalFinanceWorkspacePage } from './MedicalFinanceWorkspacePage'
import type { MedicalClaimBillSectionWorkspaceItem, MedicalClaimFinanceDetailResponse } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

let permissions: string[] = []
vi.mock('../../auth/AuthContext', () => ({
  useAuth: () => ({ me: { employeeCode: 'FIN-1', permissions }, hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)) }),
}))

const EXAMINE_ONLY = ['MEDICAL_CLAIM_FINANCE_VIEW', 'MEDICAL_CLAIM_FINANCE_EXAMINE']
const DECIDE_ONLY = ['MEDICAL_CLAIM_FINANCE_VIEW', 'MEDICAL_CLAIM_FINANCE_DECIDE']

function item(over: Partial<MedicalClaimBillSectionWorkspaceItem> = {}): MedicalClaimBillSectionWorkspaceItem {
  return {
    id: 1, claimNumber: 'MED/2026/000001', employeeCode: 'EMP-1', employeeName: 'Asha Rao',
    totalClaimedAmount: 5000, status: 'VERIFIED_BY_HR', physicalBillStatus: 'RECEIVED',
    submissionDate: '2026-10-01', physicalBillCheckCompletedAt: '2026-10-02',
    ...over,
  }
}

function detail(over: Partial<MedicalClaimFinanceDetailResponse> = {}): MedicalClaimFinanceDetailResponse {
  return {
    id: 1, claimNumber: 'MED/2026/000001', employeeCode: 'EMP-1', employeeName: 'Asha Rao',
    totalClaimedAmount: 5000, totalAllowedAmount: 4500, status: 'VERIFIED_BY_HR', financeBillStatus: 'PENDING_EXAMINATION',
    financeExaminationNote: null, financeReturnReason: null, paymentReadyFromAuthorityGate: false,
    admissibilityLines: [], latestSanction: null,
    ...over,
  }
}

beforeEach(() => { vi.clearAllMocks(); permissions = [] })

describe('MED-6: Finance Examination, Sanction & TDS workspace', () => {
  it('a maker with only EXAMINE can start examination but cannot sanction', async () => {
    permissions = EXAMINE_ONLY
    mockApi({
      'GET /finance/claims/1': detail(),
      'GET /finance/claims': [item()],
    })
    const user = userEvent.setup()
    renderWithProviders(<MedicalFinanceWorkspacePage />)

    await user.click(await screen.findByText('MED/2026/000001'))
    expect(await screen.findByRole('button', { name: 'Start Examination' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Sanction This Claim' })).toBeNull()
  })

  it('shows the not-ready-for-payment banner until the authority gate has cleared', async () => {
    permissions = DECIDE_ONLY
    mockApi({
      'GET /finance/claims/1': detail({ paymentReadyFromAuthorityGate: false }),
      'GET /finance/claims': [item()],
    })
    const user = userEvent.setup()
    renderWithProviders(<MedicalFinanceWorkspacePage />)

    await user.click(await screen.findByText('MED/2026/000001'))
    expect(await screen.findByText(/Not yet ready for payment/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /pay/i })).toBeNull()
  })

  it('shows the ready-for-payment confirmation once both authority decisions are recorded', async () => {
    permissions = DECIDE_ONLY
    mockApi({
      'GET /finance/claims/1': detail({ paymentReadyFromAuthorityGate: true, latestSanction: {
        id: 1, claimId: 1, submissionVersion: 1, sanctionedByEmployeeCode: 'FIN-1', sanctionedAt: '2026-10-05T00:00:00Z',
        grossSanctionedAmount: 4500, tdsAmount: 100, advanceAdjustmentAmount: 0, netPayableAmount: 4400, remarks: null,
      } }),
      'GET /finance/claims': [item()],
    })
    const user = userEvent.setup()
    renderWithProviders(<MedicalFinanceWorkspacePage />)

    await user.click(await screen.findByText('MED/2026/000001'))
    expect(await screen.findByText(/ready for payment handoff/)).toBeInTheDocument()
    expect(screen.getByText('₹4400.00')).toBeInTheDocument()
  })

  it('computes a live net-payable preview and submits the sanction with gross/TDS/advance', async () => {
    permissions = DECIDE_ONLY
    mockApi({
      'GET /finance/claims/1': detail(),
      'GET /finance/claims': [item()],
      'POST /sanction': detail({ financeBillStatus: 'SANCTIONED' }),
    })
    const user = userEvent.setup()
    renderWithProviders(<MedicalFinanceWorkspacePage />)

    await user.click(await screen.findByText('MED/2026/000001'))
    await user.click(await screen.findByRole('button', { name: 'Sanction This Claim' }))

    await user.type(screen.getByLabelText(/Gross Sanctioned Amount/), '4500')
    await user.type(screen.getByLabelText(/TDS Amount/), '100')
    await user.type(screen.getByLabelText(/Advance Adjustment/), '50')

    expect(screen.getByLabelText(/Net Payable \(preview/)).toHaveValue('₹4350.00')

    await user.click(screen.getByRole('button', { name: 'Confirm Sanction' }))

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(
      '/v1/medical-claims/finance/claims/1/sanction',
      { grossSanctionedAmount: 4500, tdsAmount: 100, advanceAdjustmentAmount: 50, remarks: null },
    ))
  })

  it('returning to Bill Section requires a reason', async () => {
    permissions = DECIDE_ONLY
    mockApi({
      'GET /finance/claims/1': detail(),
      'GET /finance/claims': [item()],
      'POST /return-to-bill-section': detail(),
    })
    const user = userEvent.setup()
    renderWithProviders(<MedicalFinanceWorkspacePage />)

    await user.click(await screen.findByText('MED/2026/000001'))
    await user.click(await screen.findByRole('button', { name: 'Return to Bill Section' }))
    const confirm = screen.getByRole('button', { name: 'Confirm Return' })
    expect(confirm).toBeDisabled()
    await user.type(screen.getByLabelText('Reason *'), 'Line 2 needs re-verification')
    expect(confirm).not.toBeDisabled()
  })

  it('a view-only Finance user sees neither examine nor decide actions', async () => {
    permissions = ['MEDICAL_CLAIM_FINANCE_VIEW']
    mockApi({
      'GET /finance/claims/1': detail(),
      'GET /finance/claims': [item()],
    })
    const user = userEvent.setup()
    renderWithProviders(<MedicalFinanceWorkspacePage />)

    await user.click(await screen.findByText('MED/2026/000001'))
    await screen.findByRole('heading', { name: 'MED/2026/000001' })
    expect(screen.queryByRole('button', { name: 'Start Examination' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Sanction This Claim' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Return to Bill Section' })).toBeNull()
  })
})
