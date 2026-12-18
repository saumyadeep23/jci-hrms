import { useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { Plus, Trash2, Send, Paperclip } from 'lucide-react'
import { apiClient } from '../../api/client'
import { Badge, Card, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../common/ui'
import { DatePicker } from '../common/DatePicker'
import { Modal } from '../common/Modal'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { istToday, label, postFactoError, type RouteStep, type TourDuration, type TourForm, type TourView } from './types'
import { RoutePanel, TourSummary, TourSection as Section, TourField as Field, tourInput as input } from './TourSummary'

const modes = ['AIR', 'TRAIN', 'BUS', 'TAXI', 'OWN_CAR', 'OWN_TWO_WHEELER', 'OFFICE_VEHICLE', 'OTHER']
const requirements = ['AIRPORT_DROP', 'AIRPORT_PICKUP', 'STATION_DROP', 'STATION_PICKUP', 'LOCAL_DUTY', 'OUTSTATION_DUTY']
function blankForm(origin: string): TourForm {
  const date = istToday()
  return { tourType: 'LOCAL', duration: 'FULL_DAY', startDate: date, endDate: date, startSession: 'FIRST_HALF', endSession: 'SECOND_HALF', origin, destination: '', purpose: '', delayedReason: '', remarks: '', officeVehicleRequired: false, journeys: [{ origin, destination: '', date, mode: 'TAXI', otherMode: '' }], vehicles: [] }
}
export function TourEditor({ initial, origin, onSaved, onClose }: { initial: TourView | null; origin: string; onSaved: () => void; onClose: () => void }) {
  const [form, setForm] = useState<TourForm>(initial?.form ?? blankForm(origin))
  const [record, setRecord] = useState(initial)
  const [files, setFiles] = useState<File[]>([])
  const [confirmed, setConfirmed] = useState(false)
  const [preview, setPreview] = useState(false)
  const [error, setError] = useState('')
  const route = useQuery({ queryKey: ['tour-route'], queryFn: async () => (await apiClient.get<RouteStep[]>('/tours/route-preview')).data })
  const isPostFacto = form.startDate < istToday()
  const windowError = postFactoError(form)
  const update = <K extends keyof TourForm>(key: K, value: TourForm[K]) => setForm(f => ({ ...f, [key]: value }))
  function duration(value: TourDuration) {
    setForm(f => ({ ...f, duration: value, endDate: value === 'MULTIPLE_DAYS' ? f.endDate : f.startDate,
      startSession: value === 'SECOND_HALF' ? 'SECOND_HALF' : 'FIRST_HALF', endSession: value === 'FIRST_HALF' ? 'FIRST_HALF' : 'SECOND_HALF' }))
  }
  const save = useMutation({ mutationFn: async (submit: boolean) => {
    setError('')
    if (submit && !confirmed) throw new Error('Confirm the declaration before submitting.')
    if (submit && windowError) throw new Error(windowError)
    if (submit && route.isError) throw new Error('Resolve the approval route configuration before submitting.')
    let saved = record
      ? (await apiClient.put<TourView>(`/tours/${record.id}`, { form, version: record.version })).data
      : (await apiClient.post<TourView>('/tours', form)).data
    setRecord(saved); onSaved()
    for (const file of files) {
      const body = new FormData(); body.append('file', file)
      saved = (await apiClient.post<TourView>(`/tours/${saved.id}/documents`, body)).data
      setFiles(previous => previous.filter(f => f !== file)); setRecord(saved); onSaved()
    }
    if (submit) { saved = (await apiClient.post<TourView>(`/tours/${saved.id}/submit`, { version: saved.version })).data; onSaved(); onClose() }
    return saved
  }, onError: e => setError(e instanceof Error && !('response' in e) ? e.message : describeApiError(e, 'Could not save tour request.')) })
  async function removeDocument(doc: string) {
    if (!record) return
    try { const saved = (await apiClient.delete<TourView>(`/tours/${record.id}/documents/${doc}`)).data; setRecord(saved); onSaved() }
    catch (e) { setError(describeApiError(e, 'Could not remove document.')) }
  }
  return <form onSubmit={e => { e.preventDefault(); save.mutate(true) }} className="space-y-5"><fieldset disabled={save.isPending} className="space-y-5">
    <div className="flex items-center justify-between"><h2 className="text-lg font-semibold text-slate-800">{record ? `Edit ${record.reference}` : 'Apply for Tour'}</h2><SecondaryButton disabled={save.isPending} onClick={onClose}>Close application</SecondaryButton></div>
    <div className="grid items-start gap-5 xl:grid-cols-[minmax(0,1fr)_300px]"><div className="space-y-5">
      <Section title="1. Tour details">
        <fieldset disabled={save.isPending} className="space-y-4">
          <div><p className="mb-2 text-sm font-medium text-slate-600">Tour type *</p><div className="flex gap-2">{(['LOCAL', 'OUTSTATION'] as const).map(t => <button key={t} type="button" aria-pressed={form.tourType === t} className={`rounded-md border px-5 py-2 text-sm ${form.tourType === t ? 'border-brand-forest bg-brand-forest text-white' : 'border-slate-300 text-slate-600'}`} onClick={() => { update('tourType', t); if (t === 'LOCAL') duration('FULL_DAY') }}>{label(t)}</button>)}</div></div>
          <div><p className="mb-2 text-sm font-medium text-slate-600">Duration *</p><div className="flex flex-wrap gap-2">{(['FIRST_HALF', 'SECOND_HALF', 'FULL_DAY', 'MULTIPLE_DAYS'] as TourDuration[]).map(d => <button key={d} type="button" aria-pressed={form.duration === d} onClick={() => duration(d)} className={`rounded-md border px-3 py-2 text-sm ${form.duration === d ? 'border-brand-forest bg-brand-forest/10 text-brand-forest' : 'border-slate-300 text-slate-600'}`}>{d.includes('HALF') ? `Half Day — ${d === 'FIRST_HALF' ? 'First' : 'Second'} Half` : label(d)}</button>)}</div></div>
          <div className="grid gap-4 sm:grid-cols-2"><Field title={form.duration === 'MULTIPLE_DAYS' ? 'From date *' : 'Tour date *'}><DatePicker value={form.startDate} onChange={v => setForm(f => ({ ...f, startDate: v, endDate: f.duration === 'MULTIPLE_DAYS' ? f.endDate : v, journeys: f.journeys.map((j, i) => i === 0 ? { ...j, date: v } : j) }))} /></Field>
            {form.duration === 'MULTIPLE_DAYS' && <Field title="To date *"><DatePicker value={form.endDate} min={form.startDate} onChange={v => update('endDate', v)} /></Field>}
            {form.duration === 'MULTIPLE_DAYS' && <><Field title="Starting session *"><select className={input} value={form.startSession} onChange={e => update('startSession', e.target.value as TourForm['startSession'])}><option value="FIRST_HALF">First Half</option><option value="SECOND_HALF">Second Half</option></select></Field><Field title="Ending session *"><select className={input} value={form.endSession} onChange={e => update('endSession', e.target.value as TourForm['endSession'])}><option value="FIRST_HALF">First Half</option><option value="SECOND_HALF">Second Half</option></select></Field></>}
            <Field title="Origin / place of posting *"><input className={input} required maxLength={150} value={form.origin} onChange={e => update('origin', e.target.value)} /></Field><Field title="Destination / office to be visited *"><input className={input} required maxLength={150} value={form.destination} onChange={e => { update('destination', e.target.value); if (form.journeys.length === 1) update('journeys', [{ ...form.journeys[0], destination: e.target.value }]) }} /></Field>
          </div>
          <Field title="Purpose of tour *"><textarea className={input} required rows={3} maxLength={4000} placeholder="Describe the official work to be undertaken" value={form.purpose} onChange={e => update('purpose', e.target.value)} /></Field>
          {isPostFacto && <div className="rounded-lg border border-amber-200 bg-amber-50 p-4"><Badge tone="warning">Post Facto</Badge><p className="my-2 text-xs text-amber-800">Submission allowed up to 5 calendar days after completion. The reason for delay is mandatory.</p><Field title="Reason for delayed submission *"><textarea className={input} required rows={3} maxLength={2000} value={form.delayedReason} onChange={e => update('delayedReason', e.target.value)} /></Field>{windowError && <p className="mt-2 text-xs text-red-700">{windowError}</p>}</div>}
        </fieldset>
      </Section>
      <Section title="2. Proposed travel">
        <div className="space-y-3">{form.journeys.map((j, i) => <div key={i} className="rounded-lg border border-slate-200 p-3"><div className="mb-2 flex justify-between text-sm font-semibold text-slate-700"><span>Journey {i + 1}</span><button type="button" aria-label={`Remove journey ${i + 1}`} disabled={form.journeys.length === 1 || save.isPending} className="text-slate-400 hover:text-red-600 disabled:opacity-30" onClick={() => update('journeys', form.journeys.filter((_, n) => n !== i))}><Trash2 size={16} /></button></div><div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
          <Field title="From *"><input className={input} required maxLength={150} value={j.origin} onChange={e => update('journeys', form.journeys.map((v, n) => n === i ? { ...v, origin: e.target.value } : v))} /></Field><Field title="To *"><input className={input} required maxLength={150} value={j.destination} onChange={e => update('journeys', form.journeys.map((v, n) => n === i ? { ...v, destination: e.target.value } : v))} /></Field><Field title="Date *"><DatePicker value={j.date} min={form.startDate} max={form.endDate} onChange={date => update('journeys', form.journeys.map((v, n) => n === i ? { ...v, date } : v))} /></Field><Field title="Mode of transport *"><select className={input} value={j.mode} onChange={e => update('journeys', form.journeys.map((v, n) => n === i ? { ...v, mode: e.target.value } : v))}>{modes.map(m => <option key={m} value={m}>{label(m)}</option>)}</select></Field>
          {j.mode === 'OTHER' && <Field title="Describe transport *"><input className={input} required maxLength={300} value={j.otherMode} onChange={e => update('journeys', form.journeys.map((v, n) => n === i ? { ...v, otherMode: e.target.value } : v))} /></Field>}
        </div></div>)}</div>
        <SecondaryButton className="mt-3" disabled={save.isPending || form.journeys.length >= 30} onClick={() => update('journeys', [...form.journeys, { origin: form.destination, destination: form.origin, date: form.endDate, mode: form.journeys[0].mode, otherMode: '' }])}><Plus size={15} />Add journey</SecondaryButton>
      </Section>
      <Section title="3. Office vehicle requirement">
        <label className="flex items-center gap-2 text-sm text-slate-700"><input type="checkbox" className="accent-brand-forest" checked={form.officeVehicleRequired} onChange={e => setForm(f => ({ ...f, officeVehicleRequired: e.target.checked, vehicles: e.target.checked ? [{ requirement: 'AIRPORT_DROP', pickupAt: `${f.startDate}T06:00`, returnAt: null, pickup: f.origin, drop: '' }] : [] }))} />Office vehicle required</label>
        {form.officeVehicleRequired && <><p className="mt-2 text-xs text-slate-500">Tour approval records your requirement. Vehicle allocation is handled separately.</p>{form.vehicles.map((v, i) => <div key={i} className="mt-3 rounded-lg border border-slate-200 p-3"><div className="mb-2 flex justify-between text-sm"><strong>Requirement {i + 1}</strong><button type="button" aria-label={`Remove vehicle ${i + 1}`} onClick={() => update('vehicles', form.vehicles.filter((_, n) => n !== i))}><Trash2 size={16} /></button></div><div className="grid gap-3 sm:grid-cols-2"><Field title="Requirement *"><select className={input} value={v.requirement} onChange={e => update('vehicles', form.vehicles.map((x, n) => n === i ? { ...x, requirement: e.target.value } : x))}>{requirements.map(r => <option key={r} value={r}>{label(r)}</option>)}</select></Field><Field title="Pickup date/time *"><input type="datetime-local" className={input} required value={v.pickupAt} onChange={e => update('vehicles', form.vehicles.map((x, n) => n === i ? { ...x, pickupAt: e.target.value } : x))} /></Field><Field title="Pickup location *"><input className={input} required maxLength={300} value={v.pickup} onChange={e => update('vehicles', form.vehicles.map((x, n) => n === i ? { ...x, pickup: e.target.value } : x))} /></Field><Field title="Drop / destination *"><input className={input} required maxLength={300} value={v.drop} onChange={e => update('vehicles', form.vehicles.map((x, n) => n === i ? { ...x, drop: e.target.value } : x))} /></Field>{v.requirement === 'OUTSTATION_DUTY' && <Field title="Expected return date/time *"><input type="datetime-local" required className={input} value={v.returnAt ?? ''} onChange={e => update('vehicles', form.vehicles.map((x, n) => n === i ? { ...x, returnAt: e.target.value || null } : x))} /></Field>}</div></div>)}<SecondaryButton className="mt-3" disabled={form.vehicles.length >= 30} onClick={() => update('vehicles', [...form.vehicles, { requirement: 'AIRPORT_PICKUP', pickupAt: `${form.endDate}T18:00`, returnAt: null, pickup: '', drop: form.origin }])}><Plus size={15} />Add requirement</SecondaryButton></>}
      </Section>
      <Section title="4. Supporting documents (optional)">
        <label className="flex cursor-pointer flex-col items-center gap-2 rounded-lg border-2 border-dashed border-slate-300 p-5 text-sm text-slate-600"><Paperclip size={20} /><span>Choose supporting documents · PDF, JPG or PNG · up to 10 MB each</span><input type="file" multiple accept=".pdf,.jpg,.jpeg,.png" disabled={save.isPending} onChange={e => { const chosen = [...(e.target.files ?? [])]; if (chosen.some(f => f.size > 10 * 1024 * 1024)) { setError('Each supporting document must be 10 MB or smaller.'); return } if (files.length + chosen.length + (record?.documents.length ?? 0) > 10) { setError('Maximum 10 supporting documents per tour.'); return } setFiles(f => [...f, ...chosen]); e.target.value = '' }} /></label>
        {files.map((f, i) => <div key={i} className="mt-2 flex items-center justify-between text-sm"><span>{f.name} · awaiting save</span><button type="button" aria-label={`Remove ${f.name}`} onClick={() => setFiles(files.filter((_, n) => n !== i))}><Trash2 size={15} /></button></div>)}
        {record?.documents.map(d => <div key={d.id} className="mt-2 flex items-center justify-between text-sm"><span>{d.name} · saved</span><button type="button" disabled={save.isPending} aria-label={`Remove ${d.name}`} onClick={() => void removeDocument(d.id)}><Trash2 size={15} /></button></div>)}
        <div className="mt-4"><Field title="Additional remarks"><textarea className={input} rows={2} maxLength={2000} value={form.remarks} onChange={e => update('remarks', e.target.value)} /></Field></div>
      </Section>
    </div><aside className="space-y-5">{route.isLoading ? <LoadingState label="Resolving approval route…" /> : route.isError ? <ErrorState message={describeApiError(route.error, 'Approval route unavailable')} retry={route.refetch} /> : <RoutePanel route={route.data ?? []} />}
      <Section title="Attendance preview"><p className="text-sm font-medium text-slate-700">{formatDate(form.startDate)} — {formatDate(form.endDate)}</p><p className="mt-2 text-sm text-slate-500">{label(form.startSession)} to {label(form.endSession)}. Attendance updates after final approval. Any remaining half requires attendance evidence.</p></Section>
      <Section title="TA/DA linkage"><p className="text-sm text-slate-500">After approval and completion, create the TA/DA claim from this tour. Sanction details are carried forward automatically.</p></Section>
    </aside></div>
    {error && <div role="alert"><ErrorState message={error} /></div>}
    {save.isSuccess && !error && <p role="status" className="text-sm text-emerald-700">Draft saved successfully.</p>}
    <Card><label className="flex gap-2 text-sm text-slate-700"><input type="checkbox" className="accent-brand-forest" checked={confirmed} onChange={e => setConfirmed(e.target.checked)} />I confirm that the particulars entered above are correct.</label><div className="mt-4 flex flex-wrap justify-end gap-3"><SecondaryButton disabled={save.isPending} onClick={() => save.mutate(false)}>Save Draft</SecondaryButton><SecondaryButton disabled={save.isPending} onClick={() => setPreview(true)}>Preview</SecondaryButton><PrimaryButton type="submit" disabled={save.isPending || !confirmed || !!windowError || !route.data?.length}><Send size={16} />{save.isPending ? 'Saving…' : 'Submit for Approval'}</PrimaryButton></div></Card>
    {preview && <Modal title="Preview tour request" onClose={() => setPreview(false)} maxWidthClassName="max-w-4xl"><TourSummary tour={record ?? undefined} form={form} />{!!files.length && <p className="mt-3 text-sm">Attachments: {files.map(f => f.name).join(', ')}</p>}</Modal>}
  </fieldset></form>
}
