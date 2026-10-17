import { useMemo, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { ArrowRight, Search, Sparkles } from 'lucide-react'
import { Card, PageHeader, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import { useAuth } from '../../auth/AuthContext'
import { PIMS_GROUPS, findPimsFunctions, pimsFunctionsForAccess } from '../../components/pims/pims-navigation'

/** Capability-filtered PIMS command centre. Each target remains independently protected by route and backend checks. */
export function PimsCommandCentrePage() {
  const navigate = useNavigate(); const { roles, me } = useAuth(); const [query, setQuery] = useState('')
  const functions = useMemo(() => pimsFunctionsForAccess([...roles, ...(me?.roles ?? [])], me?.permissions ?? []), [roles, me])
  const matches = useMemo(() => findPimsFunctions(query, functions), [query, functions]); const quickActions = functions.filter((f) => f.quickAction).slice(0, 7)
  return <div>
    <PageHeader title="PIMS Workspace" description="A capability-aware command centre for personnel, career, service-book and records work." />
    <Card className="mb-6 border-brand-forest/15 bg-gradient-to-br from-white to-brand-forest/5"><label className="mb-2 block text-xs font-semibold uppercase tracking-wide text-slate-500" htmlFor="pims-function-finder">Function finder</label><div className="relative"><Search className="absolute left-3 top-3 text-slate-400" size={18} /><input id="pims-function-finder" value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Search PIMS functions…" className="w-full rounded-md border border-slate-300 py-2.5 pl-10 pr-3 text-sm outline-none focus:border-brand-forest focus:ring-2 focus:ring-brand-forest/20" /></div>{query && <div className="mt-3 grid gap-2 sm:grid-cols-2">{matches.length ? matches.map((f) => <button key={f.id} onClick={() => navigate(f.route)} className="flex items-center gap-3 rounded-md border border-slate-200 bg-white p-3 text-left hover:border-brand-forest/40"><f.icon size={17} className="text-brand-forest" /><span><span className="block text-sm font-semibold text-slate-800">{f.label}</span><span className="block text-xs text-slate-500">{f.description}</span></span><ArrowRight size={15} className="ml-auto text-slate-400" /></button>) : <p className="text-sm text-slate-500">No permitted PIMS function matches “{query}”.</p>}</div>}</Card>
    <Card className="mb-6"><p className="mb-3 flex items-center gap-2 text-xs font-semibold uppercase tracking-wide text-slate-500"><Sparkles size={14} /> My work & quick actions</p><div className="flex flex-wrap gap-2">{quickActions.map((f) => <PrimaryButton key={f.id} onClick={() => navigate(f.route)}><f.icon size={15} /> {f.shortLabel}</PrimaryButton>)}</div><p className="mt-3 text-xs text-slate-500">Worklists are launchers; no counters are shown without a safe existing summary endpoint.</p></Card>
    <div className="grid grid-cols-1 gap-4 md:grid-cols-2 xl:grid-cols-3">{PIMS_GROUPS.map((group) => { const items = functions.filter((f) => f.group === group.id); if (!items.length) return null; return <Card key={group.id}><div className="mb-3 flex items-center gap-2"><span className="flex h-8 w-8 items-center justify-center rounded-md bg-brand-forest/10 text-brand-forest"><group.icon size={17} /></span><div><h2 className="text-sm font-semibold text-slate-800">{group.label}</h2><p className="text-xs text-slate-500">{group.description}</p></div></div><div className="flex flex-wrap gap-1.5">{items.slice(0, 4).map((f) => <SecondaryButton key={f.id} onClick={() => navigate(f.route)} className="px-2.5 py-1 text-xs"><f.icon size={12} /> {f.shortLabel}</SecondaryButton>)}</div></Card> })}</div>
  </div>
}
