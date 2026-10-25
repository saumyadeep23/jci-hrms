import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import type {
  CpfApplicationResponse,
  CpfLoanApplicationResponse,
  CpfWithdrawalPurposeResponse,
  EmployeeResponse,
  JciEccsLoanProductEmployeeViewResponse,
  JciEccsLoanRequestResponse,
  JciEccsLoanResponse,
} from '../../types/api'
import { LoansPage } from './LoansPage'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

vi.mock('../../auth/AuthContext', () => ({
  useAuth: () => ({
    employeeId: 101,
    me: { permissions: [] },
    hasPermission: () => false,
    hasRole: () => false,
  }),
}))

const employee: EmployeeResponse = {
  id: 101,
  employeeCode: 'EMP-0101',
  cpfAcNo: 'CPF0101',
  uanNo: null,
  salutation: 'MR',
  firstName: 'Test',
  middleName: null,
  lastName: 'Employee',
  fullName: 'Test Employee',
  gender: 'MALE',
  dateOfBirth: '1990-01-01',
  maritalStatus: 'SINGLE',
  bloodGroup: null,
  nationality: 'Indian',
  motherTongue: null,
  panNumber: 'ABCDE1234F',
  aadhaarRefNumber: null,
  personalEmail: 'test@example.com',
  officialEmail: null,
  phone: '9999999999',
  officialMobile: null,
  dateOfJoining: '2015-01-01',
  departmentId: 1,
  departmentName: 'IT',
  designationId: 1,
  designationTitle: 'Officer',
  roId: null,
  roName: null,
  dpcId: null,
  dpcName: null,
  payScaleId: null,
  payScaleGrade: null,
  status: 'ACTIVE',
  geofenceExempted: false,
  officeType: null,
  createdAt: '2015-01-01T00:00:00Z',
  updatedAt: '2015-01-01T00:00:00Z',
  employmentCategory: 'REGULAR',
  superannuationDate: null,
  postId: null,
  postCode: null,
  postTitle: null,
  isNpsEligible: true,
  isEpsEligible: false,
  isEpsHigherPensionEligible: false,
  pranNumber: null,
  religionId: null,
  religionCode: null,
  religionLabel: null,
  nationalMinorityClassification: null,
  heightFeet: null,
  heightInches: null,
  serviceBookNumber: null,
  motherLanguageId: null,
  motherLanguageLabel: null,
  personalMarkOfIdentification: null,
}

const cpfLoan: CpfLoanApplicationResponse = {
  id: 1,
  loanApplicationNo: 'CPFL/2026-2027/0001',
  employeeId: 101,
  employeeCode: 'EMP-0101',
  employeeName: 'Test Employee',
  employeeCpfAcNo: 'CPF0101',
  employeeDepartmentName: 'IT',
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
}

const jciEccsLoan: JciEccsLoanResponse = {
  id: 2,
  loanIssueId: 'TE-000002',
  memberId: 1,
  productCode: 'TERM',
  sanctionDate: '2026-01-01',
  disbursementDate: '2026-01-01',
  disbursementCycleCode: '2026-01',
  sanctionedAmount: 120000,
  disbursedAmount: 120000,
  tenureMonths: 12,
  annualInterestRate: 9,
  monthlyPrincipalInstallment: 10000,
  outstandingPrincipal: 60000,
  status: 'ACTIVE',
  parentLoanId: null,
  restructuringCount: 0,
  topupCount: 0,
}

const cpfApplication: CpfApplicationResponse = {
  id: 'a1',
  applicationNumber: 'CPFA-0001',
  employeeCode: 'EMP-0101',
  purposeCode: 'HOUSING_LOAN_REPAYMENT',
  ruleVersionId: 'r1',
  ruleVersionTag: 'v1',
  status: 'APPLIED',
  appliedAmount: 50000,
  eligibleAmount: 80000,
  sanctionedAmount: null,
  tenureMonths: null,
  calculatedEmi: null,
  calculationTrace: '',
  submittedDocuments: '[]',
  createdAt: '2026-03-01T00:00:00Z',
  sanctionedAt: null,
  disbursedAt: null,
  linkedLoanId: null,
}

const jciEccsRequest: JciEccsLoanRequestResponse = {
  id: 5,
  requestNo: 'JLR-000005',
  employeeId: 101,
  employeeCode: 'EMP-0101',
  employeeName: 'Test Employee',
  requestType: 'NEW_LOAN',
  productCode: 'EMERGENCY',
  targetLoanId: null,
  targetLoanIssueId: null,
  requestedAmount: 30000,
  requestedTenureMonths: 6,
  reason: 'Medical',
  status: 'PENDING',
  resultingLoanId: null,
  resultingLoanIssueId: null,
  submittedByEmployeeId: 101,
  submittedAt: '2026-03-05T00:00:00Z',
  reviewedByEmployeeId: null,
  reviewedAt: null,
  reviewRemarks: null,
  effectiveDate: null,
  version: 0,
}

const purposes: CpfWithdrawalPurposeResponse[] = [
  { id: 'p1', code: 'HOUSING_LOAN_REPAYMENT', name: 'Housing Loan Repayment', description: null, typeCode: 'REFUNDABLE', active: true },
]

const jciEccsProducts: JciEccsLoanProductEmployeeViewResponse[] = [
  { productCode: 'TERM', productName: 'Term Loan', maxAmount: 500000, maxTenureMonths: 60, topupAllowed: true, topupMinRepaidPct: 60, annualInterestRate: 9 },
]

function mockRoutes() {
  mockApi({
    'GET /v1/payroll/trust/loans/employee/101': [cpfLoan],
    'GET /jcieccs/loans/employee/101': [jciEccsLoan],
    'GET /employees/101': employee,
    'GET /v1/payroll/trust/withdrawal-applications/employee/EMP-0101': [cpfApplication],
    'GET /jcieccs/loan-requests/mine': [jciEccsRequest],
    'GET /v1/payroll/trust/withdrawal-masters/purposes/active': purposes,
    'GET /jcieccs/loan-masters/employee-view': jciEccsProducts,
  })
}

beforeEach(() => {
  vi.clearAllMocks()
  mockRoutes()
})

describe('LoansPage - merged Loans & Advances dashboard', () => {
  it('defaults to My Loans and shows both CPF and JCIECCS loans', async () => {
    renderWithProviders(<LoansPage />)

    expect(await screen.findByText('CPFL/2026-2027/0001')).toBeInTheDocument()
    expect(screen.getByText('TE-000002')).toBeInTheDocument()
  })

  it('filters My Loans to a single scheme', async () => {
    const user = userEvent.setup()
    renderWithProviders(<LoansPage />)
    await screen.findByText('CPFL/2026-2027/0001')

    await user.click(screen.getByRole('button', { name: 'JCIECCS' }))
    expect(screen.getByText('TE-000002')).toBeInTheDocument()
    expect(screen.queryByText('CPFL/2026-2027/0001')).not.toBeInTheDocument()
  })

  it('switches to Check Eligibility & Apply and offers both schemes', async () => {
    const user = userEvent.setup()
    renderWithProviders(<LoansPage />)
    await screen.findByText('CPFL/2026-2027/0001')

    await user.click(screen.getByRole('button', { name: 'Check Eligibility & Apply' }))
    expect(await screen.findByRole('button', { name: 'CPF Trust' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'JCIECCS' })).toBeInTheDocument()
  })

  it('shows both CPF applications and JCIECCS requests in My Applications', async () => {
    const user = userEvent.setup()
    renderWithProviders(<LoansPage />)
    await screen.findByText('CPFL/2026-2027/0001')

    await user.click(screen.getByRole('button', { name: 'My Applications' }))
    expect(await screen.findByText('CPFA-0001')).toBeInTheDocument()
    expect(screen.getByText('JLR-000005')).toBeInTheDocument()
  })

  it('preselects CPF when opened via ?tab=apply&scheme=CPF (the retired simulator route redirects here)', async () => {
    renderWithProviders(<LoansPage />, '/loans?tab=apply&scheme=CPF')

    await waitFor(() => expect(screen.getByRole('button', { name: 'Check Eligibility & Apply' })).toHaveClass('bg-brand-forest'))
    expect(await screen.findByRole('button', { name: 'CPF Trust' })).toHaveClass('bg-brand-forest')
  })
})
