import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen } from '@testing-library/react'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { TdsWorkspacePage } from './TdsWorkspacePage'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

let permissions: string[] = []
vi.mock('../../auth/AuthContext', () => ({
  useAuth: () => ({
    me: { employeeCode: 'EMP-1', employeeId: 1, permissions },
    hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)),
  }),
}))

const EMPTY_DASHBOARD = { financeSummary: null, hrSummary: null, employeeSummary: null }

beforeEach(() => {
  vi.clearAllMocks()
  permissions = []
  mockApi({
    'GET /tds-workspace/dashboard': EMPTY_DASHBOARD,
    'GET /payroll/batches': { content: [] },
    'GET /self-service/tax-regime-declaration/status': {
      employeeId: 1, employeeCode: 'EMP-1', financialYear: '2026-2027', assessmentYear: '2027-2028',
      selectedRegime: 'NEW', declared: false, declaredAt: null, remarks: null,
      declarationsOpen: true, opensAt: '2026-04-01T00:00:00Z', deadline: '2026-04-15T23:59:59Z',
    },
  })
})

describe('TDS Workspace - tab visibility', () => {
  it('shows only Dashboard, My Tax Declaration, and My TDS Statement for a plain employee with no TDS permissions', async () => {
    renderWithProviders(<TdsWorkspacePage />)
    await screen.findByText('TDS Workspace')

    expect(screen.getByRole('button', { name: 'Dashboard' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'My Tax Declaration' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'My TDS Statement' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Salary TDS Review' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Employee Declarations' })).toBeNull()
  })

  it('shows Salary TDS Review once TDS_SALARY_VIEW is granted', async () => {
    permissions = ['TDS_SALARY_VIEW']
    renderWithProviders(<TdsWorkspacePage />)
    await screen.findByText('TDS Workspace')

    expect(screen.getByRole('button', { name: 'Salary TDS Review' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Employee Declarations' })).toBeNull()
  })

  it('shows Employee Declarations once TDS_DECLARATION_COMPLIANCE_VIEW is granted', async () => {
    permissions = ['TDS_DECLARATION_COMPLIANCE_VIEW']
    renderWithProviders(<TdsWorkspacePage />)
    await screen.findByText('TDS Workspace')

    expect(screen.getByRole('button', { name: 'Employee Declarations' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Salary TDS Review' })).toBeNull()
  })

  it('deep-links to the requested tab via ?tab=', async () => {
    permissions = ['TDS_SALARY_VIEW']
    mockApi({
      'GET /tds-workspace/dashboard': EMPTY_DASHBOARD,
      'GET /payroll/batches': { content: [] },
    })
    renderWithProviders(<TdsWorkspacePage />, '/tds-workspace?tab=salary-review&batchId=5')
    await screen.findByText('TDS Workspace')

    const salaryReviewButton = screen.getByRole('button', { name: 'Salary TDS Review' })
    expect(salaryReviewButton.className).toContain('bg-brand-forest')
    expect(await screen.findByText('Historical / Bill-Section reconciliation (show)')).toBeInTheDocument()
  })
})
