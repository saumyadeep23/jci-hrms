import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../../../api/client'
import { mockApi, apiError } from '../../../../test/mockApi'
import { pageOf } from '../../../../test/postLookupFixtures'
import { renderWithProviders } from '../../../../test/renderWithProviders'
import { CpfApplicationQueue } from './CpfApplicationQueue'

vi.mock('../../../../api/client', () => ({ apiClient: { get: vi.fn(), put: vi.fn(), post: vi.fn(), patch: vi.fn() } }))
let permissions: string[] = []
vi.mock('../../../../auth/AuthContext', () => ({ useAuth: () => ({ hasPermission: (code: string) => permissions.includes(code) }) }))
const BASE = '/v1/payroll/trust/withdrawal-applications'
const sanctionPreview = {
  serverDate: '2026-12-11', sanctionDate: '2026-12-11', backlogDateEnabled: true, balanceAsOf: '2026-11-30',
  headBalances: [
    { headCode: 'HEAD_A', headName: 'Employee contribution', availableBalance: 300000, proposedDebit: 0, balanceAfterDebit: 300000, debitAllowed: true },
    { headCode: 'HEAD_B', headName: 'Voluntary Provident Fund', availableBalance: 500000, proposedDebit: 244800, balanceAfterDebit: 255200, debitAllowed: true },
    { headCode: 'HEAD_C', headName: 'Employer contribution', availableBalance: 200000, proposedDebit: 0, balanceAfterDebit: 200000, debitAllowed: false },
  ],
  eligibility: { eligibleAmount: 259746.66, minTenureMonths: 12, maxTenureMonths: 60, defaultTenureMonths: 24 },
  repaymentPreview: { tenureMonths: 48, principalAmount: 244800, monthlyPrincipalInstallment: 5100, principalInstallmentCount: 48,
    interestInstallmentCount: 4, interestPhaseStartInstallment: 49, monthlyInterestInstallment: 11557.88, totalInterest: 46231.5, totalRecovery: 291031.5 },
  previousWithdrawals: [{ ledgerId: 1, date: '2025-03-01', reference: 'OLD-WITHDRAWAL', description: 'Medical withdrawal', totalDebit: 10000 }],
  canSanction: true, validationMessage: null, recoveryCommencementPeriod: '2027-01',
}
const item = (status = 'APPLIED', refundable = true) => ({
  employeeName: 'Santu Mondal', purposeName: refundable ? 'Temporary Hardship' : 'Marriage', refundable,
  application: { id: 'app-2811', applicationNumber: 'CPF/2026/0001', employeeCode: '2811', status,
    appliedAmount: 244800, eligibleAmount: 259746.66, sanctionedAmount: status === 'APPLIED' ? null : 244800,
    tenureMonths: 48, createdAt: '2026-12-11T05:00:00Z', submittedDocuments: '[]' },
})

describe('CPF application queue', () => {
  beforeEach(() => { vi.clearAllMocks(); permissions = [] })
  it('lists the newly submitted application even without a recovery loan and lets a checker sanction it', async () => {
    permissions = ['CPF_SANCTION', 'CPF_REJECT']
    mockApi({ [`GET ${BASE}`]: pageOf([item()]), [`POST ${BASE}/app-2811/sanction-preview`]: sanctionPreview, [`PUT ${BASE}/app-2811/sanction`]: item('SANCTIONED').application })
    renderWithProviders(<CpfApplicationQueue />)
    expect(await screen.findByText('Santu Mondal')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Sanction' }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Confirm Sanction' })).toBeEnabled())
    await userEvent.click(screen.getByRole('button', { name: 'Confirm Sanction' }))
    await waitFor(() => expect(apiClient.put).toHaveBeenCalledWith(`${BASE}/app-2811/sanction`, expect.objectContaining({ sanctionedAmount: 244800, tenureMonths: 48 })))
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Confirm Sanction' })).not.toBeInTheDocument())
  })
  it('shows live fund balances, previous withdrawals and temporary-loan recovery and refreshes changed inputs', async () => {
    permissions = ['CPF_SANCTION']
    mockApi({ [`GET ${BASE}`]: pageOf([item()]), [`POST ${BASE}/app-2811/sanction-preview`]: sanctionPreview })
    renderWithProviders(<CpfApplicationQueue />)
    await userEvent.click(await screen.findByRole('button', { name: 'Sanction' }))
    expect(await screen.findByText('Head-wise fund balance')).toBeInTheDocument()
    expect(screen.getByText('Voluntary Provident Fund')).toBeInTheDocument()
    expect(screen.getByText('OLD-WITHDRAWAL')).toBeInTheDocument()
    expect(screen.getByText('Recovery schedule (temporary loan)')).toBeInTheDocument()
    expect(screen.getByText('Expected recovery commencement: January 2027')).toBeInTheDocument()
    const input = screen.getByLabelText('Sanctioned amount')
    await userEvent.clear(input)
    await userEvent.type(input, '200000')
    await waitFor(() => expect(apiClient.post).toHaveBeenLastCalledWith(`${BASE}/app-2811/sanction-preview`, expect.objectContaining({ sanctionedAmount: 200000 })))
    const dateInput = screen.getByPlaceholderText('dd-MM-yyyy')
    await userEvent.clear(dateInput)
    await userEvent.type(dateInput, '01-11-2026')
    await waitFor(() => expect(apiClient.post).toHaveBeenLastCalledWith(`${BASE}/app-2811/sanction-preview`, expect.objectContaining({ sanctionDate: '2026-11-01' })))
  })
  it('allows a checker to edit eligible head amounts and submits the chosen split', async () => {
    permissions = ['CPF_SANCTION']
    mockApi({ [`GET ${BASE}`]: pageOf([item()]), [`POST ${BASE}/app-2811/sanction-preview`]: sanctionPreview,
      [`PUT ${BASE}/app-2811/sanction`]: item('SANCTIONED').application })
    renderWithProviders(<CpfApplicationQueue />)
    await userEvent.click(await screen.findByRole('button', { name: 'Sanction' }))
    const employeeDebit = await screen.findByLabelText('Proposed debit - Employee contribution')
    const vpfDebit = screen.getByLabelText('Proposed debit - Voluntary Provident Fund')
    expect(screen.queryByLabelText('Proposed debit - Employer contribution')).not.toBeInTheDocument()
    await userEvent.clear(employeeDebit); await userEvent.type(employeeDebit, '100000')
    await userEvent.clear(vpfDebit); await userEvent.type(vpfDebit, '144800')
    await waitFor(() => expect(apiClient.post).toHaveBeenLastCalledWith(`${BASE}/app-2811/sanction-preview`, expect.objectContaining({ headDebits: { HEAD_A: 100000, HEAD_B: 144800, HEAD_C: 0 } })))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Confirm Sanction' })).toBeEnabled())
    await userEvent.click(screen.getByRole('button', { name: 'Confirm Sanction' }))
    await waitFor(() => expect(apiClient.put).toHaveBeenCalledWith(`${BASE}/app-2811/sanction`, expect.objectContaining({ headDebits: { HEAD_A: 100000, HEAD_B: 144800, HEAD_C: 0 } })))
  })
  it('moves an October backlog sanction to a November recovery schedule with calendar period ranges', async () => {
    permissions = ['CPF_SANCTION']
    mockApi({ [`GET ${BASE}`]: pageOf([item()]), [`POST ${BASE}/app-2811/sanction-preview`]: (_config: unknown, body: unknown) => {
      const payload = body as { sanctionDate?: string }
      const backlog = payload.sanctionDate === '2026-10-15'
      return { ...sanctionPreview, sanctionDate: payload.sanctionDate || '2026-12-11', recoveryCommencementPeriod: backlog ? '2026-11' : '2027-01',
        repaymentPreview: { ...sanctionPreview.repaymentPreview, tenureMonths: 24, principalInstallmentCount: 24, interestPhaseStartInstallment: 25, interestInstallmentCount: 2 } }
    } })
    renderWithProviders(<CpfApplicationQueue />)
    await userEvent.click(await screen.findByRole('button', { name: 'Sanction' }))
    await screen.findByText('Head-wise fund balance')
    const input = screen.getByPlaceholderText('dd-MM-yyyy')
    await userEvent.clear(input); await userEvent.type(input, '15-10-2026')
    expect(await screen.findByText('Recovery commencement: November 2026')).toBeInTheDocument()
    expect(screen.getByText('November 2026 – October 2028')).toBeInTheDocument()
    expect(screen.getByText('November 2028 – December 2028')).toBeInTheDocument()
  })
  it('offers disbursement only for sanctioned applications, including non-refundable withdrawals', async () => {
    permissions = ['CPF_DISBURSE']
    mockApi({ [`GET ${BASE}`]: pageOf([item('SANCTIONED', false)]), [`PUT ${BASE}/app-2811/disburse`]: item('DISBURSED', false).application })
    renderWithProviders(<CpfApplicationQueue />)
    await userEvent.click(await screen.findByRole('button', { name: 'Disburse' }))
    await userEvent.click(screen.getByRole('button', { name: 'Confirm Disbursement' }))
    await waitFor(() => expect(apiClient.put).toHaveBeenCalledWith(`${BASE}/app-2811/disburse`, undefined))
    expect(screen.queryByRole('button', { name: 'Sanction' })).not.toBeInTheDocument()
  })
  it('keeps makers able to review without checker actions', async () => {
    permissions = ['CPF_VIEW', 'CPF_PREPARE']
    mockApi({ [`GET ${BASE}`]: pageOf([item()]) })
    renderWithProviders(<CpfApplicationQueue />)
    expect(await screen.findByRole('button', { name: 'Review' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Sanction' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Reject' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Disburse' })).not.toBeInTheDocument()
  })
  it('shows backend failures without closing the confirmation', async () => {
    permissions = ['CPF_DISBURSE']
    mockApi({ [`GET ${BASE}`]: pageOf([item('SANCTIONED')]), [`PUT ${BASE}/app-2811/disburse`]: apiError(409, 'Insufficient balance') })
    renderWithProviders(<CpfApplicationQueue />)
    await userEvent.click(await screen.findByRole('button', { name: 'Disburse' }))
    await userEvent.click(screen.getByRole('button', { name: 'Confirm Disbursement' }))
    expect(await screen.findByText('Insufficient balance')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Confirm Disbursement' })).toBeInTheDocument()
  })
})
