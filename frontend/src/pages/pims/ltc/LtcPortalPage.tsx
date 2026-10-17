import { useEffect, useState } from 'react'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton, SecondaryButton } from '../../../components/common/ui'
import { formatDate } from '../../../lib/date'
import { displayPerson } from '../../../lib/display'
import { LtcLayout } from '../../../components/pims/LtcLayout'
import {
  LtcHistory, portal, errorMessage,
  type Application, type Context, type Entitlement, type History,
  type JourneyLeg, type Sanction,
} from './ltc-workflow'

const JOURNEY_MODES = ['AIR', 'RAIL', 'ROAD', 'WATER'] as const
const RAIL_CATEGORIES = ['CONVENTIONAL', 'CHAIR_CAR']

function categoryOptionsFor(mode: string) {
  return mode === 'RAIL' ? RAIL_CATEGORIES : ['STANDARD']
}

function age(dob?: string | null) {
  if (!dob) return null
  const ms = Date.now() - new Date(dob).getTime()
  return Math.floor(ms / (365.25 * 24 * 3600 * 1000))
}

function entitlementBlockLabel(e: Entitlement) {
  if (e.subBlockStartYear) return `Block ${e.blockStartYear}–${e.blockEndYear} · Sub-block ${e.subBlockStartYear}–${e.subBlockEndYear}`
  return `Block ${e.blockStartYear}–${e.blockEndYear}`
}

function entitlementValidityLabel(e: Entitlement) {
  const parts: string[] = [`${formatDate(e.originalValidityStart)} – ${formatDate(e.originalValidityEnd)}`]
  if (e.carryForward && e.carryForwardValidityEnd) parts.push(`carried forward to ${formatDate(e.carryForwardValidityEnd)}`)
  if (e.govtExtensionValidityEnd) parts.push(`extended to ${formatDate(e.govtExtensionValidityEnd)}`)
  return parts.join(' · ')
}


interface DraftForm {
  entitlementId: string
  placeToBeVisited: string
  almsLeaveApplicationId: string
  advanceRequested: '' | 'YES' | 'NO'
  remarks: string
}

const blankDraft: DraftForm = { entitlementId: '', placeToBeVisited: '', almsLeaveApplicationId: '', advanceRequested: '', remarks: '' }

export function LtcPortalPage() {
  const { me } = useAuth()
  const code = me?.employeeCode ?? ''
  const allowed = !!code && !!me?.permissions.includes('LTC_APPLICATION_SUBMIT')

  const [apps, setApps] = useState<Application[]>([])
  const [entries, setEntries] = useState<Entitlement[]>([])
  const [context, setContext] = useState<Context | null>(null)
  const [leaves, setLeaves] = useState<{ id: number; label: string; status: string }[]>([])
  const [sanctions, setSanctions] = useState<Sanction[]>([])

  const [form, setForm] = useState<DraftForm>(blankDraft)
  const [includeSelf, setIncludeSelf] = useState(true)
  const [selectedTravellers, setSelectedTravellers] = useState<number[]>([])
  const [editing, setEditing] = useState<Application | null>(null)
  const [certified, setCertified] = useState(false)
  const [legs, setLegs] = useState<JourneyLeg[]>([])

  const [history, setHistory] = useState<History[]>([])
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState(false)
  const [loading, setLoading] = useState(true)

  async function load() {
    setLoading(true)
    try {
      const [a, e, c, l, s] = await Promise.all([
        apiClient.get<Application[]>(`${portal(code)}/applications`),
        apiClient.get<{ entries: Entitlement[] }>(`${portal(code)}/entitlements`),
        apiClient.get<Context>(`${portal(code)}/context`),
        apiClient.get<typeof leaves>(`${portal(code)}/leaves`),
        apiClient.get<Sanction[]>(`${portal(code)}/sanctions`),
      ])
      setApps(a.data); setEntries(e.data.entries.filter(entry => entry.status !== 'UNAVAILABLE')); setContext(c.data); setLeaves(l.data.filter(leave => ['APPROVED', 'PENDING_APPROVAL'].includes(leave.status))); setSanctions(s.data)
    } catch (err) { setError(errorMessage(err)) } finally { setLoading(false) }
  }
  useEffect(() => { if (allowed) void load() }, [code, allowed])

  async function run(action: () => Promise<unknown>) {
    if (busy) return
    setBusy(true); setError(''); setNotice('')
    try { await action() } catch (err) { setError(errorMessage(err)) } finally { setBusy(false) }
  }

  async function loadLegs(applicationId: number) {
    const res = await apiClient.get<JourneyLeg[]>(`${portal(code)}/applications/${applicationId}/legs`)
    setLegs(res.data)
  }

  function startNew() {
    setEditing(null); setForm(blankDraft); setIncludeSelf(true); setSelectedTravellers([]); setCertified(false); setLegs([])
  }

  async function edit(a: Application) {
    setEditing(a)
    const travellers = JSON.parse(a.travellersSnapshot || '[]') as { dependentId?: number; travellerType?: string }[]
    const hasExplicitTravellerType = travellers.some(t => t.travellerType !== undefined)
    setIncludeSelf(!hasExplicitTravellerType || travellers.some(t => t.travellerType === 'SELF'))
    setSelectedTravellers(travellers.flatMap(t => typeof t.dependentId === 'number' ? [t.dependentId] : []))
    setCertified(false)
    setForm({
      entitlementId: String(a.entitlementId),
      placeToBeVisited: a.placeToBeVisited || '',
      almsLeaveApplicationId: a.almsLeaveApplicationId ? String(a.almsLeaveApplicationId) : '',
      advanceRequested: a.advanceRequested === true ? 'YES' : a.advanceRequested === false ? 'NO' : '',
      remarks: a.applicationRemarks || '',
    })
    await loadLegs(a.id)
  }

  const usableEntries = entries.filter(e => e.status === 'AVAILABLE')
  const selectableEntries = entries.filter(e => e.status === 'AVAILABLE' || (e.status === 'RESERVED' && e.id === editing?.entitlementId))
  const selectedEntitlement = selectableEntries.find(e => String(e.id) === form.entitlementId)
  const isAnyPlace = selectedEntitlement?.entitlementType === 'ANYWHERE_IN_INDIA'

  async function saveDraft() {
    if (!form.entitlementId || !selectedEntitlement) throw new Error('Select an available block/entitlement before saving')
    if (isAnyPlace && !form.placeToBeVisited.trim()) throw new Error('Place to be visited is required for Anywhere-in-India LTC')
    const payload = {
      entitlementId: Number(form.entitlementId),
      placeToBeVisited: isAnyPlace ? form.placeToBeVisited.trim() : null,
      almsLeaveApplicationId: form.almsLeaveApplicationId ? Number(form.almsLeaveApplicationId) : null,
      advanceRequested: form.advanceRequested === '' ? null : form.advanceRequested === 'YES',
      remarks: form.remarks,
      selectedTravellerIds: selectedTravellers,
      includeSelf,
    }
    const result = editing
      ? await apiClient.put<Application>(`${portal(code)}/applications/${editing.id}`, payload)
      : await apiClient.post<Application>(`${portal(code)}/applications`, payload)
    setEditing(result.data)
    await loadLegs(result.data.id)
    await load()
    setNotice('Saved. Add journey legs, then submit when ready.')
    return result.data
  }

  async function addLeg(leg: { fromPlace: string; toPlace: string; journeyDate: string; journeyMode: string; travelCategory: string }) {
    if (!editing) throw new Error('Save the application before adding journey legs')
    const res = await apiClient.post<JourneyLeg[]>(`${portal(code)}/applications/${editing.id}/legs`, leg)
    setLegs(res.data)
  }

  async function removeLeg(legId: number) {
    if (!editing) return
    const res = await apiClient.delete<JourneyLeg[]>(`${portal(code)}/applications/${editing.id}/legs/${legId}`)
    setLegs(res.data)
  }

  async function submitApplication(a: Application) {
    if (!certified) throw new Error('Please confirm the certification before submitting')
    if (editing?.id === a.id) await saveDraft()
    const path = a.status === 'RETURNED' ? 'resubmit' : 'submit'
    await apiClient.post(`${portal(code)}/applications/${a.id}/${path}`,
      a.status === 'RETURNED' ? { reason: form.remarks || 'Corrections completed' } : null,
      { headers: { 'Idempotency-Key': `LTC-PORTAL-${a.id}-${a.status}-${a.version ?? 0}` } })
    startNew()
    await load()
    setNotice('Submitted to HR.')
  }

  if (!allowed) return <p role="alert">You do not have access to My LTC.</p>

  const emp = context?.employee

  const canSubmit = !!editing && !!selectedEntitlement && ['DRAFT', 'RETURNED'].includes(editing.status)
    && (includeSelf || selectedTravellers.length > 0) && legs.length > 0 && certified && (!isAnyPlace || !!form.placeToBeVisited.trim())
  const inputClass = 'mt-1 block w-full min-w-0 rounded-md border border-slate-300 bg-white px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-brand-forest/30'
  return (
    <LtcLayout>
      <PageHeader title="My LTC" description={`Employee Code: ${code}`} />
      {error && <div role="alert" className="mb-4"><ErrorState message={error} /></div>}
      {notice && <p role="status" className="mb-4 rounded-lg bg-emerald-50 p-3 text-sm text-emerald-800">{notice}</p>}
      {loading && <LoadingState label="Loading LTC records…" />}
      <div className="space-y-6">
        <Card><section aria-label="Current LTC entitlement">
          <h2 className="text-lg font-semibold text-slate-800">Current LTC Entitlement</h2>
          {!usableEntries.length && !loading ? <EmptyState message="No LTC entitlement is currently available." /> :
            <div className="mt-4 grid gap-4 sm:grid-cols-2">{usableEntries.map(e => <div key={e.id} className="rounded-lg bg-slate-50 p-4">
              <div className="flex flex-wrap items-start justify-between gap-2"><p className="font-medium text-slate-800">Block {e.blockStartYear}–{e.blockEndYear}</p><Badge tone="success">{e.status}</Badge></div>
              {e.subBlockStartYear && <p className="mt-1 text-sm text-slate-500">Sub-block {e.subBlockStartYear}–{e.subBlockEndYear}</p>}
              <p className="mt-3 font-semibold text-brand-forest">{e.entitlementType.replace(/_/g, ' ')}</p>
              <p className="mt-1 text-sm text-slate-600">{entitlementValidityLabel(e)}</p>
            </div>)}</div>}
        </section></Card>
        <Card><section aria-label="Application for availing LTC">
          <h2 className="text-lg font-semibold text-slate-800">Application for Availing LTC</h2>
          <h3 className="mt-6 font-medium text-slate-700">Employee Particulars</h3>
          {emp ? <dl className="mt-3 grid gap-x-8 gap-y-4 sm:grid-cols-2">
            {[
              ['Name of Officer',displayPerson(emp.fullName)],['Post Held',emp.designationTitle || '—'],
              ['Date of appointment in service',formatDate(emp.dateOfJoining)],['Department',emp.departmentName || '—'],
              ['Designation',emp.designationTitle || '—'],['Mobile No.',emp.mobile || '—'],
            ].map(([label,value])=><div key={label}><dt className="text-xs font-medium text-slate-500">{label}</dt><dd className="mt-1 break-words text-sm font-medium text-slate-800">{value}</dd></div>)}
          </dl> : <p className="mt-2 text-sm text-slate-500">Employee particulars are not available.</p>}
          <div className="mt-6 grid gap-5 sm:grid-cols-2">
            <label className="block text-sm font-medium text-slate-700">Block of years for which LTC is proposed to be availed
              <select className={inputClass} value={form.entitlementId} onChange={e=>setForm({...form,entitlementId:e.target.value})}
                disabled={!!editing && !['DRAFT','RETURNED'].includes(editing.status)}>
                <option value="">Select entitlement</option>
                {selectableEntries.map(e=><option key={e.id} value={e.id}>{entitlementBlockLabel(e)} · {e.entitlementType.replace(/_/g,' ')}</option>)}
              </select>
            </label>
            <div><p className="text-sm font-medium text-slate-700">Type of LTC</p><p className="mt-2 font-semibold text-brand-forest">{selectedEntitlement?.entitlementType.replace(/_/g,' ') || 'Select an entitlement'}</p></div>
            {selectedEntitlement && (isAnyPlace ?
              <label className="block text-sm font-medium text-slate-700">Place to be visited *<input className={inputClass} value={form.placeToBeVisited} onChange={e=>setForm({...form,placeToBeVisited:e.target.value})} placeholder="Destination" /></label> :
              <div><p className="text-sm font-medium text-slate-700">Home Town</p><p className="mt-2 text-sm">{context?.homeTown.resolvable ? context.homeTown.resolvedHomeTown : 'Home Town is not resolved in PIMS — contact HR before applying.'}</p></div>)}
            <label className="block text-sm font-medium text-slate-700">Linked ALMS Leave
              <select className={inputClass} value={form.almsLeaveApplicationId} onChange={e=>setForm({...form,almsLeaveApplicationId:e.target.value})}>
                <option value="">No linked leave</option>{leaves.map(l=><option key={l.id} value={l.id}>{l.label.replace(/\d{4}-\d{2}-\d{2}/g,value=>formatDate(value))} · {l.status === 'PENDING_APPROVAL' ? 'IN PROCESS' : 'APPROVED'}</option>)}
              </select>
              <span className="mt-2 block text-xs font-normal text-slate-500">Optional for self-only LTC. If selected, only approved or in-process leave can be linked.</span>
            </label>
          </div>
          {context?.leaveValidation && <p className="mt-3 text-sm text-slate-600">Current leave status: {context.leaveValidation.currentStatus} · {formatDate(context.leaveValidation.startDate)} — {formatDate(context.leaveValidation.endDate)}</p>}
          <fieldset className="mt-6"><legend className="font-medium text-slate-700">Persons for whom LTC is availed</legend>
            <div className="mt-3 space-y-2">
              <label className="flex flex-wrap items-center gap-3 rounded-lg bg-slate-50 p-3 text-sm">
                <input type="checkbox" className="h-4 w-4 accent-brand-forest" checked={includeSelf} onChange={e=>setIncludeSelf(e.target.checked)} />
                <span className="min-w-0 flex-1 font-medium">{displayPerson(emp?.fullName)}</span><span className="text-slate-500">SELF</span>
              </label>
              {context?.approvedTravellers.map(t=><label key={t.dependentId} className="flex flex-wrap items-center gap-3 rounded-lg bg-slate-50 p-3 text-sm">
                <input type="checkbox" className="h-4 w-4 accent-brand-forest" checked={selectedTravellers.includes(t.dependentId)} onChange={e=>setSelectedTravellers(e.target.checked?[...selectedTravellers,t.dependentId]:selectedTravellers.filter(id=>id!==t.dependentId))} />
                <span className="min-w-0 flex-1 font-medium">{displayPerson(t.name)}</span><span className="text-slate-500">{age(t.dateOfBirth) ?? '?'} yrs · {displayPerson(t.relationship)}</span>
              </label>)}
            </div>
            {!context?.approvedTravellers.length && <p className="mt-2 text-sm text-slate-500">No PIMS-approved dependants on record.</p>}
          </fieldset>
          <fieldset className="mt-6"><legend className="text-sm font-medium text-slate-700">Whether advance for availing LTC is required?</legend>
            <div className="mt-3 flex gap-6">{(['YES','NO'] as const).map(value=><label className="flex items-center gap-2 text-sm" key={value}><input className="h-4 w-4 accent-brand-forest" type="radio" name="advanceRequested" checked={form.advanceRequested===value} onChange={()=>setForm({...form,advanceRequested:value})} />{value==='YES'?'Yes':'No'}</label>)}</div>
          </fieldset>
          <label className="mt-6 block text-sm font-medium text-slate-700">Remarks<textarea className={inputClass} rows={3} value={form.remarks} onChange={e=>setForm({...form,remarks:e.target.value})} /></label>
          {sanctions.length>0 && <div className="mt-6"><h3 className="font-medium text-slate-700">Previous LTC</h3><ul className="mt-2 space-y-2 text-sm text-slate-600">{sanctions.slice(0,3).map(s=><li key={s.id}>Block {s.blockStartYear}–{s.blockEndYear} · {s.journeyFrom} → {s.journeyTo} · {formatDate(s.journeyStartDate)} — {formatDate(s.journeyEndDate)} · Sanction {s.sanctionReference} dated {formatDate(s.sanctionedAt)}</li>)}</ul></div>}
        </section></Card>
        <Card>{editing ? <JourneyLegsSection legs={legs} busy={busy} onAdd={leg=>void run(()=>addLeg(leg))} onRemove={id=>void run(()=>removeLeg(id))} /> :
          <section><h2 className="text-lg font-semibold text-slate-800">Journey / Itinerary Details</h2><p className="mt-2 text-sm text-slate-500">Save the draft first, then add each journey leg. TA/DA entitlement resolves automatically for each leg.</p></section>}
        </Card>
        <Card><section aria-label="Certification"><h2 className="text-lg font-semibold text-slate-800">Certification</h2>
          <label className="mt-4 flex items-start gap-3 rounded-lg bg-slate-50 p-4 text-sm leading-relaxed text-slate-700"><input className="mt-1 h-4 w-4 shrink-0 accent-brand-forest" type="checkbox" checked={certified} onChange={e=>setCertified(e.target.checked)} />
            <span>I certify that LTC for the claimed block has not previously been availed, and that the family members claimed satisfy the applicable dependency/residence requirements under approved PIMS family data and policy.</span>
          </label></section></Card>
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex flex-wrap gap-3"><SecondaryButton disabled={busy || loading} onClick={()=>void run(saveDraft)}>{editing?'Save corrections':'Save draft'}</SecondaryButton>{editing && <SecondaryButton disabled={busy} onClick={startNew}>New application</SecondaryButton>}</div>
          {editing && ['DRAFT','RETURNED'].includes(editing.status) && <PrimaryButton disabled={busy || !canSubmit} onClick={()=>void run(()=>submitApplication(editing))}>{editing.status==='RETURNED'?'Resubmit to HR':'Submit to HR'}</PrimaryButton>}
        </div>
        {editing && !canSubmit && <p className="text-sm text-slate-500">Select an entitlement, choose yourself or at least one dependant, complete the place of visit, add at least one journey leg and confirm certification before submitting.</p>}
        <Card><section aria-label="My applications and sanctions"><h2 className="text-lg font-semibold text-slate-800">My Applications / Sanctions</h2>
          {!apps.length && !loading && <EmptyState message="No applications yet." />}
          <div className="mt-4 space-y-4">{apps.map(a=><article key={a.id} className="rounded-lg bg-slate-50 p-4">
            <div className="flex flex-wrap items-center justify-between gap-2"><h3 className="font-medium">{a.applicationRef || 'Draft application'}</h3><Badge tone={a.status==='SANCTIONED'?'success':a.status==='REJECTED'?'danger':'neutral'}>{a.status}</Badge></div>
            <p className="mt-2 break-words text-sm text-slate-600">{a.ltcType.replace(/_/g,' ')} · {a.journeyFrom} → {a.journeyTo} · {formatDate(a.journeyStartDate)} — {formatDate(a.journeyEndDate)}</p>
            <div className="mt-3 flex flex-wrap gap-2">{['DRAFT','RETURNED'].includes(a.status) && <SecondaryButton disabled={busy} onClick={()=>void run(()=>edit(a))}>Edit</SecondaryButton>}
              <SecondaryButton disabled={busy} onClick={()=>void run(async()=>setHistory((await apiClient.get<History[]>(`${portal(code)}/applications/${a.id}/history`)).data))}>View history</SecondaryButton>
              {a.sanctionId && <SecondaryButton disabled={busy} onClick={()=>void run(async()=>{const s=await apiClient.get<{sanctionReference:string}>(`${portal(code)}/applications/${a.id}/sanction`);setNotice(`LTC Sanction Reference: ${s.data.sanctionReference}`)})}>View sanction reference</SecondaryButton>}
            </div></article>)}</div><div className="mt-4"><LtcHistory rows={history} /></div>
        </section></Card>
      </div>
    </LtcLayout>
  )
}

function JourneyLegsSection({ legs, busy, onAdd, onRemove }: {
  legs: JourneyLeg[]; busy: boolean
  onAdd: (leg: { fromPlace: string; toPlace: string; journeyDate: string; journeyMode: string; travelCategory: string }) => void
  onRemove: (legId: number) => void
}) {
  const [fromPlace,setFromPlace]=useState(''); const [toPlace,setToPlace]=useState(''); const [journeyDate,setJourneyDate]=useState('')
  const [journeyMode,setJourneyMode]=useState<string>('RAIL'); const [travelCategory,setTravelCategory]=useState('CONVENTIONAL')
  const inputClass='mt-1 block w-full min-w-0 rounded-md border border-slate-300 px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-brand-forest/30'
  function submit(){if(!fromPlace.trim()||!toPlace.trim()||!journeyDate)return;onAdd({fromPlace:fromPlace.trim(),toPlace:toPlace.trim(),journeyDate,journeyMode,travelCategory});setFromPlace('');setToPlace('');setJourneyDate('')}
  return <section aria-label="Journey itinerary"><h2 className="text-lg font-semibold text-slate-800">Journey / Itinerary Details</h2>
    <p className="mt-2 text-sm text-slate-500">Add each journey leg in order. Mode and travel category use authoritative TA/DA resolution.</p>
    <div className="mt-4 space-y-3">{legs.map(leg=><article key={leg.id} className="rounded-lg bg-slate-50 p-4">
      <div className="flex items-center justify-between gap-3"><h3 className="font-medium">Leg {leg.sequenceNo}</h3><SecondaryButton disabled={busy} onClick={()=>onRemove(leg.id)}>Remove</SecondaryButton></div>
      <dl className="mt-3 grid gap-3 text-sm sm:grid-cols-2 lg:grid-cols-3">{[['From',leg.fromPlace],['To',leg.toPlace],['Journey Date',formatDate(leg.journeyDate)],['Mode',leg.journeyMode],['Travel Category',leg.travelCategory.replace(/_/g,' ')]].map(([label,value])=><div key={label}><dt className="text-xs text-slate-500">{label}</dt><dd className="mt-1 break-words">{value}</dd></div>)}
        <div><dt className="text-xs text-slate-500">Resolved Entitlement</dt><dd className="mt-1">{leg.resolvable?<span className="text-emerald-700">{leg.resolvedClassLabel || leg.resolvedClassCode}</span>:<span className="text-slate-600">Entitlement not yet available — HR will confirm at scrutiny</span>}</dd></div></dl>
    </article>)}</div>
    <div className="mt-5 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
      <label className="text-sm font-medium">From<input className={inputClass} placeholder="From" value={fromPlace} onChange={e=>setFromPlace(e.target.value)} /></label>
      <label className="text-sm font-medium">To<input className={inputClass} placeholder="To" value={toPlace} onChange={e=>setToPlace(e.target.value)} /></label>
      <label className="text-sm font-medium">Journey Date<input className={inputClass} type="date" value={journeyDate} onChange={e=>setJourneyDate(e.target.value)} />{journeyDate && <span className="mt-1 block text-xs text-slate-500">{formatDate(journeyDate)}</span>}</label>
      <label className="text-sm font-medium">Mode<select className={inputClass} value={journeyMode} onChange={e=>{setJourneyMode(e.target.value);setTravelCategory(categoryOptionsFor(e.target.value)[0])}}>{JOURNEY_MODES.map(mode=><option key={mode}>{mode}</option>)}</select></label>
      <label className="text-sm font-medium">Travel Category<select className={inputClass} value={travelCategory} onChange={e=>setTravelCategory(e.target.value)}>{categoryOptionsFor(journeyMode).map(category=><option key={category} value={category}>{category.replace(/_/g,' ')}</option>)}</select></label>
    </div><div className="mt-4"><SecondaryButton disabled={busy || !fromPlace.trim() || !toPlace.trim() || !journeyDate} onClick={submit}>+ Add Journey Leg</SecondaryButton></div>
  </section>
}
