import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { TravelClaimPhysicalBillReceiptWorkspacePage } from './TravelClaimPhysicalBillReceiptWorkspacePage'
import type { TravelClaimPhysicalBillWorkspaceItem } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../auth/AuthContext', () => ({ useAuth: vi.fn() }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

const MAKER_PERMISSIONS = ['TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW', 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_RECORD']
const ADMIN_PERMISSIONS = [
  'TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW', 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_RECORD',
  'TRAVEL_CLAIM_PHYSICAL_RECEIPT_REVOKE', 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_CONFIRM', 'TRAVEL_CLAIM_FORWARD_TO_FINANCE',
]

function setPermissions(permissions: string[]) {
  vi.mocked(useAuth).mockReturnValue({ me: { permissions } } as unknown as ReturnType<typeof useAuth>)
}

function item(over: Partial<TravelClaimPhysicalBillWorkspaceItem> = {}): TravelClaimPhysicalBillWorkspaceItem {
  return {
    claimId: 10, claimRef: 'TADA-CLAIM/2026/03/000001', employeeCode: 'EMP-1', employeeName: 'Asha Rao',
    designation: 'Manager', officeName: 'Head Office', status: 'SUBMITTED', physicalBillStatus: 'PENDING',
    grandTotal: 4500, createdAt: '2026-03-01T00:00:00Z', submittedAt: '2026-03-02T00:00:00Z',
    physicalBillStatusAt: null, physicalBillCheckCompletedAt: null,
    ...over,
  }
}

beforeEach(() => vi.clearAllMocks())

describe('TA4 HR Bill Receipt and Verification workspace', () => {
  it('lists submitted claims with claim bill number, employee, office, amount and receipt status', async () => {
    setPermissions(MAKER_PERMISSIONS)
    mockApi({ 'GET /physical-bill-receipts': [item()] })
    renderWithProviders(<TravelClaimPhysicalBillReceiptWorkspacePage />)

    expect(await screen.findByText(/TADA-CLAIM\/2026\/03\/000001/)).toBeInTheDocument()
    expect(screen.getByText(/Asha Rao \(EMP-1\)/)).toBeInTheDocument()
    expect(screen.getByText(/Head Office/)).toBeInTheDocument()
    expect(screen.getByText(/₹4500\.00/)).toBeInTheDocument()
    expect(screen.getByText('Pending physical receipt', { selector: 'span' })).toBeInTheDocument()
  })

  it('HR_MAKER_BILL sees Record receipt but never Revoke, Confirm, or Forward', async () => {
    setPermissions(MAKER_PERMISSIONS)
    mockApi({ 'GET /physical-bill-receipts': [item({ physicalBillStatus: 'RECEIVED', physicalBillStatusAt: '2026-03-03T00:00:00Z' })] })
    renderWithProviders(<TravelClaimPhysicalBillReceiptWorkspacePage />)

    await screen.findByText(/TADA-CLAIM/)
    expect(screen.queryByRole('button', { name: 'Record receipt' })).toBeNull() // already RECEIVED
    expect(screen.queryByRole('button', { name: 'Correct / Revoke' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Confirm check complete' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Forward to Finance' })).toBeNull()
  })

  it('HR_ADMIN_BILL can revoke a received decision and confirm the check complete, but not forward until confirmed', async () => {
    setPermissions(ADMIN_PERMISSIONS)
    mockApi({ 'GET /physical-bill-receipts': [item({ physicalBillStatus: 'RECEIVED', physicalBillStatusAt: '2026-03-03T00:00:00Z' })] })
    renderWithProviders(<TravelClaimPhysicalBillReceiptWorkspacePage />)

    await screen.findByText(/TADA-CLAIM/)
    expect(screen.getByRole('button', { name: 'Correct / Revoke' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Confirm check complete' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Forward to Finance' })).toBeNull()
  })

  it('shows Forward to Finance only once the physical-document check is confirmed complete', async () => {
    setPermissions(ADMIN_PERMISSIONS)
    mockApi({
      'GET /physical-bill-receipts': [item({
        physicalBillStatus: 'RECEIVED', physicalBillStatusAt: '2026-03-03T00:00:00Z',
        physicalBillCheckCompletedAt: '2026-03-04T00:00:00Z',
      })],
    })
    renderWithProviders(<TravelClaimPhysicalBillReceiptWorkspacePage />)

    await screen.findByText(/TADA-CLAIM/)
    expect(screen.getByRole('button', { name: 'Forward to Finance' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Confirm check complete' })).toBeNull()
  })

  it('requires the confirmation checkbox before recording RECEIVED, and sends the decision plus remarks', async () => {
    const user = userEvent.setup()
    setPermissions(MAKER_PERMISSIONS)
    mockApi({ 'GET /physical-bill-receipts': [item()], 'POST /physical-bill-receipt': {} })
    renderWithProviders(<TravelClaimPhysicalBillReceiptWorkspacePage />)

    await user.click(await screen.findByRole('button', { name: 'Record receipt' }))
    const dialog = await screen.findByText(/Record Physical Bill Receipt/)
    expect(dialog).toBeInTheDocument()
    expect(screen.getByText('Asha Rao (EMP-1)')).toBeInTheDocument()

    const confirmButton = screen.getByRole('button', { name: 'Confirm' })
    expect(confirmButton).toBeDisabled() // checkbox not yet ticked

    await user.click(screen.getByRole('checkbox'))
    await user.type(screen.getByLabelText(/Remarks \(optional\)/), 'All documents intact')
    expect(confirmButton).not.toBeDisabled()
    await user.click(confirmButton)

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(
      '/v1/travel-claims/hr/claims/10/physical-bill-receipt',
      { decision: 'RECEIVED', remarks: 'All documents intact' },
    ))
  })

  it('allows recording NOT_RECEIVED without the confirmation checkbox', async () => {
    const user = userEvent.setup()
    setPermissions(MAKER_PERMISSIONS)
    mockApi({ 'GET /physical-bill-receipts': [item()], 'POST /physical-bill-receipt': {} })
    renderWithProviders(<TravelClaimPhysicalBillReceiptWorkspacePage />)

    await user.click(await screen.findByRole('button', { name: 'Record receipt' }))
    await user.click(screen.getByRole('radio', { name: /Not received/ }))
    const confirmButton = screen.getByRole('button', { name: 'Confirm' })
    expect(confirmButton).not.toBeDisabled()
    await user.click(confirmButton)

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(
      '/v1/travel-claims/hr/claims/10/physical-bill-receipt',
      { decision: 'NOT_RECEIVED', remarks: null },
    ))
  })

  it('revoke requires a mandatory correction reason', async () => {
    const user = userEvent.setup()
    setPermissions(ADMIN_PERMISSIONS)
    mockApi({
      'GET /physical-bill-receipts': [item({ physicalBillStatus: 'RECEIVED', physicalBillStatusAt: '2026-03-03T00:00:00Z' })],
      'POST /physical-bill-receipt/revoke': {},
    })
    renderWithProviders(<TravelClaimPhysicalBillReceiptWorkspacePage />)

    await user.click(await screen.findByRole('button', { name: 'Correct / Revoke' }))
    const revokeButton = screen.getByRole('button', { name: 'Revoke decision' })
    expect(revokeButton).toBeDisabled()

    await user.type(screen.getByLabelText(/Correction reason/), 'Maker mis-recorded the claim')
    expect(revokeButton).not.toBeDisabled()
    await user.click(revokeButton)

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(
      '/v1/travel-claims/hr/claims/10/physical-bill-receipt/revoke',
      { reason: 'Maker mis-recorded the claim' },
    ))
  })

  it('confirms the physical-document check complete', async () => {
    const user = userEvent.setup()
    setPermissions(ADMIN_PERMISSIONS)
    mockApi({
      'GET /physical-bill-receipts': [item({ physicalBillStatus: 'RECEIVED', physicalBillStatusAt: '2026-03-03T00:00:00Z' })],
      'POST /physical-bill-receipt/confirm': {},
    })
    renderWithProviders(<TravelClaimPhysicalBillReceiptWorkspacePage />)

    await user.click(await screen.findByRole('button', { name: 'Confirm check complete' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/travel-claims/hr/claims/10/physical-bill-receipt/confirm'))
  })

  it('forwards an HR-cleared claim to Finance', async () => {
    const user = userEvent.setup()
    setPermissions(ADMIN_PERMISSIONS)
    mockApi({
      'GET /physical-bill-receipts': [item({
        physicalBillStatus: 'RECEIVED', physicalBillStatusAt: '2026-03-03T00:00:00Z',
        physicalBillCheckCompletedAt: '2026-03-04T00:00:00Z',
      })],
      'POST /physical-bill-receipt/forward': {},
    })
    renderWithProviders(<TravelClaimPhysicalBillReceiptWorkspacePage />)

    await user.click(await screen.findByRole('button', { name: 'Forward to Finance' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/travel-claims/hr/claims/10/physical-bill-receipt/forward', {}))
  })

  it('shows the claim history on request', async () => {
    const user = userEvent.setup()
    setPermissions(MAKER_PERMISSIONS)
    mockApi({
      'GET /physical-bill-receipts': [item()],
      'GET /claims/10/history': [
        { id: 1, actionType: 'SUBMIT', actorEmployeeId: 1, actorEmployeeCode: 'EMP-1', fromStatus: 'DRAFT', toStatus: 'SUBMITTED', actionReason: null, supplementaryData: null, actedAt: '2026-03-02T00:00:00Z' },
      ],
    })
    renderWithProviders(<TravelClaimPhysicalBillReceiptWorkspacePage />)

    await user.click(await screen.findByRole('button', { name: 'View history' }))
    expect(await screen.findByText('SUBMIT')).toBeInTheDocument()
    expect(screen.getByText(/DRAFT → SUBMITTED/)).toBeInTheDocument()
  })

  it('a role with no record permission sees no write actions at all', async () => {
    setPermissions(['TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW'])
    mockApi({ 'GET /physical-bill-receipts': [item()] })
    renderWithProviders(<TravelClaimPhysicalBillReceiptWorkspacePage />)

    await screen.findByText(/TADA-CLAIM/)
    expect(screen.queryByRole('button', { name: 'Record receipt' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Correct / Revoke' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Confirm check complete' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Forward to Finance' })).toBeNull()
  })
})
