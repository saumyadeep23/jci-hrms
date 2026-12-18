import { describe, expect, it, vi, beforeEach } from 'vitest'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Route, Routes } from 'react-router-dom'
import { apiClient } from '../../api/client'
import { mockApi as configureMockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { TravelClaimPortalPage } from './TravelClaimPortalPage'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn(), delete: vi.fn() } }))

let permissions: string[] = ['TRAVEL_CLAIM_SUBMIT']
vi.mock('../../auth/AuthContext', () => ({
  useAuth: () => ({ me: { employeeCode: 'EMP-001', permissions }, hasRole: () => false, hasPermission: () => false }),
}))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

const BASE = '/v1/travel-claims/portal/employee/EMP-001'
function mockApi(routes: Parameters<typeof configureMockApi>[0]) {
  configureMockApi({ 'GET /v1/master/travel-classes': [
    { id: 1, journeyMode: 'RAIL', travelCategory: 'SLEEPER', classCode: '3AC', classLabel: 'AC III Tier (3AC)', eligibilityRank: 3 },
    { id: 2, journeyMode: 'RAIL', travelCategory: 'SLEEPER', classCode: '2AC', classLabel: 'AC II Tier (2AC)', eligibilityRank: 4 },
    { id: 3, journeyMode: 'RAIL', travelCategory: 'CHAIR_CAR', classCode: 'CC', classLabel: 'AC Chair Car (CC)', eligibilityRank: 3 },
    { id: 4, journeyMode: 'AIR', travelCategory: 'STANDARD', classCode: 'ECONOMY', classLabel: 'Economy Class', eligibilityRank: 1 },
  ], 'GET /v1/master/states': [
    { stateCode: 'DL', stateName: 'Delhi' }, { stateCode: 'RJ', stateName: 'Rajasthan' },
    { stateCode: 'WB', stateName: 'West Bengal' },
  ], ...routes })
}

beforeEach(() => { vi.clearAllMocks(); permissions = ['TRAVEL_CLAIM_SUBMIT'] })

const claim = (over: Record<string, unknown> = {}) => ({
  id: 10,
  claimRef: 'TADA-CLAIM/2026/03/000001',
  employeeInternalId: 1,
  employeeCode: 'EMP-001',
  status: 'DRAFT',
  priorApprovalReference: 'APP-1',
  priorApprovalDate: '2026-02-01',
  purpose: 'Official visit',
  approvalParticulars: 'Approved by HOD',
  tourStartDate: '2026-03-01',
  tourEndDate: '2026-03-05',
  travelMode: 'RAIL',
  fromStation: 'Delhi',
  toStation: 'Mumbai',
  advanceReceived: 1000,
  claimRemarks: null,
  createdAt: '2026-02-01T10:00:00Z',
  submittedAt: null,
  version: 0,
  ...over,
})

const leg = (over: Record<string, unknown> = {}) => ({
  id: 1,
  claimId: 10,
  sequenceNo: 1,
  departureStation: 'Delhi',
  departureDate: '2026-03-01',
  departureTime: '09:00',
  arrivalStation: 'Mumbai',
  arrivalDate: '2026-03-01',
  arrivalTime: '18:00',
  journeyMode: 'RAIL',
  travelClass: 'AC2',
  distanceKm: 1400,
  ticketOrReceiptNumber: 'TKT-1',
  fareAmount: 2000,
  ordinaryRoadMileageRate: null,
  admissibleRoadMileageRate: null,
  railConnected: true,
  officeArranged: false,
  nonReimbursableReason: null,
  outOfTourException: false,
  outOfTourExceptionReason: null,
  purpose: 'Tour',
  remarks: null,
  tourNature: 'OUTSTATION',
  travelCategory: 'AC2',
  roadVehicleType: null,
  tourLocationCityCategory: null,
  tourLocationId: null,
  ...over,
})

const tourLocation = (over: Record<string, unknown> = {}) => ({
  id: 1,
  cityId: 1,
  cityName: 'Delhi',
  stateCode: 'DL',
  tadaCityClass: 'X_CITY',
  sequenceNo: 1,
  arrivalDateTime: '2026-03-01T09:00:00',
  ...over,
})

function renderPage(url = '/self-service/travel-claims') {
  return renderWithProviders(
    <Routes>
      <Route path="/self-service/travel-claims" element={<TravelClaimPortalPage />} />
    </Routes>,
    url,
  )
}

describe('TA1 TA/DA Travel Claims employee portal', () => {
  it('shows the claimant own claims: status, claim reference, tour dates, purpose, submitted date', async () => {
    mockApi({ [`GET ${BASE}/claims`]: [claim()] })
    renderPage()

    expect(await screen.findByText('TADA-CLAIM/2026/03/000001')).toBeInTheDocument()
    expect(screen.getByText('DRAFT')).toBeInTheDocument()
    expect(screen.getByText(/Official visit/)).toBeInTheDocument()
    expect(screen.getByText(/Delhi.*Mumbai/)).toBeInTheDocument()
    expect(screen.getByText('Not yet submitted', { exact: false })).toBeInTheDocument()
  })

  it('shows an empty state when the employee has no claims, and a Create option', async () => {
    mockApi({ [`GET ${BASE}/claims`]: [] })
    renderPage()

    expect(await screen.findByText(/No TA\/DA claims yet/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Save Draft' })).toBeInTheDocument()
  })

  it('shows an error state when the claims list fails to load', async () => {
    mockApi({ [`GET ${BASE}/claims`]: new Error('boom') })
    renderPage()

    expect(await screen.findByText(/Could not load your TA\/DA claims/)).toBeInTheDocument()
  })

  it('shows an access-denied state for an employee without TRAVEL_CLAIM_SUBMIT', async () => {
    permissions = []
    renderPage()
    expect(await screen.findByRole('alert')).toHaveTextContent(/do not have access/i)
  })

  it('creates a new draft claim using only the authenticated employee own employeeCode, never a free-text selector', async () => {
    const user = userEvent.setup()
    mockApi({ [`GET ${BASE}/claims`]: [], [`POST ${BASE}/claims`]: claim({ id: 20, claimRef: null, status: 'DRAFT' }) })
    renderPage()

    await screen.findByText(/No TA\/DA claims yet/)
    expect(screen.queryByLabelText(/employee code/i)).toBeNull()

    await user.type(screen.getByLabelText('Prior Approval Reference'), 'APP-99')
    await user.click(screen.getByRole('button', { name: 'Save Draft' }))

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(`${BASE}/claims`, expect.objectContaining({ priorApprovalReference: 'APP-99' })))
  })

  it('reopens the selected draft from the calculation page link', async () => {
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [],
      [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [],
      [`GET ${BASE}/cities`]: [],
      [`GET ${BASE}/claims`]: [claim()],
    })
    renderPage('/self-service/travel-claims?claimId=10')
    expect(await screen.findByRole('button', { name: 'Save Corrections' })).toBeInTheDocument()
    expect(screen.getByLabelText('Purpose of Tour')).toHaveValue('Official visit')
    expect(screen.getByRole('heading', { name: 'Journey Event Log' })).toBeInTheDocument()
  })

  it('edits an existing DRAFT claim via PUT, scoped to the claim id and employee code', async () => {
    const user = userEvent.setup()
    mockApi({
      // mockApi matches the first declared key whose path is a substring of the request URL, so the
      // more specific nested paths must be declared before the generic "/claims" list route below.
      [`GET ${BASE}/claims/10/legs`]: [],
      [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [],
      [`GET ${BASE}/cities`]: [],
      [`GET ${BASE}/claims`]: [claim()],
      [`PUT ${BASE}/claims/10`]: claim({ purpose: 'Updated purpose' }),
    })
    renderPage()

    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    const purposeInput = screen.getByLabelText('Purpose of Tour')
    await user.clear(purposeInput)
    await user.type(purposeInput, 'Updated purpose')
    await user.click(screen.getByRole('button', { name: 'Save Corrections' }))

    await waitFor(() => expect(apiClient.put).toHaveBeenCalledWith(`${BASE}/claims/10`, expect.objectContaining({ purpose: 'Updated purpose' })))
  })

  it('hides Edit/Submit for a claim that is not DRAFT or RETURNED_FOR_CORRECTION', async () => {
    mockApi({ [`GET ${BASE}/claims`]: [claim({ status: 'SUBMITTED', submittedAt: '2026-03-01T10:00:00Z' })] })
    renderPage()

    await screen.findByText('SUBMITTED')
    const row = screen.getByText('TADA-CLAIM/2026/03/000001').closest('article') as HTMLElement
    expect(within(row).queryByRole('button', { name: 'Edit' })).toBeNull()
    expect(within(row).queryByRole('button', { name: 'Submit to HR' })).toBeNull()
    expect(within(row).getByRole('button', { name: 'Cancel' })).toBeInTheDocument()
  })

  it('shows the Journey Event Log with the linked Tour Location, and supports full leg CRUD', async () => {
    const user = userEvent.setup()
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [leg({ tourLocationId: 1 })],
      [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [tourLocation()],
      [`GET ${BASE}/cities`]: [],
      [`GET ${BASE}/claims`]: [claim()],
      [`POST ${BASE}/claims/10/legs`]: [leg(), leg({ id: 2, sequenceNo: 2, departureStation: 'Mumbai', arrivalStation: 'Pune' })],
      [`PUT ${BASE}/claims/10/legs/1`]: [leg({ tourLocationId: 1 })],
      [`DELETE ${BASE}/claims/10/legs/1`]: [],
    })
    renderPage()

    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    expect(await screen.findByText('Leg 1: Delhi → Mumbai')).toBeInTheDocument()
    expect(screen.getAllByText('Delhi, DL (X City)').length).toBeGreaterThan(0)

    // Add a new leg - scoped to the "Add Journey Leg" form so the claim-level DatePickers above it aren't touched
    const addLegSection = screen.getByText('Add Journey Leg').closest('div') as HTMLElement
    await user.type(within(addLegSection).getByLabelText('Departure Station'), 'Mumbai')
    await user.type(within(addLegSection).getByLabelText('Arrival Station'), 'Pune')
    const legDateInputs = addLegSection.querySelectorAll('input[type="date"]')
    fireEvent.change(legDateInputs[0], { target: { value: '2026-03-02' } })
    fireEvent.change(legDateInputs[1], { target: { value: '2026-03-02' } })
    const legTimeInputs = addLegSection.querySelectorAll('input[type="time"]')
    fireEvent.change(legTimeInputs[0], { target: { value: '09:00' } })
    fireEvent.change(legTimeInputs[1], { target: { value: '12:00' } })
    await user.selectOptions(within(addLegSection).getByLabelText('Travel Category'), 'SLEEPER')
    await user.selectOptions(within(addLegSection).getByLabelText('Travel Class'), '3AC')
    await user.type(within(addLegSection).getByLabelText(/Ticket \/ PNR No/), 'TKT-2')
    await user.type(within(addLegSection).getByLabelText(/Fare Amount/), '500')
    await user.click(within(addLegSection).getByRole('button', { name: '+ Add Journey Leg' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(`${BASE}/claims/10/legs`, expect.objectContaining({ departureStation: 'Mumbai', arrivalStation: 'Pune' })))

    // Remove a leg - scoped to its own row, since the Tour Locations panel above also has a Remove button
    const legRow = screen.getByText('Leg 1: Delhi → Mumbai').closest('article') as HTMLElement
    await user.click(within(legRow).getByRole('button', { name: 'Remove' }))
    await waitFor(() => expect(apiClient.delete).toHaveBeenCalledWith(`${BASE}/claims/10/legs/1`))
  })

  it('reorders journey legs using the existing reorder API', async () => {
    const user = userEvent.setup()
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [leg(), leg({ id: 2, sequenceNo: 2, departureStation: 'Mumbai', arrivalStation: 'Pune' })],
      [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [],
      [`GET ${BASE}/cities`]: [],
      [`GET ${BASE}/claims`]: [claim()],
      [`POST ${BASE}/claims/10/legs/reorder`]: [leg({ id: 2, sequenceNo: 1 }), leg({ sequenceNo: 2 })],
    })
    renderPage()

    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    await screen.findByText('Leg 1: Delhi → Mumbai')
    await user.click(screen.getAllByRole('button', { name: 'Move down' })[0])

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(`${BASE}/claims/10/legs/reorder`, [2, 1]))
  })

  it('shows the Overnight Stay Intimation panel with the linked Tour Location, and supports add/edit/remove', async () => {
    const user = userEvent.setup()
    const stay = {
      id: 5, claimId: 10, sequenceNo: 1, stayDate: '2026-03-01', cityOrLocation: 'Mumbai', hotelOrGuestHouseName: 'Hotel A',
      checkInDateTime: '2026-03-01T20:00:00', checkOutDateTime: '2026-03-02T08:00:00', numberOfNights: 1,
      accommodationType: 'HOTEL', intimationReference: 'INT-1', outOfTourException: false, outOfTourExceptionReason: null,
      remarks: null, tourLocationCityCategory: null, tourLocationId: 1,
    }
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [leg()],
      [`GET ${BASE}/claims/10/overnight-stays`]: [stay],
      [`GET ${BASE}/claims/10/documents`]: [],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [tourLocation()],
      [`GET ${BASE}/cities`]: [],
      [`GET ${BASE}/claims`]: [claim()],
      [`DELETE ${BASE}/claims/10/overnight-stays/5`]: [],
    })
    renderPage()

    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    expect(await screen.findByText('Mumbai · 01-03-2026')).toBeInTheDocument()
    expect(screen.getAllByText('Delhi, DL (X City)').length).toBeGreaterThan(0)

    const stayArticle = screen.getByText('Mumbai · 01-03-2026').closest('article') as HTMLElement
    await user.click(within(stayArticle).getByRole('button', { name: 'Remove' }))
    await waitFor(() => expect(apiClient.delete).toHaveBeenCalledWith(`${BASE}/claims/10/overnight-stays/5`))
  })

  it('submits with a client-generated, replay-safe Idempotency-Key derived from the claim id/status/version', async () => {
    const user = userEvent.setup()
    mockApi({
      [`GET ${BASE}/claims`]: [claim()],
      [`POST ${BASE}/claims/10/submit`]: claim({ status: 'SUBMITTED', submittedAt: '2026-03-01T09:00:00Z' }),
    })
    renderPage()

    await screen.findByText('TADA-CLAIM/2026/03/000001')
    await user.click(screen.getByRole('button', { name: 'Submit' }))
    await user.click(screen.getByRole('button', { name: 'Confirm Submission' }))

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(
      `${BASE}/claims/10/submit`,
      null,
      expect.objectContaining({ headers: { 'Idempotency-Key': 'TADA-PORTAL-10-DRAFT-0' } }),
    ))
  })

  it('cancels a claim through the confirmation modal, with an optional reason', async () => {
    const user = userEvent.setup()
    mockApi({
      [`GET ${BASE}/claims`]: [claim()],
      [`POST ${BASE}/claims/10/cancel`]: claim({ status: 'CANCELLED' }),
    })
    renderPage()

    await screen.findByText('TADA-CLAIM/2026/03/000001')
    await user.click(screen.getByRole('button', { name: 'Cancel' }))
    expect(screen.getByText(/This will cancel the claim/)).toBeInTheDocument()
    await user.type(screen.getByLabelText(/Reason \(optional\)/), 'No longer needed')
    await user.click(screen.getByRole('button', { name: 'Confirm Cancellation' }))

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(`${BASE}/claims/10/cancel`, { reason: 'No longer needed' }))
  })

  it('renders the claimant action history on request', async () => {
    const user = userEvent.setup()
    mockApi({
      [`GET ${BASE}/claims/10/history`]: [
        { id: 1, actionType: 'CREATE', actedAt: '2026-02-01T10:00:00Z' },
        { id: 3, actionType: 'HR_APPROVE', actorFullName: 'Anita Roy', actorDesignation: 'Manager (HR)', actedAt: '2026-02-02T12:00:00Z' },
        { id: 2, actionType: 'SUBMIT', actorFullName: 'Saumyadeep Ghosh', actorDesignation: 'Manager (IT)', actedAt: '2026-02-02T10:00:00Z' },
      ],
      [`GET ${BASE}/claims`]: [claim()],
    })
    renderPage()

    await screen.findByText('TADA-CLAIM/2026/03/000001')
    await user.click(screen.getByRole('button', { name: 'View history' }))
    const dialog = await screen.findByRole('dialog')
    expect(await within(dialog).findByText('Submission')).toBeInTheDocument()
    expect(within(dialog).queryByText('CREATE')).toBeNull()
    expect(within(dialog).getAllByRole('listitem')[0]).toHaveTextContent('Submission')
    expect(within(dialog).getByText('Saumyadeep Ghosh')).toBeInTheDocument()
    expect(within(dialog).getByText('Manager (IT)')).toBeInTheDocument()
    expect(within(dialog).getByText('Anita Roy')).toBeInTheDocument()
    expect(within(dialog).getByText('Manager (HR)')).toBeInTheDocument()
    expect(dialog.querySelector('time[datetime="2026-02-02T10:00:00Z"]')).toHaveTextContent('15:30 IST')
    await user.click(within(dialog).getByRole('button', { name: 'Close' }))
    expect(screen.queryByRole('dialog')).toBeNull()
  })

  it('links an eligible saved claim to the TA2 policy calculation preview as provisional only', async () => {
    mockApi({ [`GET ${BASE}/claims`]: [claim()] })
    renderPage()

    await screen.findByText('TADA-CLAIM/2026/03/000001')
    const links = screen.getAllByRole('link', { name: 'View policy calculation' })
    expect(links[0]).toHaveAttribute('href', '/self-service/travel-claims/10/calculation')
    expect(screen.getByText(/not a sanction or payment decision/)).toBeInTheDocument()
  })

  it('never renders HR sanction, finance approval, or payment actions', async () => {
    mockApi({ [`GET ${BASE}/claims`]: [claim({ status: 'SUBMITTED' })] })
    renderPage()

    await screen.findByText('SUBMITTED')
    expect(screen.queryByRole('button', { name: /sanction|approve|pay/i })).toBeNull()
  })

  // ---- TA3: Documents & Declarations ------------------------------------------

  const document_ = (over: Record<string, unknown> = {}) => ({
    id: 100,
    claimId: 10,
    category: 'TOUR_PRIOR_APPROVAL',
    legId: null,
    legSequenceNo: null,
    stayId: null,
    staySequenceNo: null,
    employeeDocumentId: 200,
    originalFilename: 'approval.pdf',
    mimeType: 'application/pdf',
    fileSizeBytes: 1234,
    uploadedAt: '2026-02-01T10:00:00Z',
    uploadedByEmployeeCode: 'EMP-001',
    ...over,
  })

  const exceedance = (over: Record<string, unknown> = {}) => ({
    calculationSnapshotId: 50,
    calculationSnapshotVersion: 1,
    componentType: 'JOURNEY_LEG',
    legId: 1,
    legSequenceNo: 1,
    stayId: null,
    staySequenceNo: null,
    daClaimLineId: null,
    tourDate: null,
    claimedAmount: 5000,
    ceilingAmount: 3000,
    declared: false,
    ...over,
  })

  it('shows a mandatory-document checklist with required/missing items and a conditional Road exemption', async () => {
    const user = userEvent.setup()
    const roadLeg = leg({ id: 2, sequenceNo: 2, journeyMode: 'ROAD', officeArranged: true, fareAmount: null, roadVehicleType: 'TAXI' })
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [leg(), roadLeg],
      [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [],
      [`GET ${BASE}/cities`]: [],
      [`GET ${BASE}/claims`]: [claim()],
    })
    renderPage()

    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    expect(await screen.findByText(/Rail ticket - Leg 1/)).toBeInTheDocument()
    expect(screen.getByText(/Road ticket\/receipt - Leg 2/)).toBeInTheDocument()
    expect(screen.getByText(/Not required - office-arranged transport\./)).toBeInTheDocument()
    expect(screen.getAllByText('Missing').length).toBeGreaterThan(0)
    expect(screen.getAllByText('Optional').length).toBeGreaterThan(0)
  })

  it('uploads a document for a specific checklist item, scoped to its category and leg id', async () => {
    const user = userEvent.setup()
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [leg()],
      [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [],
      [`GET ${BASE}/cities`]: [],
      [`GET ${BASE}/claims`]: [claim()],
      [`POST ${BASE}/claims/10/documents`]: document_({ id: 101, category: 'RAIL_TICKET', legId: 1, legSequenceNo: 1 }),
    })
    renderPage()

    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    const row = (await screen.findByText(/Rail ticket - Leg 1/)).closest('.rounded-md') as HTMLElement
    await user.upload(within(row).getByLabelText('Upload'), new File(['%PDF-1.4'], 'ticket.pdf', { type: 'application/pdf' }))

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(
      `${BASE}/claims/10/documents`, expect.anything(), expect.objectContaining({ headers: { 'Content-Type': 'multipart/form-data' } }),
    ))
    const [, form] = vi.mocked(apiClient.post).mock.calls.find(([url]) => url === `${BASE}/claims/10/documents`) as unknown as [string, FormData]
    expect(form.get('category')).toBe('RAIL_TICKET')
    expect(form.get('legId')).toBe('1')
  })

  it('removes an uploaded document while the claim is editable', async () => {
    const user = userEvent.setup()
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [leg()],
      [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [document_({ id: 101, category: 'RAIL_TICKET', legId: 1, legSequenceNo: 1 })],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [],
      [`GET ${BASE}/cities`]: [],
      [`GET ${BASE}/claims`]: [claim()],
      [`DELETE ${BASE}/claims/10/documents/101`]: [],
    })
    renderPage()

    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    const fileRow = (await screen.findByText('approval.pdf')).closest('div')!.parentElement as HTMLElement
    await user.click(within(fileRow).getByRole('button', { name: 'Remove' }))

    await waitFor(() => expect(apiClient.delete).toHaveBeenCalledWith(`${BASE}/claims/10/documents/101`))
  })

  it('shows an above-ceiling exceedance and blocks the declaration until a reason and supporting document are chosen', async () => {
    const user = userEvent.setup()
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [leg()],
      [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [document_({ id: 102, category: 'ABOVE_CEILING_JUSTIFICATION', originalFilename: 'justification.pdf' })],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [exceedance()],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [],
      [`GET ${BASE}/cities`]: [],
      [`GET ${BASE}/claims`]: [claim()],
      [`POST ${BASE}/claims/10/above-ceiling/declarations`]: { id: 1, claimId: 10, calculationSnapshotId: 50, calculationSnapshotVersion: 1, componentType: 'JOURNEY_LEG', legId: 1, stayId: null, daClaimLineId: null, tourDate: null, claimedAmount: 5000, ceilingAmount: 3000, reason: 'Approved overspend', supportingDocumentId: 102, status: 'PENDING_HR_BILL_VERIFICATION', declaredAt: '2026-02-01T10:00:00Z', declaredByEmployeeCode: 'EMP-001' },
    })
    renderPage()

    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    expect(await screen.findByText(/Claimed 5000 \/ Ceiling 3000/)).toBeInTheDocument()
    const declareButton = screen.getByRole('button', { name: 'Declare' })
    expect(declareButton).toBeDisabled()

    await user.type(screen.getByLabelText('Reason'), 'Approved overspend')
    await user.selectOptions(screen.getByLabelText(/Supporting document/), '102')
    expect(declareButton).toBeEnabled()
    await user.click(declareButton)

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(`${BASE}/claims/10/above-ceiling/declarations`, {
      componentType: 'JOURNEY_LEG', legId: 1, stayId: null, tourDate: null, reason: 'Approved overspend', supportingDocumentId: 102,
    }))
  })

  it('adds an employee-claimed DA amount for a tour date', async () => {
    const user = userEvent.setup()
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [leg()],
      [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [],
      [`GET ${BASE}/cities`]: [],
      [`GET ${BASE}/claims`]: [claim()],
      [`POST ${BASE}/claims/10/da-claim-lines`]: { id: 1, claimId: 10, tourDate: '2026-03-02', claimedAmount: 700, calculationSnapshotId: 50 },
    })
    renderPage()

    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    const daSection = (await screen.findByText('Employee-Claimed Daily Allowance (DA)')).closest('div') as HTMLElement
    fireEvent.change(daSection.querySelector('input[type="date"]') as HTMLInputElement, { target: { value: '2026-03-02' } })
    await user.type(within(daSection).getByLabelText('Claimed Amount'), '700')
    await user.click(within(daSection).getByRole('button', { name: 'Save DA Claim' }))

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(`${BASE}/claims/10/da-claim-lines`, { tourDate: '2026-03-02', claimedAmount: 700 }))
  })

  it('loads rail and air class options from the master endpoint', async () => {
    const user = userEvent.setup()
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [],
      [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/cities`]: [],
      [`GET ${BASE}/claims`]: [claim()],
      'GET /v1/master/travel-classes': [
        { id: 10, journeyMode: 'RAIL', travelCategory: 'SLEEPER', classCode: 'CUSTOM_CLASS', classLabel: 'Configured Rail Class', eligibilityRank: 2 },
        { id: 11, journeyMode: 'AIR', travelCategory: 'STANDARD', classCode: 'FIRST', classLabel: 'Configured First Class', eligibilityRank: 4 },
      ],
    })
    renderPage()
    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    const section = (await screen.findByText('Add Journey Leg')).closest('div') as HTMLElement
    await user.selectOptions(within(section).getByLabelText('Travel Category'), 'SLEEPER')
    expect(within(section).getByRole('option', { name: 'Configured Rail Class' })).toBeInTheDocument()
    expect(within(section).queryByRole('option', { name: '2AC' })).toBeNull()
    await user.selectOptions(within(section).getByLabelText('Travel Class'), 'CUSTOM_CLASS')
    await user.selectOptions(within(section).getByLabelText('Mode'), 'AIR')
    expect(within(section).getByLabelText('Travel Class')).toHaveValue('')
    expect(within(section).getByRole('option', { name: 'Configured First Class' })).toBeInTheDocument()
    expect(within(section).queryByRole('option', { name: 'Configured Rail Class' })).toBeNull()
  })

  // ---- V215: Tour Locations ----------------------------------------------------

  const cityDelhi = { cityId: 1, cityName: 'Delhi', stateCode: 'DL', tadaCityClass: 'X_CITY' }
  const cityJaipur = { cityId: 2, cityName: 'Jaipur', stateCode: 'RJ', tadaCityClass: 'OTHERS' }

  it('shows Tour Locations with a read-only derived city class and effective arrival timestamp', async () => {
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [],
      [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [tourLocation()],
      [`GET ${BASE}/cities`]: [cityDelhi, cityJaipur],
      [`GET ${BASE}/claims`]: [claim()],
    })
    const user = userEvent.setup()
    renderPage()

    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    expect(await screen.findByText('1. Delhi, Delhi')).toBeInTheDocument()
    expect(screen.getByText('X City')).toBeInTheDocument()
    expect(screen.getByText(/Effective arrival: 2026-03-01 09:00/)).toBeInTheDocument()
  })

  it('searches the canonical city picker and adds a Tour Location with the selected cityId and arrival timestamp', async () => {
    const user = userEvent.setup()
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [],
      [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [],
      [`GET ${BASE}/cities`]: [cityDelhi, cityJaipur],
      [`GET ${BASE}/claims`]: [claim()],
      [`POST ${BASE}/claims/10/tour-locations`]: tourLocation({ id: 2, cityId: 2, cityName: 'Jaipur', stateCode: 'RJ', tadaCityClass: 'OTHERS', sequenceNo: 1 }),
    })
    renderPage()

    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    const addSection = (await screen.findByText('Add Tour Location')).closest('div') as HTMLElement

    await user.selectOptions(within(addSection).getByLabelText('State / UT'), 'RJ')
    const citySelect = within(addSection).getByLabelText('Select City') as HTMLSelectElement
    expect(within(citySelect).queryByText('Delhi, DL')).toBeNull()
    await user.selectOptions(citySelect, '2')
    expect(within(addSection).getByLabelText('Derived Class')).toHaveValue('Non-X')
    fireEvent.change(within(addSection).getByLabelText('Effective Arrival'), { target: { value: '2026-03-02T10:00' } })
    await user.click(within(addSection).getByRole('button', { name: '+ Add Tour Location' }))

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(
      `${BASE}/claims/10/tour-locations`, { cityId: 2, arrivalDateTime: '2026-03-02T10:00', stateCode: 'RJ' },
    ))
  })

  it('saves an Other destination as Non-X and resets the city when state changes', async () => {
    const user = userEvent.setup()
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [],
      [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [],
      [`GET ${BASE}/cities`]: [cityDelhi, cityJaipur],
      [`GET ${BASE}/claims`]: [claim()],
      [`POST ${BASE}/claims/10/tour-locations`]: tourLocation({ cityId: null, cityName: 'Siliguri', stateCode: 'WB', tadaCityClass: 'OTHERS' }),
    })
    renderPage()
    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    const section = (await screen.findByText('Add Tour Location')).closest('div') as HTMLElement
    const add = within(section).getByRole('button', { name: '+ Add Tour Location' })
    expect(add).toBeDisabled()
    await user.selectOptions(within(section).getByLabelText('State / UT'), 'WB')
    await user.selectOptions(within(section).getByLabelText('Select City'), 'OTHER')
    const classification = within(section).getByLabelText('Derived Class')
    expect(within(classification).getAllByRole('option')).toHaveLength(1)
    expect(within(classification).getByRole('option', { name: 'Non-X' })).toBeInTheDocument()
    fireEvent.change(within(section).getByLabelText('Effective Arrival'), { target: { value: '2026-03-02T13:00' } })
    expect(add).toBeDisabled()
    await user.type(within(section).getByLabelText('Other City / Town'), ' Siliguri ')
    expect(add).toBeEnabled()
    await user.click(add)
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(`${BASE}/claims/10/tour-locations`, {
      cityId: null, stateCode: 'WB', otherCityName: 'Siliguri', tadaCityClass: 'OTHERS', arrivalDateTime: '2026-03-02T13:00',
    }))
    await waitFor(() => expect(within(section).getByLabelText('State / UT')).toHaveValue(''))
    await user.selectOptions(within(section).getByLabelText('State / UT'), 'DL')
    await user.selectOptions(within(section).getByLabelText('Select City'), '1')
    expect(within(section).getByLabelText('Derived Class')).toHaveValue('X City')
    await user.selectOptions(within(section).getByLabelText('State / UT'), 'WB')
    expect(within(section).getByLabelText('Select City')).toHaveValue('')
    expect(within(section).getByLabelText('Derived Class')).toHaveValue('')
    expect(add).toBeDisabled()
  })

  it('removes a Tour Location', async () => {
    const user = userEvent.setup()
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [],
      [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [tourLocation()],
      [`GET ${BASE}/cities`]: [cityDelhi],
      [`GET ${BASE}/claims`]: [claim()],
      [`DELETE ${BASE}/claims/10/tour-locations/1`]: [],
    })
    renderPage()

    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    await screen.findByText('1. Delhi, Delhi')
    await user.click(screen.getByRole('button', { name: 'Remove' }))

    await waitFor(() => expect(apiClient.delete).toHaveBeenCalledWith(`${BASE}/claims/10/tour-locations/1`))
  })

  it('links a Tour Location to a new journey leg', async () => {
    const user = userEvent.setup()
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [],
      [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [tourLocation()],
      [`GET ${BASE}/cities`]: [cityDelhi],
      [`GET ${BASE}/claims`]: [claim()],
      [`POST ${BASE}/claims/10/legs`]: [leg({ tourLocationId: 1 })],
    })
    renderPage()

    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    const addLegSection = screen.getByText('Add Journey Leg').closest('div') as HTMLElement
    await user.type(within(addLegSection).getByLabelText('Departure Station'), 'Delhi')
    await user.type(within(addLegSection).getByLabelText('Arrival Station'), 'Jaipur')
    const legDateInputs = addLegSection.querySelectorAll('input[type="date"]')
    fireEvent.change(legDateInputs[0], { target: { value: '2026-03-01' } })
    fireEvent.change(legDateInputs[1], { target: { value: '2026-03-01' } })
    const legTimeInputs = addLegSection.querySelectorAll('input[type="time"]')
    fireEvent.change(legTimeInputs[0], { target: { value: '09:00' } })
    fireEvent.change(legTimeInputs[1], { target: { value: '12:00' } })
    await user.selectOptions(within(addLegSection).getByLabelText('Travel Category'), 'SLEEPER')
    await user.selectOptions(within(addLegSection).getByLabelText('Travel Class'), '3AC')
    await user.type(within(addLegSection).getByLabelText(/Ticket \/ PNR No/), 'TKT-9')
    await user.type(within(addLegSection).getByLabelText(/Fare Amount/), '500')
    await user.selectOptions(within(addLegSection).getByLabelText('Tour Location', { exact: false }), '1')
    await user.click(within(addLegSection).getByRole('button', { name: '+ Add Journey Leg' }))

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(
      `${BASE}/claims/10/legs`, expect.objectContaining({ tourLocationId: 1 }),
    ))
  })

  it('requires a Tour Location before an overnight stay can be added', async () => {
    const user = userEvent.setup()
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [leg()],
      [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [tourLocation()],
      [`GET ${BASE}/cities`]: [cityDelhi],
      [`GET ${BASE}/claims`]: [claim()],
    })
    renderPage()

    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    const addStaySection = screen.getByText('Add Overnight Stay').closest('div') as HTMLElement
    const addButton = within(addStaySection).getByRole('button', { name: '+ Add Overnight Stay' })

    fireEvent.change(addStaySection.querySelectorAll('input[type="date"]')[0], { target: { value: '2026-03-01' } })
    await user.type(within(addStaySection).getByLabelText('City / Location'), 'Delhi')
    const dateTimeInputs = addStaySection.querySelectorAll('input[type="datetime-local"]')
    fireEvent.change(dateTimeInputs[0], { target: { value: '2026-03-01T20:00' } })
    fireEvent.change(dateTimeInputs[1], { target: { value: '2026-03-02T09:00' } })
    await user.type(within(addStaySection).getByLabelText('Number of Nights'), '1')
    await user.selectOptions(within(addStaySection).getByLabelText('Accommodation Type'), 'HOTEL')

    expect(addButton).toBeDisabled()

    await user.selectOptions(within(addStaySection).getByLabelText('Tour Location', { exact: false }), '1')
    expect(addButton).toBeEnabled()
  })
  it('records office-paid accommodation with zero employee reimbursement', async () => {
    const user = userEvent.setup()
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [leg()],
      [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [],
      [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/claims/10/tour-locations`]: [tourLocation()],
      [`GET ${BASE}/cities`]: [cityDelhi],
      [`GET ${BASE}/claims`]: [claim()],
      [`POST ${BASE}/claims/10/overnight-stays`]: [],
    })
    renderPage()
    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    const section = screen.getByText('Add Overnight Stay').closest('div') as HTMLElement
    fireEvent.change(section.querySelector('input[type="date"]')!, { target: { value: '2026-03-01' } })
    await user.type(within(section).getByLabelText('City / Location'), 'Malda')
    const times = section.querySelectorAll('input[type="datetime-local"]')
    fireEvent.change(times[0], { target: { value: '2026-03-01T23:30' } })
    fireEvent.change(times[1], { target: { value: '2026-03-02T10:00' } })
    await user.type(within(section).getByLabelText('Number of Nights'), '1')
    await user.selectOptions(within(section).getByLabelText('Accommodation Type'), 'HOTEL')
    await user.selectOptions(within(section).getByLabelText('Tour Location', { exact: false }), '1')
    const amount = within(section).getByLabelText(/Accommodation Bill Amount/)
    await user.type(amount, '3000')
    await user.click(within(section).getByLabelText('Accommodation arranged / paid by office'))
    expect(amount).toBeDisabled()
    await user.click(within(section).getByRole('button', { name: '+ Add Overnight Stay' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(`${BASE}/claims/10/overnight-stays`,
      expect.objectContaining({ officeArranged: true, claimedAmount: 0, numberOfNights: 1 })))
  })

  it('saves Own Car mileage without a fare bill and offers actual claims only for Taxi/Auto', async () => {
    const user = userEvent.setup()
    mockApi({
      [`GET ${BASE}/claims/10/legs`]: [], [`GET ${BASE}/claims/10/overnight-stays`]: [],
      [`GET ${BASE}/claims/10/documents`]: [], [`GET ${BASE}/claims/10/tour-locations`]: [],
      [`GET ${BASE}/claims/10/above-ceiling/exceedances`]: [], [`GET ${BASE}/claims/10/da-claim-lines`]: [],
      [`GET ${BASE}/cities`]: [], [`GET ${BASE}/claims`]: [claim()],
      [`POST ${BASE}/claims/10/legs`]: [],
    })
    renderPage()
    await user.click(await screen.findByRole('button', { name: 'Edit' }))
    const section = screen.getByText('Add Journey Leg').closest('div') as HTMLElement
    await user.selectOptions(within(section).getByLabelText('Mode'), 'ROAD')
    await user.selectOptions(within(section).getByLabelText('Road Vehicle Type'), 'CAR')
    expect(within(section).queryByLabelText(/Fare Amount/)).toBeNull()
    expect(within(section).queryByLabelText(/Request actual Taxi/)).toBeNull()
    await user.type(within(section).getByLabelText('Departure Station'), 'Howrah')
    await user.type(within(section).getByLabelText('Arrival Station'), 'Konnagar')
    const dates = section.querySelectorAll('input[type="date"]')
    fireEvent.change(dates[0], { target: { value: '2026-03-01' } }); fireEvent.change(dates[1], { target: { value: '2026-03-01' } })
    const times = section.querySelectorAll('input[type="time"]')
    fireEvent.change(times[0], { target: { value: '10:00' } }); fireEvent.change(times[1], { target: { value: '11:00' } })
    await user.type(within(section).getByLabelText('Distance (km)'), '15')
    await user.click(within(section).getByRole('button', { name: '+ Add Journey Leg' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(`${BASE}/claims/10/legs`,
      expect.objectContaining({ roadVehicleType: 'CAR', selfVehicleMileageClaim: true, actualFareClaim: false, fareAmount: null, distanceKm: 15 })))
    await user.selectOptions(within(section).getByLabelText('Mode'), 'ROAD')
    await user.selectOptions(within(section).getByLabelText('Road Vehicle Type'), 'TAXI')
    expect(within(section).getByLabelText(/Request actual Taxi/)).toBeInTheDocument()
  })

})
