import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { LeaveReviewContextPanel } from './LeaveReviewContextPanel'
import type { LeaveReviewContext } from '../../types/leaveReview'
vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
const context: LeaveReviewContext = { asOf: '2026-11-03T12:00:00Z', accountingMode: 'BALANCE', team: { scope: 'Same department and posted office', members: 10, threshold: 1, explanation: 'Aggregate scheduled person-days only.', days: [{ date: '2026-11-09', scheduled: 10, approved: 2, pending: 1, requested: 1, availableAfterApproval: 7, availableIfAllPendingApproved: 6.5, thresholdExceeded: true }] }, holidays: { prefix: [{ date: '2026-11-08', name: 'Roster weekly off', kind: 'WEEKLY_OFF' }], suffix: [], prefixTruncated: false, suffixTruncated: false, explanation: 'Calendar context only.' }, balances: [{ leaveType: 'EL', year: 2026, authorityState: 'UNIFIED_ACTIVE', accrued: 30, availed: 5, held: 3, available: 22, appliedNow: 3, heldForThisApplication: 3, remainingPostApproval: 22, explanation: 'Request already held.' }] }
beforeEach(() => vi.clearAllMocks())
function setup(value = context) { mockApi({ 'GET /v1/leave-workbench/leaves/42/review-context': value }); return renderWithProviders(<LeaveReviewContextPanel applicationId={42} startDate="2026-11-09" endDate="2026-11-11" />) }
describe('Live reviewer context panels', () => {
  it('shows real balance, adjacent holidays and distinct approved/pending availability', async () => {
    setup()
    expect(await screen.findByRole('heading', { name: 'Applicant balance projection' })).toBeInTheDocument()
    expect(screen.getByText('EL / 2026')).toBeInTheDocument()
    expect(screen.getByText(/Request already held/)).toBeInTheDocument()
    expect(screen.getByText(/Roster weekly off/)).toBeInTheDocument()
    expect(screen.getByText(/Overlap alert:/)).toBeInTheDocument()
    expect(screen.getByText('Available after this approval: 7 person-days')).toBeInTheDocument()
    expect(screen.getByText('If all pending requests approved: 6.5 person-days')).toBeInTheDocument()
  })
  it('requests bounded seven-day pages and returns to the requested dates', async () => {
    setup(); const user = userEvent.setup()
    await screen.findByRole('heading', { name: 'Team overlap & availability' })
    await user.click(screen.getByRole('button', { name: 'Next seven days' }))
    await waitFor(() => expect(apiClient.get).toHaveBeenCalledWith('/v1/leave-workbench/leaves/42/review-context', expect.objectContaining({ params: { from: '2026-11-16' }, timeout: 20000 })))
    await user.click(screen.getByRole('button', { name: 'Jump to requested dates' }))
    expect(screen.getByRole('button', { name: 'Next seven days' })).toBeEnabled()
  })
  it('shows unknown projections and non-debit accounting explicitly', async () => {
    setup({ ...context, accountingMode: 'NON_DEBIT', balances: [{ ...context.balances[0], available: null, remainingPostApproval: null, explanation: 'Reconciliation required.' }] })
    expect(await screen.findByText('This request does not debit a leave balance.')).toBeInTheDocument()
    expect(screen.getAllByText('Unavailable')).toHaveLength(2)
    expect(screen.getByText(/Reconciliation required/)).toBeInTheDocument()
  })
  it('shows a timed-out request and recovers when refreshed', async () => {
    mockApi({ 'GET /v1/leave-workbench/leaves/42/review-context': context })
    vi.mocked(apiClient.get).mockRejectedValueOnce(new Error('Review context timed out. Refresh context to retry.'))
    renderWithProviders(<LeaveReviewContextPanel applicationId={42} startDate="2026-11-09" endDate="2026-11-11" />)
    await screen.findByText('Decision context unavailable')
    expect(screen.queryByRole('table')).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Refresh context' }))
    expect(await screen.findByRole('heading', { name: 'Applicant balance projection' })).toBeInTheDocument()
  })
  it('offers retry on authorization/retrieval failure without showing fabricated figures', async () => {
    mockApi({}); vi.mocked(apiClient.get).mockRejectedValue(new Error('Forbidden'))
    renderWithProviders(<LeaveReviewContextPanel applicationId={42} startDate="2026-11-09" endDate="2026-11-11" />)
    expect(await screen.findByText(/Review context is unavailable/)).toBeInTheDocument()
    expect(screen.queryByRole('table')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Refresh context' })).toBeEnabled()
  })
})
