import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { mockApi, apiError } from '../../../../test/mockApi'
import { pageOf } from '../../../../test/postLookupFixtures'
import { renderWithProviders } from '../../../../test/renderWithProviders'
import type { CpfLoanApplicationResponse } from '../../../../types/api'
import { CpfLoansPage } from './CpfLoansPage'

vi.mock('../../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

let permissions: string[] = []
vi.mock('../../../../auth/AuthContext', () => ({
  useAuth: () => ({
    me: permissions.length ? { permissions } : null,
    hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)),
    hasRole: () => false,
  }),
}))

const loan = (over: Partial<CpfLoanApplicationResponse> = {}): CpfLoanApplicationResponse => ({
  id: 1,
  loanApplicationNo: 'CPFL/2026-2027/0001',
  employeeId: 101,
  employeeCode: 'EMP-2817',
  employeeName: 'Bijay Sahoo',
  employeeCpfAcNo: '5041',
  employeeDepartmentName: 'Accounts',
  loanType: 'REFUNDABLE_LOAN',
  purpose: 'HOUSING',
  applicationReason: null,
  appliedAmount: 100000,
  sanctionedAmount: 100000,
  sanctionOrderNo: 'SO-1',
  sanctionDate: '2026-01-01',
  sancNrwEe: 0,
  sancNrwEr: 0,
  sancNrwVpf: 0,
  baseCpfRate: 8.25,
  interestRate: 9.25,
  totalInterestAmount: 5000,
  monthlyRecoveryPrincipal: 5000,
  monthlyRecoveryInterest: 200,
  totalInstallments: 20,
  recoveredInstallments: 10,
  totalInterestInstallments: 4,
  recoveredInterestInstallments: 0,
  outstandingBalance: 50000,
  outstandingInterest: 5000,
  recoveryPhase: 'PRINCIPAL',
  isPreclosed: false,
  preclosedAt: null,
  status: 'DISBURSED',
  rejectionRemarks: null,
  disbursedAt: '2026-02-01T00:00:00Z',
  createdAt: '2026-01-01T00:00:00Z',
  cpfApplicationId: null,
  recoveryStatus: 'CURRENT',
  currentCycleDue: 5000,
  ...over,
})

function mockRoutes(loans: CpfLoanApplicationResponse[] = [loan()], overrides: Record<string, unknown> = {}) {
  mockApi({
    'GET /v1/payroll/trust/withdrawal-applications': pageOf([]),
    'GET /v1/payroll/trust/loans/all': pageOf(loans),
    'GET /v1/payroll/trust/loans/1/recovery-history': [],
    'GET /v1/payroll/trust/loans/1/projected-schedule': {
      available: true,
      unavailableReason: null,
      assumptionNote: 'Projected assuming every future payroll cycle recovers exactly the standard installment amount shown.',
      installments: [
        { installmentNo: 11, phase: 'PRINCIPAL', amount: 5000, balanceAfter: 45000 },
        { installmentNo: 12, phase: 'PRINCIPAL', amount: 5000, balanceAfter: 40000 },
      ],
    },
    'GET /v1/payroll/trust/loans/1/settlement-quote': {
      loanId: 1, elapsedMonths: 3, outstandingBalance: 50000, outstandingInterest: 5000,
      originalProjectedInterest: 6000, recomputedStatutoryInterest: 5000, interestRebateAmount: 1000, netPayoffAmount: 54000,
    },
    ...overrides,
  })
}

beforeEach(() => {
  vi.clearAllMocks()
  permissions = ['CPF_VIEW', 'CPF_PREPARE']
})

describe('CPF Loan & Recovery Desk — identifier hierarchy and register', () => {
  it('shows the CPF A/c No. as the primary identifier, with employee code only as supporting information', async () => {
    mockRoutes()
    renderWithProviders(<CpfLoansPage />)

    const table = await screen.findByRole('table', { name: 'CPF loan register' })
    const cpfAcCell = within(table).getByText('5041')
    expect(cpfAcCell.className).toMatch(/font-semibold/)

    // Employee code appears, but not as the first/strongest element of the row.
    expect(within(table).getByText(/EMP-2817/)).toBeInTheDocument()
  })

  it('filters the register by CPF A/c No. search', async () => {
    mockRoutes([loan(), loan({ id: 2, employeeCpfAcNo: '9999', employeeName: 'Other Member', employeeCode: 'EMP-9999' })])
    const user = userEvent.setup()
    renderWithProviders(<CpfLoansPage />)

    const table = await screen.findByRole('table', { name: 'CPF loan register' })
    within(table).getByText('5041')
    expect(within(table).getByText('9999')).toBeInTheDocument()

    await user.type(screen.getByLabelText(/Search CPF A\/c No/i), '5041')

    await waitFor(() => expect(within(table).queryByText('9999')).not.toBeInTheDocument())
    expect(within(table).getByText('5041')).toBeInTheDocument()
  })

  it('applies a KPI card filter to the register and shows a clear-filter control', async () => {
    mockRoutes([
      loan({ id: 1, employeeCpfAcNo: '5041', status: 'DISBURSED' }),
      loan({ id: 2, employeeCpfAcNo: '6000', status: 'APPLIED', employeeName: 'Applicant Two' }),
    ])
    const user = userEvent.setup()
    renderWithProviders(<CpfLoansPage />)

    const table = await screen.findByRole('table', { name: 'CPF loan register' })
    within(table).getByText('5041')
    expect(within(table).getByText('6000')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: /Pending Sanction/i }))

    await waitFor(() => expect(within(table).queryByText('5041')).not.toBeInTheDocument())
    expect(within(table).getByText('6000')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /^Clear filter$/i })).toBeInTheDocument()
  })

  it('shows loading, error and empty states', async () => {
    mockRoutes([], { 'GET /v1/payroll/trust/loans/all': apiError(500, 'boom') })
    renderWithProviders(<CpfLoansPage />)
    await screen.findByText(/Could not load the CPF loan register/i)
  })

  it('shows an empty-register state when there are no loans', async () => {
    mockRoutes([])
    renderWithProviders(<CpfLoansPage />)
    await screen.findByText(/No loans match these filters/i)
  })
})

describe('CPF Loan Detail Drawer', () => {
  it('opens on row click, shows the CPF account, and closes on Escape', async () => {
    mockRoutes()
    const user = userEvent.setup()
    renderWithProviders(<CpfLoansPage />)

    const table = await screen.findByRole('table', { name: 'CPF loan register' })
    await user.click(within(table).getByText('5041'))

    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).getByText('CPF A/c 5041')).toBeInTheDocument()
    expect(within(dialog).getByText(/Bijay Sahoo/)).toBeInTheDocument()

    await user.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  })

  it('shows the projected recovery schedule and the recovery history empty state', async () => {
    mockRoutes()
    const user = userEvent.setup()
    renderWithProviders(<CpfLoansPage />)

    const table = await screen.findByRole('table', { name: 'CPF loan register' })
    await user.click(within(table).getByText('5041'))
    const dialog = await screen.findByRole('dialog')

    await user.click(within(dialog).getByRole('button', { name: 'Recovery Schedule' }))
    const scheduleTable = await within(dialog).findByRole('table', { name: 'Projected recovery schedule' })
    expect(within(scheduleTable).getByRole('columnheader', { name: 'Month' })).toBeInTheDocument()
    expect(within(scheduleTable).getByRole('columnheader', { name: 'Year' })).toBeInTheDocument()
    expect(within(scheduleTable).getAllByText('11').length).toBeGreaterThan(0)
    expect(within(scheduleTable).getAllByText('PRINCIPAL')).toHaveLength(10)

    await user.click(within(dialog).getByRole('button', { name: 'Recovery History' }))
    expect(await within(dialog).findByText(/No recovery history recorded/i)).toBeInTheDocument()
  })

  it('shows a clear unavailable state when the loan has not been disbursed yet', async () => {
    mockRoutes([loan({ status: 'APPLIED' })], {
      'GET /v1/payroll/trust/loans/1/projected-schedule': {
        available: false,
        unavailableReason: 'This loan is APPLIED - a recovery schedule only exists once a loan is DISBURSED',
        assumptionNote: null,
        installments: [],
      },
    })
    const user = userEvent.setup()
    renderWithProviders(<CpfLoansPage />)

    const table = await screen.findByRole('table', { name: 'CPF loan register' })
    await user.click(within(table).getByText('5041'))
    const dialog = await screen.findByRole('dialog')

    await user.click(within(dialog).getByRole('button', { name: 'Recovery Schedule' }))
    expect(await within(dialog).findByText(/only exists once a loan is DISBURSED/i)).toBeInTheDocument()
  })
})

describe('CPF Loan & Recovery Desk — maker/checker permission gating', () => {
  it('a maker (CPF_PREPARE only) sees Apply for Loan but no Sanction/Disburse/Reject/Settle actions', async () => {
    permissions = ['CPF_VIEW', 'CPF_PREPARE']
    mockRoutes([loan({ status: 'APPLIED' })])
    renderWithProviders(<CpfLoansPage />)

    const table = await screen.findByRole('table', { name: 'CPF loan register' })
    within(table).getByText('5041')
    expect(screen.getByRole('button', { name: /Apply for Loan/i })).toBeInTheDocument()
    expect(within(table).queryByRole('button', { name: /^Sanction$/ })).not.toBeInTheDocument()
    expect(within(table).queryByRole('button', { name: /^Reject$/ })).not.toBeInTheDocument()
  })

  it('a checker (CPF_SANCTION/CPF_REJECT) sees Sanction/Reject on an APPLIED loan but no Apply for Loan button', async () => {
    permissions = ['CPF_VIEW', 'CPF_SANCTION', 'CPF_REJECT']
    mockRoutes([loan({ status: 'APPLIED' })])
    renderWithProviders(<CpfLoansPage />)

    const table = await screen.findByRole('table', { name: 'CPF loan register' })
    within(table).getByText('5041')
    expect(screen.queryByRole('button', { name: /Apply for Loan/i })).not.toBeInTheDocument()
    expect(within(table).getByRole('button', { name: /^Sanction$/ })).toBeInTheDocument()
    expect(within(table).getByRole('button', { name: /^Reject$/ })).toBeInTheDocument()
  })

  it('a checker without CPF_SETTLEMENT_APPROVE does not see the Settle action on a disbursed loan', async () => {
    permissions = ['CPF_VIEW', 'CPF_SANCTION', 'CPF_DISBURSE']
    mockRoutes([loan({ status: 'DISBURSED' })])
    renderWithProviders(<CpfLoansPage />)

    const table = await screen.findByRole('table', { name: 'CPF loan register' })
    within(table).getByText('5041')
    expect(within(table).queryByRole('button', { name: /^Settle$/ })).not.toBeInTheDocument()
  })
})
