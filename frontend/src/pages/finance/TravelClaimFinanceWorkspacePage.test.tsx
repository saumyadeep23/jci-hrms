import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { mockApi as configureMockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { TravelClaimFinanceWorkspacePage } from './TravelClaimFinanceWorkspacePage'
import type { TravelClaimFinanceDetailResponse, TravelClaimFinanceWorkspaceItem } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../auth/AuthContext', () => ({ useAuth: vi.fn() }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

function mockApi(routes: Parameters<typeof configureMockApi>[0]) {
  configureMockApi({ 'GET /v1/travel-claims/finance/10/documents': [], 'GET /v1/travel-claims/finance/10/actual-road-options': [], ...routes })
}

const MAKER_PERMISSIONS = ['TRAVEL_CLAIM_FINANCE_VIEW', 'TRAVEL_CLAIM_FINANCE_EXAMINE']
const ADMIN_PERMISSIONS = [
  'TRAVEL_CLAIM_FINANCE_VIEW', 'TRAVEL_CLAIM_FINANCE_EXAMINE',
  'TRAVEL_CLAIM_FINANCE_RETURN_TO_HR', 'TRAVEL_CLAIM_FINANCE_APPROVE',
]
const HR_ADMIN_BILL_PERMISSIONS = ['TRAVEL_CLAIM_FINANCE_VIEW', 'TRAVEL_CLAIM_FORWARD_TO_FINANCE']

function setPermissions(permissions: string[]) {
  vi.mocked(useAuth).mockReturnValue({ me: { permissions } } as unknown as ReturnType<typeof useAuth>)
}

function item(over: Partial<TravelClaimFinanceWorkspaceItem> = {}): TravelClaimFinanceWorkspaceItem {
  return {
    claimId: 10, claimRef: 'TADA-CLAIM/2026/03/000001', employeeCode: 'EMP-1', employeeName: 'Asha Rao',
    designation: 'Manager', officeName: 'Head Office', status: 'HR_APPROVED', financeBillStatus: 'PENDING_EXAMINATION',
    grandTotal: 5000, advanceReceived: 500, suggestedNetClaim: 4500,
    financeApprovedNetClaim: null, financeNetPayableAmount: null,
    submittedAt: '2026-03-02T00:00:00Z', hrForwardedAt: '2026-03-05T00:00:00Z', financeBillStatusAt: null,
    ...over,
  }
}

function detail(over: Partial<TravelClaimFinanceDetailResponse> = {}): TravelClaimFinanceDetailResponse {
  return {
    claimId: 10, claimRef: 'TADA-CLAIM/2026/03/000001', employeeCode: 'EMP-1', employeeName: 'Asha Rao',
    designation: 'Manager', officeName: 'Head Office', status: 'HR_APPROVED',
    tourStartDate: '2026-03-01', tourEndDate: '2026-03-05', tourNature: 'OUTSTATION',
    fromStation: 'Kolkata', toStation: 'Delhi', advanceReceived: 500,
    calculationSnapshotId: 1, calculationSnapshotVersion: 1,
    journeyComponentTotal: 5000, roadComponentTotal: null, localTourComponentTotal: null,
    accommodationComponentTotal: null, daComponentTotal: null, grandTotal: 5000, suggestedNetClaim: 4500,
    physicalBillStatus: 'RECEIVED', physicalBillStatusAt: '2026-03-03T00:00:00Z', physicalBillStatusByEmployeeCode: 'HR-1',
    physicalBillCheckCompletedAt: '2026-03-04T00:00:00Z',
    financeBillStatus: 'PENDING_EXAMINATION', financeBillStatusAt: null, financeBillStatusByEmployeeCode: null,
    financeExaminationNote: null, financeReturnReason: null,
    financeApprovedNetClaim: null, financeDeductionAmount: null, financeDeductionReason: null, financeNetPayableAmount: null,
    payment: null,
    submittedAt: '2026-03-02T00:00:00Z', version: 0,
    ...over,
  }
}

beforeEach(() => vi.clearAllMocks())

describe('TA5 Finance Bill Examination, Approval, and Payment Recording workspace', () => {
  it('lists HR-forwarded claims with claim bill number, employee, office, amount and Finance status', async () => {
    setPermissions(MAKER_PERMISSIONS)
    mockApi({ 'GET /v1/travel-claims/finance': [item()] })
    renderWithProviders(<TravelClaimFinanceWorkspacePage />)

    expect(await screen.findByText(/TADA-CLAIM\/2026\/03\/000001/)).toBeInTheDocument()
    expect(screen.getByText(/Asha Rao \(EMP-1\)/)).toBeInTheDocument()
    expect(screen.getByText(/Head Office/)).toBeInTheDocument()
    expect(screen.getByText(/₹5000\.00/)).toBeInTheDocument()
    expect(screen.getByText('Pending examination', { selector: 'span' })).toBeInTheDocument()
  })

  it('FIN_MAKER_DISB can examine but never return to HR or approve', async () => {
    setPermissions(MAKER_PERMISSIONS)
    mockApi({ 'GET /v1/travel-claims/finance': [item()] })
    renderWithProviders(<TravelClaimFinanceWorkspacePage />)

    await screen.findByText(/TADA-CLAIM/)
    expect(screen.getByRole('button', { name: 'Add examination note' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Return to HR' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Sanction' })).toBeNull()
  })

  it('FIN_ADMIN_DISB sees Return to HR and Approve; return requires a mandatory reason', async () => {
    const user = userEvent.setup()
    setPermissions(ADMIN_PERMISSIONS)
    mockApi({ 'GET /v1/travel-claims/finance': [item()], 'POST /return-to-hr': {} })
    renderWithProviders(<TravelClaimFinanceWorkspacePage />)

    await user.click(await screen.findByRole('button', { name: 'Return to HR' }))
    // The modal's own submit button also reads "Return to HR" - it is the one added by opening the dialog
    const submitButton = screen.getAllByRole('button', { name: 'Return to HR' }).at(-1)!
    expect(submitButton).toBeDisabled()

    await user.type(screen.getByLabelText(/Reason/), 'Total does not reconcile with the snapshot')
    expect(submitButton).not.toBeDisabled()
    await user.click(submitButton)

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(
      '/v1/travel-claims/finance/10/return-to-hr',
      { reason: 'Total does not reconcile with the snapshot' },
    ))
  })

  it('opens the line-wise Finance sanction panel instead of an editable aggregate amount', async () => {
    const user = userEvent.setup()
    setPermissions(ADMIN_PERMISSIONS)
    mockApi({ 'GET /v1/travel-claims/finance': [item()] })
    renderWithProviders(<TravelClaimFinanceWorkspacePage />)
    await user.click(await screen.findByRole('button', { name: 'Sanction' }))
    expect(await screen.findByText(/Finance Sanction -/)).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Supporting documents' })).toBeInTheDocument()
    expect(screen.queryByLabelText(/Approved net claim/)).toBeNull()
    expect(apiClient.post).not.toHaveBeenCalled()
  })

  it('HR_ADMIN_BILL only sees the re-forward action, and only once Finance has returned the claim', async () => {
    const user = userEvent.setup()
    setPermissions(HR_ADMIN_BILL_PERMISSIONS)
    mockApi({
      'GET /v1/travel-claims/finance': [item({ financeBillStatus: 'RETURNED_TO_HR' })],
      'GET /v1/travel-claims/hr/claims/10/hr-assessment': { snapshotVersion: 7, lines: [], assessedAt: null, remarks: null, totals: { claimedTotal: 0, recommendedTotal: 0, advance: 0, netRecommended: 0 } },
      'POST /hr-reforward': {},
    })
    renderWithProviders(<TravelClaimFinanceWorkspacePage />)

    await screen.findByText(/TADA-CLAIM/)
    expect(screen.queryByRole('button', { name: 'Add examination note' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Return to HR' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Sanction' })).toBeNull()

    const reforwardButton = screen.getByRole('button', { name: /HR: Resolve & re-forward/ })
    await user.click(reforwardButton)
    expect(await screen.findByRole('button', { name: 'Submit and forward to Finance' })).toBeDisabled()
    expect(apiClient.post).not.toHaveBeenCalled()
  })

  it('HR_ADMIN_BILL sees no re-forward action while the claim is still pending examination', async () => {
    setPermissions(HR_ADMIN_BILL_PERMISSIONS)
    mockApi({ 'GET /v1/travel-claims/finance': [item({ financeBillStatus: 'PENDING_EXAMINATION' })] })
    renderWithProviders(<TravelClaimFinanceWorkspacePage />)

    await screen.findByText(/TADA-CLAIM/)
    expect(screen.queryByRole('button', { name: /HR: Resolve & re-forward/ })).toBeNull()
  })

  it('detail drawer shows the linked payment record, and links to the Payments & Remittance Workspace for the actual authorize/pay/correct actions (retired from this page)', async () => {
    const user = userEvent.setup()
    setPermissions([...ADMIN_PERMISSIONS, 'DISBURSEMENT_AUTHORIZE'])
    mockApi({
      'GET /v1/travel-claims/finance/10': detail({
        financeBillStatus: 'APPROVED',
        financeApprovedNetClaim: 4500, financeDeductionAmount: 500, financeDeductionReason: 'TA advance recovery',
        financeNetPayableAmount: 4000,
        payment: {
          supplementaryBillId: 55, status: 'PENDING_AUTHORIZATION', payeeVerified: true,
          makerEmployeeCode: 'FIN-1', authorizerEmployeeCode: null,
          paymentReference: null, paymentDate: null, failureReason: null, correctionReference: null, updatedAt: null,
        },
      }),
      'GET /v1/travel-claims/finance': [item({ financeBillStatus: 'APPROVED' })],
    })
    renderWithProviders(<TravelClaimFinanceWorkspacePage />)

    await user.click(await screen.findByRole('button', { name: 'View detail' }))
    expect(await screen.findByText('PENDING AUTHORIZATION', { selector: 'span' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Authorize \/ pay \/ correct in Payments & Remittance Workspace/ })).toHaveAttribute('href', '/remittance-workspace?tab=ready')
  })
  it('preserves examination and return actions separately from Finance sanction', async () => {
    setPermissions(ADMIN_PERMISSIONS)
    mockApi({ 'GET /v1/travel-claims/finance': [item()] })
    renderWithProviders(<TravelClaimFinanceWorkspacePage />)
    expect(await screen.findByRole('button', { name: 'Sanction' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Return to HR' })).toBeInTheDocument()
  })

})
