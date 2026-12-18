import { useEffect, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useSearchParams } from 'react-router-dom'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { useToast } from '../../components/common/ToastProvider'
import { Modal } from '../../components/common/Modal'
import { DatePicker } from '../../components/common/DatePicker'
import {
  Badge,
  Card,
  EmptyState,
  ErrorState,
  LoadingState,
  PageHeader,
  PrimaryButton,
  SecondaryButton,
} from '../../components/common/ui'
import { describeApiError } from '../../lib/apiError'
import { formatDate, formatInstantIST } from '../../lib/date'
import { useTravelClasses, canonicalCategory, canonicalTravelClass } from '../../lib/travelClasses'
import type {
  StateOptionResponse,
  TravelClaimAboveCeilingDeclarationRequest,
  TravelClaimAboveCeilingDeclarationResponse,
  TravelClaimAboveCeilingExceedance,
  TravelClaimAccommodationType,
  TravelClaimActionHistoryEntry,
  TravelClaimCityLookupResponse,
  TravelClaimDaClaimLineRequest,
  TravelClaimDaClaimLineResponse,
  TravelClaimDocumentCategory,
  TravelClaimDocumentResponse,
  TravelClaimJourneyLegRequest,
  TravelClaimJourneyLegResponse,
  TravelClaimJourneyMode,
  TravelClaimOvernightStayRequest,
  TravelClaimOvernightStayResponse,
  TravelClaimRequest,
  TravelClaimResponse,
  TravelClaimStatus,
  TravelClaimTourLocationRequest,
  TravelClaimTourLocationResponse,
  TravelClaimTourNature,
} from '../../types/api'

function portalBase(employeeCode: string): string {
  return `/v1/travel-claims/portal/employee/${employeeCode}`
}

const EDITABLE_STATUSES: TravelClaimStatus[] = ['DRAFT', 'RETURNED_FOR_CORRECTION']
const CANCELLABLE_STATUSES: TravelClaimStatus[] = ['DRAFT', 'SUBMITTED']

const TOUR_LOCATION_HELP = 'Select the destination state and city. Choose Other to enter a town absent from the list; Other destinations use Non-X class. Destination class drives the provisional TA/DA preview and is verified by HR Bill Section.'
const TA2_DISCLAIMER = 'Provisional only - calculated from your declared journey facts and destination categories. This is not a sanction or payment decision; HR Bill verification in a later phase produces the authoritative verified calculation.'

const JOURNEY_MODES: TravelClaimJourneyMode[] = ['AIR', 'RAIL', 'ROAD', 'WATER']
const TOUR_NATURES: TravelClaimTourNature[] = ['LOCAL_TOUR', 'OUTSTATION']
const ACCOMMODATION_TYPES: TravelClaimAccommodationType[] = ['HOTEL', 'GUEST_HOUSE', 'OFFICIAL_ACCOMMODATION', 'OTHER']
const WATER_CLASSES = ['B_CABIN', 'A_CABIN', 'DELUXE']
const ROAD_VEHICLES = ['BIKE', 'AUTO', 'TAXI', 'CAR', 'BUS'] as const

/** TA4: read-only status the employee sees for HR's physical-document custody checkpoint. */
function physicalBillReceiptLabel(claim: TravelClaimResponse): string | null {
  if (claim.status === 'DRAFT' || claim.status === 'CANCELLED') return null
  if (claim.physicalBillStatus === 'RECEIVED') {
    return `Physical signed bill received by HR${claim.physicalBillStatusAt ? ` on ${formatDate(claim.physicalBillStatusAt)}` : ''}.`
  }
  if (claim.physicalBillStatus === 'NOT_RECEIVED') {
    return 'HR has recorded the physical signed bill as not yet received - please submit it to HR Bill Section.'
  }
  return 'Physical signed bill pending receipt by HR.'
}

/** TA5: read-only status the employee sees for Finance's examination/approval/payment stage. Never reveals internal notes, reasons, or maker/checker identities. */
function financeStageDisplayLabel(claim: TravelClaimResponse): string | null {
  switch (claim.financeStageLabel) {
    case 'FORWARDED_TO_FINANCE': return 'Forwarded to Finance for approval.'
    case 'UNDER_FINANCE_EXAMINATION': return 'Under Finance examination.'
    case 'RETURNED_TO_HR': return 'Returned to HR by Finance - awaiting HR to resolve and re-forward.'
    case 'FINANCE_APPROVED': return 'Finance approved.'
    case 'PAYMENT_PREPARED': return 'Finance approved - payment prepared.'
    case 'PAYMENT_RECORDED': return 'Payment recorded/released.'
    default: return null
  }
}

function statusTone(status: TravelClaimStatus): 'neutral' | 'success' | 'warning' | 'danger' | 'brand' {
  switch (status) {
    case 'HR_APPROVED':
    case 'FINANCIALLY_APPROVED':
      return 'success'
    case 'SUBMITTED':
    case 'HR_VERIFIED':
      return 'brand'
    case 'RETURNED_FOR_CORRECTION':
      return 'warning'
    case 'HR_REJECTED':
    case 'FINANCIALLY_REJECTED':
    case 'CANCELLED':
      return 'danger'
    default:
      return 'neutral'
  }
}

const inputClass = 'mt-1 block w-full min-w-0 rounded-md border border-slate-300 bg-white px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-brand-forest/30'
const checkboxClass = 'h-4 w-4 accent-brand-forest'

// ---- Draft claim form ------------------------------------------------------

interface DraftFormState {
  priorApprovalReference: string
  priorApprovalDate: string
  purpose: string
  approvalParticulars: string
  tourStartDate: string
  tourEndDate: string
  tourNature: '' | TravelClaimTourNature
  advanceReceived: string
  claimRemarks: string
}

function emptyDraftForm(): DraftFormState {
  return { priorApprovalReference: '', priorApprovalDate: '', purpose: '', approvalParticulars: '', tourStartDate: '', tourEndDate: '', tourNature: '', advanceReceived: '', claimRemarks: '' }
}

function draftFormFrom(claim: TravelClaimResponse): DraftFormState {
  return {
    priorApprovalReference: claim.priorApprovalReference ?? '',
    priorApprovalDate: claim.priorApprovalDate ?? '',
    purpose: claim.purpose ?? '',
    approvalParticulars: claim.approvalParticulars ?? '',
    tourStartDate: claim.tourStartDate ?? '',
    tourEndDate: claim.tourEndDate ?? '',
    tourNature: claim.tourNature ?? '',
    advanceReceived: claim.advanceReceived != null ? String(claim.advanceReceived) : '',
    claimRemarks: claim.claimRemarks ?? '',
  }
}

function draftPayload(f: DraftFormState): TravelClaimRequest {
  return {
    priorApprovalReference: f.priorApprovalReference.trim() || null,
    priorApprovalDate: f.priorApprovalDate || null,
    purpose: f.purpose.trim() || null,
    approvalParticulars: f.approvalParticulars.trim() || null,
    tourStartDate: f.tourStartDate || null,
    tourEndDate: f.tourEndDate || null,
    tourNature: f.tourNature || null,
    advanceReceived: f.advanceReceived.trim() ? Number(f.advanceReceived) : null,
    claimRemarks: f.claimRemarks.trim() || null,
  }
}

// ---- Journey leg form -------------------------------------------------------

interface LegFormState {
  departureStation: string
  departureDate: string
  departureTime: string
  arrivalStation: string
  arrivalDate: string
  arrivalTime: string
  journeyMode: TravelClaimJourneyMode
  travelClass: string
  travelCategory: string
  roadVehicleType: string
  selfVehicle: boolean
  actualFareClaim: boolean
  distanceKm: string
  ticketOrReceiptNumber: string
  fareAmount: string
  ordinaryRoadMileageRate: string
  admissibleRoadMileageRate: string
  railConnected: boolean
  officeArranged: boolean
  nonReimbursableReason: string
  outOfTourException: boolean
  outOfTourExceptionReason: string
  tourNature: '' | TravelClaimTourNature
  tourLocationId: string
  purpose: string
  remarks: string
}

function emptyLegForm(): LegFormState {
  return {
    departureStation: '', departureDate: '', departureTime: '', arrivalStation: '', arrivalDate: '', arrivalTime: '',
    journeyMode: 'RAIL', travelClass: '', travelCategory: '', roadVehicleType: '', selfVehicle: false, actualFareClaim: false, distanceKm: '', ticketOrReceiptNumber: '',
    fareAmount: '', ordinaryRoadMileageRate: '', admissibleRoadMileageRate: '', railConnected: false, officeArranged: false,
    nonReimbursableReason: '', outOfTourException: false, outOfTourExceptionReason: '', tourNature: '', tourLocationId: '',
    purpose: '', remarks: '',
  }
}

function legFormFrom(leg: TravelClaimJourneyLegResponse): LegFormState {
  return {
    departureStation: leg.departureStation, departureDate: leg.departureDate, departureTime: leg.departureTime ?? '',
    arrivalStation: leg.arrivalStation, arrivalDate: leg.arrivalDate, arrivalTime: leg.arrivalTime ?? '',
    journeyMode: leg.journeyMode as TravelClaimJourneyMode,
    travelClass: canonicalTravelClass(leg.journeyMode, leg.travelCategory ?? '', leg.travelClass ?? ''), travelCategory: canonicalCategory(leg.travelCategory ?? ''),
    roadVehicleType: leg.roadVehicleType === 'OWN_TWO_WHEELER' ? 'BIKE' : leg.roadVehicleType === 'OWN_CAR' ? 'CAR' : leg.roadVehicleType === 'CAR' && !leg.selfVehicleMileageClaim ? 'TAXI' : leg.roadVehicleType ?? '',
    selfVehicle: Boolean(leg.selfVehicleMileageClaim) || leg.roadVehicleType === 'OWN_CAR' || leg.roadVehicleType === 'OWN_TWO_WHEELER',
    actualFareClaim: Boolean(leg.actualFareClaim),
    distanceKm: leg.distanceKm != null ? String(leg.distanceKm) : '',
    ticketOrReceiptNumber: leg.ticketOrReceiptNumber ?? '',
    fareAmount: leg.fareAmount != null ? String(leg.fareAmount) : '',
    ordinaryRoadMileageRate: leg.ordinaryRoadMileageRate != null ? String(leg.ordinaryRoadMileageRate) : '',
    admissibleRoadMileageRate: leg.admissibleRoadMileageRate != null ? String(leg.admissibleRoadMileageRate) : '',
    railConnected: Boolean(leg.railConnected), officeArranged: leg.officeArranged,
    nonReimbursableReason: leg.nonReimbursableReason ?? '',
    outOfTourException: leg.outOfTourException, outOfTourExceptionReason: leg.outOfTourExceptionReason ?? '',
    tourNature: '',
    tourLocationId: leg.tourLocationId != null ? String(leg.tourLocationId) : '',
    purpose: leg.purpose ?? '', remarks: leg.remarks ?? '',
  }
}

function legPayload(f: LegFormState): TravelClaimJourneyLegRequest {
  const isRoad = f.journeyMode === 'ROAD'
  const officeArranged = f.officeArranged
  const roadVehicleType = isRoad ? f.roadVehicleType || null : null
  return {
    departureStation: f.departureStation.trim(),
    departureDate: f.departureDate,
    departureTime: f.departureTime || null,
    arrivalStation: f.arrivalStation.trim(),
    arrivalDate: f.arrivalDate,
    arrivalTime: f.arrivalTime || null,
    journeyMode: f.journeyMode,
    travelClass: isRoad ? null : f.travelClass.trim() || null,
    distanceKm: f.distanceKm.trim() ? Number(f.distanceKm) : null,
    // Air/Rail office bookings still need their ticket or PNR reference; Road has no employee ticket field.
    ticketOrReceiptNumber: isRoad ? null : f.ticketOrReceiptNumber.trim() || null,
    fareAmount: officeArranged ? null : f.fareAmount.trim() ? Number(f.fareAmount) : null,
    ordinaryRoadMileageRate: null,
    admissibleRoadMileageRate: null,
    railConnected: f.railConnected,
    officeArranged: f.officeArranged,
    nonReimbursableReason: f.nonReimbursableReason.trim() || null,
    outOfTourException: f.outOfTourException,
    outOfTourExceptionReason: f.outOfTourExceptionReason.trim() || null,
    purpose: f.purpose.trim() || null,
    remarks: f.remarks.trim() || null,
    tourNature: null,
    // AIR/WATER policy rows use the fixed STANDARD category; only Rail exposes a category choice.
    travelCategory: isRoad ? null : f.journeyMode === 'RAIL' ? f.travelCategory.trim() || null : 'STANDARD',
    roadVehicleType,
    // Never sent directly - the canonical city class comes only from the linked Tour Location.
    tourLocationCityCategory: null,
    selfVehicleMileageClaim: isRoad && !officeArranged && (f.selfVehicle || roadVehicleType === 'CAR'),
    actualFareClaim: isRoad && ['TAXI', 'AUTO'].includes(roadVehicleType ?? '') && !f.selfVehicle && !officeArranged && f.actualFareClaim,
    tourLocationId: f.tourLocationId ? Number(f.tourLocationId) : null,
  }
}

// ---- Overnight stay form ----------------------------------------------------

interface StayFormState {
  stayDate: string
  cityOrLocation: string
  hotelOrGuestHouseName: string
  checkInDateTime: string
  checkOutDateTime: string
  numberOfNights: string
  accommodationType: '' | TravelClaimAccommodationType
  intimationReference: string
  outOfTourException: boolean
  outOfTourExceptionReason: string
  remarks: string
  tourLocationId: string
  claimedAmount: string
  officeArranged: boolean
}

function emptyStayForm(): StayFormState {
  return {
    stayDate: '', cityOrLocation: '', hotelOrGuestHouseName: '', checkInDateTime: '', checkOutDateTime: '', numberOfNights: '',
    accommodationType: '', intimationReference: '', outOfTourException: false, outOfTourExceptionReason: '', remarks: '',
    tourLocationId: '', claimedAmount: '', officeArranged: false,
  }
}

function stayFormFrom(stay: TravelClaimOvernightStayResponse): StayFormState {
  return {
    stayDate: stay.stayDate, cityOrLocation: stay.cityOrLocation, hotelOrGuestHouseName: stay.hotelOrGuestHouseName ?? '',
    checkInDateTime: stay.checkInDateTime.slice(0, 16), checkOutDateTime: stay.checkOutDateTime.slice(0, 16),
    numberOfNights: stay.numberOfNights != null ? String(stay.numberOfNights) : '',
    accommodationType: (stay.accommodationType as TravelClaimAccommodationType | '') || '',
    intimationReference: stay.intimationReference ?? '', outOfTourException: stay.outOfTourException,
    outOfTourExceptionReason: stay.outOfTourExceptionReason ?? '', remarks: stay.remarks ?? '',
    tourLocationId: stay.tourLocationId != null ? String(stay.tourLocationId) : '',
    claimedAmount: stay.claimedAmount != null ? String(stay.claimedAmount) : '',
    officeArranged: Boolean(stay.officeArranged) || stay.accommodationType === 'OFFICIAL_ACCOMMODATION',
  }
}

function stayPayload(f: StayFormState): TravelClaimOvernightStayRequest {
  return {
    stayDate: f.stayDate,
    cityOrLocation: f.cityOrLocation.trim(),
    hotelOrGuestHouseName: f.hotelOrGuestHouseName.trim() || null,
    checkInDateTime: f.checkInDateTime,
    checkOutDateTime: f.checkOutDateTime,
    numberOfNights: Number(f.numberOfNights),
    accommodationType: f.accommodationType as TravelClaimAccommodationType,
    intimationReference: f.intimationReference.trim() || null,
    outOfTourException: f.outOfTourException,
    outOfTourExceptionReason: f.outOfTourExceptionReason.trim() || null,
    remarks: f.remarks.trim() || null,
    // Never sent directly - the canonical city class comes only from the linked Tour Location.
    tourLocationCityCategory: null,
    claimedAmount: f.officeArranged || f.accommodationType === 'OFFICIAL_ACCOMMODATION' ? 0 : f.claimedAmount.trim() ? Number(f.claimedAmount) : null,
    officeArranged: f.officeArranged || f.accommodationType === 'OFFICIAL_ACCOMMODATION',
    tourLocationId: Number(f.tourLocationId),
  }
}

// ---- Confirm submit/cancel modal -------------------------------------------

type ConfirmAction = { type: 'submit'; claim: TravelClaimResponse } | { type: 'cancel'; claim: TravelClaimResponse }

function ConfirmActionModal({ action, onClose, onConfirm, isPending }: {
  action: ConfirmAction
  onClose: () => void
  onConfirm: (reason: string) => void
  isPending: boolean
}) {
  const [reason, setReason] = useState('')
  const isCancel = action.type === 'cancel'
  const label = action.claim.claimRef ?? '(unsaved draft)'
  return (
    <Modal title={isCancel ? `Cancel Claim ${label}` : `Submit Claim ${label}`} onClose={onClose} maxWidthClassName="max-w-md">
      <p className="text-sm text-slate-600">
        {isCancel
          ? 'This will cancel the claim. This cannot be undone.'
          : 'Once submitted, this claim moves to HR Bill Section for verification and can no longer be edited unless it is returned to you for correction.'}
      </p>
      {isCancel && (
        <label className="mt-3 block text-xs font-medium text-slate-600">
          Reason (optional)
          <textarea value={reason} onChange={(e) => setReason(e.target.value)} rows={2} className={inputClass} />
        </label>
      )}
      <div className="mt-4 flex justify-end gap-2">
        <SecondaryButton onClick={onClose}>Back</SecondaryButton>
        <PrimaryButton disabled={isPending} onClick={() => onConfirm(reason)}>
          {isCancel ? 'Confirm Cancellation' : 'Confirm Submission'}
        </PrimaryButton>
      </div>
    </Modal>
  )
}

// ---- Tour Locations panel ---------------------------------------------------

function tourLocationsKey(employeeCode: string, claimId: number) {
  return ['travel-claim-tour-locations', employeeCode, claimId]
}

function useTourLocationsQuery(employeeCode: string, claimId: number) {
  const base = portalBase(employeeCode)
  return useQuery({
    queryKey: tourLocationsKey(employeeCode, claimId),
    queryFn: async () => (await apiClient.get<TravelClaimTourLocationResponse[]>(`${base}/claims/${claimId}/tour-locations`)).data,
  })
}

/** Describes a location for the leg/stay selects and list displays, e.g. "Delhi, DL (X City)". */
function describeLocation(location: TravelClaimTourLocationResponse): string {
  return `${location.cityName}, ${location.stateCode} (${location.tadaCityClass === 'X_CITY' ? 'X City' : 'Non-X'})`
}

interface TourLocationFormState {
  stateCode: string
  otherCityName: string
  cityId: string
  arrivalDateTime: string
}

function emptyTourLocationForm(): TourLocationFormState {
  return { stateCode: '', otherCityName: '', cityId: '', arrivalDateTime: '' }
}

function TourLocationsPanel({ employeeCode, claimId, editable }: {
  employeeCode: string
  claimId: number
  editable: boolean
  nativeTour?: boolean
}) {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const base = portalBase(employeeCode)

  const locationsQuery = useTourLocationsQuery(employeeCode, claimId)
  const locations = locationsQuery.data ?? []

  const citiesQuery = useQuery({
    queryKey: ['travel-claim-cities', employeeCode],
    queryFn: async () => (await apiClient.get<TravelClaimCityLookupResponse[]>(`${base}/cities`)).data,
  })
  const cities = citiesQuery.data ?? []
  const statesQuery = useQuery({
    queryKey: ['master-states'],
    queryFn: async () => (await apiClient.get<StateOptionResponse[]>('/v1/master/states')).data,
  })
  const states = statesQuery.data ?? []

  const [form, setForm] = useState<TourLocationFormState>(emptyTourLocationForm())

  function invalidate() {
    queryClient.invalidateQueries({ queryKey: tourLocationsKey(employeeCode, claimId) })
  }

  const addMutation = useMutation({
    mutationFn: async () => (await apiClient.post<TravelClaimTourLocationResponse>(`${base}/claims/${claimId}/tour-locations`, {
      cityId: form.cityId === 'OTHER' ? null : Number(form.cityId),
      arrivalDateTime: form.arrivalDateTime,
      stateCode: form.stateCode,
      ...(form.cityId === 'OTHER' ? { otherCityName: form.otherCityName.trim(), tadaCityClass: 'OTHERS' as const } : {}),
    } satisfies TravelClaimTourLocationRequest)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Tour location added.' }); setForm(emptyTourLocationForm()); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not add the tour location.') }),
  })

  const removeMutation = useMutation({
    mutationFn: async (locationId: number) => apiClient.delete(`${base}/claims/${claimId}/tour-locations/${locationId}`),
    onSuccess: () => { show({ tone: 'success', message: 'Tour location removed.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not remove the tour location - check it is not linked to a journey leg or overnight stay.') }),
  })

  const filteredCities = cities.filter((c) => c.stateCode === form.stateCode)
  const selectedCity = filteredCities.find((c) => String(c.cityId) === form.cityId) ?? null
  const isOther = form.cityId === 'OTHER'
  const requiredFilled = Boolean(form.stateCode && form.arrivalDateTime &&
    (isOther ? form.otherCityName.trim() && form.otherCityName.trim().length <= 100 : selectedCity))

  return (
    <section aria-label="Tour Locations">
      <h2 className="text-lg font-semibold text-slate-800">Tour Locations</h2>
      <p className="mt-1 text-sm text-slate-500">{TOUR_LOCATION_HELP}</p>

      {locationsQuery.isLoading && <LoadingState label="Loading tour locations…" />}
      {locationsQuery.isError && <ErrorState message="Could not load tour locations for this claim." />}
      {!locationsQuery.isLoading && locations.length === 0 && <EmptyState message="No tour locations recorded yet." />}

      {statesQuery.isError && <ErrorState message="Could not load states. Please reload the page." />}
      {citiesQuery.isError && <ErrorState message="Could not load cities. Please reload the page." />}
      <div className="mt-4 space-y-2">
        {locations.map((location) => (
          <div key={location.id} className="flex flex-wrap items-center justify-between gap-2 rounded-lg bg-slate-50 p-3">
            <div className="text-sm">
              <span className="font-medium">{location.sequenceNo}. {location.cityName}, {states.find((state) => state.stateCode === location.stateCode)?.stateName ?? location.stateCode}</span>
              <span className="ml-2 text-slate-500">{location.tadaCityClass === 'X_CITY' ? 'X City' : 'Non-X'}</span>
              <span className="ml-2 text-xs text-slate-400">Effective arrival: {location.arrivalDateTime.replace('T', ' ').slice(0, 16)}</span>
            </div>
            {editable && <SecondaryButton disabled={removeMutation.isPending} onClick={() => removeMutation.mutate(location.id)}>Remove</SecondaryButton>}
          </div>
        ))}
      </div>

      {editable && (
        <div className="mt-6 rounded-lg border border-slate-200 p-4">
          <h3 className="font-medium text-slate-700">Add Tour Location</h3>
          <div className="mt-3 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
            <label className="text-sm font-medium text-slate-700">State / UT
              <select className={inputClass} value={form.stateCode} disabled={statesQuery.isLoading || statesQuery.isError}
                onChange={(e) => setForm({ ...form, stateCode: e.target.value, cityId: '', otherCityName: '' })}>
                <option value="">Select a state / UT</option>
                {states.map((state) => <option key={state.stateCode} value={state.stateCode}>{state.stateName}</option>)}
              </select>
            </label>
            <label className="text-sm font-medium text-slate-700">Select City
              <select className={inputClass} value={form.cityId} disabled={!form.stateCode || citiesQuery.isLoading || citiesQuery.isError}
                onChange={(e) => setForm({ ...form, cityId: e.target.value, otherCityName: '' })}>
                <option value="">Select a city</option>
                {filteredCities.map((c) => <option key={c.cityId} value={c.cityId}>{c.cityName}</option>)}
                <option value="OTHER">Other</option>
              </select>
            </label>
            {isOther && <label className="text-sm font-medium text-slate-700">Other City / Town
              <input className={inputClass} maxLength={100} value={form.otherCityName}
                onChange={(e) => setForm({ ...form, otherCityName: e.target.value })} />
            </label>}
            <label className="text-sm font-medium text-slate-700">Derived Class
              {isOther ? <select className={inputClass} value="OTHERS" onChange={() => {}}><option value="OTHERS">Non-X</option></select>
                : <input className={inputClass} readOnly disabled value={selectedCity ? (selectedCity.tadaCityClass === 'X_CITY' ? 'X City' : 'Non-X') : ''} />}
            </label>
            <label className="text-sm font-medium text-slate-700">Effective Arrival
              <input type="datetime-local" className={inputClass} value={form.arrivalDateTime} onChange={(e) => setForm({ ...form, arrivalDateTime: e.target.value })} />
            </label>
          </div>
          <div className="mt-4">
            <PrimaryButton disabled={!requiredFilled || addMutation.isPending} onClick={() => addMutation.mutate()}>
              + Add Tour Location
            </PrimaryButton>
          </div>
        </div>
      )}
    </section>
  )
}

// ---- Journey Event Log panel ------------------------------------------------

function JourneyLegsPanel({ employeeCode, claimId, tourStartDate, editable, onChanged }: {
  employeeCode: string
  claimId: number
  tourStartDate: string | null
  editable: boolean
  onChanged: () => void
}) {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const base = portalBase(employeeCode)
  const classesQuery = useTravelClasses()
  const travelClasses = classesQuery.data ?? []
  const legsKey = ['travel-claim-legs', employeeCode, claimId]

  const legsQuery = useQuery({
    queryKey: legsKey,
    queryFn: async () => (await apiClient.get<TravelClaimJourneyLegResponse[]>(`${base}/claims/${claimId}/legs`)).data,
  })
  const legs = legsQuery.data ?? []

  const locationsQuery = useTourLocationsQuery(employeeCode, claimId)
  const locations = locationsQuery.data ?? []

  const [form, setForm] = useState<LegFormState>(emptyLegForm())
  const [editingLegId, setEditingLegId] = useState<number | null>(null)

  function invalidate() {
    queryClient.invalidateQueries({ queryKey: legsKey })
    queryClient.invalidateQueries({ queryKey: ['travel-claim-calculation-history', employeeCode, claimId] })
    queryClient.invalidateQueries({ queryKey: ['travel-claim-above-ceiling-exceedances', employeeCode, claimId] })
    onChanged()
  }

  const addMutation = useMutation({
    mutationFn: async () => (await apiClient.post<TravelClaimJourneyLegResponse[]>(`${base}/claims/${claimId}/legs`, legPayload(form))).data,
    onSuccess: () => { show({ tone: 'success', message: 'Journey leg added.' }); setForm(emptyLegForm()); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not add the journey leg.') }),
  })
  const updateMutation = useMutation({
    mutationFn: async (legId: number) => (await apiClient.put<TravelClaimJourneyLegResponse[]>(`${base}/claims/${claimId}/legs/${legId}`, legPayload(form))).data,
    onSuccess: () => { show({ tone: 'success', message: 'Journey leg updated.' }); setForm(emptyLegForm()); setEditingLegId(null); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not update the journey leg.') }),
  })
  const removeMutation = useMutation({
    mutationFn: async (legId: number) => (await apiClient.delete<TravelClaimJourneyLegResponse[]>(`${base}/claims/${claimId}/legs/${legId}`)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Journey leg removed.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not remove the journey leg.') }),
  })
  const reorderMutation = useMutation({
    mutationFn: async (orderedIds: number[]) => (await apiClient.post<TravelClaimJourneyLegResponse[]>(`${base}/claims/${claimId}/legs/reorder`, orderedIds)).data,
    onSuccess: () => invalidate(),
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not reorder the journey legs.') }),
  })

  const busy = addMutation.isPending || updateMutation.isPending || removeMutation.isPending || reorderMutation.isPending

  function startEditLeg(leg: TravelClaimJourneyLegResponse) {
    setEditingLegId(leg.id)
    setForm(legFormFrom(leg))
  }
  function cancelEditLeg() {
    setEditingLegId(null)
    setForm(emptyLegForm())
  }
  function moveLeg(index: number, direction: -1 | 1) {
    const target = index + direction
    if (target < 0 || target >= legs.length) return
    const ids = legs.map((l) => l.id)
    const tmp = ids[index]
    ids[index] = ids[target]
    ids[target] = tmp
    reorderMutation.mutate(ids)
  }

  const availableClasses = travelClasses.filter((c) => c.journeyMode === form.journeyMode &&
    c.travelCategory === (form.journeyMode === 'AIR' ? 'STANDARD' : form.travelCategory))
  const availableCategories = [...new Set(travelClasses.filter((c) => c.journeyMode === 'RAIL').map((c) => c.travelCategory))]
  const masterClassRequired = form.journeyMode === 'AIR' || form.journeyMode === 'RAIL'
  const masterClassValid = !masterClassRequired || availableClasses.some((c) => c.classCode === form.travelClass)
  const isRoad = form.journeyMode === 'ROAD'
  const isOfficeArranged = form.officeArranged
  const isSelfRoad = isRoad && (form.selfVehicle || form.roadVehicleType === 'CAR')
  const isInitialLeg = editingLegId ? legs.find((leg) => leg.id === editingLegId)?.sequenceNo === 1 : legs.length === 0
  const precedingLeg = editingLegId
    ? legs[legs.findIndex((leg) => leg.id === editingLegId) - 1]
    : legs[legs.length - 1]
  const departureMatchesTourStart = !isInitialLeg || !tourStartDate || form.departureDate === tourStartDate
  const arrivalAfterDeparture = Boolean(form.departureDate && form.departureTime && form.arrivalDate && form.arrivalTime
    && new Date(`${form.arrivalDate}T${form.arrivalTime}`).getTime() > new Date(`${form.departureDate}T${form.departureTime}`).getTime())
  const startsAfterPrecedingLeg = !precedingLeg || !precedingLeg.arrivalTime || !form.departureDate || !form.departureTime
    || new Date(`${form.departureDate}T${form.departureTime}`).getTime() > new Date(`${precedingLeg.arrivalDate}T${precedingLeg.arrivalTime}`).getTime()
  const ticketRequired = form.journeyMode === 'AIR' || form.journeyMode === 'RAIL'
  const isTaxiOrAuto = isRoad && ['CAR', 'TAXI', 'AUTO'].includes(form.roadVehicleType)
  const fareRequired = !isOfficeArranged && !isSelfRoad && (!isTaxiOrAuto || form.actualFareClaim)
  const requiredFilled = Boolean(masterClassValid && form.departureStation.trim() && form.arrivalStation.trim() && form.departureDate && form.departureTime && form.arrivalDate && form.arrivalTime && form.journeyMode && departureMatchesTourStart && arrivalAfterDeparture && startsAfterPrecedingLeg && (isRoad || form.travelClass) && (form.journeyMode !== 'RAIL' || form.travelCategory) && (!isRoad || form.roadVehicleType) && (!ticketRequired || form.ticketOrReceiptNumber.trim()) && (!fareRequired || form.fareAmount.trim()) && (!isTaxiOrAuto || isOfficeArranged || Number(form.distanceKm) > 0))

  return (
    <section aria-label="Journey Event Log">
      <h2 className="text-lg font-semibold text-slate-800">Journey Event Log</h2>
      {classesQuery.isError && <ErrorState message="Could not load travel classes. Reload the page before saving Rail or Air travel." />}

      <p className="mt-1 text-sm text-slate-500">Record each leg of this tour, in order. Link a Tour Location for a destination/outstation leg - local transit within HQ can leave it unset.</p>

      {legsQuery.isLoading && <LoadingState label="Loading journey legs…" />}
      {legsQuery.isError && <ErrorState message="Could not load journey legs for this claim." />}
      {!legsQuery.isLoading && legs.length === 0 && <EmptyState message="No journey legs recorded yet." />}

      <div className="mt-4 space-y-3">
        {legs.map((leg, index) => (
          <article key={leg.id} className="rounded-lg bg-slate-50 p-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="font-medium">Leg {leg.sequenceNo}: {leg.departureStation} → {leg.arrivalStation}</h3>
              {editable && (
                <div className="flex flex-wrap gap-1">
                  <SecondaryButton disabled={busy || index === 0} onClick={() => moveLeg(index, -1)}>Move up</SecondaryButton>
                  <SecondaryButton disabled={busy || index === legs.length - 1} onClick={() => moveLeg(index, 1)}>Move down</SecondaryButton>
                  <SecondaryButton disabled={busy} onClick={() => startEditLeg(leg)}>Edit</SecondaryButton>
                  <SecondaryButton disabled={busy} onClick={() => removeMutation.mutate(leg.id)}>Remove</SecondaryButton>
                </div>
              )}
            </div>
            <dl className="mt-3 grid gap-3 text-sm sm:grid-cols-2 lg:grid-cols-4">
              <div><dt className="text-xs text-slate-500">Mode</dt><dd>{leg.journeyMode}</dd></div>
              <div><dt className="text-xs text-slate-500">Departure</dt><dd>{formatDate(leg.departureDate)}{leg.departureTime ? ` · ${leg.departureTime}` : ''}</dd></div>
              <div><dt className="text-xs text-slate-500">Arrival</dt><dd>{formatDate(leg.arrivalDate)}{leg.arrivalTime ? ` · ${leg.arrivalTime}` : ''}</dd></div>
              <div><dt className="text-xs text-slate-500">Distance</dt><dd>{leg.distanceKm != null ? `${leg.distanceKm} km` : '-'}</dd></div>
              <div><dt className="text-xs text-slate-500">Destination</dt><dd>{leg.arrivalStation}</dd></div>
              <div><dt className="text-xs text-slate-500">Tour Location</dt><dd>{(() => {
                const location = locations.find((l) => l.id === leg.tourLocationId)
                return location ? describeLocation(location) : 'Not linked'
              })()}</dd></div>
            </dl>
          </article>
        ))}
      </div>

      {editable && (
        <div className="mt-6 rounded-lg border border-slate-200 p-4">
          <h3 className="font-medium text-slate-700">{editingLegId ? 'Edit Journey Leg' : 'Add Journey Leg'}</h3>
          <div className="mt-3 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
            <label className="text-sm font-medium text-slate-700">Departure Station
              <input className={inputClass} value={form.departureStation} onChange={(e) => setForm({ ...form, departureStation: e.target.value })} />
            </label>
            <label className="text-sm font-medium text-slate-700">Departure Date
              <DatePicker value={form.departureDate} onChange={(v) => setForm({ ...form, departureDate: v })} />
              {isInitialLeg && tourStartDate && !departureMatchesTourStart && <span className="mt-1 block text-xs font-normal text-red-600">The first departure must be on the tour start date ({formatDate(tourStartDate)}).</span>}
            </label>
            <label className="text-sm font-medium text-slate-700">Departure Time
              <input type="time" className={inputClass} value={form.departureTime} onChange={(e) => setForm({ ...form, departureTime: e.target.value })} />
              {precedingLeg && form.departureDate && form.departureTime && !startsAfterPrecedingLeg && <span className="mt-1 block text-xs font-normal text-red-600">This leg must start after Leg {precedingLeg.sequenceNo} arrives ({formatDate(precedingLeg.arrivalDate)} · {precedingLeg.arrivalTime}).</span>}
            </label>
            <label className="text-sm font-medium text-slate-700">Arrival Station
              <input className={inputClass} value={form.arrivalStation} onChange={(e) => setForm({ ...form, arrivalStation: e.target.value })} />
            </label>
            <label className="text-sm font-medium text-slate-700">Arrival Date
              <DatePicker value={form.arrivalDate} onChange={(v) => setForm({ ...form, arrivalDate: v })} />
            </label>
            <label className="text-sm font-medium text-slate-700">Arrival Time
              <input type="time" className={inputClass} value={form.arrivalTime} onChange={(e) => setForm({ ...form, arrivalTime: e.target.value })} />
              {form.departureDate && form.departureTime && form.arrivalDate && form.arrivalTime && !arrivalAfterDeparture && <span className="mt-1 block text-xs font-normal text-red-600">Arrival must be later than departure.</span>}
            </label>
            <label className="text-sm font-medium text-slate-700">Mode
              <select className={inputClass} value={form.journeyMode} onChange={(e) => setForm({ ...form, journeyMode: e.target.value as TravelClaimJourneyMode, travelClass: '', travelCategory: '', roadVehicleType: '', selfVehicle: false, actualFareClaim: false, officeArranged: false, ticketOrReceiptNumber: '', fareAmount: '' })}>
                {JOURNEY_MODES.map((m) => <option key={m} value={m}>{m.replace(/_/g, ' ')}</option>)}
              </select>
            </label>
            <label className="flex items-center gap-2 self-end pb-2 text-sm font-medium text-slate-700">
              <input type="checkbox" className={checkboxClass} checked={form.officeArranged} onChange={(e) => setForm({ ...form, officeArranged: e.target.checked, fareAmount: e.target.checked ? '' : form.fareAmount, selfVehicle: e.target.checked ? false : form.selfVehicle })} />
              Booking / transport arranged by office
            </label>
            {!isRoad && form.journeyMode !== 'RAIL' && <label className="text-sm font-medium text-slate-700">Travel Class
              <select className={inputClass} value={form.travelClass} disabled={form.journeyMode === 'AIR' && (classesQuery.isLoading || classesQuery.isError)} onChange={(e) => setForm({ ...form, travelClass: e.target.value })}>
                <option value="">Select class</option>
                {form.journeyMode === 'AIR' ? availableClasses.map((c) => <option key={c.id} value={c.classCode}>{c.classLabel}</option>)
                  : WATER_CLASSES.map((c) => <option key={c} value={c}>{c.replace(/_/g, ' ')}</option>)}
              </select>
            </label>}
            {form.journeyMode === 'RAIL' && <><label className="text-sm font-medium text-slate-700">Travel Category
              <select className={inputClass} value={form.travelCategory} onChange={(e) => setForm({ ...form, travelCategory: e.target.value, travelClass: '' })}><option value="">Select category</option>{availableCategories.map((c) => <option key={c} value={c}>{c === 'SLEEPER' ? 'Sleeper / Berth Category' : c === 'CHAIR_CAR' ? 'Chair Car Category' : c}</option>)}</select>
            </label><label className="text-sm font-medium text-slate-700">Travel Class
              <select className={inputClass} value={form.travelClass} disabled={!form.travelCategory || classesQuery.isLoading || classesQuery.isError} onChange={(e) => setForm({ ...form, travelClass: e.target.value })}><option value="">Select class</option>{availableClasses.map((c) => <option key={c.id} value={c.classCode}>{c.classLabel}</option>)}</select>
            </label></>}
            {isTaxiOrAuto && !isSelfRoad && !isOfficeArranged && <label className="flex items-center gap-2 text-sm font-medium text-slate-700">
              <input type="checkbox" className={checkboxClass} checked={form.actualFareClaim}
                onChange={(e) => setForm({ ...form, actualFareClaim: e.target.checked })} />
              Request actual Taxi/Auto fare (bill and Finance approval required)
            </label>}
            {isTaxiOrAuto && !isOfficeArranged && <p className="text-xs text-slate-500 sm:col-span-2 lg:col-span-3">Enter the bill amount in Fare Amount when attaching a bill. A lower recorded fare is paid automatically; otherwise the configured rate multiplied by distance applies. Above-ceiling fare requires a supporting bill and explicit Finance approval.</p>}
            {form.journeyMode === 'ROAD' && (
              <>
                <label className="text-sm font-medium text-slate-700">Road Vehicle Type
                  <select className={inputClass} value={form.roadVehicleType} onChange={(e) => setForm({ ...form, roadVehicleType: e.target.value, selfVehicle: e.target.value === 'CAR', actualFareClaim: false, fareAmount: '' })}><option value="">Select vehicle</option>{ROAD_VEHICLES.map((vehicle) => <option key={vehicle} value={vehicle}>{vehicle === 'CAR' ? 'Own Car' : vehicle[0] + vehicle.slice(1).toLowerCase()}</option>)}</select>
                </label>
                {(form.roadVehicleType === 'BIKE' || form.roadVehicleType === 'CAR') && <label className={`flex items-center gap-2 self-center text-sm font-medium ${isOfficeArranged ? 'cursor-not-allowed text-slate-400' : 'text-slate-700'}`}><input type="checkbox" className={checkboxClass} checked={form.selfVehicle} disabled={isOfficeArranged || form.roadVehicleType === 'CAR'} onChange={(e) => setForm({ ...form, selfVehicle: e.target.checked })} />Self vehicle <span className="rounded bg-amber-100 px-1.5 py-0.5 text-xs text-amber-800">Mileage claim</span>{isOfficeArranged && <span className="text-xs font-normal">Not available for office-arranged transport</span>}</label>}
              </>
            )}
            {(isRoad && (isSelfRoad || !isOfficeArranged)) && <label className="text-sm font-medium text-slate-700">Distance (km)
              <input type="number" min={0} step={0.1} className={inputClass} value={form.distanceKm} onChange={(e) => setForm({ ...form, distanceKm: e.target.value })} />
            </label>}
            {!isRoad && <label className="text-sm font-medium text-slate-700">Ticket / PNR No. {ticketRequired ? '*' : ''}
              <input className={inputClass} value={form.ticketOrReceiptNumber} onChange={(e) => setForm({ ...form, ticketOrReceiptNumber: e.target.value })} />
            </label>}
            {!isOfficeArranged && !isSelfRoad && <label className="text-sm font-medium text-slate-700">Fare Amount {fareRequired ? '*' : ''}
              <input type="number" min={0} step={0.01} className={inputClass} value={form.fareAmount} onChange={(e) => setForm({ ...form, fareAmount: e.target.value })} />
            </label>}
            <label className="text-sm font-medium text-slate-700">Tour Location
              <select className={inputClass} value={form.tourLocationId} onChange={(e) => setForm({ ...form, tourLocationId: e.target.value })}>
                <option value="">Not linked (HQ / local transit)</option>
                {locations.map((l) => <option key={l.id} value={l.id}>{describeLocation(l)}</option>)}
              </select>
              <span className="mt-1 block text-xs font-normal text-slate-500">Add the destination to Tour Locations above, then link it here.</span>
            </label>
            <label className="flex items-center gap-2 text-sm font-medium text-slate-700">
              <input type="checkbox" className={checkboxClass} checked={form.railConnected} onChange={(e) => setForm({ ...form, railConnected: e.target.checked })} />
              Rail connected (through booking)
            </label>
            {(isOfficeArranged || (!isSelfRoad && form.fareAmount.trim() && Number(form.fareAmount) === 0)) && (
              <label className="text-sm font-medium text-slate-700 sm:col-span-2">Reason (office-arranged / zero fare)
                <input className={inputClass} value={form.nonReimbursableReason} onChange={(e) => setForm({ ...form, nonReimbursableReason: e.target.value })} />
              </label>
            )}
            <label className="flex items-center gap-2 text-sm font-medium text-slate-700">
              <input type="checkbox" className={checkboxClass} checked={form.outOfTourException} onChange={(e) => setForm({ ...form, outOfTourException: e.target.checked })} />
              Out-of-tour-period exception
            </label>
            {form.outOfTourException && (
              <label className="text-sm font-medium text-slate-700 sm:col-span-2">Exception Reason
                <input className={inputClass} value={form.outOfTourExceptionReason} onChange={(e) => setForm({ ...form, outOfTourExceptionReason: e.target.value })} />
              </label>
            )}
            <label className="text-sm font-medium text-slate-700 sm:col-span-2 lg:col-span-3">Purpose
              <input className={inputClass} value={form.purpose} onChange={(e) => setForm({ ...form, purpose: e.target.value })} />
            </label>
            <label className="text-sm font-medium text-slate-700 sm:col-span-2 lg:col-span-3">Remarks
              <textarea className={inputClass} rows={2} value={form.remarks} onChange={(e) => setForm({ ...form, remarks: e.target.value })} />
            </label>
          </div>
          <div className="mt-4 flex gap-2">
            <PrimaryButton disabled={!requiredFilled || busy} onClick={() => (editingLegId ? updateMutation.mutate(editingLegId) : addMutation.mutate())}>
              {editingLegId ? 'Save Changes' : '+ Add Journey Leg'}
            </PrimaryButton>
            {editingLegId && <SecondaryButton disabled={busy} onClick={cancelEditLeg}>Cancel edit</SecondaryButton>}
          </div>
        </div>
      )}
    </section>
  )
}

// ---- Overnight Stay panel ----------------------------------------------------

function OvernightStaysPanel({ employeeCode, claimId, editable }: {
  employeeCode: string
  claimId: number
  editable: boolean
  nativeTour?: boolean
}) {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const base = portalBase(employeeCode)
  const staysKey = ['travel-claim-stays', employeeCode, claimId]

  const staysQuery = useQuery({
    queryKey: staysKey,
    queryFn: async () => (await apiClient.get<TravelClaimOvernightStayResponse[]>(`${base}/claims/${claimId}/overnight-stays`)).data,
  })
  const stays = staysQuery.data ?? []

  const locationsQuery = useTourLocationsQuery(employeeCode, claimId)
  const locations = locationsQuery.data ?? []

  const [form, setForm] = useState<StayFormState>(emptyStayForm())
  const [editingStayId, setEditingStayId] = useState<number | null>(null)

  function invalidate() {
    queryClient.invalidateQueries({ queryKey: staysKey })
  }

  const addMutation = useMutation({
    mutationFn: async () => (await apiClient.post<TravelClaimOvernightStayResponse[]>(`${base}/claims/${claimId}/overnight-stays`, stayPayload(form))).data,
    onSuccess: () => { show({ tone: 'success', message: 'Overnight stay added.' }); setForm(emptyStayForm()); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not add the overnight stay.') }),
  })
  const updateMutation = useMutation({
    mutationFn: async (stayId: number) => (await apiClient.put<TravelClaimOvernightStayResponse[]>(`${base}/claims/${claimId}/overnight-stays/${stayId}`, stayPayload(form))).data,
    onSuccess: () => { show({ tone: 'success', message: 'Overnight stay updated.' }); setForm(emptyStayForm()); setEditingStayId(null); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not update the overnight stay.') }),
  })
  const removeMutation = useMutation({
    mutationFn: async (stayId: number) => (await apiClient.delete<TravelClaimOvernightStayResponse[]>(`${base}/claims/${claimId}/overnight-stays/${stayId}`)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Overnight stay removed.' }); invalidate() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not remove the overnight stay.') }),
  })

  const busy = addMutation.isPending || updateMutation.isPending || removeMutation.isPending

  function startEditStay(stay: TravelClaimOvernightStayResponse) {
    setEditingStayId(stay.id)
    setForm(stayFormFrom(stay))
  }
  function cancelEditStay() {
    setEditingStayId(null)
    setForm(emptyStayForm())
  }

  const officeProvided = form.officeArranged || form.accommodationType === 'OFFICIAL_ACCOMMODATION'
  const calculatedNights = form.checkInDateTime && form.checkOutDateTime
    ? Math.round((Date.parse(form.checkOutDateTime.slice(0, 10)) - Date.parse(form.checkInDateTime.slice(0, 10))) / 86400000) : 0
  const datesConsistent = calculatedNights >= 1 && Number(form.numberOfNights) === calculatedNights && form.stayDate === form.checkInDateTime.slice(0, 10)
  const requiredFilled = Boolean(datesConsistent &&
    form.stayDate && form.cityOrLocation.trim() && form.checkInDateTime && form.checkOutDateTime
    && form.numberOfNights.trim() && Number(form.numberOfNights) >= 1 && form.accommodationType && form.tourLocationId,
  )

  return (
    <section aria-label="Overnight Stay Intimation">
      <h2 className="text-lg font-semibold text-slate-800">Overnight Stay Intimation</h2>
      <p className="mt-1 text-sm text-slate-500">Record every overnight stay during the approved tour. Every stay must link a Tour Location from the list above.</p>

      {staysQuery.isLoading && <LoadingState label="Loading overnight stays…" />}
      {staysQuery.isError && <ErrorState message="Could not load overnight stays for this claim." />}
      {!staysQuery.isLoading && stays.length === 0 && <EmptyState message="No overnight stays recorded yet." />}

      <div className="mt-4 space-y-3">
        {stays.map((stay) => (
          <article key={stay.id} className="rounded-lg bg-slate-50 p-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="font-medium">{stay.cityOrLocation} · {formatDate(stay.stayDate)}</h3>
              {editable && (
                <div className="flex flex-wrap gap-1">
                  <SecondaryButton disabled={busy} onClick={() => startEditStay(stay)}>Edit</SecondaryButton>
                  <SecondaryButton disabled={busy} onClick={() => removeMutation.mutate(stay.id)}>Remove</SecondaryButton>
                </div>
              )}
            </div>
            <dl className="mt-3 grid gap-3 text-sm sm:grid-cols-2 lg:grid-cols-4">
              <div><dt className="text-xs text-slate-500">Accommodation</dt><dd>{stay.accommodationType.replace(/_/g, ' ')}</dd></div>
              <div><dt className="text-xs text-slate-500">Check-in</dt><dd>{stay.checkInDateTime.replace('T', ' ').slice(0, 16)}</dd></div>
              <div><dt className="text-xs text-slate-500">Check-out</dt><dd>{stay.checkOutDateTime.replace('T', ' ').slice(0, 16)}</dd></div>
              <div><dt className="text-xs text-slate-500">Nights</dt><dd>{stay.numberOfNights ?? '-'}</dd></div>
              <div><dt className="text-xs text-slate-500">Tour Location</dt><dd>{(() => {
                const location = locations.find((l) => l.id === stay.tourLocationId)
                return location ? describeLocation(location) : 'Not linked'
              })()}</dd></div>
              <div><dt className="text-xs text-slate-500">Paid by office</dt><dd>{stay.officeArranged || stay.accommodationType === 'OFFICIAL_ACCOMMODATION' ? 'Yes - no employee reimbursement' : 'No'}</dd></div>
              <div><dt className="text-xs text-slate-500">Bill Amount</dt><dd>{stay.claimedAmount != null ? stay.claimedAmount : 'Not entered'}</dd></div>
            </dl>
          </article>
        ))}
      </div>

      {editable && (
        <div className="mt-6 rounded-lg border border-slate-200 p-4">
          <h3 className="font-medium text-slate-700">{editingStayId ? 'Edit Overnight Stay' : 'Add Overnight Stay'}</h3>
          <div className="mt-3 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
            <label className="text-sm font-medium text-slate-700">Stay Date
              <DatePicker value={form.stayDate} onChange={(v) => setForm({ ...form, stayDate: v })} />
            </label>
            <label className="text-sm font-medium text-slate-700">City / Location
              <input className={inputClass} value={form.cityOrLocation} onChange={(e) => setForm({ ...form, cityOrLocation: e.target.value })} />
            </label>
            <label className="text-sm font-medium text-slate-700">Hotel / Guest House Name
              <input className={inputClass} value={form.hotelOrGuestHouseName} onChange={(e) => setForm({ ...form, hotelOrGuestHouseName: e.target.value })} />
            </label>
            <label className="text-sm font-medium text-slate-700">Check-in
              <input type="datetime-local" className={inputClass} value={form.checkInDateTime} onChange={(e) => setForm({ ...form, checkInDateTime: e.target.value })} />
            </label>
            <label className="text-sm font-medium text-slate-700">Check-out
              <input type="datetime-local" className={inputClass} value={form.checkOutDateTime} onChange={(e) => setForm({ ...form, checkOutDateTime: e.target.value })} />
            </label>
            <label className="text-sm font-medium text-slate-700">Number of Nights
              <input aria-label="Number of Nights" type="number" min={1} step={1} className={inputClass} value={form.numberOfNights} onChange={(e) => setForm({ ...form, numberOfNights: e.target.value })} />
              {form.checkInDateTime && form.checkOutDateTime && <span className="mt-1 block text-xs font-normal text-slate-500">Recorded dates cover {calculatedNights} night(s). Checkout day does not add a night.</span>}
              {!datesConsistent && form.checkInDateTime && form.checkOutDateTime && <span className="text-xs text-red-600">Match the stay date to check-in and enter the exact number of nights.</span>}
            </label>
            <label className="text-sm font-medium text-slate-700">Accommodation Type
              <select className={inputClass} value={form.accommodationType} onChange={(e) => setForm({ ...form, accommodationType: e.target.value as '' | TravelClaimAccommodationType })}>
                <option value="">Select type</option>
                {ACCOMMODATION_TYPES.map((t) => <option key={t} value={t}>{t.replace(/_/g, ' ')}</option>)}
              </select>
            </label>
            <label className="text-sm font-medium text-slate-700">Intimation Reference
              <input className={inputClass} value={form.intimationReference} onChange={(e) => setForm({ ...form, intimationReference: e.target.value })} />
            </label>
            <label className="flex items-center gap-2 text-sm font-medium text-slate-700">
              <input type="checkbox" className={checkboxClass} checked={officeProvided} disabled={form.accommodationType === 'OFFICIAL_ACCOMMODATION'}
                onChange={(e) => setForm({ ...form, officeArranged: e.target.checked, claimedAmount: e.target.checked ? '' : form.claimedAmount })} />
              Accommodation arranged / paid by office
            </label>
            <label className="text-sm font-medium text-slate-700">Accommodation Bill Amount
              <input type="number" min={0} step={0.01} className={inputClass} disabled={officeProvided} value={officeProvided ? '' : form.claimedAmount} onChange={(e) => setForm({ ...form, claimedAmount: e.target.value })} />
              <span className="mt-1 block text-xs font-normal text-slate-500">Employee-paid amount only. Upload the bill against this stay under Documents &amp; Declarations; no reimbursement is calculated without it.</span>
            </label>
            <label className="text-sm font-medium text-slate-700">Tour Location *
              <select className={inputClass} value={form.tourLocationId} onChange={(e) => setForm({ ...form, tourLocationId: e.target.value })}>
                <option value="">Select a tour location</option>
                {locations.map((l) => <option key={l.id} value={l.id}>{describeLocation(l)}</option>)}
              </select>
              <span className="mt-1 block text-xs font-normal text-slate-500">Every overnight stay must link a Tour Location - add it above first if it is missing.</span>
            </label>
            <label className="flex items-center gap-2 text-sm font-medium text-slate-700">
              <input type="checkbox" className={checkboxClass} checked={form.outOfTourException} onChange={(e) => setForm({ ...form, outOfTourException: e.target.checked })} />
              Out-of-tour-period exception
            </label>
            {form.outOfTourException && (
              <label className="text-sm font-medium text-slate-700 sm:col-span-2">Exception Reason
                <input className={inputClass} value={form.outOfTourExceptionReason} onChange={(e) => setForm({ ...form, outOfTourExceptionReason: e.target.value })} />
              </label>
            )}
            <label className="text-sm font-medium text-slate-700 sm:col-span-2 lg:col-span-3">Remarks
              <textarea className={inputClass} rows={2} value={form.remarks} onChange={(e) => setForm({ ...form, remarks: e.target.value })} />
            </label>
          </div>
          <div className="mt-4 flex gap-2">
            <PrimaryButton disabled={!requiredFilled || busy} onClick={() => (editingStayId ? updateMutation.mutate(editingStayId) : addMutation.mutate())}>
              {editingStayId ? 'Save Changes' : '+ Add Overnight Stay'}
            </PrimaryButton>
            {editingStayId && <SecondaryButton disabled={busy} onClick={cancelEditStay}>Cancel edit</SecondaryButton>}
          </div>
        </div>
      )}
    </section>
  )
}

// ---- Documents & Declarations panel ----------------------------------------

const DOCUMENT_CATEGORY_LABEL: Record<TravelClaimDocumentCategory, string> = {
  TOUR_PRIOR_APPROVAL: 'Tour / Prior Approval',
  AIR_TICKET: 'Air Ticket / Boarding Pass',
  RAIL_TICKET: 'Rail Ticket',
  ROAD_TICKET: 'Road Ticket / Receipt',
  ACCOMMODATION_BILL: 'Accommodation Bill',
  LOCAL_CONVEYANCE_RECEIPT: 'Local Conveyance Receipt',
  ABOVE_CEILING_JUSTIFICATION: 'Above-Ceiling Justification / Approval',
  OTHER: 'Other Supporting Document',
}

interface ChecklistItem {
  key: string
  label: string
  category: TravelClaimDocumentCategory
  legId: number | null
  stayId: number | null
  required: boolean
  conditionalNote?: string
}

function DocumentUploadRow({
  item, documents, editable, onUpload, onRemove, onDownload, uploading,
}: {
  item: ChecklistItem
  documents: TravelClaimDocumentResponse[]
  editable: boolean
  onUpload: (item: ChecklistItem, file: File) => void
  onRemove: (documentId: number) => void
  onDownload: (documentId: number, filename: string | null) => void
  uploading: boolean
}) {
  const matches = documents.filter((d) => d.category === item.category && d.legId === item.legId && d.stayId === item.stayId)
  const satisfied = matches.length > 0
  return (
    <div className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-slate-200 p-3">
      <div>
        <div className="flex items-center gap-2 text-sm font-medium text-slate-700">
          <Badge tone={satisfied ? 'success' : item.required ? 'danger' : 'neutral'}>
            {satisfied ? 'Uploaded' : item.required ? 'Missing' : 'Optional'}
          </Badge>
          {item.label}
        </div>
        {item.conditionalNote && <p className="mt-1 text-xs text-slate-500">{item.conditionalNote}</p>}
        {matches.map((m) => (
          <div key={m.id} className="mt-1 flex items-center gap-2 text-xs text-slate-500">
            <button type="button" className="truncate underline" onClick={() => onDownload(m.id, m.originalFilename)}>{m.originalFilename ?? 'document'}</button>
            {editable && <button type="button" className="text-red-600 underline" onClick={() => onRemove(m.id)}>Remove</button>}
          </div>
        ))}
      </div>
      {editable && (
        <label className="inline-flex items-center gap-2 rounded-md border border-slate-300 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 shadow-sm hover:bg-slate-50">
          {uploading ? 'Uploading…' : 'Upload'}
          <input
            type="file"
            className="hidden"
            disabled={uploading}
            onChange={(e) => {
              const file = e.target.files?.[0]
              if (file) onUpload(item, file)
              e.target.value = ''
            }}
          />
        </label>
      )}
    </div>
  )
}

function DocumentsPanel({ employeeCode, claimId, editable, nativeTour = false }: {
  employeeCode: string
  claimId: number
  editable: boolean
  nativeTour?: boolean
}) {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const base = portalBase(employeeCode)

  const legsQuery = useQuery({
    queryKey: ['travel-claim-legs', employeeCode, claimId],
    queryFn: async () => (await apiClient.get<TravelClaimJourneyLegResponse[]>(`${base}/claims/${claimId}/legs`)).data,
  })
  const staysQuery = useQuery({
    queryKey: ['travel-claim-stays', employeeCode, claimId],
    queryFn: async () => (await apiClient.get<TravelClaimOvernightStayResponse[]>(`${base}/claims/${claimId}/overnight-stays`)).data,
  })
  const documentsKey = ['travel-claim-documents', employeeCode, claimId]
  const documentsQuery = useQuery({
    queryKey: documentsKey,
    queryFn: async () => (await apiClient.get<TravelClaimDocumentResponse[]>(`${base}/claims/${claimId}/documents`)).data,
  })
  const exceedancesKey = ['travel-claim-above-ceiling-exceedances', employeeCode, claimId]
  const exceedancesQuery = useQuery({
    queryKey: exceedancesKey,
    queryFn: async () => (await apiClient.get<TravelClaimAboveCeilingExceedance[]>(`${base}/claims/${claimId}/above-ceiling/exceedances`)).data,
  })
  const daLinesKey = ['travel-claim-da-claim-lines', employeeCode, claimId]
  const daLinesQuery = useQuery({
    queryKey: daLinesKey,
    queryFn: async () => (await apiClient.get<TravelClaimDaClaimLineResponse[]>(`${base}/claims/${claimId}/da-claim-lines`)).data,
  })

  const legs = legsQuery.data ?? []
  const stays = staysQuery.data ?? []
  const documents = documentsQuery.data ?? []
  const exceedances = exceedancesQuery.data ?? []
  const daLines = daLinesQuery.data ?? []

  const [uploadingKey, setUploadingKey] = useState<string | null>(null)
  const [daForm, setDaForm] = useState<{ tourDate: string; claimedAmount: string }>({ tourDate: '', claimedAmount: '' })
  const [declareReason, setDeclareReason] = useState<Record<string, string>>({})
  const [declareDocId, setDeclareDocId] = useState<Record<string, string>>({})

  function invalidateDocuments() {
    queryClient.invalidateQueries({ queryKey: documentsKey })
    queryClient.invalidateQueries({ queryKey: exceedancesKey })
  }

  const uploadMutation = useMutation({
    mutationFn: async ({ item, file }: { item: ChecklistItem; file: File }) => {
      const formData = new FormData()
      formData.append('file', file)
      formData.append('category', item.category)
      if (item.legId != null) formData.append('legId', String(item.legId))
      if (item.stayId != null) formData.append('stayId', String(item.stayId))
      setUploadingKey(item.key)
      return (await apiClient.post<TravelClaimDocumentResponse>(`${base}/claims/${claimId}/documents`, formData, {
        headers: { 'Content-Type': 'multipart/form-data' },
      })).data
    },
    onSuccess: () => { show({ tone: 'success', message: 'Document uploaded.' }); invalidateDocuments() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not upload the document.') }),
    onSettled: () => setUploadingKey(null),
  })

  const removeMutation = useMutation({
    mutationFn: async (documentId: number) => apiClient.delete(`${base}/claims/${claimId}/documents/${documentId}`),
    onSuccess: () => { show({ tone: 'success', message: 'Document removed.' }); invalidateDocuments() },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not remove the document.') }),
  })

  async function downloadDocument(documentId: number, filename: string | null) {
    try {
      const response = await apiClient.get<Blob>(`${base}/claims/${claimId}/documents/${documentId}/download`, { responseType: 'blob' })
      const url = URL.createObjectURL(response.data)
      const link = document.createElement('a')
      link.href = url
      link.download = filename ?? 'document'
      link.click()
      URL.revokeObjectURL(url)
    } catch (err) {
      show({ tone: 'error', message: describeApiError(err, 'Could not download the document.') })
    }
  }

  const declareMutation = useMutation({
    mutationFn: async (req: TravelClaimAboveCeilingDeclarationRequest) =>
      (await apiClient.post<TravelClaimAboveCeilingDeclarationResponse>(`${base}/claims/${claimId}/above-ceiling/declarations`, req)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Above-ceiling amount declared.' }); queryClient.invalidateQueries({ queryKey: exceedancesKey }) },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not record the declaration.') }),
  })

  const daSetMutation = useMutation({
    mutationFn: async (req: TravelClaimDaClaimLineRequest) =>
      (await apiClient.post<TravelClaimDaClaimLineResponse>(`${base}/claims/${claimId}/da-claim-lines`, req)).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'DA claim saved.' }); setDaForm({ tourDate: '', claimedAmount: '' })
      queryClient.invalidateQueries({ queryKey: daLinesKey }); queryClient.invalidateQueries({ queryKey: exceedancesKey })
    },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not save the DA claim.') }),
  })

  const daRemoveMutation = useMutation({
    mutationFn: async (lineId: number) => apiClient.delete(`${base}/claims/${claimId}/da-claim-lines/${lineId}`),
    onSuccess: () => {
      show({ tone: 'success', message: 'DA claim removed.' })
      queryClient.invalidateQueries({ queryKey: daLinesKey }); queryClient.invalidateQueries({ queryKey: exceedancesKey })
    },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not remove the DA claim.') }),
  })

  const checklist: ChecklistItem[] = []
  checklist.push({ key: 'prior-approval', label: DOCUMENT_CATEGORY_LABEL.TOUR_PRIOR_APPROVAL, category: 'TOUR_PRIOR_APPROVAL', legId: null, stayId: null, required: !nativeTour, conditionalNote: nativeTour ? 'Approved in HRMS — the linked tour sanction provides approval evidence. No duplicate upload is required.' : undefined })
  for (const leg of legs) {
    if (leg.journeyMode === 'AIR') {
      checklist.push({ key: `leg-${leg.id}-air`, label: `Air ticket - Leg ${leg.sequenceNo} (${leg.departureStation} → ${leg.arrivalStation})`, category: 'AIR_TICKET', legId: leg.id, stayId: null, required: true })
    } else if (leg.journeyMode === 'RAIL') {
      checklist.push({ key: `leg-${leg.id}-rail`, label: `Rail ticket - Leg ${leg.sequenceNo} (${leg.departureStation} → ${leg.arrivalStation})`, category: 'RAIL_TICKET', legId: leg.id, stayId: null, required: true })
    } else if (leg.journeyMode === 'ROAD') {
      const exempt = leg.officeArranged || Boolean(leg.selfVehicleMileageClaim) || (['CAR', 'TAXI', 'AUTO'].includes(leg.roadVehicleType ?? '') && !leg.actualFareClaim)
      checklist.push({
        key: `leg-${leg.id}-road`, label: `Road ticket/receipt - Leg ${leg.sequenceNo} (${leg.departureStation} → ${leg.arrivalStation})`,
        category: 'ROAD_TICKET', legId: leg.id, stayId: null, required: !exempt,
        conditionalNote: exempt ? (leg.officeArranged ? 'Not required - office-arranged transport.' : leg.selfVehicleMileageClaim ? 'Not required - self-vehicle mileage claim.' : 'Not required - ceiling settlement. Actual Taxi/Auto fare requests require a bill.') : undefined,
      })
    }
  }
  for (const stay of stays) {
    const exempt = Boolean(stay.officeArranged) || stay.accommodationType === 'OFFICIAL_ACCOMMODATION'
    checklist.push({
      key: `stay-${stay.id}`, label: `Accommodation bill - Stay ${stay.sequenceNo} (${stay.cityOrLocation}, ${formatDate(stay.stayDate)})`,
      category: 'ACCOMMODATION_BILL', legId: null, stayId: stay.id, required: !exempt,
      conditionalNote: exempt ? 'Not required - accommodation arranged / paid by office.' : undefined,
    })
  }
  checklist.push({ key: 'local-conveyance', label: DOCUMENT_CATEGORY_LABEL.LOCAL_CONVEYANCE_RECEIPT, category: 'LOCAL_CONVEYANCE_RECEIPT', legId: null, stayId: null, required: false })
  checklist.push({ key: 'other', label: DOCUMENT_CATEGORY_LABEL.OTHER, category: 'OTHER', legId: null, stayId: null, required: false })

  const missingCount = checklist.filter((i) => i.required && !documents.some((d) => d.category === i.category && d.legId === i.legId && d.stayId === i.stayId)).length
  const undeclaredExceedances = exceedances.filter((e) => !e.declared)
  const justificationDocs = documents.filter((d) => d.category === 'ABOVE_CEILING_JUSTIFICATION')

  function exceedanceKey(e: TravelClaimAboveCeilingExceedance): string {
    return `${e.componentType}-${e.legId ?? ''}-${e.stayId ?? ''}-${e.tourDate ?? ''}`
  }

  return (
    <section aria-label="Documents and Declarations">
      <h2 className="text-lg font-semibold text-slate-800">Documents &amp; Declarations</h2>
      <p className="mt-1 text-sm text-slate-500">
        Attach supporting evidence for each journey leg and overnight stay, and declare any amount that exceeds the system-calculated ceiling.
        {missingCount > 0 && <span className="ml-1 font-medium text-amber-700">{missingCount} mandatory item{missingCount === 1 ? '' : 's'} still missing.</span>}
      </p>

      {(legsQuery.isLoading || staysQuery.isLoading || documentsQuery.isLoading) && <LoadingState label="Loading documents…" />}
      {documentsQuery.isError && <ErrorState message="Could not load documents for this claim." />}

      <div className="mt-4 space-y-2">
        {checklist.map((item) => (
          <DocumentUploadRow
            key={item.key}
            item={item}
            documents={documents}
            editable={editable}
            uploading={uploadingKey === item.key}
            onUpload={(i, file) => uploadMutation.mutate({ item: i, file })}
            onRemove={(documentId) => removeMutation.mutate(documentId)}
            onDownload={(documentId, filename) => downloadDocument(documentId, filename)}
          />
        ))}
      </div>

      <div className="mt-6 rounded-lg border border-slate-200 p-4">
        <h3 className="font-medium text-slate-700">Employee-Claimed Daily Allowance (DA)</h3>
        <p className="mt-1 text-xs text-slate-500">Enter the DA amount you are claiming for each outstation tour date, once a policy calculation has been run below.</p>
        <div className="mt-3 space-y-2">
          {daLines.map((line) => (
            <div key={line.id} className="flex items-center justify-between gap-2 rounded-md bg-slate-50 p-2 text-sm">
              <span>{formatDate(line.tourDate)} — {line.claimedAmount}</span>
              {editable && <SecondaryButton onClick={() => daRemoveMutation.mutate(line.id)}>Remove</SecondaryButton>}
            </div>
          ))}
          {daLines.length === 0 && <p className="text-xs text-slate-400">No DA claims recorded yet.</p>}
        </div>
        {editable && (
          <div className="mt-3 flex flex-wrap items-end gap-2">
            <label className="text-sm font-medium text-slate-700">Tour Date
              <DatePicker value={daForm.tourDate} onChange={(v) => setDaForm({ ...daForm, tourDate: v })} />
            </label>
            <label className="text-sm font-medium text-slate-700">Claimed Amount
              <input type="number" min={0} step={0.01} className={inputClass} value={daForm.claimedAmount} onChange={(e) => setDaForm({ ...daForm, claimedAmount: e.target.value })} />
            </label>
            <PrimaryButton
              disabled={!daForm.tourDate || !daForm.claimedAmount.trim() || daSetMutation.isPending}
              onClick={() => daSetMutation.mutate({ tourDate: daForm.tourDate, claimedAmount: Number(daForm.claimedAmount) })}
            >
              Save DA Claim
            </PrimaryButton>
          </div>
        )}
      </div>

      {exceedances.length > 0 && (
        <div className="mt-6 rounded-lg border border-amber-300 bg-amber-50 p-4">
          <h3 className="font-medium text-amber-900">Above-Ceiling Amounts</h3>
          <p className="mt-1 text-xs text-amber-800">
            These claimed amounts exceed the system-calculated ceiling from the latest policy calculation. Each must be declared with a reason
            and a supporting document before the claim can be submitted. Nothing is capped or approved automatically - HR Bill Section verifies every declaration.
          </p>
          <div className="mt-3 space-y-3">
            {exceedances.map((e) => {
              const key = exceedanceKey(e)
              return (
                <div key={key} className="rounded-md border border-amber-200 bg-white p-3">
                  <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
                    <span className="font-medium">
                      {e.componentType.replace(/_/g, ' ')}
                      {e.legSequenceNo != null ? ` - Leg ${e.legSequenceNo}` : ''}
                      {e.staySequenceNo != null ? ` - Stay ${e.staySequenceNo}` : ''}
                      {e.tourDate ? ` - ${formatDate(e.tourDate)}` : ''}
                    </span>
                    <Badge tone={e.declared ? 'success' : 'warning'}>
                      {e.declared ? 'Declared' : 'Not yet declared'} · Claimed {e.claimedAmount} / Ceiling {e.ceilingAmount}
                    </Badge>
                  </div>
                  {!e.declared && editable && (
                    <div className="mt-2 grid gap-2 sm:grid-cols-2">
                      <label className="text-xs font-medium text-slate-700 sm:col-span-2">Reason
                        <textarea className={inputClass} rows={2} value={declareReason[key] ?? ''}
                          onChange={(ev) => setDeclareReason({ ...declareReason, [key]: ev.target.value })} />
                      </label>
                      <label className="text-xs font-medium text-slate-700">Supporting document
                        <select className={inputClass} value={declareDocId[key] ?? ''} onChange={(ev) => setDeclareDocId({ ...declareDocId, [key]: ev.target.value })}>
                          <option value="">Select uploaded justification</option>
                          {justificationDocs.map((d) => <option key={d.id} value={d.id}>{d.originalFilename ?? `Document ${d.id}`}</option>)}
                        </select>
                        <span className="mt-1 block text-[11px] font-normal text-slate-500">
                          Upload the above-ceiling justification/approval document in the checklist above first.
                        </span>
                      </label>
                      <div className="sm:col-span-2">
                        <PrimaryButton
                          disabled={!declareReason[key]?.trim() || !declareDocId[key] || declareMutation.isPending}
                          onClick={() => declareMutation.mutate({
                            componentType: e.componentType, legId: e.legId, stayId: e.stayId, tourDate: e.tourDate,
                            reason: declareReason[key].trim(), supportingDocumentId: Number(declareDocId[key]),
                          })}
                        >
                          Declare
                        </PrimaryButton>
                      </div>
                    </div>
                  )}
                </div>
              )
            })}
          </div>
        </div>
      )}
      {undeclaredExceedances.length > 0 && (
        <p className="mt-2 text-sm font-medium text-red-700">
          {undeclaredExceedances.length} above-ceiling amount{undeclaredExceedances.length === 1 ? '' : 's'} must be declared before this claim can be submitted.
        </p>
      )}
    </section>
  )
}

// ---- Main page ----------------------------------------------------------------

/**
 * TA1 employee self-service portal - guided-submission TA/DA claim (Step 1), Journey Event Log
 * (Step 1A) and Overnight Stay Intimation (Step 1B). HR sanction, Finance approval, payment and
 * document-upload are later phases (TA3/TA4/TA5) and are deliberately absent here.
 */
export function TravelClaimPortalPage() {
  const { me } = useAuth()
  const employeeCode = me?.employeeCode ?? ''
  const allowed = Boolean(employeeCode) && (me?.permissions.includes('TRAVEL_CLAIM_SUBMIT') ?? false)
  const base = portalBase(employeeCode)
  const { show } = useToast()
  const queryClient = useQueryClient()

  const claimsKey = ['travel-claims', employeeCode]
  const claimsQuery = useQuery({
    queryKey: claimsKey,
    queryFn: async () => (await apiClient.get<TravelClaimResponse[]>(`${base}/claims`)).data,
    enabled: allowed,
  })
  const claims = claimsQuery.data ?? []

  const [activeClaimId, setActiveClaimId] = useState<number | null>(null)
  const [justCreated, setJustCreated] = useState<TravelClaimResponse | null>(null)
  const [draftForm, setDraftForm] = useState<DraftFormState>(emptyDraftForm())
  const [confirmAction, setConfirmAction] = useState<ConfirmAction | null>(null)
  const [historyClaimId, setHistoryClaimId] = useState<number | null>(null)
  const [searchParams, setSearchParams] = useSearchParams()

  useEffect(() => {
    const requestedId = Number(searchParams.get('claimId'))
    if (!Number.isSafeInteger(requestedId) || requestedId <= 0) return
    const requestedClaim = claimsQuery.data?.find((claim) => claim.id === requestedId)
    if (!requestedClaim) return
    setActiveClaimId(requestedClaim.id)
    setJustCreated(null)
    setDraftForm(draftFormFrom(requestedClaim))
    const remainingParams = new URLSearchParams(searchParams)
    remainingParams.delete('claimId')
    setSearchParams(remainingParams, { replace: true })
  }, [claimsQuery.data, searchParams, setSearchParams])

  const activeClaim = activeClaimId != null ? (claims.find((c) => c.id === activeClaimId) ?? justCreated) : null
  const isEditingExisting = activeClaimId != null
  const editable = !isEditingExisting || (activeClaim != null && EDITABLE_STATUSES.includes(activeClaim.status))

  function startNew() {
    setActiveClaimId(null)
    setJustCreated(null)
    setDraftForm(emptyDraftForm())
  }
  function startEdit(claim: TravelClaimResponse) {
    setActiveClaimId(claim.id)
    setJustCreated(null)
    setDraftForm(draftFormFrom(claim))
  }

  const saveDraftMutation = useMutation({
    mutationFn: async () => {
      const payload = draftPayload(draftForm)
      return activeClaimId != null
        ? (await apiClient.put<TravelClaimResponse>(`${base}/claims/${activeClaimId}`, payload)).data
        : (await apiClient.post<TravelClaimResponse>(`${base}/claims`, payload)).data
    },
    onSuccess: (data) => {
      setActiveClaimId(data.id)
      setJustCreated(data)
      queryClient.invalidateQueries({ queryKey: claimsKey })
      show({ tone: 'success', message: activeClaimId != null ? 'Draft updated.' : 'Draft created. Add journey legs, then submit when ready.' })
    },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'Could not save the draft.') }),
  })

  const submitMutation = useMutation({
    mutationFn: async (claim: TravelClaimResponse) =>
      (await apiClient.post<TravelClaimResponse>(`${base}/claims/${claim.id}/submit`, null, {
        headers: { 'Idempotency-Key': `TADA-PORTAL-${claim.id}-${claim.status}-${claim.version ?? 0}` },
      })).data,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: claimsKey })
      show({ tone: 'success', message: 'Claim submitted to HR.' })
      setConfirmAction(null)
    },
    onError: (err) => {
      show({ tone: 'error', message: describeApiError(err, 'Could not submit the claim.') })
      setConfirmAction(null)
    },
  })

  const cancelMutation = useMutation({
    mutationFn: async ({ claim, reason }: { claim: TravelClaimResponse; reason: string }) =>
      (await apiClient.post<TravelClaimResponse>(`${base}/claims/${claim.id}/cancel`, reason.trim() ? { reason: reason.trim() } : null)).data,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: claimsKey })
      show({ tone: 'success', message: 'Claim cancelled.' })
      setConfirmAction(null)
    },
    onError: (err) => {
      show({ tone: 'error', message: describeApiError(err, 'Could not cancel the claim.') })
      setConfirmAction(null)
    },
  })

  const downloadBillMutation = useMutation({
    mutationFn: async (claim: TravelClaimResponse) => {
      const response = await apiClient.get(`${base}/claims/${claim.id}/submitted-bill`, { responseType: 'blob' })
      const url = URL.createObjectURL(response.data)
      const anchor = document.createElement('a')
      anchor.href = url
      anchor.download = `TA-DA-Claim-Bill-${claim.id}.pdf`
      anchor.click()
      URL.revokeObjectURL(url)
    },
    onError: (err) => show({ tone: 'error', message: describeApiError(err, 'TA/DA Claim Bill is not available yet.') }),
  })

  const historyQuery = useQuery({
    queryKey: ['travel-claim-history', employeeCode, historyClaimId],
    queryFn: async () => (await apiClient.get<TravelClaimActionHistoryEntry[]>(`${base}/claims/${historyClaimId}/history`)).data,
    enabled: allowed && historyClaimId != null,
  })

  const orderedHistory = [...(historyQuery.data ?? [])].sort((a, b) =>
    new Date(a.actedAt).getTime() - new Date(b.actedAt).getTime() || a.id - b.id)
  const submissionIndex = orderedHistory.findIndex((entry) => entry.actionType === 'SUBMIT')
  const submittedHistory = submissionIndex < 0 ? [] : orderedHistory.slice(submissionIndex)

  const canSubmit = Boolean(
    activeClaim && EDITABLE_STATUSES.includes(activeClaim.status)
    && activeClaim.priorApprovalReference && activeClaim.priorApprovalDate && activeClaim.purpose
    && activeClaim.tourStartDate && activeClaim.tourEndDate && activeClaim.fromStation && activeClaim.toStation,
  )

  if (!allowed) {
    return (
      <div>
        <PageHeader title="TA/DA Travel Claims" />
        <p role="alert">You do not have access to TA/DA Travel Claims.</p>
      </div>
    )
  }

  return (
    <div>
      <PageHeader
        title="TA/DA Travel Claims"
        description="Submit a guided TA/DA claim: claim and tour details, the Journey Event Log, and Overnight Stay Intimation."
      />

      <div className="space-y-6">
        <Card>
          <section aria-label="Create or edit TA/DA claim">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h2 className="text-lg font-semibold text-slate-800">{isEditingExisting ? `Claim ${activeClaim?.claimRef ?? '(unsaved)'}` : 'New TA/DA Claim'}</h2>
              {isEditingExisting && <Badge tone={statusTone(activeClaim?.status ?? 'DRAFT')}>{activeClaim?.status.replace(/_/g, ' ')}</Badge>}
            </div>

            {activeClaim?.tourRequestId && <p className="mt-3 rounded-lg bg-emerald-50 p-3 text-sm text-emerald-800">Linked to approved tour {activeClaim.priorApprovalReference}. Sanction details are preserved; enter actual journeys and expenses below. <Link to="/tours" className="underline">View My Tours</Link></p>}
            <div className="mt-4 grid gap-4 sm:grid-cols-2">
              <label className="text-sm font-medium text-slate-700">Prior Approval Reference
                <input className={inputClass} disabled={!editable || !!activeClaim?.tourRequestId} value={draftForm.priorApprovalReference} onChange={(e) => setDraftForm({ ...draftForm, priorApprovalReference: e.target.value })} />
              </label>
              <label className="text-sm font-medium text-slate-700">Prior Approval Date
                <DatePicker value={draftForm.priorApprovalDate} onChange={(v) => setDraftForm({ ...draftForm, priorApprovalDate: v })} disabled={!editable || !!activeClaim?.tourRequestId} />
              </label>
              <label className="text-sm font-medium text-slate-700 sm:col-span-2">Purpose of Tour
                <input className={inputClass} disabled={!editable || !!activeClaim?.tourRequestId} value={draftForm.purpose} onChange={(e) => setDraftForm({ ...draftForm, purpose: e.target.value })} />
              </label>
              <label className="text-sm font-medium text-slate-700 sm:col-span-2">Approval Particulars
                <textarea className={inputClass} rows={2} disabled={!editable || !!activeClaim?.tourRequestId} value={draftForm.approvalParticulars} onChange={(e) => setDraftForm({ ...draftForm, approvalParticulars: e.target.value })} />
              </label>
              <label className="text-sm font-medium text-slate-700">Tour Start Date
                <DatePicker value={draftForm.tourStartDate} onChange={(v) => setDraftForm({ ...draftForm, tourStartDate: v })} disabled={!editable || !!activeClaim?.tourRequestId} />
              </label>
              <label className="text-sm font-medium text-slate-700">Tour End Date
                <DatePicker value={draftForm.tourEndDate} onChange={(v) => setDraftForm({ ...draftForm, tourEndDate: v })} disabled={!editable || !!activeClaim?.tourRequestId} />
              </label>
              <label className="text-sm font-medium text-slate-700">Tour Nature
                <select className={inputClass} disabled={!editable || !!activeClaim?.tourRequestId} value={draftForm.tourNature} onChange={(e) => setDraftForm({ ...draftForm, tourNature: e.target.value as '' | TravelClaimTourNature })}>
                  <option value="">Select tour nature</option>
                  {TOUR_NATURES.map((n) => <option key={n} value={n}>{n.replace(/_/g, ' ')}</option>)}
                </select>
              </label>
              <label className="text-sm font-medium text-slate-700">Advance Received
                <input type="number" min={0} step={0.01} className={inputClass} disabled={!editable} value={draftForm.advanceReceived} onChange={(e) => setDraftForm({ ...draftForm, advanceReceived: e.target.value })} />
              </label>
              <label className="text-sm font-medium text-slate-700 sm:col-span-2">Remarks
                <textarea className={inputClass} rows={2} disabled={!editable} value={draftForm.claimRemarks} onChange={(e) => setDraftForm({ ...draftForm, claimRemarks: e.target.value })} />
              </label>
            </div>

            {saveDraftMutation.isError && (
              <div className="mt-3"><ErrorState message={describeApiError(saveDraftMutation.error, 'Could not save the draft.')} /></div>
            )}

            <div className="mt-5 flex flex-wrap items-center justify-between gap-3">
              <div className="flex flex-wrap gap-2">
                {editable && (
                  <PrimaryButton disabled={saveDraftMutation.isPending} onClick={() => saveDraftMutation.mutate()}>
                    {isEditingExisting ? 'Save Corrections' : 'Save Draft'}
                  </PrimaryButton>
                )}
                {isEditingExisting && <SecondaryButton onClick={startNew}>New Claim</SecondaryButton>}
              </div>
              {activeClaim && (
                <div className="flex flex-wrap gap-2">
                  {EDITABLE_STATUSES.includes(activeClaim.status) && (
                    <PrimaryButton disabled={!canSubmit} onClick={() => setConfirmAction({ type: 'submit', claim: activeClaim })}>
                      {activeClaim.status === 'RETURNED_FOR_CORRECTION' ? 'Resubmit to HR' : 'Submit to HR'}
                    </PrimaryButton>
                  )}
                  {CANCELLABLE_STATUSES.includes(activeClaim.status) && (
                    <SecondaryButton onClick={() => setConfirmAction({ type: 'cancel', claim: activeClaim })}>Cancel Claim</SecondaryButton>
                  )}
                </div>
              )}
            </div>
            {activeClaim && EDITABLE_STATUSES.includes(activeClaim.status) && !canSubmit && (
              <p className="mt-2 text-sm text-slate-500">
                Complete prior approval reference/date, purpose, tour dates, and add at least one journey leg before submitting.
              </p>
            )}
          </section>
        </Card>

        {activeClaim ? (
          <>
            <Card><TourLocationsPanel employeeCode={employeeCode} claimId={activeClaim.id} editable={editable} /></Card>
            <Card><JourneyLegsPanel employeeCode={employeeCode} claimId={activeClaim.id} tourStartDate={activeClaim.tourStartDate} editable={editable} onChanged={() => queryClient.invalidateQueries({ queryKey: claimsKey })} /></Card>
            <Card><OvernightStaysPanel employeeCode={employeeCode} claimId={activeClaim.id} editable={editable} /></Card>
            <Card>
              <Link to={`/self-service/travel-claims/${activeClaim.id}/calculation`} className="text-sm font-medium text-brand-forest underline">
                View policy calculation
              </Link>
              <p className="mt-1 text-xs text-slate-500">{TA2_DISCLAIMER}</p>
            </Card>
            <Card><DocumentsPanel employeeCode={employeeCode} claimId={activeClaim.id} editable={editable} nativeTour={!!activeClaim.tourRequestId} /></Card>
          </>
        ) : (
          <Card>
            <p className="text-sm text-slate-500">Save the draft claim above first, then add Journey Event Log entries and Overnight Stay Intimations.</p>
          </Card>
        )}

        <Card>
          <section aria-label="My TA/DA claims">
            <h2 className="text-lg font-semibold text-slate-800">My TA/DA Claims</h2>
            {claimsQuery.isLoading && <LoadingState label="Loading your claims…" />}
            {claimsQuery.isError && <ErrorState message="Could not load your TA/DA claims." retry={() => claimsQuery.refetch()} />}
            {!claimsQuery.isLoading && !claimsQuery.isError && claims.length === 0 && <EmptyState message="No TA/DA claims yet. Use the form above to create one." />}

            <div className="mt-4 space-y-3">
              {claims.map((claim) => (
                <article key={claim.id} className="rounded-lg bg-slate-50 p-4">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <h3 className="font-medium">{claim.claimRef ?? 'Draft (not yet submitted)'}</h3>
                    <Badge tone={statusTone(claim.status)}>{claim.status.replace(/_/g, ' ')}</Badge>
                  </div>
                  <p className="mt-1 break-words text-sm text-slate-600">
                    {claim.purpose ?? 'No purpose recorded'} · {claim.fromStation ?? '?'} → {claim.toStation ?? '?'} · {formatDate(claim.tourStartDate)} — {formatDate(claim.tourEndDate)}
                  </p>
                  <p className="mt-1 text-xs text-slate-500">Submitted: {claim.submittedAt ? formatDate(claim.submittedAt) : 'Not yet submitted'}</p>
                  {physicalBillReceiptLabel(claim) && (
                    <p className="mt-1 text-xs text-slate-500">{physicalBillReceiptLabel(claim)}</p>
                  )}
                  {financeStageDisplayLabel(claim) && (
                    <p className="mt-1 text-xs text-slate-500">{financeStageDisplayLabel(claim)}</p>
                  )}
                  <div className="mt-3 flex flex-wrap gap-2">
                    {EDITABLE_STATUSES.includes(claim.status) && <SecondaryButton onClick={() => startEdit(claim)}>Edit</SecondaryButton>}
                    {EDITABLE_STATUSES.includes(claim.status) && (
                      <PrimaryButton onClick={() => setConfirmAction({ type: 'submit', claim })}>
                        {claim.status === 'RETURNED_FOR_CORRECTION' ? 'Resubmit' : 'Submit'}
                      </PrimaryButton>
                    )}
                    {CANCELLABLE_STATUSES.includes(claim.status) && <SecondaryButton onClick={() => setConfirmAction({ type: 'cancel', claim })}>Cancel</SecondaryButton>}
                    {claim.status !== 'DRAFT' && claim.status !== 'CANCELLED' && (
                      <PrimaryButton disabled={downloadBillMutation.isPending} onClick={() => downloadBillMutation.mutate(claim)}>Download Submitted TA/DA Claim Bill</PrimaryButton>
                    )}
                    <SecondaryButton onClick={() => setHistoryClaimId(claim.id)}>View history</SecondaryButton>
                    <Link to={`/self-service/travel-claims/${claim.id}/calculation`} className="inline-flex items-center rounded-md border border-slate-300 bg-white px-4 py-2 text-sm font-medium text-slate-700 shadow-sm hover:bg-slate-50">
                      View policy calculation
                    </Link>
                  </div>
                  <p className="mt-2 text-xs text-slate-400">{TA2_DISCLAIMER}</p>
                  {claim.status !== 'DRAFT' && claim.status !== 'CANCELLED' ? (
                    <p className="mt-1 text-xs text-slate-600">Print, sign, and submit this bill with original invoices and tickets to HR Bill Section.</p>
                  ) : <p className="mt-1 text-xs text-slate-500">The bill can be downloaded after this claim is submitted. Cancelled claims cannot be downloaded.</p>}
                </article>
              ))}
            </div>

            {historyClaimId != null && (
              <Modal title="Claimant Action History" onClose={() => setHistoryClaimId(null)} maxWidthClassName="max-w-3xl">
                {historyQuery.isLoading && <LoadingState label="Loading history." />}
                {historyQuery.isError && <ErrorState message="Could not load claim history." />}
                {historyQuery.data && submittedHistory.length === 0 && <EmptyState message="No submission recorded yet. History starts when the bill is submitted." />}
                {submittedHistory.length > 0 && (
                  <ol className="space-y-4 text-sm text-slate-600">
                    {submittedHistory.map((entry) => (
                      <li key={entry.id} className="border-b border-slate-100 pb-3 last:border-0">
                        <div className="flex flex-wrap items-center justify-between gap-2">
                          <span className="font-semibold">{entry.actionType === 'SUBMIT' ? 'Submission' : entry.actionType.replace(/_/g, ' ')}</span>
                          <time dateTime={entry.actedAt}>{formatInstantIST(entry.actedAt)} IST</time>
                        </div>
                        <div className="mt-1 font-medium text-slate-800">{entry.actorFullName || entry.actorEmployeeCode || 'Name unavailable'}</div>
                        <div>{entry.actorDesignation || 'Designation unavailable'}</div>
                        {entry.fromStatus && entry.toStatus && <div className="mt-1 text-xs">{entry.fromStatus} → {entry.toStatus}</div>}
                        {entry.actionReason && <div className="mt-1 text-sm">{entry.actionReason}</div>}
                      </li>
                    ))}
                  </ol>
                )}
                <div className="mt-4 flex justify-end">
                  <SecondaryButton onClick={() => setHistoryClaimId(null)}>Close</SecondaryButton>
                </div>
              </Modal>
            )}
          </section>
        </Card>
      </div>

      {confirmAction && (
        <ConfirmActionModal
          action={confirmAction}
          onClose={() => setConfirmAction(null)}
          isPending={submitMutation.isPending || cancelMutation.isPending}
          onConfirm={(reason) => {
            if (confirmAction.type === 'submit') submitMutation.mutate(confirmAction.claim)
            else cancelMutation.mutate({ claim: confirmAction.claim, reason })
          }}
        />
      )}
    </div>
  )
}
