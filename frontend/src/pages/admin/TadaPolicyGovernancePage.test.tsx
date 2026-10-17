import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { TadaPolicyGovernancePage } from './TadaPolicyGovernancePage'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

let currentEmployeeId = 2
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ employeeId: currentEmployeeId, hasRole: () => false, hasPermission: () => false }) }))

beforeEach(() => { vi.clearAllMocks(); currentEmployeeId = 2 })

const policy = { id: 4, policyCode: 'JCI_TADA_2017', policyName: 'JCI TA/DA Policy 2017', status: 'ACTIVE', scope: 'BOTH', approvalReference: 'OO-1', version: 1, effectiveFrom: '2017-01-01', effectiveTo: null }

const journeyRow = { id: 99, policyId: 4, policyCode: 'JCI_TADA_2017', gradeScaleId: 3, scaleCode: 'E1', journeyMode: 'AIR', travelCategory: 'STANDARD', admissible: true, classCode: 'ECONOMY', classLabel: 'Economy', fareBasis: 'Actuals', fareLimit: 25000, conditions: null, active: true, applicableForLtc: true, applicableForTour: true, createdAt: '' }

const catalog = (over: Record<string, unknown> = {}) => ({
  policyId: 4, policyCode: 'JCI_TADA_2017', policyName: 'JCI TA/DA Policy 2017', effectiveFrom: '2017-01-01', effectiveTo: null,
  durationRules: [{ id: 70, applicableTo: 'BOTH', minMinutes: 360, minInclusive: true, maxMinutes: null, maxInclusive: false, ratePercent: 70, sourceCondition: 'Absence exceeds 6 hours', active: true }],
  localTourRules: [{ id: 71, gradeScaleId: 3, scaleCode: 'E1', minimumDistanceKm: 8, rateBasis: 'Fixed', dailyRate: 300, conditions: null, active: true }],
  outstationRules: [{ id: 72, gradeScaleId: 3, scaleCode: 'E1', cityCategory: 'X_CITY', roomRentBasis: 'Actuals', roomRentAmount: 2500, daBasis: 'Fixed', daAmount: 500, conditions: null, active: true }],
  roadRules: [{ id: 73, gradeScaleId: 3, scaleCode: 'E1', vehicleType: 'TAXI', admissible: true, fareBasis: 'Per km', ratePerKm: 15, maxAmount: 2000, conditions: null, active: true }],
  journeyRules: [journeyRow],
  ...over,
})

const request = (over: Record<string, unknown> = {}) => ({
  id: 70,
  requestNumber: 'TADA-REQ-70',
  targetType: 'JOURNEY_ENTITLEMENT',
  action: 'AMEND',
  targetEntitlementId: 99,
  proposedPayload: { proposed: { class_label: 'Business' }, previous: { class_label: 'Economy' } },
  effectiveFrom: '2027-01-01',
  justification: 'Annual revision',
  status: 'SUBMITTED',
  createdBy: 5,
  submittedBy: 5,
  submittedAt: '2026-10-01T00:00:00Z',
  verifiedBy: null,
  verifiedAt: null,
  verifyRemarks: null,
  decidedBy: null,
  decidedAt: null,
  decisionRemarks: null,
  createdAt: '',
  updatedAt: '',
  ...over,
})

function routes(requestsPage: ReturnType<typeof request>[] = []) {
  // mockApi matches by first key whose path is a substring of the request URL, in insertion
  // order - the more specific "/policies/4/rules" path must be registered before the shorter
  // "/policies" prefix, or every request would be matched to "/policies" instead.
  mockApi({
    'GET /v1/tada-master/policies/4/rules': catalog(),
    'GET /v1/tada-master/policies': [policy],
    'GET /v1/tada-master/requests': { content: requestsPage, totalElements: requestsPage.length, totalPages: 1, number: 0, size: 100, first: true, last: true },
    'POST /v1/tada-master/requests/70/verify': {},
    'POST /v1/tada-master/requests/70/publish': {},
    'POST /v1/tada-master/requests/70/reject': {},
  })
}

async function openTab(name: string) {
  const user = userEvent.setup()
  await user.click(screen.getByRole('button', { name }))
  return user
}

describe('TA/DA Policy & Entitlement console (HR_ADMIN/HR_ADMIN_BILL)', () => {
  it('shows the active policy and pending-approvals count, defaulting to the Journey Entitlement tab', async () => {
    routes([request()])
    renderWithProviders(<TadaPolicyGovernancePage />)

    expect(await screen.findByText('JCI_TADA_2017')).toBeInTheDocument()
    await screen.findByText('Pending Approvals')
    expect(screen.getByText('Pending Approvals').nextElementSibling?.textContent).toBe('1')
    expect(await screen.findByText('AIR')).toBeInTheDocument()
  })

  it('never renders a rate-ceiling tab or rate-master wording', async () => {
    routes([])
    renderWithProviders(<TadaPolicyGovernancePage />)

    await screen.findByText('JCI_TADA_2017')
    expect(screen.queryByRole('button', { name: 'Rate Ceilings' })).toBeNull()
    expect(screen.queryByText(/room rent ceiling/i)).toBeNull()
    expect(screen.queryByText(/legacy designation rate/i)).toBeNull()
  })

  it('shows all four read-only policy categories with a governance-gap note', async () => {
    routes([])
    renderWithProviders(<TadaPolicyGovernancePage />)
    await screen.findByText('JCI_TADA_2017')

    await openTab('DA Duration Rules')
    expect(await screen.findByText('70%')).toBeInTheDocument()
    expect(screen.getByText(/no maker-checker governance exists yet/i)).toBeInTheDocument()

    await openTab('Local Tour Entitlement')
    expect(await screen.findByText('Pay Scale: E1')).toBeInTheDocument()

    await openTab('Outstation Entitlement')
    expect(await screen.findByText(/X_CITY/)).toBeInTheDocument()

    await openTab('Road Entitlement')
    expect(await screen.findByText(/TAXI/)).toBeInTheDocument()
  })

  it('shows the policy header as read-only reference data', async () => {
    routes([])
    renderWithProviders(<TadaPolicyGovernancePage />)
    await screen.findByText('JCI_TADA_2017')

    await openTab('Policy Header / Reference')
    expect(await screen.findByText('JCI_TADA_2017 — JCI TA/DA Policy 2017')).toBeInTheDocument()
    expect(screen.getByText(/intentionally read-only/i)).toBeInTheDocument()
  })

  it('lets a different reviewer verify a submitted journey-entitlement request', async () => {
    routes([request({ submittedBy: 5 })])
    renderWithProviders(<TadaPolicyGovernancePage />)
    const user = await openTab('Change Requests')

    expect(await screen.findByText('TADA-REQ-70')).toBeInTheDocument()
    const verifyButton = screen.getByRole('button', { name: 'Verify' })
    await user.click(verifyButton)

    expect(apiClient.post).toHaveBeenCalledWith('/v1/tada-master/requests/70/verify', expect.anything())
  })

  it('hides Verify/Publish/Reject for the request\'s own maker (self-approval is blocked client-side too)', async () => {
    currentEmployeeId = 5
    routes([request({ submittedBy: 5 })])
    renderWithProviders(<TadaPolicyGovernancePage />)
    await openTab('Change Requests')

    expect(await screen.findByText('TADA-REQ-70')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Verify' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Publish' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Reject' })).toBeNull()
    expect(screen.getByText(/cannot verify\/publish\/reject your own submission/)).toBeInTheDocument()
  })

  it('amending a journey entitlement row opens a type-specific form, not a generic JSON editor', async () => {
    routes([])
    renderWithProviders(<TadaPolicyGovernancePage />)
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Amend' }))

    expect(await screen.findByText('AMEND Journey Entitlement')).toBeInTheDocument()
    expect(screen.getByLabelText('Admissible')).toBeInTheDocument()
    expect(screen.getByText('Travel Class Label')).toBeInTheDocument()
    expect(screen.queryByRole('textbox', { name: /json/i })).toBeNull()
  })
})
