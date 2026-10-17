import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { mockApi } from '../../../../test/mockApi'
import { pageOf } from '../../../../test/postLookupFixtures'
import { renderWithProviders } from '../../../../test/renderWithProviders'
import type { CpfLoanApplicationResponse, CpfLoanSettlementResponse } from '../../../../types/api'
import { CpfReportsRegistersPage } from './CpfReportsRegistersPage'

vi.mock('../../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

let permissions: string[] = ['CPF_VIEW']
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
  recoveryStatus: 'OVERDUE',
  currentCycleDue: 5000,
  ...over,
})

const settlement = (over: Partial<CpfLoanSettlementResponse> = {}): CpfLoanSettlementResponse => ({
  id: 1,
  receiptVoucherNo: 'CPFL-RCPT/2026-2027/0001',
  loanId: 1,
  loanApplicationNo: 'CPFL/2026-2027/0001',
  employeeId: 101,
  employeeCode: 'EMP-2817',
  employeeName: 'Bijay Sahoo',
  employeeCpfAcNo: '5041',
  finYear: '2026-2027',
  settlementType: 'CASH',
  instrumentOrChallanNo: 'CH-1',
  instrumentDate: '2026-03-01',
  bankRealizationDate: '2026-03-02',
  trustBankAccountCode: 'TB-1',
  principalPaid: 20000,
  interestPaid: 500,
  totalAmountPaid: 20500,
  isEarlyForeclosure: false,
  elapsedMonths: 3,
  originalProjectedInterest: 6000,
  recomputedStatutoryInterest: 5000,
  interestRebateAmount: 1000,
  remarks: null,
  createdAt: '2026-03-02T00:00:00Z',
  ...over,
})

function mockRoutes() {
  mockApi({
    'GET /v1/payroll/trust/loans/all': pageOf([loan()]),
    'GET /v1/payroll/trust/loans/settlements/all': pageOf([settlement()]),
  })
}

beforeEach(() => {
  vi.clearAllMocks()
  permissions = ['CPF_VIEW']
})

describe('CPF Reports & Registers', () => {
  it('defaults to the Loan Register tab and shows the CPF A/c No. as the primary identifier', async () => {
    mockRoutes()
    renderWithProviders(<CpfReportsRegistersPage />)

    const table = await screen.findByRole('table', { name: 'CPF loan register' })
    expect(within(table).getByText('5041')).toBeInTheDocument()
  })

  it('switches to the Overdue / Arrears Register tab and shows the overdue loan', async () => {
    mockRoutes()
    const user = userEvent.setup()
    renderWithProviders(<CpfReportsRegistersPage />)

    await screen.findByRole('table', { name: 'CPF loan register' })
    await user.click(screen.getByRole('button', { name: 'Overdue / Arrears Register' }))

    const table = await screen.findByRole('table', { name: 'Overdue and arrears register' })
    expect(within(table).getByText('5041')).toBeInTheDocument()
    expect(within(table).getByText(/Overdue/)).toBeInTheDocument()
  })

  it('switches to the Settlement Register tab and shows a recorded settlement', async () => {
    mockRoutes()
    const user = userEvent.setup()
    renderWithProviders(<CpfReportsRegistersPage />)

    await screen.findByRole('table', { name: 'CPF loan register' })
    await user.click(screen.getByRole('button', { name: 'Settlement Register' }))

    const table = await screen.findByRole('table', { name: 'Settlement register' })
    expect(within(table).getByText('5041')).toBeInTheDocument()
    expect(within(table).getByText('CPFL-RCPT/2026-2027/0001')).toBeInTheDocument()
  })

  it('switches to the Monthly Recovery Register tab', async () => {
    mockRoutes()
    const user = userEvent.setup()
    renderWithProviders(<CpfReportsRegistersPage />)

    await screen.findByRole('table', { name: 'CPF loan register' })
    await user.click(screen.getByRole('button', { name: 'Monthly Recovery Register' }))

    expect(await screen.findByRole('heading', { name: 'Monthly Recovery Register' })).toBeInTheDocument()
  })
})
