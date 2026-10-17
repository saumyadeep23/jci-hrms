import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen } from '@testing-library/react'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { TadaEntitlementPage } from './TadaEntitlementPage'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

beforeEach(() => vi.clearAllMocks())

const entitlement = (over: Record<string, unknown> = {}) => ({
  employeeId: 1,
  designationId: 2,
  designationTitle: 'Manager',
  gradeScaleId: 3,
  scaleCode: 'E1',
  regionalOfficeCityClass: 'X',
  policy: { id: 4, policyCode: 'JCI_TADA_2017', policyName: 'JCI TA/DA Policy 2017', status: 'ACTIVE', scope: 'BOTH', approvalReference: 'OO-1', version: 1, effectiveFrom: '2017-01-01', effectiveTo: null },
  journeyEntitlements: [{ id: 99, policyId: 4, policyCode: 'JCI_TADA_2017', gradeScaleId: 3, scaleCode: 'E1', journeyMode: 'AIR', travelCategory: 'STANDARD', admissible: true, classCode: 'ECONOMY', classLabel: 'Economy', fareBasis: 'Actuals', fareLimit: 25000, conditions: null, active: true, applicableForLtc: true, applicableForTour: true, createdAt: '' }],
  roadEntitlements: [{ id: 60, gradeScaleId: 3, scaleCode: 'E1', vehicleType: 'TAXI', admissible: true, fareBasis: 'Per km', ratePerKm: 15, maxAmount: 2000, conditions: null, active: true }],
  localTourEntitlements: [{ id: 61, gradeScaleId: 3, scaleCode: 'E1', minimumDistanceKm: 8, rateBasis: 'Fixed', dailyRate: 300, conditions: null, active: true }],
  outstationEntitlements: [{ id: 62, gradeScaleId: 3, scaleCode: 'E1', cityCategory: 'X_CITY', roomRentBasis: 'Actuals', roomRentAmount: 2500, daBasis: 'Fixed', daAmount: 500, conditions: null, active: true }],
  durationRules: [{ id: 70, applicableTo: 'BOTH', minMinutes: 360, minInclusive: true, maxMinutes: null, maxInclusive: false, ratePercent: 70, sourceCondition: 'Absence exceeds 6 hours', active: true }],
  notes: [],
  ...over,
})

describe('My TA/DA Entitlement (employee self-service)', () => {
  it('shows the designation, Pay Scale, and all five policy categories that apply to the caller', async () => {
    mockApi({ 'GET /v1/self-service/tada-entitlement/mine': entitlement() })
    renderWithProviders(<TadaEntitlementPage />)

    expect(await screen.findByText('Manager')).toBeInTheDocument()
    expect(screen.getByText('E1')).toBeInTheDocument()
    expect(screen.getByText('AIR')).toBeInTheDocument()
    expect(screen.getByText('Economy')).toBeInTheDocument()
    expect(screen.getByText('TAXI')).toBeInTheDocument()
    expect(screen.getByText('8 km')).toBeInTheDocument()
    expect(screen.getByText('X_CITY')).toBeInTheDocument()
    expect(screen.getByText('70%')).toBeInTheDocument()
  })

  it('never renders a master-table control such as an edit action - this view is read-only', async () => {
    mockApi({ 'GET /v1/self-service/tada-entitlement/mine': entitlement() })
    renderWithProviders(<TadaEntitlementPage />)

    await screen.findByText('Manager')
    expect(screen.queryByRole('button', { name: /amend|revoke|publish|verify|submit/i })).toBeNull()
  })

  it('never shows a rate-master card or designation-based rate wording', async () => {
    mockApi({ 'GET /v1/self-service/tada-entitlement/mine': entitlement() })
    renderWithProviders(<TadaEntitlementPage />)

    await screen.findByText('Manager')
    expect(screen.queryByText(/room rent ceiling/i)).toBeNull()
    expect(screen.queryByText(/daily allowance ceiling/i)).toBeNull()
    expect(screen.queryByText(/no published.*rate/i)).toBeNull()
  })

  it('surfaces a per-category "not configured" message instead of a blanket rate message', async () => {
    mockApi({
      'GET /v1/self-service/tada-entitlement/mine': entitlement({
        journeyEntitlements: [],
        roadEntitlements: [],
        notes: [],
      }),
    })
    renderWithProviders(<TadaEntitlementPage />)

    await screen.findByText('Manager')
    expect(screen.getAllByText(/not configured for your pay scale/i).length).toBeGreaterThanOrEqual(2)
  })
})
