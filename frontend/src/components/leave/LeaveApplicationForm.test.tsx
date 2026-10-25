import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import { apiError, mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { LeaveApplicationForm } from './LeaveApplicationForm'
import type { LeaveApplicationResponse } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

const draft = { id: 50, employeeId: 5, leaveTypeId: 1, startDate: '2027-03-01', endDate: '2027-03-02',
  leaveSession: 'FULL_DAY', reason: 'Family visit', status: 'DRAFT' } as LeaveApplicationResponse
const pool = { leaveTypeId: 1, authorityState: 'UNIFIED_ACTIVE', availableDays: 160, unifiedAvailableDays: 164 }

function setup(balance: unknown = [pool], historical: unknown = []) {
  mockApi({
    'GET /leave-types': { content: [{ id: 1, code: 'EL', name: 'Earned Leave', active: true }] },
    'GET /leave-applications/policy/eligibility': [],
    'GET /leave-balances/mine': balance,
    'GET /v1/leave-entitlement-balance/mine': historical,
    'POST /leave-applications/preview': { valid: true, debitableDays: 2, calendarDays: 2, message: null },
  })
  renderWithProviders(<LeaveApplicationForm employeeId={5} mode="edit" application={draft} onSaved={() => {}} />)
}

beforeEach(() => vi.clearAllMocks())

describe('EL application authoritative balance', () => {
  it('displays unified availability and permits a request within it', async () => {
    setup()
    expect(await screen.findByText('Current Balance: 164 Days')).toBeInTheDocument()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Submit Application' })).toBeEnabled())
    expect(screen.queryByText(/Enjoyable|Total\)/)).not.toBeInTheDocument()
  })

  it('uses the same availability to reject an excessive request', async () => {
    setup([{ ...pool, unifiedAvailableDays: 1 }])
    expect(await screen.findByText('Insufficient leave balance: Available 1 days, Requested 2 days')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Submit Application' })).toBeDisabled()
  })

  it('shows the recorded baseline when the operational EL account has not been provisioned', async () => {
    setup([], [{ leaveTypeId: 1, availableBalance: 164, enjoyableAvailable: 0 }])
    expect(await screen.findByText(/Recorded EL Balance: 164 Days/)).toBeInTheDocument()
    expect(screen.queryByText(/No authoritative EL balance/)).not.toBeInTheDocument()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Save Draft' })).toBeEnabled())
    expect(screen.getByRole('button', { name: 'Submit Application' })).toBeDisabled()
  })

  it.each(['LEGACY', 'RECONCILIATION_REQUIRED', 'VERIFIED'])('keeps %s balances provisional while allowing drafts', async (authorityState) => {
    setup([{ ...pool, authorityState }])
    await waitFor(() => expect(screen.getByRole('button', { name: 'Save Draft' })).toBeEnabled())
    expect(screen.getByRole('button', { name: 'Submit Application' })).toBeDisabled()
    expect(screen.getByText(/awaiting HR/)).toBeInTheDocument()
    expect(screen.queryByText(/Current Balance:/)).not.toBeInTheDocument()
  })

  it.each([[], apiError(500, 'Unavailable')])('blocks submission when availability cannot be confirmed', async (balance) => {
    setup(balance)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Save Draft' })).toBeEnabled())
    expect(screen.getByRole('button', { name: 'Submit Application' })).toBeDisabled()
    expect(screen.queryByText(/Current Balance:/)).not.toBeInTheDocument()
  })
})
