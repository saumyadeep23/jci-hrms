import { useEffect, useState, type ReactNode } from 'react'
import { apiClient } from '../../../api/client'

type Option = { id: number; label: string; cadre?: string }
type DesignationOption = Option & { gradeScaleId: number | null; departmentId: number | null }
type Choices = { departments: Option[]; designations: DesignationOption[]; regionalOffices: Option[]; dpcs: Option[]; gradeScales: Option[] }
const inputClass = 'mt-1 block w-full rounded-md border border-slate-300 bg-white px-3 py-2 text-sm text-slate-800 shadow-sm outline-none transition focus:border-brand-forest focus:ring-2 focus:ring-brand-forest/20'
const requiredMark = <span className="ml-1 font-semibold text-red-700" aria-label="required">*</span>

function FieldLabel({ children, required, hint }: { children: ReactNode; required?: boolean; hint?: string }) {
  return <div>
    <label className="block text-sm font-medium text-slate-700">{children}{required && requiredMark}</label>
    {hint && <p className="mt-1 text-xs leading-5 text-slate-500">{hint}</p>}
  </div>
}
export function SanctionedGroupForm({ onSubmitted, onCancel }: { onSubmitted: () => void; onCancel: () => void }) {
  const [choices, setChoices] = useState<Choices | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [cadre, setCadre] = useState('EXECUTIVE')
  const [scope, setScope] = useState('ORG')
  const [scopeId, setScopeId] = useState('')
  const [grades, setGrades] = useState<number[]>([])
  const [combinations, setCombinations] = useState<{ designationId: string; gradeScaleId: string }[]>([])
  useEffect(() => { apiClient.get<Choices>('/v1/post-management/sanctioned-strength/lookups')
    .then(r => setChoices(r.data)).catch(() => setError('Could not load form choices. Check your submission permission or refresh.')) }, [])
  const scopeOptions = scope === 'DEPARTMENT' ? choices?.departments : scope === 'RO' ? choices?.regionalOffices : choices?.dpcs
  const selectedScaleLabels = choices?.gradeScales.filter(g => grades.includes(g.id)).map(g => g.label) ?? []
  const availableDesignations = (combinationIndex: number, gradeScaleId: string) => choices?.designations.filter(designation =>
    designation.gradeScaleId === Number(gradeScaleId)
    && (scope !== 'DEPARTMENT' || designation.departmentId === Number(scopeId))
    && !combinations.some((combination, index) => index !== combinationIndex && combination.designationId === String(designation.id)),
  ) ?? []
  return <form className="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm" aria-label="New sanctioned group" onSubmit={async event => {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    if (!grades.length || !combinations.length || combinations.some(c => !c.designationId || !grades.includes(Number(c.gradeScaleId))) || new Set(combinations.map(c => c.designationId)).size !== combinations.length) {
      setError('Complete Step 3: select at least one grade scale and add one complete designation and scale combination.'); return
    }
    setBusy(true); setError('')
    try {
      await apiClient.post('/v1/post-management/sanctioned-strength/requests', {
        requestType: 'CREATE_GROUP', proposedGroupCode: String(data.get('code')).trim(), proposedTitle: String(data.get('title')).trim(),
        proposedCadre: cadre, proposedSanctionedNumber: Number(data.get('count')), proposedEffectiveFrom: data.get('date'),
        proposedSourceReference: String(data.get('source')).trim(), proposedRemarks: data.get('remarks'),
        proposedDepartmentId: scope === 'DEPARTMENT' ? Number(data.get('scopeId')) : null,
        proposedRoId: scope === 'RO' ? Number(data.get('scopeId')) : null,
        proposedDpcId: scope === 'DPC' ? Number(data.get('scopeId')) : null,
        proposedGradeScaleIds: grades, proposedCombinations: combinations.map(c => ({ designationId: Number(c.designationId), gradeScaleId: Number(c.gradeScaleId) })),
      }); onSubmitted()
    } catch (e) {
      const message = (e as { response?: { data?: { message?: string } } }).response?.data?.message
      setError(message || 'Group submission failed. No approved group has been created.')
    } finally { setBusy(false) }
  }}>
    <div className="border-b border-slate-200 bg-brand-forest/5 px-5 py-4 sm:px-6">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between"><div><h3 className="text-base font-semibold text-slate-900">Create sanctioned strength request</h3><p className="mt-1 max-w-2xl text-sm leading-6 text-slate-600">Use this when a new approved capacity pool is needed. Your request goes to an independent checker; it does not create posts or approve an individual appointment.</p></div><span className="w-fit rounded-full bg-white px-3 py-1 text-xs font-semibold text-brand-forest ring-1 ring-brand-forest/20">Maker step</span></div>
      <p className="mt-3 text-xs text-slate-600"><span className="font-semibold text-red-700">*</span> Required to submit · Optional fields are clearly labelled.</p>
    </div>
    <div className="grid gap-5 p-5 sm:p-6 lg:grid-cols-[minmax(0,1fr)_18rem]">
      <div className="space-y-6">
        {error && <div role="alert" className="rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-800">{error}</div>}
        {!choices ? <p className="rounded-md bg-slate-50 p-4 text-sm text-slate-600">Loading form choices…</p> : <>
      <section aria-labelledby="group-details-heading"><div className="mb-3 flex items-center gap-2"><span className="flex h-6 w-6 items-center justify-center rounded-full bg-brand-forest text-xs font-bold text-white">1</span><h4 id="group-details-heading" className="font-semibold text-slate-800">Name the capacity group</h4></div><div className="grid gap-4 sm:grid-cols-2">
      <div><FieldLabel required hint="A short, unique identifier used in registers and approvals.">Group code</FieldLabel><input aria-label="Group code" name="code" required maxLength={30} placeholder="e.g. IT-E1-E2" className={inputClass} /></div>
      <div><FieldLabel required hint="A plain-language name for this sanctioned capacity pool.">Group title</FieldLabel><input aria-label="Group title" name="title" required maxLength={200} placeholder="e.g. IT Executive E1–E2" className={inputClass} /></div>
      <div><FieldLabel required hint="Only scales in the selected cadre can be included below.">Cadre</FieldLabel><select aria-label="Cadre" value={cadre} onChange={e => { setCadre(e.target.value); setGrades([]); setCombinations([]) }} className={inputClass}>{['BOARD', 'EXECUTIVE', 'STAFF'].map(c => <option key={c}>{c}</option>)}</select></div>
      <div><FieldLabel required hint="The total shared posts in this group — not a count for each scale.">Sanctioned number of posts</FieldLabel><input aria-label="Sanctioned number of posts" name="count" type="number" min="0" step="1" required placeholder="e.g. 2" className={inputClass} /></div>
      </div></section>
      <section className="border-t border-slate-100 pt-5" aria-labelledby="authority-heading"><div className="mb-3 flex items-center gap-2"><span className="flex h-6 w-6 items-center justify-center rounded-full bg-brand-forest text-xs font-bold text-white">2</span><h4 id="authority-heading" className="font-semibold text-slate-800">Set authority, date and scope</h4></div><div className="grid gap-4 sm:grid-cols-2">
      <div><FieldLabel required hint="The date from which this sanctioned capacity applies.">Effective from</FieldLabel><input aria-label="Effective from" name="date" type="date" required className={inputClass} /></div>
      <div><FieldLabel required hint="Enter the approving order number or a traceable reference.">Sanction order / reference</FieldLabel><input aria-label="Sanction order/reference" name="source" required maxLength={200} placeholder="e.g. JCI/HR/2026/042" className={inputClass} /></div>
      <div><FieldLabel required hint="Choose one level only. Select a location if it is not organisation-wide.">Applies to</FieldLabel><select aria-label="Scope" value={scope} onChange={e => { setScope(e.target.value); setScopeId(''); setCombinations(old => old.map(c => ({ ...c, designationId: '' }))) }} className={inputClass}><option value="ORG">Organisation-wide</option><option value="DEPARTMENT">A department</option><option value="RO">A regional office</option><option value="DPC">A DPC</option></select></div>
      {scope !== 'ORG' && <div><FieldLabel required>{scope === 'DEPARTMENT' ? 'Department' : scope === 'RO' ? 'Regional office' : 'DPC'}</FieldLabel><select aria-label="Scope location" name="scopeId" required value={scopeId} onChange={e => { setScopeId(e.target.value); if (scope === 'DEPARTMENT') setCombinations(old => old.map(c => ({ ...c, designationId: '' }))) }} className={inputClass}><option value="">Select scope</option>{scopeOptions?.map(o => <option key={o.id} value={o.id}>{o.label}</option>)}</select></div>}
      </div></section>
      <section className="border-t border-slate-100 pt-5" aria-labelledby="eligibility-heading"><div className="mb-1 flex items-center gap-2"><span className="flex h-6 w-6 items-center justify-center rounded-full bg-brand-forest text-xs font-bold text-white">3</span><h4 id="eligibility-heading" className="font-semibold text-slate-800">Define permitted scales and combinations</h4></div><p className="mb-3 text-xs leading-5 text-slate-500">Both selections are required. Select several scales only when they share one clubbed sanctioned strength.</p>
      <fieldset className="rounded-lg border border-slate-200 bg-slate-50 p-3"><legend className="px-1 text-sm font-medium text-slate-700">Permitted grade scales{requiredMark}</legend>
        <div className="mt-2 flex flex-wrap gap-2">{choices.gradeScales.filter(g => g.cadre === cadre).map(g => <label key={g.id} className={`cursor-pointer rounded-md border px-3 py-2 text-sm transition ${grades.includes(g.id) ? 'border-brand-forest bg-brand-forest/10 text-brand-forest' : 'border-slate-300 bg-white text-slate-700 hover:border-brand-forest/50'}`}><input type="checkbox" className="mr-2 accent-brand-forest" checked={grades.includes(g.id)} onChange={e => {
          setGrades(old => e.target.checked ? [...old, g.id] : old.filter(id => id !== g.id))
          if (!e.target.checked) setCombinations(old => old.filter(c => Number(c.gradeScaleId) !== g.id))
        }} />{g.label}</label>)}</div>
      </fieldset>
      {grades.length > 1 && <p className="mt-3 rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-xs leading-5 text-amber-900">Clubbed scale rule: the sanctioned number is shared across {selectedScaleLabels.join(', ')}. It is not repeated for each scale.</p>}
      <div className="mt-4 rounded-lg border border-slate-200 p-3"><div className="flex flex-wrap items-center justify-between gap-2"><div><h5 className="text-sm font-medium text-slate-800">Permitted designation / scale combinations{requiredMark}</h5><p className="mt-1 text-xs text-slate-500">Add every designation and selected scale pairing permitted to use this shared capacity.</p></div><button type="button" disabled={!grades.length} onClick={() => setCombinations(old => [...old, { designationId: '', gradeScaleId: '' }])} className="rounded-md border border-brand-forest px-3 py-1.5 text-sm font-medium text-brand-forest hover:bg-brand-forest/5 disabled:cursor-not-allowed disabled:border-slate-200 disabled:text-slate-400">+ Add combination</button></div>
      {!combinations.length ? <p className="mt-3 rounded bg-slate-50 px-3 py-2 text-sm text-slate-500">No combinations added yet. Select one or more grade scales, then add a permitted combination.</p> : <div className="mt-3 space-y-3">{combinations.map((c, index) => <div key={index} className="grid gap-2 rounded-md bg-slate-50 p-3 sm:grid-cols-[1fr_1fr_auto]"><div><label className="text-xs font-medium text-slate-600">Grade scale{requiredMark}</label><select aria-label="Scale" required value={c.gradeScaleId} onChange={e => setCombinations(old => old.map((item, i) => i === index ? { ...item, gradeScaleId: e.target.value, designationId: '' } : item))} className={inputClass}><option value="">Select grade scale</option>{choices.gradeScales.filter(g => grades.includes(g.id)).map(o => <option key={o.id} value={o.id}>{o.label}</option>)}</select></div><div><label className="text-xs font-medium text-slate-600">Designation{requiredMark}</label><select aria-label="Designation" required disabled={!c.gradeScaleId || (scope === 'DEPARTMENT' && !scopeId)} value={c.designationId} onChange={e => setCombinations(old => old.map((item, i) => i === index ? { ...item, designationId: e.target.value } : item))} className={inputClass}><option value="">{!c.gradeScaleId ? 'Select grade scale first' : scope === 'DEPARTMENT' && !scopeId ? 'Select department first' : 'Select designation'}</option>{availableDesignations(index, c.gradeScaleId).map(o => <option key={o.id} value={o.id}>{o.label}</option>)}</select></div><button type="button" onClick={() => setCombinations(old => old.filter((_, i) => i !== index))} className="self-end rounded px-2 py-2 text-sm font-medium text-red-700 hover:bg-red-50">Remove</button></div>)}</div>}
      </div></section>
      <section className="border-t border-slate-100 pt-5"><FieldLabel hint="Optional. Add context that will help the independent checker assess the request.">Remarks <span className="ml-1 text-xs font-normal text-slate-500">(Optional)</span></FieldLabel><textarea name="remarks" rows={3} maxLength={2000} placeholder="Add any supporting context for the checker" className={inputClass} /></section>
      <div className="flex flex-col-reverse gap-3 border-t border-slate-100 pt-5 sm:flex-row sm:items-center sm:justify-end"><button type="button" disabled={busy} onClick={onCancel} className="rounded-md px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-100">Cancel</button><button disabled={busy} className="rounded-md bg-brand-forest px-4 py-2 text-sm font-semibold text-white shadow-sm hover:opacity-90 disabled:cursor-not-allowed disabled:opacity-60">{busy ? 'Submitting request…' : 'Submit for independent approval'}</button></div>
    </>}
    </div>
    <aside className="h-fit rounded-lg border border-blue-100 bg-blue-50/60 p-4 text-sm text-slate-700" aria-label="Scenario guidance"><h4 className="font-semibold text-slate-900">Which scenario applies?</h4><div className="mt-3 space-y-4 text-xs leading-5"><div><p className="font-semibold text-slate-800">One cadre, one scale</p><p>Choose the cadre, select one grade scale, and add its permitted designation and scale pairing.</p></div><div><p className="font-semibold text-slate-800">Clubbed E1 + E2 capacity</p><p>Select both scales, then add the permitted pairings. Enter the total shared posts once — for example, 2 means two posts across E1 and E2 together.</p></div><div><p className="font-semibold text-slate-800">Local, not organisation-wide</p><p>Choose Department, Regional Office or DPC under “Applies to”, then select the required location.</p></div><div><p className="font-semibold text-slate-800">After you submit</p><p>Find the request under Requests. A different authorised checker must approve it before it appears under Approved Groups.</p></div></div></aside>
    </div>
  </form>
}
