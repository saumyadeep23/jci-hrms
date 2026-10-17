import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { AUTHORITY_TYPE_LABEL, CASE_STATUS_LABEL, CASE_STATUS_TONE, CYCLE_STATUS_LABEL, CYCLE_STATUS_TONE, LC_ENDPOINT, LC_KEY } from '../../lib/lateCondonation'
import type { LateCondonationCycleView, LateCondonationPostResult, LateCondonationRecordRow, LateCondonationRegister, LateCondonationRoutePreview, LateCondonationSummary } from '../../types/api'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../common/ui'
import { TextActionDialog } from './TextActionDialog'

interface ActionSpec { path: string; title: string; confirm: string; warning?: string; label?: string; required?: boolean; body?: (text: string) => unknown }

/** Every cycle action of the caller: the label, confirmation and request. WHICH of them is offered comes from the backend `actions` list, never from a role check here. */
const ACTIONS: Record<string, ActionSpec> = {
  SUBMIT: { path: 'submit', title: 'Submit to HR Personnel Admin', confirm: 'Submit', warning: 'The prepared set is frozen once submitted; only HR Personnel Admin can return it to you.' },
  ACCEPT: { path: 'accept', title: 'Accept the Maker preparation', confirm: 'Accept', warning: 'After acceptance you can resolve the competent authorities and forward the batches.' },
  RETURN: { path: 'return', title: 'Return to Maker', confirm: 'Return to Maker', label: 'Reason for returning', required: true, body: (t) => ({ reason: t }) },
  FORWARD: { path: 'forward', title: 'Forward to competent authorities', confirm: 'Forward', warning: 'The authority of every case is resolved now and FROZEN: later HoD / Regional Manager / CVO or posting changes will not change it. Nothing is forwarded if any case cannot be resolved.' },
  RESUBMIT_CLARIFIED: { path: 'resubmit-clarified', title: 'Resubmit clarified cases', confirm: 'Resubmit', warning: 'Clarified cases go back to the SAME competent authority.' },
  COMPILE: { path: 'compile', title: 'Compile authority decisions', confirm: 'Compile' },
  POST: { path: 'post', title: 'Post approved condonations', confirm: 'Post approved condonations', warning: 'Each approved case posts ONE immutable +0.5 reversal linked to its original deduction. Posting is idempotent and cannot be repeated.' },
  CLOSE: { path: 'close', title: 'Close the monthly cycle', confirm: 'Close cycle' },
}
const ACTION_ORDER = ['SUBMIT', 'ACCEPT', 'RETURN', 'FORWARD', 'RESUBMIT_CLARIFIED', 'COMPILE', 'POST', 'CLOSE']
const BUTTON_LABEL: Record<string, string> = {
  SUBMIT: 'Submit to HR Personnel Admin', ACCEPT: 'Accept preparation', RETURN: 'Return to Maker', FORWARD: 'Forward to authorities', RESUBMIT_CLARIFIED: 'Resubmit clarified cases',
  COMPILE: 'Compile decisions', POST: 'Post approved condonations', CLOSE: 'Close cycle',
}

function Metric({ label, value }: { label: string; value: string | number }) {
  return <div className="rounded-md bg-slate-50 px-3 py-2"><p className="text-xs text-slate-500">{label}</p><p className="text-lg font-semibold text-slate-800">{value}</p></div>
}

function SummaryPanel({ summary }: { summary: LateCondonationSummary }) {
  return (
    <div className="space-y-3" data-testid="cycle-summary">
      <div className="grid grid-cols-2 gap-2 md:grid-cols-4">
        <Metric label="Penalty records" value={summary.totalRecords} /><Metric label="Employees affected" value={summary.employeesAffected} />
        <Metric label="Authority batches" value={summary.authorityBatches} /><Metric label="Batches completed" value={summary.authorityBatchesCompleted} />
        <Metric label="Batches pending" value={summary.authorityBatchesPending} /><Metric label="Approved for condonation" value={summary.approvedForCondonation} />
        <Metric label="Penalty retained" value={summary.penaltyRetained} /><Metric label="Returned for clarification" value={summary.returnedForClarification} />
        <Metric label="Pending decision" value={summary.pendingDecision + summary.prepared} /><Metric label="CL/EL approved for restoration (days)" value={summary.approvedDays} />
        <Metric label="CL/EL already restored (days)" value={summary.restoredDays} /><Metric label="Gross automatic deduction (days)" value={summary.grossDeductionDays} />
      </div>
      {!summary.payrollBlockingPolicyIntroduced && summary.pendingDecision + summary.returnedForClarification + summary.prepared > 0 && (
        <p className="rounded-md bg-amber-50 px-3 py-2 text-xs text-amber-800">Decisions are still outstanding. No Payroll blocking rule applies to them; the status is shown for information.</p>
      )}
      <div className="grid gap-3 md:grid-cols-3">
        {([['By authority', summary.byAuthority], ['By department', summary.byDepartment], ['By region', summary.byRegion]] as const).map(([title, rows]) => (
          <div key={title}>
            <p className="mb-1 text-xs font-semibold text-slate-600">{title}</p>
            <table className="w-full text-left text-xs"><thead className="text-slate-400"><tr><th className="py-1 font-medium">Name</th><th className="font-medium">Cases</th><th className="font-medium">Appr.</th><th className="font-medium">Ret.</th><th className="font-medium">Pend.</th></tr></thead>
              <tbody className="divide-y divide-slate-100">{rows.map((r) => <tr key={r.key}><td className="py-1 pr-2">{r.key}</td><td>{r.cases}</td><td>{r.approved}</td><td>{r.retained}</td><td>{r.pending + r.returned}</td></tr>)}</tbody></table>
          </div>
        ))}
      </div>
    </div>
  )
}

function RegisterView({ cycleId, allowed }: { cycleId: number; allowed: boolean }) {
  const q = useQuery({ queryKey: [LC_KEY, 'register', cycleId], enabled: allowed, queryFn: async () => (await apiClient.get<LateCondonationRegister>(`${LC_ENDPOINT}/cycles/${cycleId}/register`)).data })
  const [exportError, setExportError] = useState<unknown>(null)
  const download = async (format: 'xlsx' | 'pdf') => {
    try {
      const res = await apiClient.get(`${LC_ENDPOINT}/cycles/${cycleId}/register/export`, { params: { format }, responseType: 'blob' })
      const url = URL.createObjectURL(res.data as Blob)
      const a = document.createElement('a'); a.href = url; a.download = `late-attendance-condonation-register-${cycleId}.${format}`; a.click(); URL.revokeObjectURL(url)
    } catch (e) { setExportError(e) }
  }
  if (q.isPending) return <LoadingState />
  if (q.isError) return <ErrorState message={describeApiError(q.error, 'The register could not be generated.')} />
  const r = q.data
  const cols = ['Employee Code', 'Employee Name', 'Attendance Date', 'Original Penalty', 'Leave Head', 'Competent Authority', 'Decision', 'Condonation Posted By', 'Reversal Amount', 'Final Status']
  return (
    <div className="space-y-2" data-testid="register-view">
      <div className="text-center"><p className="text-sm font-semibold text-slate-800">{r.organisation}</p><p className="text-sm text-slate-700">{r.title}</p>
        <p className="text-xs text-slate-500">Payroll Attendance Period: {r.periodLabel} · Generated {formatDate(r.generatedAt, 'dd-MM-yyyy hh:mm a')} · Cycle status: {r.cycleStatus}</p></div>
      <div className="flex justify-end gap-2"><SecondaryButton onClick={() => download('xlsx')}>Export Excel</SecondaryButton><SecondaryButton onClick={() => download('pdf')}>Export PDF</SecondaryButton></div>
      {exportError != null && <ErrorState message={describeApiError(exportError, 'The export could not be produced.')} />}
      <div className="overflow-x-auto"><table className="min-w-full text-left text-xs"><thead className="bg-slate-50 text-slate-500"><tr>{cols.map((c) => <th key={c} className="px-2 py-1.5 font-medium">{c}</th>)}</tr></thead>
        <tbody className="divide-y divide-slate-100">{r.rows.map((row, i) => <tr key={i}>{cols.map((c) => <td key={c} className="px-2 py-1.5">{row[c] ?? '--'}</td>)}</tr>)}</tbody></table></div>
    </div>
  )
}

function CycleDetail({ id }: { id: number }) {
  const queryClient = useQueryClient()
  const cycle = useQuery({ queryKey: [LC_KEY, 'cycle', id], queryFn: async () => (await apiClient.get<LateCondonationCycleView>(`${LC_ENDPOINT}/cycles/${id}`)).data })
  const summary = useQuery({ queryKey: [LC_KEY, 'summary', id], queryFn: async () => (await apiClient.get<LateCondonationSummary>(`${LC_ENDPOINT}/cycles/${id}/summary`)).data })
  const [status, setStatus] = useState('')
  const [department, setDepartment] = useState('')
  const [employee, setEmployee] = useState('')
  const records = useQuery({
    queryKey: [LC_KEY, 'records', id, status, department, employee],
    queryFn: async () => (await apiClient.get<LateCondonationRecordRow[]>(`${LC_ENDPOINT}/cycles/${id}/records`, { params: { status: status || undefined, department: department || undefined, employee: employee || undefined } })).data,
  })
  const [showRouting, setShowRouting] = useState(false)
  const [showRegister, setShowRegister] = useState(false)
  const actions = cycle.data?.actions ?? []
  const routing = useQuery({ queryKey: [LC_KEY, 'routing', id], enabled: showRouting && actions.includes('PREVIEW_ROUTING'), queryFn: async () => (await apiClient.get<LateCondonationRoutePreview[]>(`${LC_ENDPOINT}/cycles/${id}/routing-preview`)).data })
  const [dialog, setDialog] = useState<string | null>(null)
  const [remarkFor, setRemarkFor] = useState<{ row: LateCondonationRecordRow; mode: 'prepare' | 'clarify' } | null>(null)
  const [lastPost, setLastPost] = useState<LateCondonationPostResult | null>(null)
  const refresh = () => queryClient.invalidateQueries({ queryKey: [LC_KEY] })

  const act = useMutation({
    mutationFn: async (a: { key: string; text: string }) => {
      const spec = ACTIONS[a.key]
      return (await apiClient.post(`${LC_ENDPOINT}/cycles/${id}/${spec.path}`, spec.body ? spec.body(a.text) : undefined)).data as unknown
    },
    onSuccess: async (data, vars) => { if (vars.key === 'POST') setLastPost(data as LateCondonationPostResult); setDialog(null); await refresh() },
  })
  const refreshCases = useMutation({ mutationFn: async () => (await apiClient.post(`${LC_ENDPOINT}/cycles/${id}/refresh`)).data, onSuccess: refresh })
  const remark = useMutation({
    mutationFn: async (a: { text: string; flagged: boolean }) => {
      if (!remarkFor) return null
      return remarkFor.mode === 'prepare'
        ? (await apiClient.patch(`${LC_ENDPOINT}/records/${remarkFor.row.recordId}/preparation`, { remarks: a.text, flagged: a.flagged })).data
        : (await apiClient.post(`${LC_ENDPOINT}/records/${remarkFor.row.recordId}/clarification`, { response: a.text })).data
    },
    onSuccess: async () => { setRemarkFor(null); await refresh() },
  })
  const [flag, setFlag] = useState(false)
  const busy = act.isPending || refreshCases.isPending || remark.isPending
  const ordered = ACTION_ORDER.filter((a) => actions.includes(a))

  if (cycle.isPending) return <LoadingState />
  if (cycle.isError) return <ErrorState message={describeApiError(cycle.error, 'The cycle could not be loaded.')} />
  const c = cycle.data
  const canPrepare = actions.includes('PREPARE'), canClarify = actions.includes('CLARIFY')
  return (
    <Card>
      <div className="mb-3 flex flex-wrap items-start justify-between gap-2">
        <div>
          <h3 className="text-base font-semibold text-slate-800">{c.payrollLabel} <span className="text-sm font-normal text-slate-500">· payroll attendance period {c.periodLabel}</span></h3>
          <p className="mt-1 flex flex-wrap items-center gap-2 text-xs text-slate-500"><Badge tone={CYCLE_STATUS_TONE[c.status]}>{CYCLE_STATUS_LABEL[c.status]}</Badge>{c.cases} case(s) · {c.employees} employee(s)</p>
        </div>
        <div className="flex flex-wrap gap-2">
          {ordered.map((a) => (a === 'RETURN'
            ? <SecondaryButton key={a} onClick={() => setDialog(a)} disabled={busy}>{BUTTON_LABEL[a]}</SecondaryButton>
            : <PrimaryButton key={a} onClick={() => setDialog(a)} disabled={busy}>{BUTTON_LABEL[a]}</PrimaryButton>))}
          {actions.includes('REFRESH') && <SecondaryButton onClick={() => refreshCases.mutate()} disabled={busy}>Add newly generated penalties</SecondaryButton>}
          {actions.includes('PREVIEW_ROUTING') && <SecondaryButton onClick={() => setShowRouting((v) => !v)}>{showRouting ? 'Hide routing preview' : 'Preview authority routing'}</SecondaryButton>}
          {actions.includes('REGISTER') && <SecondaryButton onClick={() => setShowRegister((v) => !v)}>{showRegister ? 'Hide register' : 'Generate register'}</SecondaryButton>}
        </div>
      </div>
      {c.status === 'RETURNED_TO_MAKER' && c.returnReason && <p className="mb-3 rounded-md bg-rose-50 px-3 py-2 text-xs text-rose-800">Returned by HR Personnel Admin: {c.returnReason}</p>}
      {lastPost && <p className="mb-3 rounded-md bg-emerald-50 px-3 py-2 text-xs text-emerald-800">{lastPost.alreadyPosted ? 'These condonations had already been posted; nothing more was posted.' : `${lastPost.posted} condonation(s) posted, ${lastPost.notPostedAlreadyReversed} already reversed elsewhere, ${lastPost.retained} penalty(ies) retained.`}</p>}
      {refreshCases.isError && <ErrorState message={describeApiError(refreshCases.error, 'The cycle could not be refreshed.')} />}

      {summary.data && <div className="mb-4"><SummaryPanel summary={summary.data} /></div>}

      {showRouting && (
        <div className="mb-4" data-testid="routing-preview">
          <p className="mb-1 text-xs font-semibold text-slate-600">Authority routing preview (resolved from current PIMS data; frozen only when you forward)</p>
          {routing.isPending && <LoadingState />}
          {routing.isError && <ErrorState message={describeApiError(routing.error, 'The routing could not be resolved.')} />}
          {routing.data && <table className="min-w-full text-left text-xs"><thead className="bg-slate-50 text-slate-500"><tr><th className="px-2 py-1 font-medium">Employee</th><th className="px-2 py-1 font-medium">Competent authority</th><th className="px-2 py-1 font-medium">Rule</th></tr></thead>
            <tbody className="divide-y divide-slate-100">{routing.data.map((p) => (
              <tr key={p.recordId}><td className="px-2 py-1">{p.employeeCode} {p.employeeName}</td>
                <td className="px-2 py-1">{p.error ? <span className="text-rose-700">{p.error}</span> : `${p.authorityName} (${AUTHORITY_TYPE_LABEL[p.authorityType ?? ''] ?? p.authorityType})`}</td><td className="px-2 py-1 text-slate-500">{p.rule ?? '--'}</td></tr>))}</tbody></table>}
        </div>
      )}

      {showRegister && <div className="mb-4 rounded-md border border-slate-200 p-3"><RegisterView cycleId={id} allowed={actions.includes('REGISTER')} /></div>}

      <div className="mb-3 grid grid-cols-2 gap-3 text-xs md:grid-cols-4">
        <label className="flex flex-col gap-1 text-slate-600" htmlFor="lc-emp">Employee<input id="lc-emp" value={employee} onChange={(e) => setEmployee(e.target.value)} className="rounded-md border border-slate-300 px-2 py-1.5 text-sm" placeholder="Code or name" /></label>
        <label className="flex flex-col gap-1 text-slate-600" htmlFor="lc-dept">Department<input id="lc-dept" value={department} onChange={(e) => setDepartment(e.target.value)} className="rounded-md border border-slate-300 px-2 py-1.5 text-sm" /></label>
        <label className="flex flex-col gap-1 text-slate-600" htmlFor="lc-status">Decision status
          <select id="lc-status" value={status} onChange={(e) => setStatus(e.target.value)} className="rounded-md border border-slate-300 px-2 py-1.5 text-sm">
            <option value="">All</option>{Object.entries(CASE_STATUS_LABEL).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
          </select></label>
      </div>
      {records.isPending && <LoadingState />}
      {records.isError && <ErrorState message={describeApiError(records.error, 'The cases could not be loaded.')} />}
      {records.data && records.data.length === 0 && <EmptyState message="No late-attendance penalty cases match these filters." />}
      {records.data && records.data.length > 0 && (
        <div className="overflow-x-auto"><table className="min-w-full text-left text-xs">
          <thead className="bg-slate-50 text-slate-500"><tr>{['Employee', 'Department / Posting', 'Attendance date', 'Late #', 'Original penalty', 'Status', 'Competent authority', 'Remarks', 'Actions'].map((h) => <th key={h} className="px-2 py-2 font-medium">{h}</th>)}</tr></thead>
          <tbody className="divide-y divide-slate-100 align-top">{records.data.map((r) => (
            <tr key={r.recordId} data-testid={`case-row-${r.recordId}`}>
              <td className="px-2 py-2"><p className="font-medium text-slate-800">{r.employeeName}</p><p className="text-slate-400">{r.employeeCode} · {r.designation}</p></td>
              <td className="px-2 py-2">{r.department}<p className="text-slate-400">{r.posting}</p></td>
              <td className="px-2 py-2">{formatDate(r.attendanceDate)}</td><td className="px-2 py-2">{r.lateInstance}</td>
              <td className="px-2 py-2"><span className="font-medium text-red-700">-{r.penaltyDays} {r.leaveHead}</span><p className="text-slate-400">Ledger #{r.penaltyLedgerRef}</p>
                {r.requiresPayrollCorrection && <p className="text-amber-700">Leave Without Pay - payroll correction required</p>}</td>
              <td className="px-2 py-2"><Badge tone={CASE_STATUS_TONE[r.status]}>{CASE_STATUS_LABEL[r.status]}</Badge>{r.reversalLedgerRef != null && <p className="mt-1 text-slate-400">Reversal #{r.reversalLedgerRef}</p>}</td>
              <td className="px-2 py-2">{r.authority ?? <span className="text-slate-400">not yet forwarded</span>}{r.decidedBy && <p className="text-slate-400">Decided by {r.decidedBy}</p>}</td>
              <td className="px-2 py-2">{r.preparationRemarks && <p>Prep: {r.preparationRemarks}{r.preparationFlagged ? ' (flagged)' : ''}</p>}{r.decisionRemark && <p>Authority: {r.decisionRemark}</p>}{r.clarificationResponse && <p>Clarification: {r.clarificationResponse}</p>}</td>
              <td className="px-2 py-2">
                {canPrepare && r.status === 'PREPARED' && <SecondaryButton onClick={() => { setFlag(r.preparationFlagged); setRemarkFor({ row: r, mode: 'prepare' }) }} disabled={busy}>Preparation remark</SecondaryButton>}
                {canClarify && r.status === 'RETURNED_FOR_CLARIFICATION' && <SecondaryButton onClick={() => setRemarkFor({ row: r, mode: 'clarify' })} disabled={busy}>Provide clarification</SecondaryButton>}
              </td>
            </tr>))}</tbody></table></div>
      )}

      {dialog && ACTIONS[dialog] && (
        <TextActionDialog key={dialog} title={ACTIONS[dialog].title} warning={ACTIONS[dialog].warning} label={ACTIONS[dialog].label} confirmLabel={ACTIONS[dialog].confirm} required={!!ACTIONS[dialog].required}
          pending={act.isPending} error={act.error} onSubmit={(text) => act.mutate({ key: dialog, text })} onClose={() => { act.reset(); setDialog(null) }} />
      )}
      {remarkFor && (
        <TextActionDialog key={`${remarkFor.mode}-${remarkFor.row.recordId}`} title={remarkFor.mode === 'prepare' ? 'Preparation remark' : 'Clarification for the competent authority'}
          label={remarkFor.mode === 'prepare' ? 'Remark for HR Personnel Admin' : 'Clarification'} confirmLabel="Save" required={remarkFor.mode === 'clarify'} pending={remark.isPending} error={remark.error}
          warning={remarkFor.mode === 'clarify' ? 'The answer goes back to the same competent authority once HR Personnel Admin resubmits it.' : undefined}
          onSubmit={(text) => remark.mutate({ text, flagged: remarkFor.mode === 'prepare' ? flag : false })} onClose={() => { remark.reset(); setRemarkFor(null) }} />
      )}
    </Card>
  )
}

/**
 * HR Personnel side (Maker / Admin) of the monthly late-attendance condonation cycle: pick the payroll month (the 26th->25th attendance period is shown as the BACKEND
 * derives it), open the cycle, prepare, submit, review, forward, compile, post, close and produce the register. Buttons are the backend's state + permission driven list.
 */
export function LateCondonationCyclePanel() {
  const { hasPermission } = useAuth()
  const queryClient = useQueryClient()
  const now = new Date()
  const [year, setYear] = useState(now.getFullYear())
  const [month, setMonth] = useState(now.getMonth() + 1)
  const [selected, setSelected] = useState<number | null>(null)
  const list = useQuery({ queryKey: [LC_KEY, 'cycles'], queryFn: async () => (await apiClient.get<LateCondonationCycleView[]>(`${LC_ENDPOINT}/cycles`)).data })
  const period = useQuery({ queryKey: [LC_KEY, 'period', year, month], enabled: year >= 1900 && month >= 1 && month <= 12, retry: false,
    queryFn: async () => (await apiClient.get<{ label: string }>(`${LC_ENDPOINT}/period`, { params: { year, month } })).data })
  const open = useMutation({
    mutationFn: async () => (await apiClient.post<LateCondonationCycleView>(`${LC_ENDPOINT}/cycles`, { year, month })).data,
    onSuccess: async (c) => { await queryClient.invalidateQueries({ queryKey: [LC_KEY] }); setSelected(c.id) },
  })
  return (
    <div className="space-y-4">
      <Card>
        <p className="mb-3 text-xs text-slate-500">Monthly governance: the system posts the automatic deductions; HR Personnel prepares; HR Personnel Admin scrutinises and forwards; the competent authority (HoD / CVO / Regional Manager) decides;
          HR Personnel Admin posts the approved condonations and closes the cycle. The employee does not need to request anything.</p>
        {hasPermission('LATE_CONDONATION_PREPARE') && (
          <div className="flex flex-wrap items-end gap-3 text-xs">
            <label className="flex flex-col gap-1 text-slate-600" htmlFor="lc-year">Payroll year<input id="lc-year" type="number" value={year} onChange={(e) => setYear(Number(e.target.value))} className="w-28 rounded-md border border-slate-300 px-2 py-1.5 text-sm" /></label>
            <label className="flex flex-col gap-1 text-slate-600" htmlFor="lc-month">Payroll month
              <select id="lc-month" value={month} onChange={(e) => setMonth(Number(e.target.value))} className="rounded-md border border-slate-300 px-2 py-1.5 text-sm">
                {Array.from({ length: 12 }, (_, i) => <option key={i + 1} value={i + 1}>{new Date(2000, i, 1).toLocaleString('en-GB', { month: 'long' })}</option>)}
              </select></label>
            <p className="pb-2 text-slate-600" data-testid="period-label">{period.data ? `Payroll attendance period: ${period.data.label}` : period.isError ? 'Period not available' : '...'}</p>
            <PrimaryButton onClick={() => open.mutate()} disabled={open.isPending || !period.data}>{open.isPending ? 'Opening...' : 'Open / continue cycle'}</PrimaryButton>
          </div>
        )}
        {open.isError && <div className="mt-2"><ErrorState message={describeApiError(open.error, 'The cycle could not be opened.')} /></div>}
      </Card>
      <Card>
        {list.isPending && <LoadingState />}
        {list.isError && <ErrorState message={describeApiError(list.error, 'The monthly cycles could not be loaded.')} />}
        {list.data && list.data.length === 0 && <EmptyState message="No monthly cycle has been opened yet." />}
        {list.data && list.data.length > 0 && (
          <table className="min-w-full text-left text-xs"><thead className="bg-slate-50 text-slate-500"><tr><th className="px-3 py-2 font-medium">Payroll month</th><th className="px-3 py-2 font-medium">Attendance period</th><th className="px-3 py-2 font-medium">Status</th><th className="px-3 py-2 font-medium">Cases</th><th className="px-3 py-2" /></tr></thead>
            <tbody className="divide-y divide-slate-100">{list.data.map((c) => (
              <tr key={c.id}><td className="px-3 py-2">{c.payrollLabel}</td><td className="px-3 py-2">{c.periodLabel}</td><td className="px-3 py-2"><Badge tone={CYCLE_STATUS_TONE[c.status]}>{CYCLE_STATUS_LABEL[c.status]}</Badge></td><td className="px-3 py-2">{c.cases}</td>
                <td className="px-3 py-2"><SecondaryButton onClick={() => setSelected(c.id)}>{selected === c.id ? 'Viewing' : 'Open'}</SecondaryButton></td></tr>))}</tbody></table>
        )}
      </Card>
      {selected != null && <CycleDetail key={selected} id={selected} />}
    </div>
  )
}
