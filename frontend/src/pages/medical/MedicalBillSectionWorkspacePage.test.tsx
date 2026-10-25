import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { MedicalBillSectionWorkspacePage } from './MedicalBillSectionWorkspacePage'
import type { MedicalClaimBillSectionDetailResponse, MedicalClaimBillSectionWorkspaceItem } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

let permissions: string[] = []
vi.mock('../../auth/AuthContext', () => ({
  useAuth: () => ({ me: { employeeCode: 'HR-1', permissions }, hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)) }),
}))

const RECORD_ONLY = ['MEDICAL_CLAIM_BILL_SECTION_VIEW', 'MEDICAL_CLAIM_BILL_SECTION_RECORD']
const DECIDE_ONLY = ['MEDICAL_CLAIM_BILL_SECTION_VIEW', 'MEDICAL_CLAIM_BILL_SECTION_DECIDE']

function item(over: Partial<MedicalClaimBillSectionWorkspaceItem> = {}): MedicalClaimBillSectionWorkspaceItem {
  return {
    id: 1, claimNumber: 'MED/2026/000001', employeeCode: 'EMP-1', employeeName: 'Asha Rao',
    totalClaimedAmount: 5000, status: 'SUBMITTED', physicalBillStatus: 'PENDING',
    submissionDate: '2026-10-01', physicalBillCheckCompletedAt: null,
    ...over,
  }
}

function detail(over: Partial<MedicalClaimBillSectionDetailResponse> = {}): MedicalClaimBillSectionDetailResponse {
  return {
    id: 1, claimNumber: 'MED/2026/000001', employeeCode: 'EMP-1', employeeName: 'Asha Rao',
    totalClaimedAmount: 5000, totalAllowedAmount: null, status: 'SUBMITTED', physicalBillStatus: 'PENDING',
    physicalBillStatusAt: null, physicalBillStatusByEmployeeCode: null, physicalBillRemarks: null,
    physicalBillCheckCompletedAt: null,
    admissibilityLines: [
      { id: 100, submissionLineId: 1, itemName: 'Consultation', matchedRateMasterId: 1, matchedRateMasterVersion: 1,
        claimedAmount: 1000, ceilingAmount: 800, allowedAmount: 800, disallowedAmount: 200, status: 'MATCHED', reasonCode: 'OK',
        hrAllowedAmount: null, hrDecisionReason: null, hrDecidedByEmployeeCode: null },
    ],
    documents: [],
    ...over,
  }
}

beforeEach(() => { vi.clearAllMocks(); permissions = [] })

describe('MED-5: Bill Section Scrutiny & HR Approval workspace', () => {
  it('a maker with only RECORD sees the custody checklist but no decision actions', async () => {
    permissions = RECORD_ONLY
    mockApi({
      'GET /bill-section/claims/1': detail(),
      'GET /bill-section/claims': [item()],
    })
    const user = userEvent.setup()
    renderWithProviders(<MedicalBillSectionWorkspacePage />)

    await user.click(await screen.findByText('MED/2026/000001'))
    await screen.findByText('Physical Bill Receipt & Custody Checklist')
    expect(screen.getByRole('button', { name: 'Mark Received' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Forward to Finance' })).toBeNull()
    expect(screen.queryByRole('button', { name: /Decide HR-Allowed Amount/ })).toBeNull()
  })

  it('a checker with only DECIDE sees line decisions and forward/reject but no receipt checklist', async () => {
    permissions = DECIDE_ONLY
    mockApi({
      'GET /bill-section/claims/1': detail(),
      'GET /bill-section/claims': [item()],
    })
    const user = userEvent.setup()
    renderWithProviders(<MedicalBillSectionWorkspacePage />)

    await user.click(await screen.findByText('MED/2026/000001'))
    await screen.findByText('Decision')
    expect(screen.queryByText('Physical Bill Receipt & Custody Checklist')).toBeNull()
    expect(screen.getByRole('button', { name: 'Forward to Finance' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Decide HR-Allowed Amount/ })).toBeInTheDocument()
  })

  it('an HR-allowed override requires both an amount and a reason before it can be saved', async () => {
    permissions = DECIDE_ONLY
    mockApi({
      'GET /bill-section/claims/1': detail(),
      'GET /bill-section/claims': [item()],
      'POST /lines/100/override': detail({ admissibilityLines: [{ ...detail().admissibilityLines[0], hrAllowedAmount: 900, hrDecisionReason: 'Verified against bill' }] }),
    })
    const user = userEvent.setup()
    renderWithProviders(<MedicalBillSectionWorkspacePage />)

    await user.click(await screen.findByText('MED/2026/000001'))
    await user.click(await screen.findByRole('button', { name: /Decide HR-Allowed Amount/ }))

    const saveButton = screen.getByRole('button', { name: 'Save' })
    expect(saveButton).toBeDisabled()

    const amountInput = screen.getByLabelText(/HR-Allowed Amount/)
    await user.clear(amountInput)
    await user.type(amountInput, '900')
    expect(saveButton).toBeDisabled() // reason still empty

    await user.type(screen.getByLabelText('Reason *'), 'Verified against bill')
    expect(saveButton).not.toBeDisabled()
    await user.click(saveButton)

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(
      '/v1/medical-claims/bill-section/claims/1/lines/100/override',
      { hrAllowedAmount: 900, reason: 'Verified against bill' },
    ))
  })

  it('returning a claim to the employee requires a reason', async () => {
    permissions = DECIDE_ONLY
    mockApi({
      'GET /bill-section/claims/1': detail(),
      'GET /bill-section/claims': [item()],
      'POST /return-to-employee': detail(),
    })
    const user = userEvent.setup()
    renderWithProviders(<MedicalBillSectionWorkspacePage />)

    await user.click(await screen.findByText('MED/2026/000001'))
    await user.click(await screen.findByRole('button', { name: 'Return to Employee' }))

    const confirmButton = screen.getByRole('button', { name: 'Confirm Return' })
    expect(confirmButton).toBeDisabled()

    await user.type(screen.getByLabelText('Reason *'), 'Missing invoice for line 2')
    expect(confirmButton).not.toBeDisabled()
    await user.click(confirmButton)

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(
      '/v1/medical-claims/bill-section/claims/1/return-to-employee',
      { reason: 'Missing invoice for line 2' },
    ))
  })

  it('shows claim history entries when requested', async () => {
    permissions = DECIDE_ONLY
    mockApi({
      'GET /bill-section/claims/1/history': [
        { id: 1, actionType: 'HR_FORWARD_TO_FINANCE', actorEmployeeCode: 'HR-1', fromStatus: 'SUBMITTED', toStatus: 'SUBMITTED', actionReason: null, actedAt: '2026-10-05T10:00:00Z' },
      ],
      'GET /bill-section/claims/1': detail(),
      'GET /bill-section/claims': [item()],
    })
    const user = userEvent.setup()
    renderWithProviders(<MedicalBillSectionWorkspacePage />)

    await user.click(await screen.findByText('MED/2026/000001'))
    await user.click(await screen.findByRole('button', { name: 'Show Full History' }))
    expect(await screen.findByText(/HR FORWARD TO FINANCE/)).toBeInTheDocument()
  })
})
