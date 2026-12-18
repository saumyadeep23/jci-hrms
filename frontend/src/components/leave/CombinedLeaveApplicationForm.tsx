import { CombinedLeavePeriodForm } from './CombinedLeavePeriodForm'
import { useEffect, useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { isAxiosError } from 'axios'
import { apiClient } from '../../api/client'
import { formatDate } from '../../lib/date'
import { DateField } from '../common/DateField'
import { Card, ErrorState, PrimaryButton } from '../common/ui'
import { OutstationDetailsFields } from './OutstationDetailsFields'
import { outstationComplete, outstationPayload, type OutstationDetailsValue } from './outstationDetails'
import type {
  CombinedLeaveApplicationRequest,
  CombinedLeaveApplicationResponse,
  RhEligibilityResponse,
  LeaveSession,
  LeaveTypeResponse,
  Page,
} from '../../types/api'

type RhPlacement = 'prefix' | 'suffix'

/**
 * ALMS Phase 3, Section 2 - dispatches to POST /api/leave-applications/combined
 * (CombinedLeaveApplicationService, ALMS Phase 2). The CL leg here is always
 * CL and the RH leg always RH, so "strictly prevent CL alongside EL/HPL/CCL"
 * is structurally satisfied by this form's shape - the real 422 case this
 * guards against is the CL leg landing contiguous with an existing APPROVED
 * EL/HPL/CCL application, which the backend rejects and this form surfaces
 * as an inline alert.
 */
export function LegacyCombinedLeaveApplicationForm({ onSaved }: { onSaved: () => void }) {
  const leaveTypesQuery = useQuery({
    queryKey: ['leave-types'],
    queryFn: async () => (await apiClient.get<Page<LeaveTypeResponse>>('/leave-types', { params: { size: 50 } })).data.content,
  })
  const compatibleTypes = leaveTypesQuery.data?.filter((lt) => ['CL', 'SCL', 'SPECIAL_CL'].includes(lt.code)) ?? []
  const [compatibleLeaveTypeId, setCompatibleLeaveTypeId] = useState('')
  const clType = compatibleTypes.find((lt) => String(lt.id) === compatibleLeaveTypeId) ?? compatibleTypes[0]
  const rhType = leaveTypesQuery.data?.find((lt) => lt.code === 'RH')

  const [placement, setPlacement] = useState<RhPlacement>('suffix')
  const [clStartDate, setClStartDate] = useState('')
  const [clEndDate, setClEndDate] = useState('')
  const [rhHolidayId, setRhHolidayId] = useState('')
  const [reason, setReason] = useState('')
  const [outstation, setOutstation] = useState<OutstationDetailsValue>({ outstationIntent: false, departureAt: '', returnAt: '', address: '', contact: '' })

  const clBoundary = placement === 'prefix' ? clStartDate : clEndDate
  const rhDateQuery = useQuery({
    queryKey: ['combined-rh-date', clBoundary, placement],
    queryFn: async () => (await apiClient.get<{ rhDate: string }>('/leave-applications/combined/rh-date', { params: { boundary: clBoundary, before: placement === 'prefix' } })).data,
    enabled: Boolean(clBoundary),
  })
  const rhDate = rhDateQuery.data?.rhDate ?? ''
  const rhSession: LeaveSession = 'FULL_DAY'

  const rhYear = rhDate ? Number(rhDate.slice(0, 4)) : new Date().getFullYear()
  const holidaysQuery = useQuery({
    queryKey: ['holidays-my-restricted-for-combined', rhYear],
    // Use the employee-scoped eligibility result, including duplicates and application windows.
    queryFn: async () => (await apiClient.get<RhEligibilityResponse[]>('/leave-applications/standalone-rh/eligibility', { params: { year: rhYear } })).data,
    enabled: Boolean(rhDate),
  })
  // Belt-and-braces dedup by (date, id) in case the same holiday id is ever returned twice.
  const restrictedHolidayOptions = Array.from(
    new Map((holidaysQuery.data ?? []).filter(h => h.eligible && h.holidayDate === rhDate)
      .map(h => [`${h.holidayId}-${h.holidayDate}`, h])).values(),
  )
  const matchingHoliday = restrictedHolidayOptions.find((h) => h.holidayDate === rhDate)

  // Auto-select the RH that actually falls on the computed target date whenever that date
  // (or the loaded RH list) changes, and clear it if the new date has no match - so a stale
  // selection from a previous date never silently rides along on submit.
  useEffect(() => {
    setRhHolidayId(matchingHoliday ? String(matchingHoliday.holidayId) : '')
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [rhDate, holidaysQuery.data])

  const combineMutation = useMutation({
    mutationFn: async () => {
      const payload: CombinedLeaveApplicationRequest = {
        clLeaveTypeId: clType!.id,
        clStartDate,
        clEndDate,
        clSession: 'FULL_DAY',
        rhLeaveTypeId: rhType!.id,
        rhDate,
        rhSession,
        rhHolidayId: Number(rhHolidayId),
        reason,
        ...outstationPayload(outstation),
      }
      return (await apiClient.post<CombinedLeaveApplicationResponse>('/leave-applications/combined', payload)).data
    },
    onSuccess: () => {
      setClStartDate('')
      setClEndDate('')
      setRhHolidayId('')
      setReason('')
      setOutstation({ outstationIntent: false, departureAt: '', returnAt: '', address: '', contact: '' })
      onSaved()
    },
  })

  const canSubmit =
    Boolean(clType && rhType) &&
    Boolean(matchingHoliday && String(matchingHoliday.holidayId) === rhHolidayId) &&
    reason.trim().length > 0 &&
    Boolean(clStartDate) && Boolean(clEndDate) &&
    outstationComplete(outstation) &&
    !combineMutation.isPending

  const is422 =
    isAxiosError(combineMutation.error) && combineMutation.error.response?.status === 422

  return (
    <Card>
      <h2 className="mb-3 text-sm font-semibold text-slate-700">Combined CL + RH Application</h2>

      <form
        className="space-y-3"
        onSubmit={(e) => {
          e.preventDefault()
          combineMutation.mutate()
        }}
      >
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Leave combined with RH</label>
          <select value={clType ? String(clType.id) : ''} onChange={(event) => setCompatibleLeaveTypeId(event.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm">
            {compatibleTypes.map((type) => <option key={type.id} value={type.id}>{type.name} ({type.code})</option>)}
          </select>
        </div>
        <>
            <div className="flex gap-2">
              {(['prefix', 'suffix'] as RhPlacement[]).map((p) => (
                <button
                  key={p}
                  type="button"
                  onClick={() => setPlacement(p)}
                  className={`rounded-full px-3 py-1 text-xs font-medium transition-colors ${
                    placement === p ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600'
                  }`}
                >
                  {p === 'prefix' ? 'RH before CL' : 'RH after CL'}
                </button>
              ))}
            </div>
            <div className="grid grid-cols-2 gap-3">
              <DateField id="combined-cl-from-date" label="CL From Date" required value={clStartDate} onChange={setClStartDate} />
              <DateField id="combined-cl-to-date" label="CL To Date" required value={clEndDate} onChange={setClEndDate} />
            </div>
            {rhDate && <p className="text-xs text-slate-500">RH will be applied for {formatDate(rhDate)} ({placement === 'prefix' ? 'before CL' : 'after CL'}; intervening weekly offs and gazetted holidays are skipped).</p>}
          </>

        {rhDateQuery.isError && <ErrorState message="Could not resolve the RH date from your working calendar. Please try again." />}
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Restricted Holiday Being Observed</label>
          <select
            required
            value={rhHolidayId}
            onChange={(e) => setRhHolidayId(e.target.value)}
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          >
            <option value="">Select RH...</option>
            {restrictedHolidayOptions.map((h) => (
              <option key={h.holidayId} value={h.holidayId}>
                {h.holidayName} ({formatDate(h.holidayDate)})
              </option>
            ))}
          </select>
          {rhDate && holidaysQuery.isSuccess && !matchingHoliday && (
            <p className="mt-1 text-xs text-amber-600">No eligible restricted holiday is available on {formatDate(rhDate)}. Choose different CL dates.</p>
          )}
        </div>

        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Reason</label>
          <textarea
            required
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            rows={2}
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          />
        </div>

        <OutstationDetailsFields value={outstation} onChange={setOutstation} />

        <PrimaryButton type="submit" disabled={!canSubmit} className="w-full justify-center">
          Submit Combined Application
        </PrimaryButton>

        {combineMutation.isError && (
          <ErrorState
            message={
              is422
                ? 'This CL cannot be combined here - it falls contiguous with an existing approved EL/HPL/CCL application.'
                : 'Could not submit the combined application.'
            }
          />
        )}
      </form>
    </Card>
  )
}

export function CombinedLeaveApplicationForm({ onSaved }: { onSaved: () => void }) {
  const [legacy, setLegacy] = useState(false)
  return <div className="space-y-3"><div className="flex flex-wrap gap-2"><button type="button" aria-pressed={!legacy} onClick={() => setLegacy(false)} className={`rounded-full px-3 py-2 text-xs ${!legacy ? 'bg-brand-forest text-white' : 'bg-slate-100'}`}>Entire absence period</button><button type="button" aria-pressed={legacy} onClick={() => setLegacy(true)} className={`rounded-full px-3 py-2 text-xs ${legacy ? 'bg-brand-forest text-white' : 'bg-slate-100'}`}>Classic prefix / suffix draft</button></div>{legacy ? <LegacyCombinedLeaveApplicationForm onSaved={onSaved} /> : <CombinedLeavePeriodForm onSaved={onSaved} />}</div>
}
