import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { PayeeVerificationPanel } from './PayeeVerificationPanel'
import { apiClient } from '../../api/client'
import { mockApi as configureMockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))
let permissions: string[] = []
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ hasPermission: (...p: string[]) => p.some(x => permissions.includes(x)) }) }))
function mockApi(routes: Parameters<typeof configureMockApi>[0]) { configureMockApi(Object.fromEntries(Object.entries(routes).sort((a, b) => b[0].length - a[0].length))) }
const bill = { id: 1, reference: 'TADA-5', sourceType: 'TADA_REIMBURSEMENT', employee: 'Test Employee', employeeCode: 'E1', recipient: 'Test Employee', amount: 100, deceased: false, split: false, parentId: null, verified: false, entitlementVerified: false }
const detail = { reviewToken: 'review-1', bill, profile: null, maskedAccount: '****1234', bankName: 'SBI', branch: 'Kolkata', ifsc: 'SBIN0001234', documents: [], nominees: [], recipients: [], history: [] }
beforeEach(() => { vi.clearAllMocks(); permissions = ['REMITTANCE_VIEW', 'REMITTANCE_PREPARE'] })

describe('Remittance payee preparation', () => {
  it('shows a sanctioned bill before bank verification and requires an explicit check', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/remittance/payees': [bill], 'GET /v1/remittance/payees/1': detail, 'POST /v1/remittance/payees/1/verify': {} })
    renderWithProviders(<PayeeVerificationPanel />)
    await user.click(await screen.findByRole('button', { name: 'Review payee' }))
    const button = await screen.findByRole('button', { name: 'Verify payee for remittance' })
    expect(button).toBeDisabled(); expect(screen.getByText(/Account \*\*\*\*1234/)).toBeInTheDocument()
    await user.click(screen.getByLabelText('Confirm payee and bank verification'))
    await user.click(button)
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/remittance/payees/1/verify', { checked: true, reviewToken: 'review-1' }))
  })
  it('does not offer direct payment to a deceased employee and allocates a recorded nominee', async () => {
    const user = userEvent.setup(), deceased = { ...bill, deceased: true }
    mockApi({ 'GET /v1/remittance/payees': [deceased], 'GET /v1/remittance/payees/1': { ...detail, bill: deceased, nominees: [{ id: 22, name: 'Recipient A', relationship: 'SPOUSE', nominationType: 'CPF', share: 100 }] }, 'POST /v1/remittance/payees/1/recipients': {} })
    renderWithProviders(<PayeeVerificationPanel />)
    await user.click(await screen.findByRole('button', { name: 'Review payee' }))
    expect(screen.queryByRole('button', { name: 'Verify payee for remittance' })).toBeNull()
    const allocate = await screen.findByRole('button', { name: 'Allocate recipient payments' })
    expect(allocate).toBeDisabled()
    await user.selectOptions(screen.getByLabelText('Nominee 1'), '22')
    await user.click(allocate)
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/remittance/payees/1/recipients', expect.objectContaining({ recipients: [expect.objectContaining({ nomineeId: 22, share: 100 })] })))
  })
  it('lets HR confirm entitlement while withholding payment-maker controls', async () => {
    permissions = ['REMITTANCE_PAYEE_ENTITLEMENT_VERIFY']
    const user = userEvent.setup(), child = { ...bill, deceased: true, parentId: 99, recipient: 'Recipient A' }
    mockApi({ 'GET /v1/remittance/payees': [child], 'GET /v1/remittance/payees/1': { ...detail, bill: child, profile: { type: 'LEGAL_HEIR', name: 'Recipient A', relationship: 'SPOUSE', share: 100, accountHolder: 'Recipient A', accountNo: null, ifsc: 'SBIN0001234', bankName: 'SBI', branch: 'Kolkata', bankProofId: 11, entitlementProofId: 12, hrVerifiedBy: null } }, 'POST /v1/remittance/payees/1/entitlement': {} })
    renderWithProviders(<PayeeVerificationPanel />)
    await user.click(await screen.findByRole('button', { name: 'Review payee' }))
    expect(screen.queryByRole('button', { name: 'Save bank details' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Verify payee for remittance' })).toBeNull()
    const confirm = await screen.findByRole('button', { name: 'Confirm HR entitlement' })
    expect(confirm).toBeDisabled()
    await user.type(screen.getByLabelText('HR entitlement remarks'), 'Entitlement order checked for this bill')
    await user.click(screen.getByRole('checkbox', { name: /recipient's entitlement/ }))
    await user.click(confirm)
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/remittance/payees/1/entitlement', { checked: true, remarks: 'Entitlement order checked for this bill', reviewToken: 'review-1' }))
  })
  it('uploads proof to the selected recipient using multipart data', async () => {
    const user = userEvent.setup(), child = { ...bill, deceased: true, parentId: 99, recipient: 'Recipient A' }
    mockApi({ 'GET /v1/remittance/payees': [child], 'GET /v1/remittance/payees/1': { ...detail, bill: child, profile: { name: 'Recipient A', share: 100, hrVerifiedBy: null } }, 'POST /v1/remittance/payees/1/documents': {} })
    renderWithProviders(<PayeeVerificationPanel />)
    await user.click(await screen.findByRole('button', { name: 'Review payee' }))
    const file = new File(['%PDF-1.7'], 'bank-proof.pdf', { type: 'application/pdf' })
    await user.upload(await screen.findByLabelText('BANK_PROOF'), file)
    await waitFor(() => expect(apiClient.post).toHaveBeenCalled())
    const call = vi.mocked(apiClient.post).mock.calls[0]
    expect(call[0]).toBe('/v1/remittance/payees/1/documents')
    expect((call[1] as FormData).get('category')).toBe('BANK_PROOF')
    expect((call[1] as FormData).get('file')).toBe(file)
  })
})
