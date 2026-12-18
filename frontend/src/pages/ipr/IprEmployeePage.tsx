import { useEffect, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { CheckCircle2, ChevronLeft, ChevronRight, Download, Eye, FileText, History, Plus, Save, ShieldCheck, Trash2 } from 'lucide-react'
import { apiClient } from '../../api/client'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import { IprAssetsEditor } from './IprAssetsEditor'
import { Modal } from '../../components/common/Modal'
import { describeApiError } from '../../lib/apiError'
import { formatInstantIST } from '../../lib/date'
import { declarationText, downloadIpr, emptyProperty, input, label, owner, type IprDraft, type IprForm, type IprHistory, type IprProperty, type IprSubmitted } from './ipr'
import { Field, FinancialDetails, ProfileDetails, PropertyDetails, SubmittedDetails } from './IprDetails'

const tabs = ['Personal details', 'Spouse & dependents', 'Movable assets', 'Property particulars', 'Debts & liabilities', 'Declaration & preview']
export function IprEmployeePage() {
  const qc = useQueryClient()
  const history = useQuery({ queryKey: ['ipr', 'mine'], queryFn: async () => (await apiClient.get<IprHistory[]>('/ipr/mine')).data })
  const [year, setYear] = useState<number | null>(null)
  const [error, setError] = useState('')
  const [submitted, setSubmitted] = useState<IprSubmitted | null>(null)
  const [accessId, setAccessId] = useState<number | null>(null)
  const [revisionId, setRevisionId] = useState<number | null>(null)
  const [busy, setBusy] = useState(false)
  const [revisions, setRevisions] = useState<{ revision: number; submittedAt: string }[]>([])
  const access = useQuery({ queryKey: ['ipr', 'access', accessId], queryFn: async () => (await apiClient.get<{ name: string; designation: string; roles: string; action: string; revision: number; accessedAt: string }[]>(`/ipr/returns/${accessId}/access`)).data, enabled: accessId != null })
  async function view(id: number, revision?: number) {
    setBusy(true); setError('')
    try { setSubmitted((await apiClient.get<IprSubmitted>(`/ipr/returns/${id}`, { params: { revision } })).data) }
    catch (e) { setError(describeApiError(e, 'Could not open submitted IPR.')) } finally { setBusy(false) }
  }
  async function versions(id: number) {
    setBusy(true); setError('')
    try { setRevisions((await apiClient.get<{ revision: number; submittedAt: string }[]>(`/ipr/returns/${id}/revisions`)).data); setRevisionId(id) }
    catch (e) { setError(describeApiError(e, 'Could not load versions.')) } finally { setBusy(false) }
  }
  async function download(id: number, y: number, revision?: number) {
    setBusy(true); setError('')
    try { await downloadIpr(id, y, revision) } catch (e) { setError(describeApiError(e, 'Could not download IPR PDF.')) } finally { setBusy(false) }
  }
  return <div className="space-y-5"><PageHeader title="Immovable Property Return" description="Complete your annual declaration, retrieve submitted returns and see who accessed them." actions={<FileText className="text-brand-forest" size={28} />} />
    {year != null ? <IprEditor key={year} year={year} history={history.data ?? []} onClose={() => setYear(null)} onSaved={() => void qc.invalidateQueries({ queryKey: ['ipr', 'mine'] })} /> : <>
      <Card><div className="mb-4 flex items-center justify-between gap-3"><h2 className="font-semibold text-slate-800">Annual returns & submission log</h2><SecondaryButton onClick={() => void history.refetch()}>Refresh</SecondaryButton></div>
        {history.isLoading ? <LoadingState /> : history.isError ? <ErrorState message={describeApiError(history.error, 'Could not load IPR collections.')} retry={history.refetch} /> : !history.data?.length ? <EmptyState message="HR has not opened an IPR collection for you yet." /> : <div className="overflow-x-auto"><table className="w-full text-left text-sm"><thead className="bg-slate-50 text-slate-500"><tr>{['Reporting year', 'Deadline (IST)', 'Status', 'Submission / amendment', 'Actions'].map(h => <th key={h} className="p-3 font-medium">{h}</th>)}</tr></thead><tbody>{history.data.map(h => <tr key={h.reportingYear} className="border-t border-slate-100"><td className="p-3 font-semibold text-brand-forest">{h.reportingYear}<p className="text-xs font-normal text-slate-500">As on 31 December</p></td><td className="p-3">{formatInstantIST(h.deadline)}</td><td className="p-3"><Badge tone={h.status === 'SUBMITTED' ? 'success' : h.status === 'DEFAULTED' ? 'danger' : 'warning'}>{label(h.status)}</Badge>{h.revision ? <p className="mt-1 text-xs text-slate-500">Version {h.revision}</p> : null}</td><td className="p-3"><p>{formatInstantIST(h.submittedAt)}</p>{h.lastSubmittedAt && h.lastSubmittedAt !== h.submittedAt && <p className="mt-1 text-xs text-slate-500">Amended: {formatInstantIST(h.lastSubmittedAt)}</p>}</td><td className="p-3"><div className="flex flex-wrap gap-2">{new Date(h.deadline).getTime() >= Date.now() && <PrimaryButton onClick={() => setYear(h.reportingYear)}>{h.submittedAt ? 'Amend return' : 'Fill / edit'}</PrimaryButton>}{h.id && h.submittedAt && <><SecondaryButton disabled={busy} onClick={() => void view(h.id!)}><Eye size={14} />View</SecondaryButton><SecondaryButton disabled={busy} onClick={() => void download(h.id!, h.reportingYear)}><Download size={14} />PDF</SecondaryButton><SecondaryButton disabled={busy} onClick={() => void versions(h.id!)}><History size={14} />Versions</SecondaryButton><SecondaryButton onClick={() => setAccessId(h.id!)}><ShieldCheck size={14} />Access log</SecondaryButton></>}</div></td></tr>)}</tbody></table></div>}
      </Card><Card><h3 className="font-semibold text-slate-800">Your annual declaration</h3><p className="mt-2 text-sm text-slate-600">Save your work as a draft and submit before the deadline set by HR. You can amend the same annual return until that deadline. Each submitted version is retained. Personal and family details are populated from HR records.</p></Card>
    </>}
    {error && <div role="alert"><ErrorState message={error} /></div>}
    {submitted && <Modal title={`IPR ${submitted.reportingYear} · Submitted version ${submitted.revision}`} onClose={() => setSubmitted(null)} maxWidthClassName="max-w-5xl"><SubmittedDetails value={submitted} /><div className="mt-5"><PrimaryButton disabled={busy} onClick={() => void download(submitted.id, submitted.reportingYear, submitted.revision)}><Download size={16} />Download submitted PDF</PrimaryButton></div></Modal>}
    {revisionId && <Modal title="Submitted versions" onClose={() => setRevisionId(null)}><div className="space-y-3">{revisions.map(r => <div key={r.revision} className="flex items-center justify-between rounded-lg border p-3"><div><strong>Version {r.revision}</strong><p className="text-sm text-slate-500">{formatInstantIST(r.submittedAt)} IST</p></div><SecondaryButton disabled={busy} onClick={() => { void view(revisionId, r.revision); setRevisionId(null) }}>View</SecondaryButton></div>)}</div></Modal>}
    {accessId && <Modal title="Who accessed my IPR" onClose={() => setAccessId(null)} maxWidthClassName="max-w-4xl">{access.isLoading ? <LoadingState /> : access.isError ? <ErrorState message="Could not load access log." retry={access.refetch} /> : !access.data?.length ? <EmptyState message="No access recorded yet." /> : <div className="overflow-x-auto"><table className="w-full text-left text-sm"><thead className="bg-slate-50"><tr>{['Name / designation', 'Role', 'Action / version', 'Date & time (IST)'].map(h => <th className="p-3" key={h}>{h}</th>)}</tr></thead><tbody>{access.data.map((l, i) => <tr key={i} className="border-t"><td className="p-3">{l.name}<p className="text-xs text-slate-500">{l.designation}</p></td><td className="p-3 text-xs">{l.roles}</td><td className="p-3">{label(l.action)} · v{l.revision}</td><td className="p-3">{formatInstantIST(l.accessedAt)}</td></tr>)}</tbody></table></div>}</Modal>}
  </div>
}

function IprEditor({ year, history, onClose, onSaved }: { year: number; history: IprHistory[]; onClose: () => void; onSaved: () => void }) {
  const query = useQuery({ queryKey: ['ipr', 'draft', year], queryFn: async () => (await apiClient.get<IprDraft>(`/ipr/mine/${year}`)).data, staleTime: 0 })
  const [draft, setDraft] = useState<IprDraft | null>(null)
  const [form, setForm] = useState<IprForm | null>(null)
  const [tab, setTab] = useState(0)
  const [dirty, setDirty] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [confirm, setConfirm] = useState<'submit' | 'amend' | 'close' | null>(null)
  const [prior, setPrior] = useState<IprSubmitted | null>(null)
  const [priorYear, setPriorYear] = useState('')
  useEffect(() => { if (query.data && !draft) { setDraft(query.data); setForm(query.data.form) } }, [query.data, draft])
  useEffect(() => { if (!dirty) return; const prevent = (e: BeforeUnloadEvent) => { e.preventDefault(); e.returnValue = '' }; window.addEventListener('beforeunload', prevent); return () => window.removeEventListener('beforeunload', prevent) }, [dirty])
  function update(next: IprForm) { setForm({ ...next, declaration: false }); setDirty(true); setNotice(''); setError('') }
  async function save(action: 'draft' | 'submit' | 'amend') {
    if (!draft || !form) return
    setBusy(true); setError(''); setNotice('')
    try {
      const { data } = await apiClient.post<IprDraft>(`/ipr/mine/${year}/${action}`, { version: draft.version, form })
      setDraft(data); setForm(data.form); setDirty(false); setConfirm(null); onSaved()
      setNotice(action === 'draft' ? 'Draft saved. This is not a submitted return.' : action === 'submit' ? 'Your annual IPR has been received in HRMS. An acknowledgement email has been queued.' : 'Amendment submitted. The previous version remains in your submission history.')
    } catch (e) { setError(describeApiError(e, 'Could not save IPR.')) } finally { setBusy(false) }
  }
  async function fetchPrevious() {
    const h = history.find(h => String(h.reportingYear) === priorYear && h.submittedAt)
    if (!h?.id) return
    setBusy(true); setError('')
    try { setPrior((await apiClient.get<IprSubmitted>(`/ipr/returns/${h.id}`)).data) } catch (e) { setError(describeApiError(e, 'Could not retrieve previous IPR.')) } finally { setBusy(false) }
  }
  if (query.isLoading || (!draft && !query.isError)) return <LoadingState />
  if (query.isError || !draft || !form) return <ErrorState message={describeApiError(query.error, 'Could not load IPR.')} retry={query.refetch} />
  const editable = draft.editable && new Date(draft.deadline).getTime() >= Date.now()
  const previous = history.filter(h => h.reportingYear < year && h.submittedAt)
  return <div className="space-y-4"><Card><div className="flex flex-wrap items-center justify-between gap-3"><div><h2 className="text-lg font-semibold text-brand-forest">IPR {year}</h2><p className="mt-1 text-sm text-slate-500">As on 31-12-{year} · Deadline: {formatInstantIST(draft.deadline)} IST</p></div><div className="flex items-center gap-2"><Badge tone={dirty ? 'warning' : 'success'}>{dirty ? 'Unsaved changes' : draft.submittedAt ? `Submitted · v${draft.revision}` : 'Draft'}</Badge><SecondaryButton disabled={busy} onClick={() => dirty ? setConfirm('close') : onClose()}>Back to history</SecondaryButton></div></div></Card>
    {!editable && <div className="rounded-lg border border-amber-200 bg-amber-50 p-4 text-sm">The deadline has passed. Employee editing and submission are locked.</div>}
    {previous.length > 0 && <Card><div className="flex flex-wrap items-end gap-3"><Field title="Retrieve a previous submitted return"><select className={input} value={priorYear} onChange={e => setPriorYear(e.target.value)}><option value="">Select reporting year</option>{previous.map(h => <option key={h.reportingYear}>{h.reportingYear}</option>)}</select></Field><SecondaryButton disabled={busy || !priorYear} onClick={() => void fetchPrevious()}>View previous return</SecondaryButton></div></Card>}
    <Card><nav aria-label="IPR form tabs" className="mb-6 flex gap-2 overflow-x-auto border-b border-slate-200 pb-3">{tabs.map((t, i) => <button type="button" key={t} aria-current={tab === i ? 'step' : undefined} onClick={() => setTab(i)} className={`flex shrink-0 items-center gap-2 rounded-lg px-3 py-2 text-sm font-medium ${tab === i ? 'bg-brand-forest text-white' : 'bg-slate-50 text-slate-600 hover:bg-slate-100'}`}><span className="flex h-5 w-5 items-center justify-center rounded-full border text-xs">{i + 1}</span>{t}</button>)}</nav>
      {tab === 0 && <ProfileDetails profile={draft.profile} />}
      {tab === 1 && <ProfileDetails profile={draft.profile} family />}
      {tab === 2 && <IprAssetsEditor form={form} profile={draft.profile} year={year} disabled={!editable || busy} update={update} />}
      {tab === 4 && <IprAssetsEditor form={form} profile={draft.profile} year={year} disabled={!editable || busy} update={update} liabilities />}
      {tab === 3 && <fieldset disabled={!editable || busy} className="space-y-5"><label className="flex items-start gap-3 rounded-lg border border-slate-200 p-4 text-sm"><input type="checkbox" className="mt-1 accent-brand-forest" checked={form.nilReturn} disabled={form.properties.length > 0} onChange={e => update({ ...form, nilReturn: e.target.checked })} /><span><strong>Nil return</strong><span className="mt-1 block text-slate-500">Select only if no immovable property is held. Remove property entries before selecting Nil.</span></span></label>{!form.nilReturn && <>{form.properties.map((p, i) => <section key={p.id} className="rounded-xl border border-slate-200 p-4"><div className="mb-4 flex items-center justify-between"><h3 className="font-semibold text-brand-forest">Property {i + 1}</h3><SecondaryButton onClick={() => update({ ...form, properties: form.properties.filter(x => x.id !== p.id) })}><Trash2 size={14} />Remove</SecondaryButton></div><div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">{(Object.keys(propertyFields) as (keyof typeof propertyFields)[]).map(k => {
        const field = propertyFields[k]
        const change = (v: string | number | null) => update({ ...form, properties: form.properties.map(x => x.id === p.id ? { ...x, [k]: v } : x) })
        return <Field key={k} title={field.title}>{field.options ? <select className={input} value={String(p[k] ?? '')} onChange={e => change(e.target.value)}>{field.options.map(o => <option key={o} value={o}>{label(o)}</option>)}</select> : k === 'ownerKey' ? <select className={input} value={p.ownerKey} onChange={e => change(e.target.value)}><option value="SELF">{owner(draft.profile, 'SELF')}</option>{draft.profile.spouseName && <option value="SPOUSE">{owner(draft.profile, 'SPOUSE')}</option>}{draft.profile.dependents.map(d => <option key={d.id} value={`DEPENDENT:${d.id}`}>{owner(draft.profile, `DEPENDENT:${d.id}`)}</option>)}</select> : <input className={input} type={field.type ?? 'text'} value={p[k] ?? ''} maxLength={field.type ? undefined : 2000} min={field.type === 'number' ? 0 : undefined} step={field.type === 'number' ? '0.01' : undefined} max={k === 'acquiredOn' ? `${year}-12-31` : k === 'ownershipShare' ? 100 : undefined} onChange={e => change(field.type === 'number' ? e.target.value === '' ? null : Number(e.target.value) : e.target.value)} />}</Field>
      })}</div></section>)}<SecondaryButton disabled={form.properties.length >= 100} onClick={() => update({ ...form, properties: [...form.properties, emptyProperty()] })}><Plus size={16} />Add property</SecondaryButton></>}</fieldset>}
      {tab === 5 && <div className="space-y-5"><h3 className="font-semibold text-slate-800">Review your return as on 31-12-{year}</h3><FinancialDetails form={form} profile={draft.profile} /><h3 className="font-semibold text-brand-forest">Form III — Immovable property</h3><PropertyDetails form={form} profile={draft.profile} />{!form.nilReturn && !form.properties.length && <p className="text-sm text-amber-700">Add at least one property, or select Nil return.</p>}<label className="flex items-start gap-3 rounded-lg border border-brand-forest/20 bg-brand-forest/5 p-4 text-sm"><input type="checkbox" className="mt-1 accent-brand-forest" disabled={!editable || busy} checked={form.declaration} onChange={e => { setForm({ ...form, declaration: e.target.checked }); setDirty(true) }} /><span>{declarationText}</span></label><p className="text-xs text-slate-500">Submission records your declaration. Amendments remain possible until the deadline and are retained as separate submitted versions.</p></div>}
      <div className="mt-6 flex flex-wrap items-center justify-between gap-3 border-t pt-4"><div className="flex gap-2"><SecondaryButton disabled={tab === 0 || busy} onClick={() => setTab(tab - 1)}><ChevronLeft size={16} />Previous</SecondaryButton>{tab < 5 && <PrimaryButton onClick={() => setTab(tab + 1)}>Next<ChevronRight size={16} /></PrimaryButton>}</div><div className="flex gap-2">{editable && <SecondaryButton disabled={busy} onClick={() => void save('draft')}><Save size={16} />{busy ? 'Saving…' : 'Save draft'}</SecondaryButton>}{tab === 5 && editable && <PrimaryButton disabled={busy || !form.declaration || (!form.nilReturn && !form.properties.length) || (!form.nilMovables && !form.movableAssets.length) || (!form.nilLiabilities && !form.liabilities.length)} onClick={() => setConfirm(draft.submittedAt ? 'amend' : 'submit')}><CheckCircle2 size={16} />{draft.submittedAt ? 'Submit amendment' : 'Submit annual IPR'}</PrimaryButton>}</div></div>
    </Card>
    {notice && <div role="status" className="rounded-lg border border-emerald-200 bg-emerald-50 p-4 text-sm text-emerald-800">{notice}</div>}{error && <div role="alert"><ErrorState message={error} /></div>}
    {confirm && <Modal title={confirm === 'close' ? 'Unsaved changes' : confirm === 'amend' ? 'Submit amendment?' : `Submit annual IPR ${year}?`} onClose={() => !busy && setConfirm(null)}><p className="mb-5 text-sm text-slate-600">{confirm === 'close' ? 'Your unsaved changes will be lost. Save the draft to keep your work.' : 'Confirm that you have reviewed all details. The submitted version will be preserved in your annual submission history.'}</p><div className="flex flex-wrap gap-3"><PrimaryButton disabled={busy} onClick={() => confirm === 'close' ? onClose() : void save(confirm)}>{confirm === 'close' ? 'Discard and close' : busy ? 'Submitting…' : 'Confirm submission'}</PrimaryButton><SecondaryButton disabled={busy} onClick={() => setConfirm(null)}>Go back</SecondaryButton></div></Modal>}
    {prior && <Modal title={`Previous IPR ${prior.reportingYear}`} onClose={() => setPrior(null)} maxWidthClassName="max-w-5xl"><SubmittedDetails value={prior} /><p className="mt-4 text-sm text-slate-500">Use this return as a reference. Personal and family details in the current form continue to come from current HR records.</p>{editable && !form.properties.length && <div className="mt-4"><PrimaryButton onClick={() => { update({ ...prior.form, declaration: false, properties: prior.form.properties.map(p => ({ ...p })) }); setPrior(null); setTab(3) }}>Carry property particulars into this draft</PrimaryButton><p className="mt-2 text-xs text-slate-500">Review every entry for the current reporting year. Owners must still match current HR records.</p></div>}</Modal>}
  </div>
}

const propertyFields: Record<Exclude<keyof IprProperty, 'id'>, { title: string; type?: string; options?: string[] }> = {
  type: { title: 'Property type *', options: ['HOUSE', 'FLAT', 'LAND', 'COMMERCIAL', 'OTHER'] },
  area: { title: 'Area of land / building with unit *' }, natureOfLand: { title: 'Nature of land (or Not applicable) *' }, extentOfInterest: { title: 'Extent / nature of interest, including HUF share *' }, acquisitionCost: { title: 'Cost of acquisition (₹) *', type: 'number' },
  description: { title: 'Description / property identification *' }, address: { title: 'Location / full address *' }, district: { title: 'District *' }, state: { title: 'State *' },
  ownerKey: { title: 'Held in the name of *' }, ownershipShare: { title: 'Ownership share (%) *', type: 'number' }, acquiredOn: { title: 'Acquisition date *', type: 'date' },
  acquisitionMode: { title: 'How acquired *', options: ['PURCHASE', 'INHERITANCE', 'GIFT', 'LEASE', 'MORTGAGE', 'OTHER'] }, acquiredFrom: { title: 'Acquired from — name, address & relationship' }, presentValue: { title: 'Present value (₹)', type: 'number' },
  valuationNote: { title: 'Valuation note (required if value unavailable)' }, annualIncome: { title: 'Annual income (₹) *', type: 'number' }, sourceOfFunds: { title: 'Source of funds *' }, permissionReference: { title: 'Permission / intimation reference' }, remarks: { title: 'Remarks' },
}
