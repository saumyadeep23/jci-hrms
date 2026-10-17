import { useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Lock } from 'lucide-react'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { describeApiErrorList } from '../../lib/apiError'
import { DateField } from '../../components/common/DateField'
import { useToast } from '../../components/common/ToastProvider'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import type { PolicyAuditEvent, PolicyCatalogEntry, PolicyChange, PolicyPreview, PolicyProposal, PolicyProposalRequest, PolicyRule, PolicyRuleVersion } from '../../types/api'

const BASE = '/leave-policy-governance'
type Tab = 'settings' | 'proposals' | 'audit' | 'controls'

/** ISO date of tomorrow (local) - the earliest date a prospective change may take effect. The server is the authority; this only pre-empts the obvious mistake. */
function tomorrow(): string {
  const d = new Date()
  d.setDate(d.getDate() + 1)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

function lifecycleTone(lifecycle: string): 'success' | 'warning' | 'neutral' {
  return lifecycle === 'ACTIVE' ? 'success' : lifecycle === 'FUTURE_EFFECTIVE' ? 'warning' : 'neutral'
}

function statusTone(status: string): 'success' | 'warning' | 'danger' | 'neutral' {
  return status === 'APPROVED' ? 'success' : status === 'PROPOSED' ? 'warning' : status === 'REJECTED' ? 'danger' : 'neutral'
}

const categoryLabel = (c: string | null) => c ?? 'All categories'

function ChangeTable({ changes }: { changes: PolicyChange[] }) {
  return (
    <table className="mt-2 min-w-full text-left text-xs" aria-label="Old versus proposed values">
      <thead className="bg-slate-50 text-slate-500"><tr><th className="p-2">Setting</th><th className="p-2">Current</th><th className="p-2">Proposed</th></tr></thead>
      <tbody>{changes.map((c) => <tr key={c.key} className="border-t border-slate-100"><td className="p-2">{c.label}</td><td className="p-2">{c.currentValue ?? '-'}</td><td className="p-2 font-semibold">{c.proposedValue}</td></tr>)}</tbody>
    </table>
  )
}

// ---- Governed settings (current / future / history) + maker form ----------------------------------------------------------------------------------

function SettingsTab({ canPropose }: { canPropose: boolean }) {
  const rules = useQuery({ queryKey: ['policy-rules'], queryFn: async () => (await apiClient.get<PolicyRule[]>(`${BASE}/rules`)).data })
  const [filter, setFilter] = useState('')
  const [history, setHistory] = useState<string | null>(null)
  const [proposeFor, setProposeFor] = useState<PolicyRule | null>(null)
  const visible = useMemo(() => (rules.data ?? []).filter((r) => `${r.leaveTypeCode} ${r.leaveTypeName} ${r.employmentCategory ?? ''}`.toLowerCase().includes(filter.trim().toLowerCase())), [rules.data, filter])

  if (rules.isLoading) return <LoadingState />
  if (rules.isError) return <ErrorState message="The governed Leave policy configuration could not be loaded." />
  return (
    <div className="space-y-4">
      <input aria-label="Filter rules" className="w-full max-w-sm rounded border border-slate-300 px-3 py-2 text-sm" placeholder="Filter by leave type or category" value={filter} onChange={(e) => setFilter(e.target.value)} />
      {proposeFor && <ProposalForm rule={proposeFor} onClose={() => setProposeFor(null)} />}
      {history && <HistoryPanel ruleKey={history} onClose={() => setHistory(null)} />}
      {visible.length === 0 ? <EmptyState message="No rules match." /> : visible.map((rule) => (
        <Card key={rule.ruleKey}>
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <h2 className="text-sm font-semibold text-slate-800">{rule.leaveTypeName} <span className="font-normal text-slate-500">· {rule.ruleKey}</span></h2>
              <p className="text-xs text-slate-500">Scope: {rule.scope} · Employment category: {categoryLabel(rule.employmentCategory)}</p>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              {rule.current && <Badge tone={lifecycleTone(rule.current.lifecycle)}>v{rule.current.version} {rule.current.lifecycle}</Badge>}
              {rule.future.map((f) => <Badge key={f.version} tone="warning">Future v{f.version} from {f.effectiveFrom}</Badge>)}
              {rule.openProposal && <Badge tone="brand">Change awaiting decision</Badge>}
            </div>
          </div>
          {rule.current ? <VersionParameters version={rule.current} /> : <p className="mt-3 text-sm text-slate-500">No version is in force today.</p>}
          {rule.future.map((f) => <div key={f.version} className="mt-3 rounded bg-amber-50 p-3"><p className="text-xs font-semibold text-amber-900">Approved future version v{f.version} - effective {f.effectiveFrom}</p><VersionParameters version={f} compact /></div>)}
          <div className="mt-3 flex flex-wrap gap-2">
            <SecondaryButton onClick={() => setHistory(rule.ruleKey)}>View version history</SecondaryButton>
            {canPropose && rule.current && !rule.openProposal && <PrimaryButton onClick={() => setProposeFor(rule)}>Propose change</PrimaryButton>}
          </div>
        </Card>
      ))}
    </div>
  )
}

function VersionParameters({ version, compact = false }: { version: PolicyRuleVersion; compact?: boolean }) {
  const groups = useMemo(() => {
    const m = new Map<string, PolicyRuleVersion['parameters']>()
    for (const p of version.parameters) m.set(p.group, [...(m.get(p.group) ?? []), p])
    return [...m.entries()]
  }, [version])
  return (
    <div className={compact ? 'mt-2' : 'mt-3'}>
      {!compact && <p className="text-xs text-slate-500">Effective {version.effectiveFrom}{version.effectiveTo ? ` to ${version.effectiveTo}` : ' onward'} · Version {version.version} · {version.status} · {version.origin === 'GOVERNED_CHANGE' ? `Approved by ${version.approvedBy ?? '-'}${version.approvedAt ? ` on ${version.approvedAt.slice(0, 10)}` : ''} (${version.proposalRef})` : 'Seeded by migration (JCI Leave Policy)'}</p>}
      {groups.length === 0 ? <p className="text-xs text-slate-500">No governed numeric parameters are set on this rule.</p> : (
        <div className="mt-2 grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
          {groups.map(([group, params]) => (
            <div key={group}><h3 className="text-xs font-semibold uppercase tracking-wide text-slate-500">{group}</h3>
              <dl className="mt-1 space-y-1 text-sm">{params.map((p) => <div key={p.key} className="flex justify-between gap-2"><dt className="text-slate-600" title={p.description}>{p.label}</dt><dd className="font-semibold">{p.value}</dd></div>)}</dl>
            </div>
          ))}
        </div>
      )}
    </div>
  )
}

function HistoryPanel({ ruleKey, onClose }: { ruleKey: string; onClose: () => void }) {
  const versions = useQuery({ queryKey: ['policy-versions', ruleKey], queryFn: async () => (await apiClient.get<PolicyRuleVersion[]>(`${BASE}/rules/${encodeURIComponent(ruleKey)}/versions`)).data })
  return (
    <Card>
      <div className="flex items-center justify-between"><h2 className="text-sm font-semibold text-slate-700">Version history - {ruleKey}</h2><SecondaryButton onClick={onClose}>Close</SecondaryButton></div>
      <p className="mb-2 text-xs text-slate-500">Historical versions are immutable; each application stays bound to the version it was created under.</p>
      {versions.isLoading ? <LoadingState /> : versions.isError ? <ErrorState message="The version history could not be loaded." /> : (
        <div className="space-y-2">
          {(versions.data ?? []).map((v) => (
            <div key={v.version} className="rounded border border-slate-200 p-3">
              <div className="flex flex-wrap items-center gap-2"><b className="text-sm">Version {v.version}</b><Badge tone={lifecycleTone(v.lifecycle)}>{v.lifecycle}</Badge></div>
              <VersionParameters version={v} />
            </div>
          ))}
        </div>
      )}
    </Card>
  )
}

function ProposalForm({ rule, onClose }: { rule: PolicyRule; onClose: () => void }) {
  const { show } = useToast()
  const qc = useQueryClient()
  const params = rule.current?.parameters ?? []
  const [paramKey, setParamKey] = useState(params[0]?.key ?? '')
  const [value, setValue] = useState('')
  const [effectiveFrom, setEffectiveFrom] = useState('')
  const [reason, setReason] = useState('')
  const [reference, setReference] = useState('')
  const [preview, setPreview] = useState<PolicyPreview | null>(null)
  const [errors, setErrors] = useState<string[]>([])

  const payload = (): PolicyProposalRequest => ({ ruleKey: rule.ruleKey, changes: { [paramKey]: Number(value) }, effectiveFrom, reason, reference })
  const invalidate = () => { setPreview(null) }
  const previewMutation = useMutation({
    mutationFn: async () => (await apiClient.post<PolicyPreview>(`${BASE}/preview`, payload())).data,
    onSuccess: (data) => { setPreview(data); setErrors([]) },
    onError: (e) => { setPreview(null); setErrors(describeApiErrorList(e, 'The change could not be validated.')) },
  })
  const submit = useMutation({
    mutationFn: async () => (await apiClient.post<PolicyProposal>(`${BASE}/proposals`, payload())).data,
    onSuccess: (p) => { show({ tone: 'success', message: `Proposal ${p.proposalRef} submitted for independent approval.` }); qc.invalidateQueries({ queryKey: ['policy-rules'] }); qc.invalidateQueries({ queryKey: ['policy-proposals'] }); onClose() },
    onError: (e) => setErrors(describeApiErrorList(e, 'The proposal could not be submitted.')),
  })
  const ready = paramKey !== '' && value.trim() !== '' && effectiveFrom !== ''

  return (
    <Card>
      <h2 className="text-sm font-semibold text-slate-700">Propose a change - {rule.leaveTypeName} ({rule.ruleKey})</h2>
      <p className="mt-1 text-xs text-slate-500">Only bounded numeric parameters of this rule can be changed. A change is prospective and needs an independent approver; it never alters leave already applied for.</p>
      <div className="mt-3 grid gap-3 sm:grid-cols-2">
        <label className="text-xs font-medium text-slate-600">Setting
          <select aria-label="Setting" className="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm" value={paramKey} onChange={(e) => { setParamKey(e.target.value); invalidate() }}>
            {params.map((p) => <option key={p.key} value={p.key}>{p.label} (now {p.value})</option>)}
          </select>
        </label>
        <label className="text-xs font-medium text-slate-600">New value
          <input aria-label="New value" inputMode="decimal" className="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm" value={value} onChange={(e) => { setValue(e.target.value); invalidate() }} />
        </label>
        <DateField id="policy-effective-from" label="Effective from (must be a future date)" value={effectiveFrom} min={tomorrow()} onChange={(v) => { setEffectiveFrom(v); invalidate() }} required />
        <label className="text-xs font-medium text-slate-600">Authorising document / circular reference
          <input aria-label="Reference" className="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm" value={reference} onChange={(e) => { setReference(e.target.value); invalidate() }} />
        </label>
        <label className="text-xs font-medium text-slate-600 sm:col-span-2">Reason
          <textarea aria-label="Reason" rows={2} className="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm" value={reason} onChange={(e) => { setReason(e.target.value); invalidate() }} />
        </label>
      </div>
      {errors.length > 0 && <ul role="alert" className="mt-3 list-disc rounded bg-red-50 p-3 pl-6 text-xs text-red-700">{errors.map((m) => <li key={m}>{m}</li>)}</ul>}
      {preview && (
        <div className="mt-3 rounded border border-slate-200 p-3 text-sm" data-testid="policy-preview">
          <p className="font-semibold">{preview.valid ? <span className="text-emerald-700">Valid - ready to submit</span> : <span className="text-red-700">Not valid</span>} · Version {preview.currentVersion ?? '-'} → v{preview.proposedVersion} · effective {preview.proposedEffectiveFrom ?? '-'}</p>
          <p className="text-xs text-slate-500">Scope: {preview.scope} · Prospective: {preview.prospective ? 'Yes' : 'No'} · Historical recalculation: {preview.historicalRecalculation ? 'Yes' : 'No'}</p>
          <ChangeTable changes={preview.changes} />
          {preview.issues.length > 0 && <ul className="mt-2 list-disc pl-5 text-xs text-red-700">{preview.issues.map((i) => <li key={i.code + i.message}>{i.code}: {i.message}</li>)}</ul>}
        </div>
      )}
      <div className="mt-4 flex flex-wrap gap-2">
        <SecondaryButton disabled={!ready || previewMutation.isPending} onClick={() => previewMutation.mutate()}>Preview</SecondaryButton>
        <PrimaryButton disabled={!ready || !preview?.valid || !reason.trim() || !reference.trim() || submit.isPending} onClick={() => submit.mutate()}>Submit for approval</PrimaryButton>
        <SecondaryButton onClick={onClose}>Cancel</SecondaryButton>
      </div>
    </Card>
  )
}

// ---- Proposals (checker) ----------------------------------------------------------------------------------------------------------------------------

function ProposalsTab({ canApprove }: { canApprove: boolean }) {
  const { show } = useToast()
  const qc = useQueryClient()
  const [status, setStatus] = useState<'PROPOSED' | 'APPROVED' | 'REJECTED' | ''>('PROPOSED')
  const [remarks, setRemarks] = useState<Record<string, string>>({})
  const proposals = useQuery({ queryKey: ['policy-proposals', status], queryFn: async () => (await apiClient.get<PolicyProposal[]>(`${BASE}/proposals`, { params: { status: status || undefined } })).data })
  const decide = useMutation({
    mutationFn: async (a: { ref: string; op: 'approve' | 'reject' }) => (await apiClient.post<PolicyProposal>(`${BASE}/proposals/${a.ref}/${a.op}`, { remarks: remarks[a.ref] ?? '' })).data,
    onSuccess: (p) => { show({ tone: 'success', message: `Proposal ${p.proposalRef} ${p.status.toLowerCase()}.` }); qc.invalidateQueries({ queryKey: ['policy-proposals'] }); qc.invalidateQueries({ queryKey: ['policy-rules'] }) },
    onError: (e) => show({ tone: 'error', message: describeApiErrorList(e, 'The decision could not be recorded.').join(' · ') }),
  })
  return (
    <div className="space-y-4">
      <div className="flex gap-2">{(['PROPOSED', 'APPROVED', 'REJECTED', ''] as const).map((s) => <button key={s || 'all'} onClick={() => setStatus(s)} className={`rounded-full px-3 py-1.5 text-sm ${status === s ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-700'}`}>{s || 'All'}</button>)}</div>
      {proposals.isLoading ? <LoadingState /> : proposals.isError ? <ErrorState message="Proposals could not be loaded." /> : !proposals.data?.length ? <EmptyState message="No proposals." /> : proposals.data.map((p) => (
        <Card key={p.proposalRef}>
          <div className="flex flex-wrap items-center justify-between gap-2"><h2 className="text-sm font-semibold">{p.proposalRef} · {p.ruleKey}</h2><Badge tone={statusTone(p.status)}>{p.status}</Badge></div>
          <p className="mt-1 text-xs text-slate-500">Proposed by {p.proposedBy} on {p.proposedAt.slice(0, 10)} · v{p.baseVersion} → v{p.proposedVersion} · effective {p.effectiveFrom}</p>
          <ChangeTable changes={p.changes} />
          <p className="mt-2 text-sm"><b>Reason:</b> {p.reason}</p><p className="text-sm"><b>Reference:</b> {p.reference}</p>
          {p.decidedBy && <p className="mt-1 text-xs text-slate-500">Decided by {p.decidedBy} on {p.decidedAt?.slice(0, 10)}{p.decisionRemarks ? ` - ${p.decisionRemarks}` : ''}</p>}
          {p.status === 'PROPOSED' && canApprove && (
            <div className="mt-3 space-y-2">
              <p className="text-xs text-slate-500">The proposer cannot decide their own proposal.</p>
              <input aria-label={`Remarks for ${p.proposalRef}`} className="w-full rounded border border-slate-300 px-3 py-2 text-sm" placeholder="Remarks (mandatory when rejecting)" value={remarks[p.proposalRef] ?? ''} onChange={(e) => setRemarks({ ...remarks, [p.proposalRef]: e.target.value })} />
              <div className="flex gap-2">
                <PrimaryButton disabled={decide.isPending} onClick={() => decide.mutate({ ref: p.proposalRef, op: 'approve' })}>Approve</PrimaryButton>
                <SecondaryButton disabled={decide.isPending || !(remarks[p.proposalRef] ?? '').trim()} onClick={() => decide.mutate({ ref: p.proposalRef, op: 'reject' })}>Reject</SecondaryButton>
              </div>
            </div>
          )}
        </Card>
      ))}
    </div>
  )
}

// ---- Audit ----------------------------------------------------------------------------------------------------------------------------------------------

function AuditTab() {
  const audit = useQuery({ queryKey: ['policy-audit'], queryFn: async () => (await apiClient.get<PolicyAuditEvent[]>(`${BASE}/audit`)).data })
  if (audit.isLoading) return <LoadingState />
  if (audit.isError) return <ErrorState message="The audit trail could not be loaded." />
  if (!audit.data?.length) return <EmptyState message="No governed configuration change has been recorded yet." />
  return (
    <Card>
      <div className="overflow-x-auto">
        <table className="min-w-full text-left text-xs">
          <thead className="bg-slate-50 text-slate-500"><tr><th className="p-2">When</th><th className="p-2">Rule</th><th className="p-2">Event</th><th className="p-2">Change</th><th className="p-2">Maker / checker</th><th className="p-2">Reason / reference</th></tr></thead>
          <tbody>{[...audit.data].reverse().map((a, i) => (
            <tr key={a.proposalRef + a.action + i} className="border-t border-slate-100 align-top">
              <td className="p-2">{a.actionAt.slice(0, 19).replace('T', ' ')}</td>
              <td className="p-2">{a.ruleKey}<br /><span className="text-slate-500">v{a.previousVersion} → v{a.newVersion} · from {a.effectiveFrom}</span></td>
              <td className="p-2"><Badge tone={statusTone(a.statusAfter)}>{a.action}</Badge><br />{a.proposalRef}</td>
              <td className="p-2">{a.changedFields.map((f) => <div key={f}>{f}: {a.previousSnapshot[f] ?? '-'} → <b>{a.newSnapshot[f] ?? '-'}</b></div>)}</td>
              <td className="p-2">{a.proposedBy}{a.decidedBy ? ` / ${a.decidedBy}` : ''}</td>
              <td className="p-2">{a.reason}<br /><span className="text-slate-500">{a.reference}</span></td>
            </tr>
          ))}</tbody>
        </table>
      </div>
    </Card>
  )
}

// ---- System controls (read only) ------------------------------------------------------------------------------------------------------------------

function ControlsTab() {
  const catalog = useQuery({ queryKey: ['policy-catalog'], queryFn: async () => (await apiClient.get<PolicyCatalogEntry[]>(`${BASE}/catalog`)).data })
  if (catalog.isLoading) return <LoadingState />
  if (catalog.isError) return <ErrorState message="The classification catalogue could not be loaded." />
  const readOnly = (catalog.data ?? []).filter((e) => !e.editable)
  const sections: [string, string, PolicyCatalogEntry[]][] = [
    ['SYSTEM CONTROL / READ ONLY', 'Protected architectural invariants. They cannot be changed through configuration and there is no switch to disable them.', readOnly.filter((e) => e.category === 'CODE_INVARIANT')],
    ['Policy values not yet configurable', 'Accepted JCI policy values held in code. Making them editable needs approved business requirements.', readOnly.filter((e) => e.disposition === 'READ_ONLY_POLICY_VALUE')],
    ['Master data', 'Managed in their own masters, not versioned policy configuration.', readOnly.filter((e) => e.category === 'MASTER_DATA')],
    ['Derived values', 'Calculated from authoritative inputs; never edited directly.', readOnly.filter((e) => e.category === 'DERIVED')],
    ['External integrations', 'Owned by another subsystem; shown for status only.', readOnly.filter((e) => e.category === 'EXTERNAL_INTEGRATION')],
  ]
  return (
    <div className="space-y-4">
      {sections.map(([title, blurb, items]) => (
        <Card key={title}>
          <h2 className="flex items-center gap-2 text-sm font-semibold text-slate-700"><Lock size={14} />{title}</h2>
          <p className="mb-2 text-xs text-slate-500">{blurb}</p>
          <ul className="space-y-1 text-sm">{items.map((e) => <li key={e.key} className="flex flex-wrap items-baseline gap-2"><span className="font-medium">{e.name}</span>{e.businessConfirmationRequired && <Badge tone="warning">Business confirmation required</Badge>}<span className="text-xs text-slate-500">{e.rationale}</span></li>)}</ul>
        </Card>
      ))}
    </div>
  )
}

/** Gate B - Leave policy Rules & Configuration. Route access needs LEAVE_POLICY_VIEW; the backend still enforces every action (propose / approve need their own permission at ALL_JCI scope). */
export function LeavePolicyGovernancePage() {
  const { hasPermission } = useAuth()
  const [tab, setTab] = useState<Tab>('settings')
  const tabs: [Tab, string][] = [['settings', 'Governed Settings'], ['proposals', 'Proposals & Approvals'], ['audit', 'Audit Trail'], ['controls', 'System Controls (read only)']]
  return (
    <div>
      <PageHeader title="Leave Policy - Rules & Configuration" description="Governed, effective-dated policy parameters. Changes are proposed by a maker, approved by an independent checker, and apply prospectively as a new version." />
      <div className="mb-5 flex flex-wrap gap-2">{tabs.map(([key, label]) => <button key={key} onClick={() => setTab(key)} className={`rounded-full px-3 py-1.5 text-sm ${tab === key ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-700'}`}>{label}</button>)}</div>
      {tab === 'settings' && <SettingsTab canPropose={hasPermission('LEAVE_POLICY_PROPOSE')} />}
      {tab === 'proposals' && <ProposalsTab canApprove={hasPermission('LEAVE_POLICY_APPROVE')} />}
      {tab === 'audit' && <AuditTab />}
      {tab === 'controls' && <ControlsTab />}
    </div>
  )
}
