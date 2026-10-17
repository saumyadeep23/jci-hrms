import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiError, mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { LeaveRoutingModal } from './LeaveRoutingModal'
import { ElLedgerModal } from './ElLedgerModal'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

const application = { id: 50, employeeId: 5, employeeCode: 'EMP-5', leaveTypeId: 1, leaveTypeCode: 'EL', startDate: '2027-03-01', endDate: '2027-03-05', totalDays: 5, status: 'PENDING_APPROVAL',
  workflowStage: 'RECOMMENDED', reason: 'family', currentAssignedToName: 'Officer B', currentAssignedToDesignation: 'GM', createdAt: '2027-02-20T00:00:00Z', employeeName: 'Asha' }
const history = [{ id: 1, actionType: 'SUBMIT', actionBy: 'Asha', actionByDesignation: 'Manager', forwardedTo: null, remarks: null, actionAt: '2027-02-20T00:00:00Z' }]
const loHistory = { assignments: [{ id: 3, leaveApplicationId: 50, linkOfficerEmployeeId: 9, linkOfficerName: 'Ravi Kumar', selectedByEmployeeId: 2, effectiveFrom: '2027-03-01', effectiveTo: '2027-03-05', status: 'ACTIVE',
  intimationStatus: 'SENT', intimatedAt: null, acknowledgedAt: '2027-02-25T00:00:00Z', conflictSummary: null, supersedesId: null, supersededById: null, endReason: null }],
  events: [{ assignmentId: 3, eventType: 'ASSIGNED', actorEmployeeId: 2, detail: 'Link Officer E-9', at: '2027-02-22T00:00:00Z' }] }

beforeEach(() => vi.clearAllMocks())

describe('Leave routing modal', () => {
  it('shows the Link Officer in its own section, never as a step of the routing timeline', async () => {
    mockApi({ 'GET /leave-applications/50': application, 'GET /v1/leaves/50/routing-history': history, 'GET /v1/leave-workbench/leaves/50/link-officer/history': loHistory })
    renderWithProviders(<LeaveRoutingModal applicationId={50} onClose={() => {}} />)
    const heading = await screen.findByText('Link Officer (work-continuity cover)')
    expect(screen.getByText(/Not part of the sanction route/)).toBeInTheDocument()
    const timeline = document.querySelector('ol')!
    expect(within(timeline as HTMLElement).queryByText(/Ravi Kumar/)).toBeNull()
    expect(heading.closest('div')).toHaveTextContent(/Ravi Kumar/)
    expect(heading.closest('div')).toHaveTextContent(/acknowledged/)
  })

  it('is silently absent when the viewer may not see the Link Officer information', async () => {
    mockApi({ 'GET /leave-applications/50': application, 'GET /v1/leaves/50/routing-history': history, 'GET /v1/leave-workbench/leaves/50/link-officer/history': apiError(403, 'no') })
    renderWithProviders(<LeaveRoutingModal applicationId={50} onClose={() => {}} />)
    await screen.findByText(/Application #50|Routing History/)
    expect(screen.queryByText('Link Officer (work-continuity cover)')).toBeNull()
  })

  it('adds the decision-support panel only in workbench review mode', async () => {
    mockApi({ 'GET /leave-applications/50': application, 'GET /v1/leaves/50/routing-history': history, 'GET /v1/leave-workbench/leaves/50/link-officer/history': loHistory, 'GET /leave-ledger-entries': [] })
    renderWithProviders(<LeaveRoutingModal applicationId={50} decisionSupport onClose={() => {}} />)
    expect(await screen.findByText('Current application')).toBeInTheDocument()
    expect(screen.getByTestId('unit-availability-unavailable')).toBeInTheDocument()
  })
})

describe('My Leave Account (statutory ledger, read-only)', () => {
  const entry = (id: number, date: string, delta: number, source: string) => ({ id, employeeId: 1, employeeCode: 'E', leaveTypeId: 1, leaveTypeCode: 'EL', entryDate: date, deltaDays: delta, description: source, source, relatedDailyAttendanceId: null, relatedLeaveApplicationId: null, createdAt: '' })
  const pool = (code: string, over = {}) => ({ id: 1, leaveTypeId: 1, leaveTypeCode: code, leaveTypeName: code, year: new Date().getFullYear(), creditedDays: 30, usedDays: 15, reservedDays: 0, availableDays: 15, updatedAt: '',
    authorityState: 'UNIFIED_ACTIVE', bufferDays: 0, reservedBufferDays: 0, unifiedAvailableDays: 15, ...over })

  it('presents the unified pool and the full statutory transaction vocabulary (debit, encashment, reversal) with a running balance, and no edit controls', async () => {
    mockApi({
      'GET /leave-balances/mine': [pool('EL'), pool('HPL')],
      'GET /v1/leave-entitlement-balance/by-employee': [],
      'GET /leave-ledger-entries': [entry(1, '2027-01-01', 30, 'EL_SEMI_ANNUAL_ACCRUAL'), entry(2, '2027-02-01', -10, 'EL_AVAILMENT_DEBIT'), entry(3, '2027-03-01', -15, 'EL_ENCASHMENT_DEBIT'), entry(4, '2027-03-05', 15, 'EL_ENCASHMENT_REVERSAL')],
      'GET /v1/admin/leave/encashment/by-employee': [],
    })
    renderWithProviders(<ElLedgerModal self employeeId={1} employeeLabel="me" onClose={() => {}} />)
    expect(await screen.findByText('Available (single statutory pool)')).toBeInTheDocument()
    expect(screen.getByText('Encashment Reversal (linked correction)')).toBeInTheDocument()
    expect(screen.getByText('EL Availed (Leave Debit)')).toBeInTheDocument()
    expect(screen.getByText('Encashment Debit')).toBeInTheDocument()
    expect(screen.queryByText('Available (Encashable)')).toBeNull()
    expect(screen.queryByRole('textbox')).toBeNull()
    expect(screen.queryByRole('button', { name: /edit|adjust|save/i })).toBeNull()
  })

  it('switches to the HPL ledger for the same employee (Commuted Leave HPL debits live there)', async () => {
    const user = userEvent.setup()
    mockApi({
      'GET /leave-balances/mine': [pool('EL'), pool('HPL', { unifiedAvailableDays: 10 })],
      'GET /v1/leave-entitlement-balance/by-employee': [],
      'GET /leave-ledger-entries': (config?: { params?: Record<string, unknown> }) => (config?.params?.leaveTypeCode === 'HPL' ? [{ ...entry(9, '2027-02-01', -10, 'COMMUTED_LEAVE_HPL_DEBIT'), leaveTypeCode: 'HPL' }] : []),
      'GET /v1/admin/leave/encashment/by-employee': [],
    })
    renderWithProviders(<ElLedgerModal self employeeId={1} employeeLabel="me" onClose={() => {}} />)
    await user.click(await screen.findByRole('button', { name: 'Half Pay Leave' }))
    expect(await screen.findByText('Commuted Leave (HPL Debit)')).toBeInTheDocument()
  })

  it('does not include a withdrawn encashment application in the active hold total or ledger rows', async () => {
    const legacyElBalance = {
      id: 1, employeeId: 1, leaveTypeId: 1, leaveTypeCode: 'EL', year: new Date().getFullYear(),
      openingBalance: 245, creditedDays: 0, availedDays: 0, reservedDays: 0, encashedDays: 0, lapsedDays: 0,
      currentBalance: 245, availableBalance: 230, encashableOpening: 245, encashableCredited: 0,
      encashableAvailed: 0, encashableReserved: 15, encashableEncashed: 0, encashableCurrent: 245,
      encashableAvailable: 230, enjoyableOpening: 0, enjoyableCredited: 0, enjoyableAvailed: 0,
      enjoyableReserved: 0, enjoyableCurrent: 0, enjoyableAvailable: 0,
    }
    const application = (id: number, withdrawnAt: string | null) => ({
      id, employeeId: 1, employeeCode: 'E-1', fullName: 'Asha', designation: null, currentBasicPay: null,
      encashmentType: 'IN_SERVICE_EL', elDaysClaimed: 15, hplDaysClaimed: 0,
      hrApprovalStatus: 'PENDING', hrApprovedByEmployeeId: null, hrApprovedAt: null, hrRemarks: null,
      financeApprovalStatus: 'PENDING', financeApprovedByEmployeeId: null, financeApprovedAt: null, financeRemarks: null,
      payrollEligible: false, serviceBookEntryId: null, daRateApplied: null, daEffectiveDate: null, grossAmount: null,
      arrearSettled: false, arrearAmount: 0, arrearDaRateDiff: 0, payrollCycleYear: null, payrollCycleMonth: null,
      payrollProcessed: false, arrearPayrollCycleYear: null, arrearPayrollCycleMonth: null,
      applicationDate: '2027-03-01T00:00:00Z', createdAt: '2027-03-01T00:00:00Z', updatedAt: '2027-03-01T00:00:00Z',
      withdrawnAt, withdrawalReason: withdrawnAt ? 'Replaced by a new application' : null,
    })
    mockApi({
      'GET /v1/leave-entitlement-balance/by-employee': [legacyElBalance],
      'GET /leave-ledger-entries': [],
      'GET /v1/admin/leave/encashment/by-employee': [application(18, '2027-03-02T00:00:00Z'), application(19, null)],
    })
    renderWithProviders(<ElLedgerModal employeeId={1} employeeLabel="Asha" onClose={() => {}} />)

    expect(await screen.findByText('Under Process (Hold)')).toBeInTheDocument()
    expect(screen.getByText('15.00')).toBeInTheDocument()
    expect(screen.getByText(/Claim #19/)).toBeInTheDocument()
    expect(screen.queryByText(/Claim #18/)).toBeNull()
  })
})
