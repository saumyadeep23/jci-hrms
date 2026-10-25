import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiError, mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { MedicalWorkspacePage } from './MedicalWorkspacePage'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

let permissions: string[] = ['MEDICAL_CLAIM_SUBMIT', 'MEDICAL_RATE_ELIGIBILITY_VIEW']
vi.mock('../../auth/AuthContext', () => ({
  useAuth: () => ({
    me: { employeeCode: 'EMP-1', employeeId: 1, permissions },
    hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)),
  }),
}))

beforeEach(() => {
  vi.clearAllMocks()
  permissions = ['MEDICAL_CLAIM_SUBMIT', 'MEDICAL_RATE_ELIGIBILITY_VIEW']
  mockApi({
    'GET /medical-claims/portal/employee/EMP-1/claims': [],
    'GET /employees/1/dependents': [],
    'GET /dashboard/employee/EMP-1': { draftCount: 0, submittedCount: 0, verifiedByHrCount: 0, approvedByFinanceCount: 0, rejectedCount: 0, paymentReadyCount: 0 },
    'GET /dashboard/director-finance': apiError(403, 'Not authorized'),
    'GET /dashboard/managing-director': apiError(403, 'Not authorized'),
  })
})

describe('Medical Bill Workspace - tab visibility', () => {
  it('shows only Dashboard, My Medical Claims, Eligibility, and the authority tab for a plain employee', async () => {
    renderWithProviders(<MedicalWorkspacePage />)
    await screen.findByText('Medical Bill Workspace')

    expect(screen.getByRole('button', { name: 'Dashboard' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'My Medical Claims' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Check My Eligibility' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Director Finance / Managing Director' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Policy & Rate Masters' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Bill Section' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Finance' })).toBeNull()
  })

  it('shows the Bill Section, Finance, and Policy tabs once the matching permissions are granted', async () => {
    permissions = [
      'MEDICAL_CLAIM_SUBMIT', 'MEDICAL_RATE_ELIGIBILITY_VIEW', 'MEDICAL_RATE_MASTER_VIEW',
      'MEDICAL_CLAIM_BILL_SECTION_VIEW', 'MEDICAL_CLAIM_FINANCE_VIEW',
    ]
    mockApi({
      'GET /medical-claims/portal/employee/EMP-1/claims': [],
      'GET /employees/1/dependents': [],
      'GET /dashboard/employee/EMP-1': { draftCount: 0, submittedCount: 0, verifiedByHrCount: 0, approvedByFinanceCount: 0, rejectedCount: 0, paymentReadyCount: 0 },
      'GET /dashboard/bill-section': { pendingReceiptCount: 2, awaitingDecisionCount: 1, returnedByFinanceCount: 0 },
      'GET /dashboard/finance': { pendingExaminationCount: 1, underExaminationCount: 0, returnedToBillSectionCount: 0 },
      'GET /dashboard/director-finance': apiError(403, 'Not authorized'),
      'GET /dashboard/managing-director': apiError(403, 'Not authorized'),
    })
    renderWithProviders(<MedicalWorkspacePage />)
    await screen.findByText('Medical Bill Workspace')

    expect(screen.getByRole('button', { name: 'Policy & Rate Masters' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Bill Section' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Finance' })).toBeInTheDocument()
  })

  it('switches tabs when a dashboard stat is clicked', async () => {
    const user = userEvent.setup()
    renderWithProviders(<MedicalWorkspacePage />)
    await screen.findByText('Medical Bill Workspace')

    await user.click(await screen.findByRole('button', { name: 'Go to My Medical Claims' }))
    expect(await screen.findByRole('heading', { name: 'My Medical Claims' })).toBeInTheDocument()
  })
})
