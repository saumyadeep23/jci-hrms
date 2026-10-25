import { Fragment, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { isAxiosError } from 'axios'
import { AlertTriangle, CheckCircle2, History, Lock, RotateCcw } from 'lucide-react'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { useToast } from '../../../components/common/ToastProvider'
import { describeApiError } from '../../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../../../components/common/ui'
import type { Page, PayrollBatchResponse } from '../../../types/api'
import { useTdsWorkspace } from '../TdsWorkspaceContext'
import type { ConfirmUnchangedResponse, SalaryTdsBatchEntryRow, SalaryTdsEntriesResponse, SalaryTdsEntryAuditResponse } from '../types'
import { LegacyTdsReconciliationPanel } from './shared/LegacyTdsReconciliationPanel'

const MIN_REASON_LENGTH = 10

function isConflict(error: unknown): boolean {
  return isAxiosError(error) && error.response?.status === 409
}

function statusBadge(row: SalaryTdsBatchEntryRow) {
  if (!row.entry) return <Badge tone="neutral">Not prepared</Badge>
  return row.entry.status === 'APPROVED' ? <Badge tone="success">Approved</Badge> : <Badge tone="warning">Prepared</Badge>
}

function AuditTrail({ entryId }: { entryId: number }) {
  const auditQuery = useQuery({
    queryKey: ['tds-workspace-salary-entry-audit', entryId],
    queryFn: async () => (await apiClient.get<SalaryTdsEntryAuditResponse[]>(`/v1/tds-workspace/salary-review/entries/${entryId}/audit`)).data,
  })
  if (auditQuery.isLoading) return <LoadingState label="Loading audit history..." />
  if (auditQuery.isError) return <ErrorState message={describeApiError(auditQuery.error, 'Could not load audit history.')} />
  if (!auditQuery.data || auditQuery.data.length === 0) return <EmptyState message="No actions recorded yet." />
  return (
    <ul className="space-y-1 text-xs">
      {auditQuery.data.map((a, idx) => (
        <li key={`${a.actionType}-${a.actorAt}-${idx}`}>
          <Badge tone={a.actionType === 'APPROVE' ? 'success' : a.actionType === 'REOPEN' ? 'danger' : 'neutral'}>{a.actionType}</Badge>{' '}
          {a.oldFinalTds != null ? a.oldFinalTds.toFixed(2) : '—'} → {a.newFinalTds != null ? a.newFinalTds.toFixed(2) : '—'} · {a.actorName} · {new Date(a.actorAt).toLocaleString()}
          {a.reason && <> · {a.reason}</>}
        </li>
      ))}
    </ul>
  )
}

/**
 * Salary TDS Review - the governed prepare -> approve workflow tied to one payroll batch's current
 * run. Entries are scoped server-side (hasPermissionInScope per employee, resolveScopedAccess for the
 * list) - buttons are gated here too but the backend is the real authority, so a 403 from an action
 * still surfaces normally rather than being assumed impossible. Below the governed list sits the
 * pre-existing Bill-Section reconciliation tool (LegacyTdsReconciliationPanel) for months the governed
 * workflow has never touched.
 */
export function SalaryTdsReviewTab() {
  const { hasPermission } = useAuth()
  const { show } = useToast()
  const queryClient = useQueryClient()
  const { selection, setSelection } = useTdsWorkspace()

  const canPrepare = hasPermission('TDS_SALARY_PREPARE')
  const canApprove = hasPermission('TDS_SALARY_APPROVE')
  const canReopen = hasPermission('TDS_SALARY_REOPEN')

  const [prepareTarget, setPrepareTarget] = useState<SalaryTdsBatchEntryRow | null>(null)
  const [adjustedAmount, setAdjustedAmount] = useState('')
  const [prepareReason, setPrepareReason] = useState('')
  const [reopenTarget, setReopenTarget] = useState<SalaryTdsBatchEntryRow | null>(null)
  const [reopenReason, setReopenReason] = useState('')
  const [expandedEntryId, setExpandedEntryId] = useState<number | null>(null)
  const [showLegacyPanel, setShowLegacyPanel] = useState(false)

  const batchesQuery = useQuery({
    queryKey: ['tds-workspace-batches'],
    queryFn: async () => (await apiClient.get<Page<PayrollBatchResponse>>('/v1/payroll/batches', { params: { size: 100 } })).data.content,
  })
  const batches = batchesQuery.data ?? []
  const batchId = selection.batchId

  const entriesQuery = useQuery({
    queryKey: ['tds-workspace-salary-entries', batchId],
    queryFn: async () => (await apiClient.get<SalaryTdsEntriesResponse>(`/v1/tds-workspace/salary-review/batches/${batchId}/entries`)).data,
    enabled: batchId != null,
  })

  function invalidateEntries() {
    queryClient.invalidateQueries({ queryKey: ['tds-workspace-salary-entries', batchId] })
  }

  const prepareMutation = useMutation({
    mutationFn: async () => {
      const row = prepareTarget!
      const body = adjustedAmount.trim() === '' ? {} : { adjustedAmount: Number(adjustedAmount), reason: prepareReason }
      return (await apiClient.post(`/v1/tds-workspace/salary-review/batches/${batchId}/employees/${row.employeeId}/prepare`, body)).data
    },
    onSuccess: () => {
      show({ tone: 'success', message: 'TDS entry prepared.' })
      setPrepareTarget(null)
      setAdjustedAmount('')
      setPrepareReason('')
      invalidateEntries()
    },
    onError: (error) => show({
      tone: 'error',
      message: isConflict(error)
        ? 'A calculation is currently in progress for this batch - try again shortly.'
        : describeApiError(error, 'Could not prepare this entry.'),
    }),
  })

  const confirmUnchangedMutation = useMutation({
    mutationFn: async () => (await apiClient.post<ConfirmUnchangedResponse>(`/v1/tds-workspace/salary-review/batches/${batchId}/confirm-unchanged`)).data,
    onSuccess: (result) => {
      show({ tone: 'success', message: `Confirmed ${result.confirmedCount} unchanged, skipped ${result.skippedCount}.` })
      invalidateEntries()
    },
    onError: (error) => show({
      tone: 'error',
      message: isConflict(error)
        ? 'A calculation is currently in progress for this batch - try again shortly.'
        : describeApiError(error, 'Could not confirm unchanged entries.'),
    }),
  })

  const approveMutation = useMutation({
    mutationFn: async (entryId: number) => (await apiClient.post(`/v1/tds-workspace/salary-review/entries/${entryId}/approve`)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Entry approved.' }); invalidateEntries() },
    onError: (error) => show({
      tone: 'error',
      message: isConflict(error)
        ? 'A calculation is currently in progress for this batch - try again shortly.'
        : describeApiError(error, 'Could not approve this entry.'),
    }),
  })

  const reopenMutation = useMutation({
    mutationFn: async () => (await apiClient.post(`/v1/tds-workspace/salary-review/entries/${reopenTarget!.entry!.id}/reopen`, { reason: reopenReason })).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'Entry reopened for revision.' })
      setReopenTarget(null)
      setReopenReason('')
      invalidateEntries()
    },
    onError: (error) => show({
      tone: 'error',
      message: isConflict(error)
        ? 'A calculation is currently in progress for this batch - try again shortly.'
        : describeApiError(error, 'Could not reopen this entry.'),
    }),
  })

  const adjustmentReasonValid = adjustedAmount.trim() === '' || prepareReason.trim().length >= MIN_REASON_LENGTH
  const reopenReasonValid = reopenReason.trim().length >= MIN_REASON_LENGTH
  const unpreparedCount = (entriesQuery.data?.rows ?? []).filter((r) => !r.entry).length

  return (
    <div className="space-y-6">
      <Card>
        <div className="flex flex-wrap items-end gap-3">
          <div className="min-w-[16rem]">
            <label className="mb-1 block text-xs font-medium text-slate-600">Payroll Batch</label>
            <select
              value={batchId ?? ''}
              onChange={(e) => setSelection({ batchId: e.target.value ? Number(e.target.value) : null })}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            >
              <option value="">Select a batch...</option>
              {batches.map((b) => (
                <option key={b.id} value={b.id}>{b.batchNo} · {b.financialYear} · {b.status}</option>
              ))}
            </select>
          </div>
        </div>
      </Card>

      {batchId == null && <EmptyState message="Select a payroll batch above to review its Salary TDS entries." />}

      {batchId != null && entriesQuery.isLoading && <LoadingState label="Loading Salary TDS entries..." />}
      {batchId != null && entriesQuery.isError && (
        isConflict(entriesQuery.error)
          ? <ErrorState message="A calculation is currently in progress for this batch - try again shortly." retry={entriesQuery.refetch} />
          : <ErrorState message={describeApiError(entriesQuery.error, 'Could not load Salary TDS entries.')} retry={entriesQuery.refetch} />
      )}

      {entriesQuery.data && (
        <Card>
          <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
            <div>
              <h2 className="text-sm font-semibold text-slate-700">Batch run #{entriesQuery.data.batchRunVersion} · {entriesQuery.data.batchStatus}</h2>
              <p className="text-xs text-slate-500">{entriesQuery.data.rows.length} employee(s) in this run · {unpreparedCount} not yet prepared</p>
            </div>
            {canPrepare && unpreparedCount > 0 && (
              <PrimaryButton onClick={() => confirmUnchangedMutation.mutate()} disabled={confirmUnchangedMutation.isPending}>
                Confirm unchanged TDS ({unpreparedCount})
              </PrimaryButton>
            )}
          </div>

          <table className="w-full text-xs">
            <thead className="text-slate-500">
              <tr>
                <th className="pb-1 text-left">Employee</th>
                <th className="pb-1 text-left">Regime</th>
                <th className="pb-1 text-right">Calculated TDS</th>
                <th className="pb-1 text-right">Final TDS</th>
                <th className="pb-1 text-left">Status</th>
                <th className="pb-1 text-left">Prepared / Approved by</th>
                <th className="pb-1 text-left" />
              </tr>
            </thead>
            <tbody>
              {entriesQuery.data.rows.map((row) => (
                <Fragment key={row.employeeId}>
                  <tr className="border-t border-slate-100">
                    <td className="py-1.5">{row.employeeName} <span className="text-slate-400">({row.employeeCode})</span></td>
                    <td className="py-1.5">{row.entry ? `${row.entry.regime}${row.entry.defaultRegime ? ' (default)' : ''}` : '—'}</td>
                    <td className="py-1.5 text-right tabular-nums">{row.entry ? row.entry.calculatedTds.toFixed(2) : '—'}</td>
                    <td className="py-1.5 text-right tabular-nums font-medium">{row.entry ? row.entry.finalTds.toFixed(2) : '—'}</td>
                    <td className="py-1.5">{statusBadge(row)}</td>
                    <td className="py-1.5 text-slate-500">
                      {row.entry?.preparedByName ?? '—'}{row.entry?.approvedByName ? ` / ${row.entry.approvedByName}` : ''}
                    </td>
                    <td className="py-1.5 text-right">
                      <div className="flex justify-end gap-2">
                        {canPrepare && row.entry?.status !== 'APPROVED' && (
                          <button type="button" onClick={() => { setPrepareTarget(row); setAdjustedAmount(''); setPrepareReason('') }} className="text-[11px] font-medium text-brand-forest underline">
                            {row.entry ? 'Re-prepare' : 'Prepare'}
                          </button>
                        )}
                        {canApprove && row.entry?.status === 'PREPARED' && (
                          <button type="button" onClick={() => approveMutation.mutate(row.entry!.id)} disabled={approveMutation.isPending} className="text-[11px] font-medium text-emerald-700 underline">
                            Approve
                          </button>
                        )}
                        {canReopen && row.entry?.status === 'APPROVED' && (
                          <button type="button" onClick={() => { setReopenTarget(row); setReopenReason('') }} className="text-[11px] font-medium text-rose-600 underline">
                            Reopen
                          </button>
                        )}
                        {row.entry && (
                          <button type="button" onClick={() => setExpandedEntryId(expandedEntryId === row.entry!.id ? null : row.entry!.id)} className="text-[11px] font-medium text-slate-500 underline">
                            Audit
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                  {row.entry && expandedEntryId === row.entry.id && (
                    <tr>
                      <td colSpan={7} className="bg-slate-50 px-2 py-2"><AuditTrail entryId={row.entry.id} /></td>
                    </tr>
                  )}
                </Fragment>
              ))}
            </tbody>
          </table>
        </Card>
      )}

      {prepareTarget && (
        <Card className="border-amber-300 bg-amber-50">
          <h2 className="mb-2 flex items-center gap-2 text-sm font-semibold text-slate-700">
            <AlertTriangle size={16} /> {prepareTarget.entry ? 'Re-prepare' : 'Prepare'} TDS for {prepareTarget.employeeName}
          </h2>
          <p className="mb-3 text-xs text-slate-600">Leave the amount blank to accept the calculated TDS as-is; FIN_DISB_ADMIN may approve their own prepared entries.</p>
          <div className="mb-3 grid gap-3 sm:grid-cols-2">
            <div>
              <label htmlFor="salary-tds-adjusted-amount" className="mb-1 block text-xs font-medium text-slate-600">Adjusted Amount (₹, optional)</label>
              <input
                id="salary-tds-adjusted-amount"
                type="number"
                value={adjustedAmount}
                onChange={(e) => setAdjustedAmount(e.target.value)}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label htmlFor="salary-tds-prepare-reason" className="mb-1 block text-xs font-medium text-slate-600">Reason (required if adjusting, minimum {MIN_REASON_LENGTH} characters)</label>
              <input
                id="salary-tds-prepare-reason"
                type="text"
                value={prepareReason}
                onChange={(e) => setPrepareReason(e.target.value)}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
              {!adjustmentReasonValid && <p className="mt-1 text-[11px] text-rose-600">Reason is required and must be at least {MIN_REASON_LENGTH} characters when adjusting the amount.</p>}
            </div>
          </div>
          <div className="flex gap-2">
            <PrimaryButton onClick={() => prepareMutation.mutate()} disabled={!adjustmentReasonValid || prepareMutation.isPending}>
              <CheckCircle2 size={14} /> Save
            </PrimaryButton>
            <SecondaryButton onClick={() => setPrepareTarget(null)}>Cancel</SecondaryButton>
          </div>
        </Card>
      )}

      {reopenTarget && (
        <Card className="border-rose-300 bg-rose-50">
          <h2 className="mb-2 flex items-center gap-2 text-sm font-semibold text-slate-700">
            <Lock size={16} /> Reopen {reopenTarget.employeeName}'s approved entry
          </h2>
          <div className="mb-3">
            <label htmlFor="salary-tds-reopen-reason" className="mb-1 block text-xs font-medium text-slate-600">Reason (required, minimum {MIN_REASON_LENGTH} characters)</label>
            <input
              id="salary-tds-reopen-reason"
              type="text"
              value={reopenReason}
              onChange={(e) => setReopenReason(e.target.value)}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
            {!reopenReasonValid && reopenReason.length > 0 && <p className="mt-1 text-[11px] text-rose-600">Reason is too short.</p>}
          </div>
          <div className="flex gap-2">
            <PrimaryButton onClick={() => reopenMutation.mutate()} disabled={!reopenReasonValid || reopenMutation.isPending}>
              <RotateCcw size={14} /> Confirm Reopen
            </PrimaryButton>
            <SecondaryButton onClick={() => setReopenTarget(null)}>Dismiss</SecondaryButton>
          </div>
        </Card>
      )}

      <Card>
        <button type="button" onClick={() => setShowLegacyPanel((v) => !v)} className="flex w-full items-center gap-2 text-left text-sm font-semibold text-slate-700">
          <History size={16} /> Historical / Bill-Section reconciliation {showLegacyPanel ? '(hide)' : '(show)'}
        </button>
        <p className="mt-1 text-xs text-slate-500">For months the governed Salary TDS Review workflow above has never touched. Once a governed entry exists for a month, this tool is locked for it.</p>
        {showLegacyPanel && <div className="mt-4"><LegacyTdsReconciliationPanel /></div>}
      </Card>
    </div>
  )
}
