import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { LeaveEncashmentPage } from './LeaveEncashmentPage'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ employeeId: 1, hasRole: () => false, hasPermission: () => false }) }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

const pool = (over: Record<string, unknown> = {}) => ({ id: 1, leaveTypeId: 2, leaveTypeCode: 'EL', leaveTypeName: 'EL', year: new Date().getFullYear(), creditedDays: 20, usedDays: 0, reservedDays: 0,
  availableDays: 20, updatedAt: '', authorityState: 'UNIFIED_ACTIVE', bufferDays: 0, reservedBufferDays: 0, unifiedAvailableDays: 20, ...over })
const legacy = { id: 1, employeeId: 1, leaveTypeId: 2, leaveTypeCode: 'EL', year: new Date().getFullYear(), openingBalance: 40, creditedDays: 0, availedDays: 0, reservedDays: 0, encashedDays: 0, lapsedDays: 0,
  currentBalance: 40, availableBalance: 40, encashableOpening: 10, encashableCurrent: 10, encashableAvailable: 10, enjoyableAvailable: 30 }

function routes(poolRow: unknown) {
  mockApi({
    'GET /leave-balances/mine': [poolRow],
    'GET /v1/leave-entitlement-balance/mine': [legacy],
    'GET /v1/self-service/leave/encashment/mine': [],
    'POST /v1/self-service/leave/encashment': { id: 9 },
  })
}
const input = () => screen.getByLabelText(/EL Days to Encash/i) as HTMLInputElement

beforeEach(() => vi.clearAllMocks())

describe('Encashment claim visibility and sanction memos', () => {
  it.each([
    ['PENDING', 'PENDING', null, false],
    ['APPROVED', 'PENDING', null, false],
    ['REJECTED', 'PENDING', null, false],
    ['APPROVED', 'REJECTED', null, false],
    ['APPROVED', 'APPROVED', null, true],
    ['APPROVED', 'APPROVED', '2026-11-05T10:00:00Z', false],
  ])('gates the memo for HR=%s Finance=%s withdrawn=%s', async (hrApprovalStatus, financeApprovalStatus, withdrawnAt, canDownload) => {
    mockApi({
      'GET /leave-balances/mine': [pool()],
      'GET /v1/leave-entitlement-balance/mine': [legacy],
      'GET /v1/self-service/leave/encashment/mine': [{
        id: 99, employeeId: 1, elDaysClaimed: 15, encashmentType: 'IN_SERVICE_EL',
        hrApprovalStatus, financeApprovalStatus, withdrawnAt, grossAmount: 1000,
        currentBasicPay: 500, daRateApplied: 50, applicationDate: '2026-11-05',
        createdAt: '2026-11-05', arrearAmount: 0, arrearSettled: false, payrollEligible: false,
      }],
    })
    renderWithProviders(<LeaveEncashmentPage />)
    if (withdrawnAt) {
      expect(await screen.findByText('No encashment claims yet.')).toBeInTheDocument()
      expect(screen.queryByText(/#99 ·/)).not.toBeInTheDocument()
    } else {
      expect(await screen.findByText(/#99 ·/)).toBeInTheDocument()
    }
    expect(screen.queryByRole('button', { name: 'Print / Download Sanction Memo' }) !== null).toBe(canDownload)
  })
})

describe('In-service EL encashment (unified pool, 15 days per request)', () => {
  it('draws on the single statutory EL pool, not the legacy encashable balance', async () => {
    routes(pool({ unifiedAvailableDays: 20 }))
    renderWithProviders(<LeaveEncashmentPage />)
    expect(await screen.findByText('Available Earned Leave (single statutory pool)')).toBeInTheDocument()
    expect(screen.getByText('20.00')).toBeInTheDocument()
    expect(screen.queryByText('Available Encashable EL')).toBeNull()
  })

  it('rejects 14 days and accepts 15 - the minimum is per request', async () => {
    // 40, not 20: CONFIRMED rule E3 (50% max cap) makes a 20-day balance unable to satisfy the 15-day minimum at all (cap would be 10).
    const user = userEvent.setup()
    routes(pool({ unifiedAvailableDays: 40 }))
    renderWithProviders(<LeaveEncashmentPage />)
    await screen.findByText('40.00')
    const submit = screen.getByRole('button', { name: 'Submit Claim' })
    await user.clear(input()); await user.type(input(), '14')
    expect(submit).toBeDisabled()
    await user.clear(input()); await user.type(input(), '15')
    expect(submit).toBeEnabled()
  })

  it('imposes no reserve beyond the 50% cap: exactly the cap may be claimed, but not more', async () => {
    // 40-day balance -> 20-day cap (E3). No further, unstated residual-reserve rule applies on top of that explicit cap.
    const user = userEvent.setup()
    routes(pool({ unifiedAvailableDays: 40 }))
    renderWithProviders(<LeaveEncashmentPage />)
    await screen.findByText('40.00')
    const submit = screen.getByRole('button', { name: 'Submit Claim' })
    await user.clear(input()); await user.type(input(), '20')
    expect(submit).toBeEnabled()
    expect(screen.getByText(/No further reserve is held back beyond that cap/)).toBeInTheDocument()
    await user.clear(input()); await user.type(input(), '20.5')
    expect(submit).toBeDisabled()
    await user.clear(input()); await user.type(input(), '20')
    await user.click(submit)
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/self-service/leave/encashment', expect.objectContaining({ employeeId: 1, elDaysClaimed: 20 })))
  })

  it('blocks a request above 50% of the available balance even though it clears the 15-day minimum', async () => {
    const user = userEvent.setup()
    routes(pool({ unifiedAvailableDays: 40 }))
    renderWithProviders(<LeaveEncashmentPage />)
    await screen.findByText('40.00')
    const submit = screen.getByRole('button', { name: 'Submit Claim' })
    await user.clear(input()); await user.type(input(), '21')
    expect(submit).toBeDisabled()
  })

  it('states the resulting balance rule (pre-encashment balance minus days encashed)', async () => {
    routes(pool())
    renderWithProviders(<LeaveEncashmentPage />)
    expect(await screen.findByText(/your Earned Leave is your current balance minus the days encashed/)).toBeInTheDocument()
  })

  it('blocks submission and explains why for a RECONCILIATION_REQUIRED account', async () => {
    routes(pool({ authorityState: 'RECONCILIATION_REQUIRED' }))
    renderWithProviders(<LeaveEncashmentPage />)
    expect(await screen.findByText(/awaiting statutory reconciliation, so encashment is unavailable/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Submit Claim' })).toBeDisabled()
  })

  it('keeps the legacy encashable balance for a LEGACY account (10 days < 15 minimum blocks submission)', async () => {
    routes(pool({ authorityState: 'LEGACY' }))
    renderWithProviders(<LeaveEncashmentPage />)
    expect(await screen.findByText('Available Encashable EL')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Submit Claim' })).toBeDisabled()
  })
})
