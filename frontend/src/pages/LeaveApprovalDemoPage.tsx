import { useEffect, useState } from 'react'
import { ArrowRight, CheckCircle2, LayoutPanelLeft, ShieldCheck, SlidersHorizontal } from 'lucide-react'
import type { DemoRole, Scenario } from '../types/leave'
import { LeaveApprovalDrawer } from '../components/leave/prototype/LeaveApprovalDrawer'
import { mockLeaveData, scenarios } from '../components/leave/prototype/mockLeaveData'
import { DemoDialog } from '../components/leave/prototype/DemoDialog'
import '../components/leave/prototype/leave-demo.css'

export function LeaveApprovalDemoPage() {
  const [scenario, setScenario] = useState<Scenario>('Standard request')
  const [role, setRole] = useState<DemoRole>('Approving Authority')
  const [open, setOpen] = useState(false)
  const [version, setVersion] = useState(0)
  const [loading, setLoading] = useState(false)
  const [retrievalError, setRetrievalError] = useState(false)
  useEffect(() => {
    if (!open || !loading) return
    const timer = setTimeout(() => setLoading(false), 1600)
    return () => clearTimeout(timer)
  }, [open, loading])
  return <main className="leave-demo min-h-dvh bg-slate-50 text-slate-800">
    <header className="border-b border-slate-200 bg-white px-6 py-5"><div className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-3"><div className="flex items-center gap-3"><span className="rounded-xl bg-brand-forest p-2 text-white"><LayoutPanelLeft size={24} /></span><span className="font-semibold">JCI <span className="font-normal text-slate-400">/</span> People operations</span></div><span className="rounded-full bg-amber-50 px-3 py-1 text-xs font-semibold text-amber-900">Interactive prototype · fictional data</span></div></header>
    <div className="mx-auto max-w-6xl px-6 py-12 sm:py-20"><p className="text-xs font-semibold uppercase tracking-[.2em] text-brand-forest">Leave management / authority workspace</p><h1 className="mt-4 max-w-2xl text-4xl font-semibold tracking-tight text-slate-900 sm:text-5xl">Every detail.<br /><span className="text-brand-forest">One considered decision.</span></h1><p className="mt-5 max-w-xl text-base leading-relaxed text-slate-500">Review leave requests with the applicant’s context, entitlement preview, team availability, and workflow history together in one workspace.</p>
      <section aria-label="Demo scenario controls" className="mt-10 rounded-2xl border border-slate-200 bg-white p-5 shadow-sm sm:p-7"><h2 className="flex items-center gap-2 text-sm font-semibold"><SlidersHorizontal size={18} />Explore the demo</h2><p className="mt-2 text-xs text-slate-500">Choose a scenario and viewing role, then open the review drawer. All actions run locally.</p><div className="mt-5 grid gap-4 sm:grid-cols-[1fr_1fr_auto] sm:items-end"><label className="text-xs font-semibold">Scenario<select className="mt-2 block w-full rounded-lg border border-slate-300 bg-white p-3 text-sm font-normal" value={scenario} onChange={event => setScenario(event.target.value as Scenario)}>{scenarios.map(item => <option key={item}>{item}</option>)}</select></label><label className="text-xs font-semibold">Viewing role<select className="mt-2 block w-full rounded-lg border border-slate-300 bg-white p-3 text-sm font-normal" value={role} onChange={event => setRole(event.target.value as DemoRole)}>{['Approving Authority', 'Forwarding Authority', 'Read-only'].map(item => <option key={item}>{item}</option>)}</select></label><button className="flex items-center justify-center gap-2 rounded-lg bg-brand-forest px-5 py-3 text-sm font-semibold text-white" onClick={() => { setLoading(scenario === 'Loading'); setRetrievalError(scenario === 'Retrieval error'); setOpen(true) }}>Open review drawer<ArrowRight size={17} /></button></div></section>
      <div className="mt-8 grid gap-4 sm:grid-cols-3">{[[ShieldCheck, 'Context before action', 'Entitlements, handover, and documents in one place.'], [LayoutPanelLeft, 'A focused review', 'A responsive workspace with an accessible decision panel.'], [CheckCircle2, 'Explore without risk', 'Mock scenarios and simulated actions. No live records.']].map(([Icon, title, copy]) => { const Component = Icon as typeof ShieldCheck; return <div key={String(title)} className="rounded-xl border border-slate-200/70 p-5"><Component className="mb-3 text-brand-forest" size={21} /><h2 className="text-sm font-semibold">{String(title)}</h2><p className="mt-2 text-xs leading-relaxed text-slate-500">{String(copy)}</p></div> })}</div>
    </div>
    {open && (loading || retrievalError ? <DemoDialog wide title="Leave application review" onClose={() => setOpen(false)}><div className="flex flex-1 flex-col items-center justify-center gap-4 p-8 text-center">{loading ? <><span className="h-10 w-10 rounded-full border-4 border-slate-200 border-t-brand-forest motion-safe:animate-spin" /><p role="status">Loading fictional application…</p></> : <><h3 className="text-xl font-semibold">Application could not be loaded</h3><p role="alert" className="text-sm text-slate-500">This is a simulated retrieval error. Retry to load the sample request.</p><button className="demo-button" onClick={() => { setRetrievalError(false); setLoading(true) }}>Retry loading</button></>}</div></DemoDialog> : <LeaveApprovalDrawer key={`${scenario}-${version}`} initialApplication={mockLeaveData(scenario)} role={role} onClose={() => setOpen(false)} onReset={() => setVersion(value => value + 1)} />)}
  </main>
}

