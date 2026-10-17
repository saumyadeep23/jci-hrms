import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { describeApiError } from '../../lib/apiError'
import { formatDate } from '../../lib/date'
import { AUTHORITY_TYPE_LABEL, CASE_STATUS_LABEL, CASE_STATUS_TONE, HISTORY_KIND_LABEL, LC_ENDPOINT, LC_KEY } from '../../lib/lateCondonation'
import type { LateCondonationBatchDetail, LateCondonationBatchSummary, LateCondonationEmployeeGroup, LateCondonationHistoryItem } from '../../types/api'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import { TextActionDialog } from '../../components/leave/TextActionDialog'

type Decision = 'APPROVE' | 'RETAIN' | 'RETURN'
const DECISION_COPY: Record<Decision, { title: string; confirm: string; label: string; required: boolean; warning: string }> = {
  APPROVE: { title: 'Approve for condonation', confirm: 'Approve for condonation', label: 'Decision remark (optional)', required: false, warning: 'Your approval is recorded only. HR Personnel Admin posts the reversal afterwards; nothing changes in the leave balance now.' },
  RETAIN: { title: 'Retain penalty', confirm: 'Retain penalty', label: 'Reason for retaining the penalty', required: true, warning: 'The automatic deduction stays in force.' },
  RETURN: { title: 'Return for clarification', confirm: 'Return for clarification', label: 'What needs clarification', required: true, warning: 'The case goes back to HR Personnel and returns to you after clarification.' },
}

function History({ batchId, employeeCode }: { batchId: number; employeeCode: string }) {
  const q = useQuery({ queryKey: [LC_KEY, 'history', batchId, employeeCode], queryFn: async () => (await apiClient.get<LateCondonationHistoryItem[]>(`${LC_ENDPOINT}/authority/batches/${batchId}/history/${employeeCode}`)).data })
  if (q.isPending) return <LoadingState />
  if (q.isError) return <ErrorState message={describeApiError(q.error, 'The history could not be loaded.')} />
  if (q.data.length === 0) return <p className="text-xs text-slate-500">No recent late-attendance history is recorded for this employee.</p>
  return (
    <ul className="divide-y divide-slate-100 text-xs" data-testid={`history-${employeeCode}`}>
      {q.data.map((h, i) => (
        <li key={i} className="flex flex-wrap items-center justify-between gap-2 py-1.5">
          <span>{formatDate(h.date)} · {HISTORY_KIND_LABEL[h.kind] ?? h.kind}{h.head ? ` · ${h.head}` : ''}{h.status ? ` · ${h.status}` : ''}{h.detail ? ` - ${h.detail}` : ''}</span>
          {h.days != null && <span className={`tabular-nums font-medium ${h.days < 0 ? 'text-red-700' : 'text-emerald-700'}`}>{h.days > 0 ? '+' : ''}{h.days}</span>}
        </li>
      ))}
    </ul>
  )
}

function EmployeeBlock({ batchId, group, selected, toggle, toggleAll }: { batchId: number; group: LateCondonationEmployeeGroup; selected: Set<number>; toggle: (id: number) => void; toggleAll: (ids: number[], on: boolean) => void }) {
  const [showHistory, setShowHistory] = useState(false)
  const decidable = group.cases.filter((c) => c.canDecide).map((c) => c.recordId)
  const allOn = decidable.length > 0 && decidable.every((i) => selected.has(i))
  return (
    <div className="rounded-lg border border-slate-200 p-3" data-testid={`employee-${group.employeeCode}`}>
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div><p className="text-sm font-semibold text-slate-800">{group.employeeName} <span className="font-normal text-slate-400">({group.employeeCode})</span></p>
          <p className="text-xs text-slate-500">{group.designation} · {group.department} · {group.posting}{group.region && group.region !== group.posting ? ` · ${group.region}` : ''}</p></div>
        <div className="flex gap-2">
          {decidable.length > 0 && <label className="flex items-center gap-1 text-xs text-slate-600"><input type="checkbox" checked={allOn} onChange={(e) => toggleAll(decidable, e.target.checked)} aria-label={`Select all cases of ${group.employeeName}`} /> Select employee</label>}
          <SecondaryButton onClick={() => setShowHistory((v) => !v)}>{showHistory ? 'Hide recent late-attendance history' : 'Recent late-attendance history'}</SecondaryButton>
        </div>
      </div>
      {showHistory && <div className="mt-2 rounded-md bg-slate-50 p-2"><History batchId={batchId} employeeCode={group.employeeCode} /></div>}
      <table className="mt-2 min-w-full text-left text-xs"><thead className="text-slate-400"><tr><th className="w-8" /><th className="py-1 font-medium">Attendance date</th><th className="font-medium">Late #</th><th className="font-medium">Original penalty</th><th className="font-medium">Status</th><th className="font-medium">Remarks</th></tr></thead>
        <tbody className="divide-y divide-slate-100">{group.cases.map((c) => (
          <tr key={c.recordId} data-testid={`case-${c.recordId}`}>
            <td>{c.canDecide && <input type="checkbox" checked={selected.has(c.recordId)} onChange={() => toggle(c.recordId)} aria-label={`Select case of ${formatDate(c.attendanceDate)}`} />}</td>
            <td className="py-1.5">{formatDate(c.attendanceDate)}</td><td>{c.lateInstance}</td><td className="text-red-700">-{c.penaltyDays} {c.leaveHead}</td>
            <td><Badge tone={CASE_STATUS_TONE[c.status]}>{CASE_STATUS_LABEL[c.status]}</Badge></td>
            <td>{c.preparationRemarks && <p>HR: {c.preparationRemarks}</p>}{c.clarificationResponse && <p>Clarification: {c.clarificationResponse}</p>}{c.decisionRemark && <p>Your remark: {c.decisionRemark}</p>}
              {c.selfCase && <p className="text-amber-700">Your own case - you decide it as the designated HoD.</p>}</td>
          </tr>))}</tbody></table>
    </div>
  )
}

function BatchView({ batchId }: { batchId: number }) {
  const queryClient = useQueryClient()
  const q = useQuery({ queryKey: [LC_KEY, 'batch', batchId], queryFn: async () => (await apiClient.get<LateCondonationBatchDetail>(`${LC_ENDPOINT}/authority/batches/${batchId}`)).data })
  const [selected, setSelected] = useState<Set<number>>(new Set())
  const [decision, setDecision] = useState<Decision | null>(null)
  const decide = useMutation({
    mutationFn: async (a: { decision: Decision; text: string }) => (await apiClient.post(`${LC_ENDPOINT}/authority/decisions`, { recordIds: [...selected], decision: a.decision, remarks: a.text || null })).data,
    onSuccess: async () => { setDecision(null); setSelected(new Set()); await queryClient.invalidateQueries({ queryKey: [LC_KEY] }) },
  })
  if (q.isPending) return <LoadingState />
  if (q.isError) return <ErrorState message={describeApiError(q.error, 'This batch is not available to you.')} />
  const b = q.data
  const toggle = (id: number) => setSelected((s) => { const n = new Set(s); if (n.has(id)) n.delete(id); else n.add(id); return n })
  const toggleAll = (ids: number[], on: boolean) => setSelected((s) => { const n = new Set(s); ids.forEach((i) => (on ? n.add(i) : n.delete(i))); return n })
  return (
    <Card>
      <div className="mb-3 flex flex-wrap items-start justify-between gap-2">
        <div><h3 className="text-base font-semibold text-slate-800">{b.summary.payrollLabel} <span className="text-sm font-normal text-slate-500">· attendance period {formatDate(b.summary.periodStart)} to {formatDate(b.summary.periodEnd)}</span></h3>
          <p className="text-xs text-slate-500">{AUTHORITY_TYPE_LABEL[b.summary.authorityType] ?? b.summary.authorityType} · {b.summary.scope} · {b.summary.routingRule}</p>
          <p className="mt-1 text-xs text-slate-600">{b.summary.decided} decided · {b.summary.outstanding} outstanding · {b.summary.approved} approved · {b.summary.retained} retained · {b.summary.returned} returned for clarification</p></div>
        <div className="flex flex-wrap gap-2">
          <PrimaryButton onClick={() => setDecision('APPROVE')} disabled={selected.size === 0 || decide.isPending}>Approve selected</PrimaryButton>
          <SecondaryButton onClick={() => setDecision('RETAIN')} disabled={selected.size === 0 || decide.isPending}>Retain penalty</SecondaryButton>
          <SecondaryButton onClick={() => setDecision('RETURN')} disabled={selected.size === 0 || decide.isPending}>Return for clarification</SecondaryButton>
        </div>
      </div>
      {b.employees.length === 0 && <EmptyState message="No cases in this batch." />}
      <div className="space-y-3">{b.employees.map((g) => <EmployeeBlock key={g.employeeCode} batchId={batchId} group={g} selected={selected} toggle={toggle} toggleAll={toggleAll} />)}</div>
      {decision && (
        <TextActionDialog key={decision} title={DECISION_COPY[decision].title} warning={DECISION_COPY[decision].warning} label={DECISION_COPY[decision].label} confirmLabel={DECISION_COPY[decision].confirm}
          required={DECISION_COPY[decision].required} pending={decide.isPending} error={decide.error} onSubmit={(text) => decide.mutate({ decision, text })} onClose={() => { decide.reset(); setDecision(null) }} />
      )}
    </Card>
  )
}

/** Late Attendance Condonation - the authority's own inbox. Only batches frozen to the signed-in officer are listed; no role or permission widens this. */
export function LateCondonationAuthorityPage() {
  const [batchId, setBatchId] = useState<number | null>(null)
  const list = useQuery({ queryKey: [LC_KEY, 'authority-batches'], queryFn: async () => (await apiClient.get<LateCondonationBatchSummary[]>(`${LC_ENDPOINT}/authority/batches`)).data })
  return (
    <div>
      <PageHeader title="Late Attendance Condonation" description="Monthly late-attendance penalties assigned to you for a decision. These are separate from leave sanction applications." />
      {list.isPending && <LoadingState />}
      {list.isError && <ErrorState message={describeApiError(list.error, 'Your batches could not be loaded.')} />}
      {list.data && list.data.length === 0 && <EmptyState message="No late-attendance condonation batch is assigned to you." />}
      {list.data && list.data.length > 0 && (
        <div className="mb-4 grid gap-3 md:grid-cols-2">
          {list.data.map((b) => (
            <Card key={b.batchId}>
              <p className="text-sm font-semibold text-slate-800">{b.payrollLabel}</p>
              <p className="text-xs text-slate-500">Attendance period {formatDate(b.periodStart)} to {formatDate(b.periodEnd)} · {AUTHORITY_TYPE_LABEL[b.authorityType] ?? b.authorityType}{b.scope ? ` · ${b.scope}` : ''}</p>
              <p className="mt-1 text-xs text-slate-600">{b.total} case(s) · {b.decided} decided · <b>{b.outstanding} outstanding</b></p>
              <div className="mt-2"><SecondaryButton onClick={() => setBatchId(b.batchId)}>{batchId === b.batchId ? 'Viewing' : 'Review'}</SecondaryButton></div>
            </Card>
          ))}
        </div>
      )}
      {batchId != null && <BatchView key={batchId} batchId={batchId} />}
    </div>
  )
}
