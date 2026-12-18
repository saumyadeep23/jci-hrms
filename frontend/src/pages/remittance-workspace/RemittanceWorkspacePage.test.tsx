import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi, apiError } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { RemittanceWorkspacePage } from './RemittanceWorkspacePage'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

let permissions: string[] = []
vi.mock('../../auth/AuthContext', () => ({
  useAuth: () => ({
    me: { employeeCode: 'EMP-1', employeeId: 1, permissions },
    hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)),
  }),
}))

beforeEach(() => {
  vi.clearAllMocks()
  permissions = []
  mockApi({
    'GET /v1/remittance/ready-for-payment': [],
    'GET /v1/remittance/payees': [],
    'GET /v1/remittance/batches': [],
    'GET /v1/remittance/exceptions': [],
    'GET /v1/remittance/lookups/offices': { allJci: false, offices: [{ id: 1, label: 'Authorized office' }] },
  })
})

describe('Payments & Remittance Workspace - tab visibility (permission-gated here AND on the backend)', () => {
  it('lets HR entitlement reviewers reach the payee queue without batch-making or authorization rights', async () => {
    permissions = ['REMITTANCE_PAYEE_ENTITLEMENT_VERIFY']
    renderWithProviders(<RemittanceWorkspacePage />)
    expect(await screen.findByRole('button', { name: 'Payment Preparation' })).toBeInTheDocument()
    expect(await screen.findByText('Awaiting payee verification')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Authorization' })).toBeNull()
    expect(screen.queryByText('Create draft batch')).toBeNull()
  })
  it('shows nothing (not even Overview) for a user with no REMITTANCE_* permission at all', async () => {
    renderWithProviders(<RemittanceWorkspacePage />)
    expect(await screen.findByText('You do not have access to this workspace.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Payment Preparation' })).toBeNull()
  })

  it('shows Overview and Ready for Payment, but not Preparation/Authorization, for REMITTANCE_VIEW only', async () => {
    permissions = ['REMITTANCE_VIEW']
    renderWithProviders(<RemittanceWorkspacePage />)
    expect(await screen.findByRole('button', { name: 'Overview' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Ready for Payment' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Payment Register' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Payment Preparation' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Authorization' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Bank Submission' })).toBeNull()
  })

  it('shows Payment Preparation once REMITTANCE_PREPARE is granted (maker)', async () => {
    permissions = ['REMITTANCE_VIEW', 'REMITTANCE_PREPARE']
    renderWithProviders(<RemittanceWorkspacePage />)
    expect(await screen.findByRole('button', { name: 'Payment Preparation' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Authorization' })).toBeNull()
  })

  it('shows Authorization, Bank Submission, and Reconciliation once the checker permissions are granted', async () => {
    permissions = ['REMITTANCE_VIEW', 'REMITTANCE_AUTHORIZE', 'REMITTANCE_BANK_SUBMIT', 'REMITTANCE_RECONCILE']
    renderWithProviders(<RemittanceWorkspacePage />)
    expect(await screen.findByRole('button', { name: 'Authorization' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Bank Submission' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Reconciliation' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Payment Preparation' })).toBeNull()
  })

  it('deep-links to the requested tab via ?tab=', async () => {
    permissions = ['REMITTANCE_VIEW']
    renderWithProviders(<RemittanceWorkspacePage />, '/remittance-workspace?tab=ready')
    const readyButton = await screen.findByRole('button', { name: 'Ready for Payment' })
    expect(readyButton.className).toContain('bg-brand-forest')
  })

  it('falls back to the first permitted tab when the requested tab is not permitted', async () => {
    permissions = ['REMITTANCE_VIEW']
    renderWithProviders(<RemittanceWorkspacePage />, '/remittance-workspace?tab=preparation')
    const overviewButton = await screen.findByRole('button', { name: 'Overview' })
    expect(overviewButton.className).toContain('bg-brand-forest')
  })

  it('surfaces an error state rather than crashing when the backend call fails', async () => {
    permissions = ['REMITTANCE_VIEW']
    mockApi({
      'GET /v1/remittance/ready-for-payment': apiError(500, 'boom'),
      'GET /v1/remittance/batches': [],
    })
    renderWithProviders(<RemittanceWorkspacePage />)
    expect(await screen.findByText('boom')).toBeInTheDocument()
  })

  it('loads Finance-scoped offices and requires an office for a scoped maker', async () => {
    permissions = ['REMITTANCE_VIEW', 'REMITTANCE_PREPARE']
    renderWithProviders(<RemittanceWorkspacePage />, '/remittance-workspace?tab=preparation')
    expect(await screen.findByRole('option', { name: 'Authorized office' })).toBeInTheDocument()
    const create = screen.getByRole('button', { name: 'Create draft batch' })
    expect(create).toBeDisabled()
    await userEvent.selectOptions(screen.getAllByRole('combobox')[0], '1')
    expect(create).toBeEnabled()
    expect(vi.mocked(apiClient.get).mock.calls.some(([path]) => path.includes('post-management'))).toBe(false)
  })

  it('allows an unrestricted selection only for ALL_JCI preparation scope', async () => {
    permissions = ['REMITTANCE_VIEW', 'REMITTANCE_PREPARE']
    mockApi({
      'GET /v1/remittance/lookups/offices': { allJci: true, offices: [] },
      'GET /v1/remittance/batches': [],
    })
    renderWithProviders(<RemittanceWorkspacePage />, '/remittance-workspace?tab=preparation')
    expect(await screen.findByRole('option', { name: 'All authorized offices' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Create draft batch' })).toBeEnabled()
  })

  it('surfaces office lookup failure and blocks batch creation', async () => {
    permissions = ['REMITTANCE_VIEW', 'REMITTANCE_PREPARE']
    mockApi({
      'GET /v1/remittance/lookups/offices': apiError(403, 'Office access denied'),
      'GET /v1/remittance/batches': [],
    })
    renderWithProviders(<RemittanceWorkspacePage />, '/remittance-workspace?tab=preparation')
    expect(await screen.findByText('Office access denied')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Create draft batch' })).toBeDisabled()
  })
})
