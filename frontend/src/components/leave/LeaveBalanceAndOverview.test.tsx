import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { LeaveBalanceSplitCard } from './LeaveBalanceSplitCard'
import { LeaveOverviewCard, encashmentState } from './LeaveOverviewCard'
import { LeaveSourceTrace } from './LeaveSourceTrace'
import type { ServiceBookEventResponse } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

const bal = (code: string, over: Record<string, unknown> = {}) => ({ id: 1, leaveTypeId: 1, leaveTypeCode: code, leaveTypeName: code, year: 2026, creditedDays: 20, usedDays: 4, reservedDays: 2, availableDays: 14, updatedAt: '',
  authorityState: 'LEGACY', bufferDays: 0, reservedBufferDays: 0, unifiedAvailableDays: 14, ...over })
const split = { id: 1, employeeId: 1, leaveTypeId: 1, leaveTypeCode: 'EL', year: 2026, openingBalance: 30, creditedDays: 0, availedDays: 0, reservedDays: 0, encashedDays: 0, lapsedDays: 0, currentBalance: 30,
  availableBalance: 30, encashableOpening: 10, encashableCurrent: 10, encashableAvailable: 7, enjoyableAvailable: 23 }

beforeEach(() => vi.clearAllMocks())

describe('Leave balance card (unified vs legacy)', () => {
  it('shows ONE statutory EL pool for a UNIFIED_ACTIVE account and never the encashable/enjoyable split', async () => {
    mockApi({
      'GET /v1/leave-entitlement-balance/mine': [split],
      'GET /leave-balances/mine': [bal('EL', { authorityState: 'UNIFIED_ACTIVE', unifiedAvailableDays: 41.5, reservedDays: 5, reservedBufferDays: 1 }), bal('HPL')],
    })
    renderWithProviders(<LeaveBalanceSplitCard year={2026} />)
    expect(await screen.findByText('41.50')).toBeInTheDocument()
    expect(screen.queryByText('Encashable EL')).toBeNull()
    expect(screen.queryByText('Enjoyable EL')).toBeNull()
    expect(screen.getByText('EL held by pending requests').nextSibling).toHaveTextContent('6.00')
    expect(screen.getByText(/single statutory pool/)).toBeInTheDocument()
  })

  it('keeps the legacy split only for a LEGACY account', async () => {
    mockApi({ 'GET /v1/leave-entitlement-balance/mine': [split], 'GET /leave-balances/mine': [bal('EL'), bal('HPL')] })
    renderWithProviders(<LeaveBalanceSplitCard year={2026} />)
    expect(await screen.findByText('Encashable EL')).toBeInTheDocument()
    expect(screen.getByText('Enjoyable EL')).toBeInTheDocument()
  })

  it('does not present a balance as authoritative for a RECONCILIATION_REQUIRED account', async () => {
    mockApi({ 'GET /v1/leave-entitlement-balance/mine': [split], 'GET /leave-balances/mine': [bal('EL', { authorityState: 'RECONCILIATION_REQUIRED' }), bal('HPL')] })
    renderWithProviders(<LeaveBalanceSplitCard year={2026} />)
    expect(await screen.findByText(/awaiting statutory reconciliation/)).toBeInTheDocument()
  })
})

describe('Employee Leave overview', () => {
  it('summarises pending applications, the next sanctioned leave and the latest encashment claim', async () => {
    const future = new Date(Date.now() + 10 * 86400000).toISOString().slice(0, 10)
    const farther = new Date(Date.now() + 20 * 86400000).toISOString().slice(0, 10)
    mockApi({
      'GET /leave-applications/mine': { total: 3, items: [
        { applicationNumber: 'LV-1', applicationType: 'CL', startDate: future, endDate: future, status: 'PENDING_APPROVAL' },
        { applicationNumber: 'LV-2', applicationType: 'EL', startDate: farther, endDate: farther, status: 'APPROVED' },
        { applicationNumber: 'LV-3', applicationType: 'EL', startDate: future, endDate: future, status: 'APPROVED' },
      ] },
      'GET /v1/self-service/leave/encashment/mine': [{ id: 1, elDaysClaimed: 15, hrApprovalStatus: 'APPROVED', financeApprovalStatus: 'PENDING' }],
    })
    renderWithProviders(<LeaveOverviewCard onOpenAccount={() => {}} />)
    await waitFor(() => expect(screen.getByTestId('overview-pending')).toHaveTextContent('1'))
    expect(screen.getByTestId('overview-upcoming')).toHaveTextContent('EL')
    expect(await screen.findByText('With Finance')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'My Leave Account' })).toBeInTheDocument()
  })

  it('maps two-gate encashment approvals to a plain status', () => {
    expect(encashmentState({ hrApprovalStatus: 'PENDING', financeApprovalStatus: 'PENDING' }).label).toBe('With HR')
    expect(encashmentState({ hrApprovalStatus: 'APPROVED', financeApprovalStatus: 'APPROVED' }).label).toBe('Sanctioned')
    expect(encashmentState({ hrApprovalStatus: 'REJECTED', financeApprovalStatus: 'PENDING' }).tone).toBe('danger')
  })
})

describe('Service Book Leave source trace', () => {
  const ev = (over: Partial<ServiceBookEventResponse>): ServiceBookEventResponse => ({ id: 1, eventDate: '2026-09-01', eventType: 'EARNED_LEAVE_ENCASHABLE', orderNumber: null, orderDate: null, departmentName: null,
    designationTitle: null, regionalOfficeName: null, basicPay: null, daysEncashed: null, daRate: null, grossAmount: null, eventDescription: null, remarks: null, isMigrated: false, ...over })

  it('renders nothing for a non-Leave entry', () => {
    const { container } = renderWithProviders(<LeaveSourceTrace event={ev({})} />)
    expect(container).toBeEmptyDOMElement()
  })
  it('renders the business chain for an original encashment', () => {
    renderWithProviders(<LeaveSourceTrace event={ev({ leaveSourceType: 'IN_SERVICE_EL_ENCASHMENT', leaveSourceId: 12, leaveLedgerEntryId: 700, leaveFinancialEventId: 800 })} />)
    expect(screen.getByTestId('leave-source-trace')).toHaveTextContent('ELE-12')
    expect(screen.getByTestId('leave-source-trace')).toHaveTextContent('Statutory ledger entry #700')
    expect(screen.queryByText(/FINANCIAL ONLY/)).toBeNull()
  })
  it('flags an arrear entry as financial only (never another Leave debit)', () => {
    renderWithProviders(<LeaveSourceTrace event={ev({ leaveSourceType: 'TERMINAL_LEAVE_ENCASHMENT', leaveSourceId: 4, leaveFinancialEventId: 9, leaveRevisionId: 33 })} />)
    expect(screen.getByText(/FINANCIAL ONLY - no leave debit/)).toBeInTheDocument()
    expect(screen.getByTestId('leave-source-trace')).toHaveTextContent('TSE-4')
  })
})
