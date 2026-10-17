import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, Lock, ShieldAlert } from 'lucide-react'
import { apiClient } from '../../../api/client'
import { describeApiError } from '../../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton, SecondaryButton } from '../../../components/common/ui'
import type { Page, RegionalOfficeResponse } from '../../../types/api'
import {
  DOMAIN_ORDER, ROUTE_LABEL,
  type PimsDashboard, type PimsDomainView, type PimsEmployeeVerificationView, type PimsEpfDocumentOption, type PimsIssueView,
  type PimsVerificationDomain, type PimsVerificationState, type PimsWorklistPage,
} from '../../../types/pimsVerification'

const BASE = '/v1/pims/data-verification'
type Tab = 'overview' | 'employees' | 'documents' | 'daily' | 'processing' | 'exceptions'
const TABS: { id: Tab; label: string }[] = [
  { id: 'overview', label: 'Overview' }, { id: 'employees', label: 'Employee Verification' }, { id: 'documents', label: 'Document Digitisation' },
  { id: 'daily', label: 'Daily Progress' }, { id: 'processing', label: 'Processing Statistics' }, { id: 'exceptions', label: 'Exceptions' },
]

const stateTone = (s: PimsVerificationState) => (s === 'VERIFIED_LOCKED' ? 'success' : s === 'IN_PROGRESS' ? 'warning' : 'neutral')
const stateLabel = (s: PimsVerificationState) => (s === 'VERIFIED_LOCKED' ? 'Verified & locked' : s === 'IN_PROGRESS' ? 'In progress' : 'Pending')
const pct = (part: number, whole: number) => (whole > 0 ? Math.round((part / whole) * 100) : 0)
const fmt = (iso: string | null) => (iso ? new Date(iso).toLocaleString() : '—')

function Metric({ label, value, hint }: { label: string; value: number | string; hint?: string }) {
  return (
    <div className="rounded-lg border border-slate-200 bg-white p-4">
      <p className="text-xs font-medium uppercase tracking-wide text-slate-500">{label}</p>
      <p className="mt-1 text-2xl font-semibold text-slate-800">{value}</p>
      {hint && <p className="mt-1 text-xs text-slate-500">{hint}</p>}
    </div>
  )
}

function StackedBar({ pending, inProgress, locked, label }: { pending: number; inProgress: number; locked: number; label: string }) {
  const total = pending + inProgress + locked
  return (
    <div role="img" aria-label={`${label}: ${locked} verified and locked, ${inProgress} in progress, ${pending} pending`} className="flex h-2.5 w-full overflow-hidden rounded-full bg-slate-100">
      <div className="bg-emerald-500" style={{ width: `${pct(locked, total)}%` }} />
      <div className="bg-amber-400" style={{ width: `${pct(inProgress, total)}%` }} />
    </div>
  )
}

/** HR workspace only: every figure, row and action here is authorised and scoped by the backend; the UI never hides unauthorised rows client-side. */
export function PimsDataVerificationPage() {
  const [tab, setTab] = useState<Tab>('overview')
  return (
    <div>
      <PageHeader title="PIMS Data Verification" description="Domain-wise take-on and permanent verification of migrated employee data, within your authorised personnel scope." />
      <div role="tablist" aria-label="Data verification sections" className="mb-4 flex flex-wrap gap-2">
        {TABS.map((t) => (
          <button key={t.id} role="tab" aria-selected={tab === t.id} onClick={() => setTab(t.id)}
            className={`rounded-md px-3 py-2 text-sm font-medium ${tab === t.id ? 'bg-brand-forest text-white' : 'border border-slate-300 bg-white text-slate-700 hover:bg-slate-50'}`}>
            {t.label}
          </button>
        ))}
      </div>
      {tab === 'employees' && <EmployeesTab />}
      {tab === 'exceptions' && <EmployeesTab fixedException />}
      {(tab === 'overview' || tab === 'documents' || tab === 'daily' || tab === 'processing') && <DashboardTabs tab={tab} />}
    </div>
  )
}

function useDashboard() {
  return useQuery({ queryKey: ['pims-verify', 'dashboard'], queryFn: async () => (await apiClient.get<PimsDashboard>(`${BASE}/dashboard`)).data })
}

function DashboardTabs({ tab }: { tab: Tab }) {
  const q = useDashboard()
  if (q.isLoading) return <LoadingState />
  if (q.isError || !q.data) return <ErrorState message={describeApiError(q.error, 'Could not load the verification dashboard for your scope.')} />
  const d = q.data
  if (tab === 'overview') {
    return (
      <div className="space-y-4">
        <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
          <Metric label="Total migrated employees" value={d.totalMigratedEmployees} hint="In your authorised scope" />
          <Metric label="Pending" value={d.employeeStates.pending} hint="Take-on not started" />
          <Metric label="In progress" value={d.employeeStates.inProgress} />
          <Metric label="Verified & locked" value={d.employeeStates.verifiedLocked} hint="All active domains locked" />
        </div>
        <Card>
          <h2 className="mb-3 text-base font-semibold text-slate-800">Domain completion (PIMS data verification)</h2>
          <ul className="space-y-3">
            {d.domainProgress.map((p) => (
              <li key={p.domain}>
                <div className="mb-1 flex flex-wrap items-center justify-between gap-2 text-sm">
                  <span className="font-medium text-slate-700">{p.label}</span>
                  <span className="text-slate-500">{p.verifiedLocked} locked · {p.inProgress} in progress · {p.pending} pending ({pct(p.verifiedLocked, d.totalMigratedEmployees)}% complete)</span>
                </div>
                <StackedBar pending={p.pending} inProgress={p.inProgress} locked={p.verifiedLocked} label={p.label} />
              </li>
            ))}
          </ul>
        </Card>
        <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
          <Metric label="Open exceptions" value={d.exceptions.openTotal} hint={`${d.exceptions.employeesAffected} employee(s) affected`} />
          <Metric label="HR-raised" value={d.exceptions.hrRaised} />
          <Metric label="Employee discrepancies" value={d.exceptions.employeeDiscrepancies} />
          <Metric label="PIMS evidence coverage" value={`${pct(d.pimsEvidenceCoverage.withLinkedEvidence, d.pimsEvidenceCoverage.verificationsStarted)}%`} hint="Started domains with linked evidence" />
        </div>
      </div>
    )
  }
  if (tab === 'documents') {
    const g = d.documentDigitisation
    return (
      <div className="space-y-4">
        <Card>
          <p className="text-sm text-slate-600">e-Personal File digitisation is reported separately. It is <b>not</b> the PIMS data verification percentage: a verified document does not verify a PIMS value, and a locked PIMS domain does not verify its documents.</p>
        </Card>
        <div className="grid grid-cols-2 gap-3 md:grid-cols-3">
          <Metric label="Employees with documents" value={`${g.employeesWithDocuments} / ${g.employeesInScope}`} hint={`${pct(g.employeesWithDocuments, g.employeesInScope)}% of scope`} />
          <Metric label="Current documents" value={g.currentDocuments} />
          <Metric label="Documents verified (ePF)" value={g.documentsVerified} />
          <Metric label="Documents pending (ePF)" value={g.documentsPending} />
          <Metric label="Documents rejected (ePF)" value={g.documentsRejected} />
          <Metric label="PIMS domains with linked evidence" value={`${d.pimsEvidenceCoverage.withLinkedEvidence} / ${d.pimsEvidenceCoverage.verificationsStarted}`} />
        </div>
      </div>
    )
  }
  if (tab === 'daily') {
    const max = Math.max(1, ...d.dailyProgress.map((p) => Math.max(p.started, p.verified)))
    return (
      <Card>
        <h2 className="mb-3 text-base font-semibold text-slate-800">Daily verification progress (last 30 days)</h2>
        {d.dailyProgress.length === 0 ? <EmptyState message="No take-on activity in the last 30 days." /> : (
          <ul className="space-y-2">
            {d.dailyProgress.map((p) => (
              <li key={p.day} className="grid grid-cols-[6.5rem_1fr] items-center gap-3 text-sm">
                <span className="text-slate-600">{p.day}</span>
                <div className="space-y-1">
                  <div className="h-2 rounded bg-emerald-500" style={{ width: `${pct(p.verified, max)}%` }} aria-label={`${p.verified} verified`} />
                  <div className="h-2 rounded bg-amber-400" style={{ width: `${pct(p.started, max)}%` }} aria-label={`${p.started} started`} />
                  <span className="text-xs text-slate-500">{p.verified} verified · {p.started} started</span>
                </div>
              </li>
            ))}
          </ul>
        )}
      </Card>
    )
  }
  return (
    <div className="grid gap-4 md:grid-cols-2">
      <Card>
        <h2 className="mb-3 text-base font-semibold text-slate-800">Backlog ageing (in-progress domains)</h2>
        {d.ageing.length === 0 ? <EmptyState message="No in-progress domains." /> : (
          <ul className="space-y-2 text-sm">{d.ageing.map((a) => <li key={a.bucket} className="flex justify-between"><span>{a.bucket}</span><b>{a.inProgressDomains}</b></li>)}</ul>
        )}
        <p className="mt-3 text-xs text-slate-500">Pending backlog (take-on not started): {d.employeeStates.pending} employee(s).</p>
      </Card>
      <Card>
        <h2 className="mb-3 text-base font-semibold text-slate-800">Domains verified per verifier (30 days)</h2>
        {d.processing.length === 0 ? <EmptyState message="No verifications in the last 30 days." /> : (
          <ul className="space-y-2 text-sm">{d.processing.map((v) => <li key={v.verifierId} className="flex justify-between"><span>{v.verifierName}</span><b>{v.domainsVerified}</b></li>)}</ul>
        )}
      </Card>
    </div>
  )
}

// ---- Employee verification ----------------------------------------------------------------------------------------

function EmployeesTab({ fixedException = false }: { fixedException?: boolean }) {
  const [filters, setFilters] = useState({ q: '', officeId: '', domain: '', state: '', ageing: '' })
  const [page, setPage] = useState(0)
  const [selected, setSelected] = useState<number | null>(null)
  const offices = useQuery({ queryKey: ['regional-offices-all'], queryFn: async () => (await apiClient.get<Page<RegionalOfficeResponse>>('/regional-offices', { params: { size: 500 } })).data.content, retry: false })
  const list = useQuery({
    queryKey: ['pims-verify', 'worklist', fixedException, filters, page],
    queryFn: async () => (await apiClient.get<PimsWorklistPage>(`${BASE}/worklist`, {
      params: {
        q: filters.q || undefined, officeId: filters.officeId || undefined, domain: filters.domain || undefined, state: filters.state || undefined,
        exceptionState: fixedException ? 'HAS_OPEN' : undefined, minAgeingDays: filters.ageing || undefined, page, size: 20,
      },
    })).data,
  })
  if (selected !== null) return <EmployeeVerification employeeId={selected} onBack={() => setSelected(null)} />
  const set = (k: keyof typeof filters, v: string) => { setFilters((f) => ({ ...f, [k]: v })); setPage(0) }
  return (
    <div className="space-y-4">
      <Card>
        <form className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3" onSubmit={(e) => e.preventDefault()}>
          <label className="text-sm">Employee code / name<input className="mt-1 w-full rounded border border-slate-300 p-2" value={filters.q} onChange={(e) => set('q', e.target.value)} /></label>
          <label className="text-sm">Office
            <select className="mt-1 w-full rounded border border-slate-300 p-2" value={filters.officeId} onChange={(e) => set('officeId', e.target.value)}>
              <option value="">All offices in my scope</option>
              {offices.data?.map((o) => <option key={o.id} value={o.id}>{o.name}</option>)}
            </select>
          </label>
          <label className="text-sm">Domain
            <select className="mt-1 w-full rounded border border-slate-300 p-2" value={filters.domain} onChange={(e) => set('domain', e.target.value)}>
              <option value="">Any domain</option>
              {DOMAIN_ORDER.map((d) => <option key={d} value={d}>{d.replaceAll('_', ' ')}</option>)}
            </select>
          </label>
          <label className="text-sm">Verification state
            <select className="mt-1 w-full rounded border border-slate-300 p-2" value={filters.state} onChange={(e) => set('state', e.target.value)}>
              <option value="">Any state</option><option value="PENDING">Pending</option><option value="IN_PROGRESS">In progress</option><option value="VERIFIED_LOCKED">Verified & locked</option>
            </select>
          </label>
          <label className="text-sm">Ageing (in progress for at least)
            <select className="mt-1 w-full rounded border border-slate-300 p-2" value={filters.ageing} onChange={(e) => set('ageing', e.target.value)}>
              <option value="">Any</option><option value="7">7 days</option><option value="30">30 days</option><option value="90">90 days</option>
            </select>
          </label>
        </form>
        <p className="mt-2 text-xs text-slate-500">Region filtering is not offered: a REGION scope is unresolved in the organisation model and grants no access.</p>
      </Card>
      {list.isLoading && <LoadingState />}
      {list.isError && <ErrorState message={describeApiError(list.error, 'Could not load the worklist for your scope.')} />}
      {list.data && list.data.content.length === 0 && <EmptyState message="No employees match in your authorised scope." />}
      <ul className="space-y-2">
        {list.data?.content.map((r) => (
          <li key={r.employeeId} className="rounded-xl border border-slate-200 bg-white p-4">
            <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
              <div className="min-w-0">
                <p className="font-medium text-slate-800">{r.fullName} <span className="text-sm font-normal text-slate-500">· {r.employeeCode}</span></p>
                <p className="text-sm text-slate-500">{r.officeName ?? 'Office unresolved'} · {r.employmentStatus}</p>
              </div>
              <div className="flex flex-wrap items-center gap-2">
                <Badge tone={stateTone(r.overallState)}>{stateLabel(r.overallState)}</Badge>
                {r.openIssues > 0 && <Badge tone="danger">{r.openIssues} open exception(s)</Badge>}
                {r.ageingDays > 0 && <Badge>{r.ageingDays}d in progress</Badge>}
                <SecondaryButton onClick={() => setSelected(r.employeeId)}>Open</SecondaryButton>
              </div>
            </div>
            <div className="mt-3"><StackedBar pending={r.pendingDomains} inProgress={r.inProgressDomains} locked={r.lockedDomains} label={`${r.fullName} domain progress`} /></div>
            <p className="mt-1 text-xs text-slate-500">{r.lockedDomains} locked · {r.inProgressDomains} in progress · {r.pendingDomains} pending</p>
          </li>
        ))}
      </ul>
      {list.data && list.data.totalElements > list.data.size && (
        <div className="flex items-center justify-between text-sm">
          <SecondaryButton disabled={page === 0} onClick={() => setPage((p) => p - 1)}>Previous</SecondaryButton>
          <span>Page {page + 1} of {Math.ceil(list.data.totalElements / list.data.size)}</span>
          <SecondaryButton disabled={(page + 1) * list.data.size >= list.data.totalElements} onClick={() => setPage((p) => p + 1)}>Next</SecondaryButton>
        </div>
      )}
    </div>
  )
}

function EmployeeVerification({ employeeId, onBack }: { employeeId: number; onBack: () => void }) {
  const [open, setOpen] = useState<PimsVerificationDomain | null>(null)
  const q = useQuery({ queryKey: ['pims-verify', 'employee', employeeId], queryFn: async () => (await apiClient.get<PimsEmployeeVerificationView>(`${BASE}/employees/${employeeId}`)).data })
  if (q.isLoading) return <LoadingState />
  if (q.isError || !q.data) return <div className="space-y-3"><SecondaryButton onClick={onBack}><ArrowLeft size={16} />Back</SecondaryButton><ErrorState message={describeApiError(q.error, 'This employee is outside your authorised scope or could not be loaded.')} /></div>
  const v = q.data
  return (
    <div className="space-y-4">
      <SecondaryButton onClick={onBack}><ArrowLeft size={16} />Back to worklist</SecondaryButton>
      <Card>
        <h2 className="text-lg font-semibold text-slate-800">{v.fullName} <span className="text-sm font-normal text-slate-500">· {v.employeeCode}</span></h2>
        <p className="text-sm text-slate-500">{v.officeName ?? 'Office unresolved'} · {v.employmentStatus}</p>
        <div className="mt-3"><StackedBar pending={v.pendingDomains} inProgress={v.inProgressDomains} locked={v.lockedDomains} label="Domain progress" /></div>
        <p className="mt-1 text-xs text-slate-500">{v.lockedDomains} of {v.domains.length} domains verified & locked</p>
      </Card>
      {v.domains.map((d) => (
        <DomainCard key={d.domain} employeeId={employeeId} domain={d} issues={v.issues.filter((i) => i.domain === d.domain)} expanded={open === d.domain} onToggle={() => setOpen(open === d.domain ? null : d.domain)} />
      ))}
    </div>
  )
}

function DomainCard({ employeeId, domain: d, issues, expanded, onToggle }: { employeeId: number; domain: PimsDomainView; issues: PimsIssueView[]; expanded: boolean; onToggle: () => void }) {
  const qc = useQueryClient()
  const [error, setError] = useState<string | null>(null)
  const [nil, setNil] = useState(d.nilDeclared)
  const [remarks, setRemarks] = useState(d.draftRemarks ?? '')
  const [confirmed, setConfirmed] = useState(false)
  const [newIssue, setNewIssue] = useState('')
  const [docId, setDocId] = useState('')
  const url = `${BASE}/employees/${employeeId}/domains/${d.domain}`
  const refresh = () => { setError(null); qc.invalidateQueries({ queryKey: ['pims-verify'] }) }
  const run = useMutation({
    mutationFn: async (a: () => Promise<unknown>) => a(),
    onSuccess: refresh,
    onError: (e) => setError(describeApiError(e, 'The action could not be completed. Refresh and retry.')),
  })
  const locked = d.state === 'VERIFIED_LOCKED'
  return (
    <Card className="!p-0">
      <button className="flex w-full flex-wrap items-center justify-between gap-2 p-4 text-left" aria-expanded={expanded} onClick={onToggle}>
        <span className="flex items-center gap-2 font-medium text-slate-800">{locked && <Lock size={16} className="text-emerald-600" aria-hidden />}{d.label}</span>
        <span className="flex flex-wrap items-center gap-2">
          <Badge tone={stateTone(d.state)}>{stateLabel(d.state)}</Badge>
          {d.openIssueCount > 0 && <Badge tone="danger"><ShieldAlert size={12} className="mr-1" aria-hidden />{d.openIssueCount} exception(s)</Badge>}
          {d.state === 'IN_PROGRESS' && d.readiness.length > 0 && <Badge tone="warning">{d.readiness.length} blocker(s)</Badge>}
        </span>
      </button>
      {expanded && (
        <div className="space-y-4 border-t border-slate-200 p-4 text-sm">
          <dl className="grid gap-x-6 gap-y-2 sm:grid-cols-2">
            {Object.entries(d.values).map(([k, val]) => <div key={k}><dt className="text-xs text-slate-500">{k}</dt><dd className="break-words text-slate-800">{val}</dd></div>)}
            {Object.keys(d.values).length === 0 && <p className="text-slate-500">No records on file for this domain ({d.recordCount}).</p>}
          </dl>
          {locked && <p className="rounded bg-emerald-50 p-3 text-emerald-800">Verified {fmt(d.verifiedAt)} by employee #{d.verifiedById}. This baseline is permanently protected from ordinary edits; use the governed route below for future changes.</p>}
          {d.state === 'IN_PROGRESS' && d.readiness.length > 0 && (
            <ul className="list-disc space-y-1 pl-5 text-amber-800" aria-label="Verification blockers">{d.readiness.map((r) => <li key={r.code}>{r.message}</li>)}</ul>
          )}
          <details>
            <summary className="cursor-pointer font-medium text-slate-700">How changes are governed after verification</summary>
            <ul className="mt-2 space-y-1">{d.governedFields.map((f) => <li key={f.fieldCode} className="flex flex-wrap justify-between gap-2"><span>{f.label}{f.serviceSignificant && ' (service-significant)'}</span><span className="text-slate-500">{ROUTE_LABEL[f.route]}{!f.implemented && ' — proposed'}</span></li>)}</ul>
          </details>
          <section aria-label="Linked evidence">
            <h3 className="font-medium text-slate-700">Linked e-Personal File evidence {d.evidenceRequired && <Badge tone="warning">required</Badge>}</h3>
            {d.evidence.length === 0 && <p className="text-slate-500">No evidence linked.</p>}
            <ul className="mt-1 space-y-1">
              {d.evidence.map((e) => (
                <li key={e.linkId} className="flex flex-wrap items-center justify-between gap-2">
                  <span>#{e.documentId} · {e.title ?? e.category} <Badge tone={e.documentVerificationStatus === 'VERIFIED' ? 'success' : 'neutral'}>ePF: {e.documentVerificationStatus}</Badge></span>
                  {d.canSaveDraft && <SecondaryButton disabled={run.isPending} onClick={() => run.mutate(() => apiClient.post(`${url}/evidence/${e.linkId}/unlink`, { expectedVersion: d.version }))}>Unlink</SecondaryButton>}
                </li>
              ))}
            </ul>
            {d.canSaveDraft && <EvidencePicker employeeId={employeeId} linked={d.evidence.map((e) => e.documentId)} docId={docId} setDocId={setDocId} busy={run.isPending}
              onLink={() => run.mutate(async () => { await apiClient.post(`${url}/evidence`, { documentId: Number(docId), expectedVersion: d.version }); setDocId('') })} />}
            <p className="mt-1 text-xs text-slate-500">Linking references the document only. PIMS verification and ePF document verification are independent decisions.</p>
          </section>
          <section aria-label="Exceptions">
            <h3 className="font-medium text-slate-700">Exceptions and discrepancies</h3>
            {issues.length === 0 && <p className="text-slate-500">None.</p>}
            <ul className="mt-1 space-y-2">
              {issues.map((i) => <IssueRow key={i.id} issue={i} employeeId={employeeId} canAct={!locked} onDone={refresh} onError={setError} />)}
            </ul>
            {!locked && (
              <div className="mt-2 flex flex-col gap-2 sm:flex-row">
                <input aria-label="New exception description" className="flex-1 rounded border border-slate-300 p-2" maxLength={1000} placeholder="Describe the exception (no Aadhaar/PAN numbers)" value={newIssue} onChange={(e) => setNewIssue(e.target.value)} />
                <SecondaryButton disabled={!newIssue.trim() || run.isPending} onClick={() => run.mutate(async () => { await apiClient.post(`${url}/issues`, { description: newIssue }); setNewIssue('') })}>Raise exception</SecondaryButton>
              </div>
            )}
          </section>
          {error && <p role="alert" className="rounded bg-red-50 p-2 text-red-700">{error}</p>}
          <div className="flex flex-col gap-3 border-t border-slate-200 pt-3">
            {d.canStart && <div><PrimaryButton disabled={run.isPending} onClick={() => run.mutate(() => apiClient.post(`${url}/start`))}>Start take-on</PrimaryButton></div>}
            {d.canSaveDraft && (
              <>
                <label className="flex items-center gap-2"><input type="checkbox" checked={nil} onChange={(e) => setNil(e.target.checked)} />Declare this domain NIL (no records exist)</label>
                <label>Draft notes<textarea className="mt-1 w-full rounded border border-slate-300 p-2" rows={2} maxLength={2000} value={remarks} onChange={(e) => setRemarks(e.target.value)} /></label>
                <div><SecondaryButton disabled={run.isPending} onClick={() => run.mutate(() => apiClient.put(`${url}/draft`, { expectedVersion: d.version, nilDeclared: nil, remarks }))}>Save draft</SecondaryButton></div>
              </>
            )}
            {d.state === 'IN_PROGRESS' && d.canVerify && (
              <div className="rounded-lg border border-emerald-200 bg-emerald-50 p-3">
                <label className="flex items-start gap-2"><input type="checkbox" className="mt-1" checked={confirmed} onChange={(e) => setConfirmed(e.target.checked)} />
                  <span>I confirm the {d.label} data has been reviewed. Verification permanently locks this baseline; there is no unlock.</span></label>
                <div className="mt-2"><PrimaryButton disabled={!confirmed || run.isPending} onClick={() => run.mutate(() => apiClient.post(`${url}/verify`, { expectedVersion: d.version, remarks, confirmed }))}><Lock size={16} />Verify & permanently lock</PrimaryButton></div>
              </div>
            )}
          </div>
        </div>
      )}
    </Card>
  )
}

function IssueRow({ issue, employeeId, canAct, onDone, onError }: { issue: PimsIssueView; employeeId: number; canAct: boolean; onDone: () => void; onError: (m: string) => void }) {
  const [remarks, setRemarks] = useState('')
  const resolve = useMutation({
    mutationFn: async () => apiClient.post(`${BASE}/employees/${employeeId}/issues/${issue.id}/resolve`, { expectedVersion: issue.version, remarks }),
    onSuccess: onDone, onError: (e) => onError(describeApiError(e, 'Could not resolve the exception.')),
  })
  return (
    <li className="rounded border border-slate-200 p-2">
      <div className="flex flex-wrap items-center gap-2">
        <Badge tone={issue.status === 'OPEN' ? 'danger' : 'success'}>{issue.status}</Badge>
        <Badge>{issue.source === 'EMPLOYEE_DISCREPANCY' ? 'Employee discrepancy' : 'HR exception'}</Badge>
        {issue.fieldCode && <span className="text-xs text-slate-500">{issue.fieldCode}</span>}
      </div>
      <p className="mt-1 whitespace-pre-wrap">{issue.description}</p>
      {issue.status === 'RESOLVED' && <p className="mt-1 text-xs text-slate-500">Resolved {fmt(issue.resolvedAt)}: {issue.resolutionRemarks}</p>}
      {issue.status === 'OPEN' && canAct && (
        <div className="mt-2 flex flex-col gap-2 sm:flex-row">
          <input aria-label="Resolution remarks" className="flex-1 rounded border border-slate-300 p-2" maxLength={1000} placeholder="Resolution remarks (required)" value={remarks} onChange={(e) => setRemarks(e.target.value)} />
          <SecondaryButton disabled={!remarks.trim() || resolve.isPending} onClick={() => resolve.mutate()}>Resolve</SecondaryButton>
        </div>
      )}
    </li>
  )
}

/** Picks from the existing e-Personal File list (needs PERSONAL_FILE_VIEW in scope); falls back to a document-id field when that list is not permitted. */
function EvidencePicker({ employeeId, linked, docId, setDocId, busy, onLink }: { employeeId: number; linked: number[]; docId: string; setDocId: (v: string) => void; busy: boolean; onLink: () => void }) {
  const docs = useQuery({ queryKey: ['pims-verify', 'epf', employeeId], retry: false, queryFn: async () => (await apiClient.get<PimsEpfDocumentOption[]>(`/v1/employees/${employeeId}/personal-file`)).data })
  const options = (docs.data ?? []).filter((x) => x.currentVersion !== false && x.verificationStatus !== 'REJECTED' && !linked.includes(x.id))
  return (
    <div className="mt-2 flex flex-col gap-2 sm:flex-row">
      {docs.isSuccess ? (
        <select aria-label="Evidence document" className="flex-1 rounded border border-slate-300 p-2" value={docId} onChange={(e) => setDocId(e.target.value)}>
          <option value="">Select an e-Personal File document…</option>
          {options.map((x) => <option key={x.id} value={x.id}>#{x.id} · {x.title ?? x.documentTypeName ?? 'Document'} (ePF: {x.verificationStatus})</option>)}
        </select>
      ) : (
        <input aria-label="Evidence document ID" type="number" className="flex-1 rounded border border-slate-300 p-2" placeholder="e-Personal File document ID" value={docId} onChange={(e) => setDocId(e.target.value)} />
      )}
      <SecondaryButton disabled={!docId || busy} onClick={onLink}>Link evidence</SecondaryButton>
    </div>
  )
}
