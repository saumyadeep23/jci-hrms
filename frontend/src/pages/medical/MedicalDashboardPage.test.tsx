import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiError, mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { MedicalDashboardPage } from './MedicalDashboardPage'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

let permissions: string[] = []
vi.mock('../../auth/AuthContext', () => ({
  useAuth: () => ({ me: { employeeCode: 'EMP-1', permissions }, hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)) }),
}))

beforeEach(() => { vi.clearAllMocks(); permissions = [] })

describe('MED-10: role-specific Medical dashboards', () => {
  it('shows the employee tile with real counts and calls back when a stat is clicked', async () => {
    mockApi({
      'GET /dashboard/employee/EMP-1': { draftCount: 2, submittedCount: 1, verifiedByHrCount: 0, approvedByFinanceCount: 3, rejectedCount: 0, paymentReadyCount: 1 },
      'GET /dashboard/director-finance': apiError(403, 'Not the current Director Finance'),
      'GET /dashboard/managing-director': apiError(403, 'Not the current Managing Director'),
    })
    const onNavigateToTab = vi.fn()
    const user = userEvent.setup()
    renderWithProviders(<MedicalDashboardPage onNavigateToTab={onNavigateToTab} />)

    expect(await screen.findByText('2')).toBeInTheDocument() // draft count
    await user.click(screen.getByText('2'))
    expect(onNavigateToTab).toHaveBeenCalledWith('claims')
  })

  it('never shows the Bill Section or Finance tiles without the matching permission', async () => {
    mockApi({
      'GET /dashboard/employee/EMP-1': { draftCount: 0, submittedCount: 0, verifiedByHrCount: 0, approvedByFinanceCount: 0, rejectedCount: 0, paymentReadyCount: 0 },
      'GET /dashboard/director-finance': apiError(403, 'Not the current Director Finance'),
      'GET /dashboard/managing-director': apiError(403, 'Not the current Managing Director'),
    })
    renderWithProviders(<MedicalDashboardPage onNavigateToTab={vi.fn()} />)

    await screen.findByText('My Medical Claims')
    expect(screen.queryByText('Bill Section Queue')).toBeNull()
    expect(screen.queryByText('Finance Queue')).toBeNull()
  })

  it('shows the real backend refusal for Director Finance / Managing Director instead of a fabricated zero count', async () => {
    mockApi({
      'GET /dashboard/employee/EMP-1': { draftCount: 0, submittedCount: 0, verifiedByHrCount: 0, approvedByFinanceCount: 0, rejectedCount: 0, paymentReadyCount: 0 },
      'GET /dashboard/director-finance': apiError(403, 'You are not the current Director Finance'),
      'GET /dashboard/managing-director': apiError(403, 'You are not the current Managing Director'),
    })
    renderWithProviders(<MedicalDashboardPage onNavigateToTab={vi.fn()} />)

    expect(await screen.findByText(/You are not the current Director Finance/)).toBeInTheDocument()
    expect(await screen.findByText(/You are not the current Managing Director/)).toBeInTheDocument()
    expect(screen.queryByText('Awaiting concurrence')).toBeNull()
    expect(screen.queryByText('Awaiting approval')).toBeNull()
  })

  it('shows Bill Section and Finance tiles with their own counts once permitted', async () => {
    permissions = ['MEDICAL_CLAIM_BILL_SECTION_VIEW', 'MEDICAL_CLAIM_FINANCE_VIEW']
    mockApi({
      'GET /dashboard/employee/EMP-1': { draftCount: 0, submittedCount: 0, verifiedByHrCount: 0, approvedByFinanceCount: 0, rejectedCount: 0, paymentReadyCount: 0 },
      'GET /dashboard/bill-section': { pendingReceiptCount: 4, awaitingDecisionCount: 2, returnedByFinanceCount: 1 },
      'GET /dashboard/finance': { pendingExaminationCount: 3, underExaminationCount: 1, returnedToBillSectionCount: 0 },
      'GET /dashboard/director-finance': apiError(403, 'Not the current Director Finance'),
      'GET /dashboard/managing-director': apiError(403, 'Not the current Managing Director'),
    })
    renderWithProviders(<MedicalDashboardPage onNavigateToTab={vi.fn()} />)

    expect(await screen.findByText('Bill Section Queue')).toBeInTheDocument()
    expect(await screen.findByText('4')).toBeInTheDocument()
    expect(screen.getByText('Finance Queue')).toBeInTheDocument()
    expect(await screen.findByText('3')).toBeInTheDocument()
  })
})
