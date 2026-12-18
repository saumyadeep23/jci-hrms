import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import type { LeaveApplicationResponse, RhEligibilityResponse } from '../../types/api'
import type { CombinedLeavePeriodRequest, CombinedLeavePeriodPreview } from '../../types/combinedLeave'
import { DateField } from '../common/DateField'
import { Card, ErrorState, PrimaryButton, SecondaryButton } from '../common/ui'
import { OutstationDetailsFields } from './OutstationDetailsFields'
import { outstationComplete, outstationPayload, type OutstationDetailsValue } from './outstationDetails'

export function CombinedLeavePeriodForm({ onSaved }: { onSaved: () => void }) {
  const client = useQueryClient()
  const [startDate, setStartDate] = useState('')
  const [endDate, setEndDate] = useState('')
  const [holidayId, setHolidayId] = useState('')
  const [reason, setReason] = useState('')
  const [outstation, setOutstation] = useState<OutstationDetailsValue>({ outstationIntent: false, departureAt: '', returnAt: '', address: '', contact: '' })
  const [saved, setSaved] = useState<LeaveApplicationResponse | null>(null)
  const [acknowledged, setAcknowledged] = useState('')
  const year = Number(startDate.slice(0, 4))
  const holidays = useQuery({ queryKey: ['combined-period-rh-options', year], enabled: !!startDate, queryFn: async () => (await apiClient.get<RhEligibilityResponse[]>('/leave-applications/standalone-rh/eligibility', { params: { year } })).data })
  const options = Array.from(new Map((holidays.data ?? []).filter(h => h.holidayDate >= startDate && h.holidayDate <= endDate).map(h => [h.holidayId, h])).values())
  const selected = options.find(h => String(h.holidayId) === holidayId && h.eligible)
  const payload: CombinedLeavePeriodRequest = { startDate, endDate, rhHolidayId: Number(holidayId), reason: reason.trim(), ...outstationPayload(outstation) }
  const signature = JSON.stringify(payload)
  const preview = useMutation({ mutationFn: async (request: CombinedLeavePeriodRequest) => (await apiClient.post<CombinedLeavePeriodPreview>('/leave-applications/combined/period/preview', request)).data })
  const submit = useMutation({ mutationFn: async (request: CombinedLeavePeriodRequest) => (await apiClient.post<LeaveApplicationResponse>('/leave-applications/combined/period', request)).data, onSuccess: application => {
    setSaved(application)
    for (const queryKey of [['leave-balances-mine'], ['leave-entitlement-balance-mine'], ['ess-my-applications'], ['leave-overview'], ['leave-workbench-inbox'], ['leave-workbench-counts']]) void client.invalidateQueries({ queryKey })
    onSaved()
  } })
  const currentPreview = preview.isSuccess && JSON.stringify(preview.variables) === signature ? preview.data : null
  const busy = preview.isPending || submit.isPending
  const validDates = !!startDate && !!endDate && endDate >= startDate && startDate.slice(0, 4) === endDate.slice(0, 4) && (Date.parse(endDate) - Date.parse(startDate)) / 86400000 <= 30
  const canPreview = validDates && !!selected && !!reason.trim() && outstationComplete(outstation) && !busy
  if (saved) return <Card><h2 className="text-sm font-semibold">Combined application submitted</h2><p role="status" className="mt-3 rounded-lg bg-emerald-50 p-4 text-sm text-emerald-900">Reference LV-{saved.id} · {formatDate(saved.startDate)}–{formatDate(saved.endDate)}. All CL and RH segments were submitted together for approval.</p><p className="mt-3 text-xs text-slate-500">Open this reference from My Applications to track or withdraw the complete request.</p><SecondaryButton onClick={() => { setSaved(null); setStartDate(''); setEndDate(''); setHolidayId(''); setReason(''); setAcknowledged(''); preview.reset(); submit.reset() }}>New combined application</SecondaryButton></Card>
  return <Card><h2 className="text-sm font-semibold">Combined CL + RH · entire absence period</h2><p className="mt-2 text-xs leading-relaxed text-slate-500">Select the overall dates and a notified RH within that period. CL may fall before and after RH. Your roster weekly offs and gazetted holidays are shown separately. One reference and one approval cover every segment.</p><form className="mt-4 space-y-4" onSubmit={event => { event.preventDefault(); if (currentPreview?.sufficient && acknowledged === signature && canPreview) submit.mutate(payload) }}>
    <fieldset disabled={busy} className="space-y-4"><div className="grid gap-3 sm:grid-cols-2"><DateField id="combined-period-from" label="Absence From Date" required value={startDate} onChange={setStartDate} /><DateField id="combined-period-to" label="Absence To Date" required value={endDate} onChange={setEndDate} /></div>{startDate && endDate && !validDates && <p role="alert" className="text-xs text-red-700">Choose up to 31 calendar days within the same leave year; the end date must follow the start date.</p>}
    <label className="block text-xs font-medium">Restricted Holiday within this period<select aria-label="Restricted Holiday within this period" required className="mt-2 block w-full rounded-lg border border-slate-300 p-3 text-sm" value={selected ? holidayId : ''} onChange={event => setHolidayId(event.target.value)}><option value="">Select notified RH…</option>{options.map(holiday => <option key={holiday.holidayId} value={holiday.holidayId} disabled={!holiday.eligible}>{holiday.holidayName} · {formatDate(holiday.holidayDate)}{holiday.eligible ? '' : ' · Not eligible'}</option>)}</select></label>{holidays.isLoading && <p role="status" className="text-xs">Loading eligible holidays…</p>}{holidays.isError && <ErrorState message="Could not load eligible RH dates. Please retry." />}{holidays.isError && <SecondaryButton type="button" onClick={() => void holidays.refetch()}>Retry holidays</SecondaryButton>}{validDates && holidays.isSuccess && !options.some(h => h.eligible) && <p className="text-xs text-amber-900">No eligible RH exists within these dates. Choose a different period or use standard CL.</p>}
    <label className="block text-xs font-medium">Reason<textarea aria-label="Reason" required value={reason} onChange={event => setReason(event.target.value)} rows={3} maxLength={2000} className="mt-2 block w-full rounded-lg border border-slate-300 p-3 text-sm" /></label><OutstationDetailsFields value={outstation} onChange={setOutstation} />
    <SecondaryButton type="button" disabled={!canPreview} onClick={() => { setAcknowledged(''); preview.mutate(payload) }}>{preview.isPending ? 'Calculating…' : 'Preview leave breakdown'}</SecondaryButton></fieldset>
    {preview.isError && <ErrorState message={describeApiError(preview.error, 'Could not calculate the combined leave period.')} />}
    {currentPreview && <section aria-label="Combined leave preview" className="rounded-xl border border-slate-200 bg-slate-50 p-4"><h3 className="text-sm font-semibold">{currentPreview.calendarDays} calendar days · {currentPreview.clDays} CL + {currentPreview.rhDays} RH</h3><div className="mt-3 overflow-x-auto"><table className="w-full text-left text-xs"><caption className="sr-only">Day-by-day leave breakdown</caption><thead><tr><th scope="col" className="py-2">Date</th><th scope="col">Treatment</th><th scope="col">Debit</th></tr></thead><tbody>{currentPreview.days.map(day => <tr key={day.date} className="border-t border-slate-200"><td className="py-2">{formatDate(day.date)}</td><td>{day.label}</td><td>{day.kind === 'NON_WORKING' ? 'None' : `1 ${day.kind}`}</td></tr>)}</tbody></table></div><p className="mt-4 text-sm">CL available: {currentPreview.clAvailable} → {currentPreview.clAvailable - currentPreview.clDays} · RH available: {currentPreview.rhAvailable} → {currentPreview.rhAvailable - currentPreview.rhDays}</p>{!currentPreview.sufficient && <p role="alert" className="mt-3 text-xs text-red-700">Your available CL or RH balance is insufficient for the complete period.</p>}<p className="mt-3 text-xs text-slate-500">Submission reserves the totals once. A single forwarding or sanction decision applies to all segments. Balances and eligibility are checked again at submission.</p><label className="mt-3 flex items-start gap-2 text-sm"><input type="checkbox" className="mt-1" checked={acknowledged === signature} disabled={!currentPreview.sufficient || busy} onChange={event => setAcknowledged(event.target.checked ? signature : '')} />I have checked the dates, leave breakdown and balance deductions.</label></section>}
    {preview.data && !currentPreview && <p className="text-xs text-amber-900">Details changed. Generate a fresh preview before submitting.</p>}
    <PrimaryButton type="submit" disabled={!canPreview || !currentPreview?.sufficient || acknowledged !== signature}>{submit.isPending ? 'Submitting complete request…' : 'Submit complete CL + RH application'}</PrimaryButton>{submit.isError && <ErrorState message={describeApiError(submit.error, 'The combined request could not be submitted. No partial submission was committed.')} />}
  </form></Card>
}
