import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import { Route, Routes } from 'react-router-dom'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { TravelClaimCalculationPage } from './TravelClaimCalculationPage'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ me: { employeeCode: 'EMP-001' }, hasRole: () => false, hasPermission: () => false }) }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

beforeEach(() => vi.clearAllMocks())

const HISTORY_URL = 'GET /v1/travel-claims/portal/employee/EMP-001/claims/10/calculation/history'
const CALCULATE_URL = 'POST /v1/travel-claims/portal/employee/EMP-001/claims/10/calculation'

function renderPage() {
  return renderWithProviders(
    <Routes>
      <Route path="/self-service/travel-claims/:claimId/calculation" element={<TravelClaimCalculationPage />} />
    </Routes>,
    '/self-service/travel-claims/10/calculation',
  )
}

const snapshot = (over: Record<string, unknown> = {}) => ({
  snapshotId: 1,
  claimId: 10,
  snapshotVersion: 1,
  policyId: 4,
  policyCode: 'JCI_TADA_2017',
  policyVersion: 1,
  journeyEligibility: [{ legId: 1, sequenceNo: 1, journeyMode: 'AIR', travelCategory: 'ECONOMY', state: 'RESOLVED', reason: null, policyRowId: 100, fareBasis: 'ACTUAL', eligibleAmount: 4500 }],
  roadEligibility: [],
  localTourEligibility: [],
  accommodation: [{ date: '2026-03-01', cityCategory: 'X_CITY', state: 'RESOLVED', reason: 'Actual hotel expense required - amount pending TA3', policyRowId: 70, roomRentBasis: 'ACTUAL', ceilingAmount: null, amountDeferredToTa3: true }],
  dayWiseDa: [{ date: '2026-03-01', minutesAway: 1440, tourNature: 'OUTSTATION', cityCategory: 'X_CITY', incompleteInput: false, incompleteReason: null, state: 'RESOLVED', reason: null, policyRowId: 90, daBasis: 'FIXED', ratePercent: 100, eligibleAmount: 500, amountDeferredToTa3: false }],
  totals: { journeyTotal: 4500, roadTotal: null, localTourTotal: null, accommodationTotal: null, daTotal: 500, grandTotal: 5000 },
  hasIncompleteInput: false,
  hasPolicyConfigurationGap: false,
  hasNonAdmissibleItem: false,
  hasAmountDeferredToTa3: true,
  warningsAndGaps: [],
  createdAt: '2026-03-02T10:00:00Z',
  createdBy: 'EMP-001',
  ...over,
})

describe('TA2 Travel Claim Calculation Preview (employee self-service)', () => {
  it('provides back and continue links to reopen the same draft bill', async () => {
    mockApi({ [HISTORY_URL]: [snapshot()] })
    renderPage()
    expect(screen.getByRole('link', { name: 'Back to draft bill' })).toHaveAttribute('href', '/self-service/travel-claims?claimId=10')
    expect(screen.getByRole('link', { name: 'Continue to draft bill' })).toHaveAttribute('href', '/self-service/travel-claims?claimId=10')
    await screen.findByText(/Snapshot v1/)
  })

  it('shows component totals, per-leg journey eligibility, and the TA3-deferred accommodation marker', async () => {
    mockApi({ [HISTORY_URL]: [snapshot()] })
    renderPage()

    expect(await screen.findByText(/Snapshot v1/)).toBeInTheDocument()
    expect(screen.getAllByText('₹4500.00').length).toBeGreaterThanOrEqual(1)
    expect(screen.getByText('₹5000.00')).toBeInTheDocument()
    expect(screen.getByText('Amount(s) Pending TA3')).toBeInTheDocument()
    expect(screen.getByText('Pending TA3')).toBeInTheDocument()
  })

  it('shows an empty state when no calculation has been run yet', async () => {
    mockApi({ [HISTORY_URL]: [] })
    renderPage()

    expect(await screen.findByText(/No calculation has been run/i)).toBeInTheDocument()
  })

  it('never renders an edit, sanction, or approve action - this view is read-only', async () => {
    mockApi({ [HISTORY_URL]: [snapshot()] })
    renderPage()

    await screen.findByText(/Snapshot v1/)
    expect(screen.queryByRole('button', { name: /sanction|approve|edit|reject/i })).toBeNull()
    expect(screen.getByRole('button', { name: /recalculate/i })).toBeInTheDocument()
  })

  it('surfaces incomplete-input and policy-configuration-gap findings separately', async () => {
    mockApi({
      [HISTORY_URL]: [
        snapshot({
          hasIncompleteInput: true,
          hasPolicyConfigurationGap: true,
          hasAmountDeferredToTa3: false,
          warningsAndGaps: ['No Pay Scale is recorded for this employee; no TA/DA entitlement can be resolved.'],
        }),
      ],
    })
    renderPage()

    await screen.findByText(/Snapshot v1/)
    expect(screen.getByText('Incomplete Input')).toBeInTheDocument()
    expect(screen.getByText('Policy Configuration Gap')).toBeInTheDocument()
    expect(screen.getByText(/No Pay Scale is recorded/)).toBeInTheDocument()
  })

  it('recalculate posts a new snapshot and refreshes the history', async () => {
    mockApi({ [HISTORY_URL]: [snapshot()], [CALCULATE_URL]: snapshot({ snapshotVersion: 2 }) })
    renderPage()

    await screen.findByText(/Snapshot v1/)
    screen.getByRole('button', { name: /recalculate/i }).click()

    await waitFor(() => expect(apiClient.post).toHaveBeenCalled())
  })
  it('separates a one-night ceiling from office-paid reimbursement', async () => {
    mockApi({ [HISTORY_URL]: [snapshot({
      accommodation: [{ stayId: 1, date: '2026-11-26', cityCategory: 'OTHERS', state: 'OFFICE_ARRANGED',
        reason: 'Accommodation arranged / paid by office; no employee reimbursement', policyRowId: 1,
        roomRentBasis: 'CEILING', ceilingAmount: 2000, claimedAmount: 0, eligibleAmount: 0,
        officeArranged: true, billProvided: false, amountDeferredToTa3: false }],
    })] })
    renderPage()
    expect(await screen.findByText('Overnight Stay Accommodation Reimbursement')).toBeInTheDocument()
    expect(screen.getByText('Night starting')).toBeInTheDocument()
    expect(screen.getByText('Claimed / night')).toBeInTheDocument()
    expect(screen.getByText('Eligible reimbursement')).toBeInTheDocument()
    expect(screen.getByText('2026-11-26')).toBeInTheDocument()
    expect(screen.queryByText('2026-11-27')).toBeNull()
    expect(screen.getByText(/no employee reimbursement/)).toBeInTheDocument()
  })

})
