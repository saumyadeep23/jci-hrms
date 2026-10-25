import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { apiError, mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { MedicalAuthorityWorkspacePage } from './MedicalAuthorityWorkspacePage'
import type { MedicalClaimFinanceDetailResponse } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ me: { employeeCode: 'DF-1' }, hasPermission: () => false }) }))

function sanctionedDetail(): MedicalClaimFinanceDetailResponse {
  return {
    id: 7, claimNumber: 'MED/2026/000007', employeeCode: 'EMP-7', employeeName: 'Rohit Shah',
    totalClaimedAmount: 3000, totalAllowedAmount: 2800, status: 'VERIFIED_BY_HR', financeBillStatus: 'SANCTIONED',
    financeExaminationNote: null, financeReturnReason: null, paymentReadyFromAuthorityGate: false,
    admissibilityLines: [],
    latestSanction: {
      id: 1, claimId: 7, submissionVersion: 2, sanctionedByEmployeeCode: 'FIN-1', sanctionedAt: '2026-10-05T00:00:00Z',
      grossSanctionedAmount: 2800, tdsAmount: 50, advanceAdjustmentAmount: 0, netPayableAmount: 2750, remarks: null,
    },
  }
}

beforeEach(() => vi.clearAllMocks())

describe('MED-7: Director Finance Concurrence + Managing Director Approval', () => {
  it('shows the backend refusal honestly for a user who is not the resolved authority, never a fabricated empty queue', async () => {
    mockApi({
      'GET /dashboard/director-finance': apiError(403, 'You are not the current Director Finance'),
      'GET /dashboard/managing-director': apiError(403, 'You are not the current Managing Director'),
    })
    renderWithProviders(<MedicalAuthorityWorkspacePage />)

    expect(await screen.findByText(/You are not the current Director Finance/)).toBeInTheDocument()
    expect(await screen.findByText(/You are not the current Managing Director/)).toBeInTheDocument()
    expect(await screen.findByText(/Neither authority queue is reachable/)).toBeInTheDocument()
  })

  it('lists claims awaiting concurrence/approval for the resolved authority and shows the sanction trail', async () => {
    mockApi({
      'GET /dashboard/director-finance': { awaitingConcurrenceCount: 1, awaitingClaimIds: [7] },
      'GET /dashboard/managing-director': { awaitingApprovalCount: 1, awaitingClaimIds: [7], currentCutoffCycleYear: 2026, currentCutoffCycleMonth: 10, approvedInCurrentCycleCount: 3 },
      'GET /finance/claims/7': sanctionedDetail(),
      'GET /authority/claims/7/history': [],
    })
    const user = userEvent.setup()
    renderWithProviders(<MedicalAuthorityWorkspacePage />)

    await user.click(await screen.findByRole('button', { name: /Claim #7/ }))

    expect(await screen.findByRole('heading', { name: 'MED/2026/000007' })).toBeInTheDocument()
    expect(screen.getByText('₹2750.00')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Director Finance: Concur' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Managing Director: Approve' })).toBeInTheDocument()
  })

  it('a non-concurrence requires a remarks reason before it can be confirmed', async () => {
    mockApi({
      'GET /dashboard/director-finance': { awaitingConcurrenceCount: 1, awaitingClaimIds: [7] },
      'GET /dashboard/managing-director': { awaitingApprovalCount: 0, awaitingClaimIds: [], currentCutoffCycleYear: 2026, currentCutoffCycleMonth: 10, approvedInCurrentCycleCount: 0 },
      'GET /finance/claims/7': sanctionedDetail(),
      'GET /authority/claims/7/history': [],
    })
    const user = userEvent.setup()
    renderWithProviders(<MedicalAuthorityWorkspacePage />)

    await user.click(await screen.findByRole('button', { name: /Claim #7/ }))
    await user.click(await screen.findByRole('button', { name: 'Director Finance: Non-Concur' }))

    const confirm = screen.getByRole('button', { name: 'Confirm' })
    expect(confirm).toBeDisabled()
    await user.type(screen.getByLabelText(/Remarks \(required\)/), 'Amount does not match verified bill')
    expect(confirm).not.toBeDisabled()
  })

  it('a concurrence can be confirmed without remarks and posts the decision', async () => {
    mockApi({
      'GET /dashboard/director-finance': { awaitingConcurrenceCount: 1, awaitingClaimIds: [7] },
      'GET /dashboard/managing-director': { awaitingApprovalCount: 0, awaitingClaimIds: [], currentCutoffCycleYear: 2026, currentCutoffCycleMonth: 10, approvedInCurrentCycleCount: 0 },
      'GET /finance/claims/7': sanctionedDetail(),
      'GET /authority/claims/7/history': [],
      'POST /director-finance-concurrence': { id: 1, sanctionId: 1, decisionType: 'DF_CONCURRENCE', authorityType: 'DIRECTOR', decidingEmployeeCode: 'DF-1', remarks: null, decidedAt: '2026-10-06T00:00:00Z', cutoffCycleYear: null, cutoffCycleMonth: null },
    })
    const user = userEvent.setup()
    renderWithProviders(<MedicalAuthorityWorkspacePage />)

    await user.click(await screen.findByRole('button', { name: /Claim #7/ }))
    await user.click(await screen.findByRole('button', { name: 'Director Finance: Concur' }))
    await user.click(screen.getByRole('button', { name: 'Confirm' }))

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(
      '/v1/medical-claims/authority/claims/7/director-finance-concurrence',
      { reason: null },
    ))
  })
})
