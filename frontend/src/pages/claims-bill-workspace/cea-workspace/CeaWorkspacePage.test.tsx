import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen } from '@testing-library/react'
import { mockApi } from '../../../test/mockApi'
import { renderWithProviders } from '../../../test/renderWithProviders'
import { CeaWorkspacePage } from './CeaWorkspacePage'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('../../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

let permissions: string[] = ['CEA_CLAIM_VIEW', 'CEA_CLAIM_SUBMIT']
vi.mock('../../../auth/AuthContext', () => ({
  useAuth: () => ({
    me: { employeeCode: 'EMP-1', employeeId: 1, permissions },
    hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)),
  }),
}))

const EMPTY_DASHBOARD = { submittedCount: 0, verifiedCount: 0, awaitingPayrollCount: 0, disbursedCount: 0, totalClaimedAmount: 0, totalSanctionedAmount: 0 }

beforeEach(() => {
  vi.clearAllMocks()
  permissions = ['CEA_CLAIM_VIEW', 'CEA_CLAIM_SUBMIT']
  mockApi({
    'GET /self-service/cea-claims/dashboard': EMPTY_DASHBOARD,
    'GET /self-service/cea-claims/my-claims': [],
    'GET /self-service/cea-claims/eligibility': [],
    'GET /admin/cea-claims/dashboard': EMPTY_DASHBOARD,
    'GET /admin/cea-claims': [],
    'GET /admin/cea-claims/pending-verification': [],
    'GET /admin/cea-claims/pending-bill-passing': [],
    'GET /admin/cea-claims/register': { claims: [], totalCount: 0, totalClaimedAmount: 0, totalAdmissibleAmount: 0, totalSanctionedAmount: 0 },
    'GET /offices': { content: [] },
  })
})

describe('CEA Workspace - tab visibility', () => {
  it('shows only Dashboard, Eligibility, Claim Form, and Claim Log for a plain employee', async () => {
    renderWithProviders(<CeaWorkspacePage />)
    await screen.findByText('Children Education Allowance')

    expect(screen.getByRole('button', { name: 'Dashboard' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Employee Eligibility' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Employee Claim Form' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Claim Log & Trail' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'HR Verification' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Finance Sanction' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Claim Register' })).toBeNull()
  })

  it('shows HR Verification, Finance Sanction, and Claim Register once the matching permissions are granted', async () => {
    permissions = ['CEA_HR_VIEW', 'CEA_HR_VERIFY', 'CEA_FINANCE_VIEW', 'CEA_FINANCE_SANCTION', 'CEA_REGISTER_VIEW']
    renderWithProviders(<CeaWorkspacePage />)
    await screen.findByText('Children Education Allowance')

    expect(screen.getByRole('button', { name: 'HR Verification' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Finance Sanction' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Claim Register' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Employee Claim Form' })).toBeNull()
  })

  it('never shows a tab for a technical-administrator session with no CEA permission at all', async () => {
    permissions = []
    renderWithProviders(<CeaWorkspacePage />)
    await screen.findByText('Children Education Allowance')

    expect(screen.queryByRole('button', { name: 'Employee Eligibility' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Employee Claim Form' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'HR Verification' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Finance Sanction' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Claim Register' })).toBeNull()
  })
})
