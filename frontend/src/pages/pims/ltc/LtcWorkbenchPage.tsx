import { useEffect, useState } from 'react'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { LtcLayout } from '../../../components/pims/LtcLayout'
import { LtcHistory, workflowAction, errorMessage, type Application, type History, type Context, type JourneyLeg } from './ltc-workflow'

export function LtcWorkbenchPage() {
  const { me } = useAuth(); const permissions = me?.permissions ?? []; const roles = me?.roles ?? []
  const allowed = permissions.includes('LTC_APPLICATION_VIEW')
  const [queue,setQueue]=useState<Application[]>([]); const [selected,setSelected]=useState<Application|null>(null)
  const [history,setHistory]=useState<History[]>([]); const [reason,setReason]=useState('')
  const [error,setError]=useState(''); const [busy,setBusy]=useState(false); const [loading,setLoading]=useState(true)
  const [filter,setFilter]=useState('ALL')
  const [context,setContext]=useState<Context|null>(null)
  const [legs,setLegs]=useState<JourneyLeg[]>([])
  async function refresh() { setLoading(true); try {setQueue((await apiClient.get<Application[]>('/v1/ltc/workbench/queue')).data)} catch(e) {setError(errorMessage(e))} finally {setLoading(false)} }
  useEffect(()=>{if(allowed) void refresh()},[allowed])
  async function inspect(a:Application) {
    setSelected(a);setReason('');setError('');setContext(null);setLegs([])
    try {
      const [h,c,l]=await Promise.all([
        apiClient.get<History[]>(`/v1/ltc/workbench/applications/${a.id}/history`),
        apiClient.get<Context>(`/v1/ltc/workbench/applications/${a.id}/context`),
        apiClient.get<JourneyLeg[]>(`/v1/ltc/workbench/applications/${a.id}/legs`),
      ])
      setHistory(h.data);setContext(c.data);setLegs(l.data)
    } catch(e){setError(errorMessage(e))}
  }
  async function act(action:string) {
    if (!selected || busy) return
    if (['return','reject'].includes(action) && !reason.trim()) {setError('A reason is required');return}
    setBusy(true);setError('');try {const a=await workflowAction(selected.id,action,reason);await refresh();await inspect(a)}catch(e){setError(errorMessage(e))}finally{setBusy(false)}
  }
  const own=selected?.employeeCode===me?.employeeCode
  const scrutinyRole=selected?.scrutinyRoute==='NORMAL'?'HR_ADMIN_PERS':'HR_MAKER_PERS'
  const sanctionRole=selected?.scrutinyRoute==='CONFLICT_HR_ADMIN'?'HR_ADMIN_PERS':'HR_ADMIN'
  const canScrutinize=!own && permissions.includes('LTC_APPLICATION_SCRUTINIZE') && roles.includes(scrutinyRole)
  const canSanction=!own && permissions.includes('LTC_APPLICATION_SANCTION') && roles.includes(sanctionRole)
  const hasLegs = legs.length > 0
  const anyLegUnresolved = hasLegs && legs.some(l => !l.resolvable)
  if(!allowed)return <p role="alert">You do not have access to the LTC Workbench.</p>
  return <LtcLayout><h1 className="text-2xl font-semibold">LTC Scrutiny and Sanction Workbench</h1>
    <p>Scrutinise submitted applications, recommend to the routed authority, then sanction or reject. Backend checks remain authoritative. SYSTEM_ADMIN has no implicit sanction authority.</p>
    {error && <p role="alert" className="text-red-700">{error}</p>}
    <label>Queue<select value={filter} onChange={e=>setFilter(e.target.value)}>{['ALL','SUBMITTED','UNDER_SCRUTINY','RECOMMENDED'].map(s=><option key={s}>{s}</option>)}</select></label>
    <button disabled={loading||busy} onClick={()=>void refresh()}>Refresh queue</button>{loading&&<p role="status">Loading queue…</p>}
    {!loading&&!queue.length&&<p>No pending applications.</p>}
    <div className="my-4 grid gap-3 md:grid-cols-2">{queue.filter(a=>filter==='ALL'||a.status===filter).map(a=><button className="rounded border p-3 text-left" key={a.id} onClick={()=>void inspect(a)} disabled={busy}>{a.applicationRef || 'Application'} · Employee Code {a.employeeCode} · {a.status}<br />{a.journeyFrom} → {a.journeyTo}</button>)}</div>
    {selected&&<section aria-label="Application review" className="rounded border p-4">
      <h2 className="font-semibold">{selected.applicationRef || 'Application'} · {selected.status}</h2>
      <p>Employee Code: {selected.employeeCode} · {selected.ltcType.replace(/_/g,' ')} · {selected.advance?'Advance':'Regular'} application</p>
      <p>Journey: {selected.journeyFrom} → {selected.journeyTo} · {selected.journeyStartDate}–{selected.journeyEndDate}</p>
      {!hasLegs && <p>Mode/category: {selected.journeyMode || 'Missing'} / {selected.travelCategory || 'Missing'}</p>}

      {hasLegs && (
        <div aria-label="Journey legs" className="my-2">
          <h3 className="font-medium">Journey / Itinerary (every leg's TA/DA entitlement)</h3>
          <table className="w-full text-sm">
            <thead><tr className="border-b text-left text-xs text-slate-500">
              <th className="py-1 pr-2">#</th><th className="py-1 pr-2">From</th><th className="py-1 pr-2">To</th>
              <th className="py-1 pr-2">Date</th><th className="py-1 pr-2">Mode/Category</th><th className="py-1 pr-2">Entitlement</th>
            </tr></thead>
            <tbody>{legs.map(l=><tr key={l.id} className="border-b last:border-0">
              <td className="py-1 pr-2">{l.sequenceNo}</td><td className="py-1 pr-2">{l.fromPlace}</td><td className="py-1 pr-2">{l.toPlace}</td>
              <td className="py-1 pr-2">{l.journeyDate}</td><td className="py-1 pr-2">{l.journeyMode}/{l.travelCategory.replace(/_/g,' ')}</td>
              <td className="py-1 pr-2">{l.resolvable
                ? <span className="text-green-700">{l.resolvedClassLabel || l.resolvedClassCode}</span>
                : <span className="text-red-700">Unresolved — {l.resolutionState}</span>}</td>
            </tr>)}</tbody>
          </table>
          {anyLegUnresolved && <p role="alert" className="mt-1 text-red-700">One or more journey legs have no resolved TA/DA entitlement — sanction will be blocked until resolved.</p>}
        </div>
      )}

      <p>Remarks: {selected.applicationRemarks || 'None'}</p>
      {context&&<div aria-label="Pre-sanction source validation">
        <p>Home Town: {context.homeTown?.resolvedHomeTown || 'Not resolved — contact HR'}</p>
        {!hasLegs && <p>TA/DA: {context.tadaEntitlement?.resolvable ? (context.tadaEntitlement.classLabel || context.tadaEntitlement.classCode) : 'Not yet available'}</p>}
        {context.leaveValidation && <p>Linked leave: {context.leaveValidation.currentStatus}{!context.leaveValidation.validForSanction && ' — must be SANCTIONED before LTC sanction'}</p>}
      </div>}
      <p>Routing: {selected.scrutinyRoute} · Scrutiny: {scrutinyRole} · Sanction: {sanctionRole}</p>
      <p>Scrutiny officer: {selected.scrutinyOfficerCode || 'Not assigned'}</p>
      <h3>Travellers</h3><ul>{JSON.parse(selected.travellersSnapshot || '[]').map((t:{name:string;relationship:string},i:number)=><li key={i}>{t.name} · {t.relationship}</li>)}</ul>
      {own&&<p role="alert">You cannot process your own application.</p>}
      <label>Decision remarks / correction reason<textarea className="block w-full rounded border p-2" value={reason} onChange={e=>setReason(e.target.value)} /></label>
      <div className="my-3 flex flex-wrap gap-3">
        {canScrutinize&&selected.status==='SUBMITTED'&&<button disabled={busy} onClick={()=>void act('take-up-scrutiny')}>Take up scrutiny</button>}
        {canScrutinize&&selected.status==='UNDER_SCRUTINY'&&<><button disabled={busy} onClick={()=>void act('return')}>Return for correction</button><button disabled={busy} onClick={()=>void act('recommend')}>Recommend</button></>}
        {canSanction&&selected.status==='RECOMMENDED'&&<><button disabled={busy} onClick={()=>void act('sanction')}>Sanction LTC</button><button disabled={busy} onClick={()=>void act('reject')}>Reject</button></>}
      </div><p className="text-sm">Sanction revalidates eligibility, entitlement, PIMS, required approved ALMS leave, and every journey leg's TA/DA entitlement. Mandatory unresolved data blocks sanction.</p>
      <LtcHistory rows={history}/>
    </section>}
  </LtcLayout>
}
