import { useMemo, useState } from 'react'
import { useMutation, useQueries, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { useToast } from '../../../components/common/ToastProvider'
import { describeApiError } from '../../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../../../components/common/ui'
import { ITEM_STATUS_TONE, SOURCE_TYPE_LABELS, type BatchResponse, type ExceptionResponse, type ItemResponse, type RemittanceOutcome } from '../types'

/** Evidence-backed reconciliation: record a bank outcome per item, resubmit an unchanged-instruction failure, retry a failed posting, and resolve duplicate-payment exceptions - never automatic. */
export function ReconciliationTab() {
  const { hasPermission } = useAuth()
  const { show } = useToast()
  const queryClient = useQueryClient()

  const [outcomeTarget, setOutcomeTarget] = useState<ItemResponse | null>(null)
  const [outcome, setOutcome] = useState<RemittanceOutcome>('SUCCESS')
  const [bankReference, setBankReference] = useState('')
  const [evidenceReference, setEvidenceReference] = useState('')
  const [reason, setReason] = useState('')

  const [exceptionTarget, setExceptionTarget] = useState<ExceptionResponse | null>(null)
  const [resolution, setResolution] = useState<'RESOLVED_SINGLE_PAYMENT' | 'RESOLVED_DOUBLE_PAYMENT'>('RESOLVED_SINGLE_PAYMENT')
  const [resolutionEvidence, setResolutionEvidence] = useState('')

  const batchesQuery = useQuery({
    queryKey: ['remittance-batches'],
    queryFn: async () => (await apiClient.get<BatchResponse[]>('/v1/remittance/batches')).data,
  })
  const relevantBatches = (batchesQuery.data ?? []).filter((b) => b.status === 'BANK_SUBMITTED' || b.status === 'PARTIALLY_COMPLETED')

  const itemsQueries = useQueries({
    queries: relevantBatches.map((b) => ({
      queryKey: ['remittance-batch-items', b.id],
      queryFn: async () => (await apiClient.get<ItemResponse[]>(`/v1/remittance/batches/${b.id}/items`)).data,
    })),
  })

  const exceptionsQuery = useQuery({
    queryKey: ['remittance-exceptions', 'OPEN'],
    queryFn: async () => (await apiClient.get<ExceptionResponse[]>('/v1/remittance/exceptions', { params: { status: 'OPEN' } })).data,
    enabled: hasPermission('REMITTANCE_RECONCILE'),
  })

  const items = useMemo(() => itemsQueries.flatMap((q) => q.data ?? []), [itemsQueries])
  const actionable = items.filter((i) => i.status === 'SUBMITTED' || i.status === 'FAILED' || i.postingStatus === 'POSTING_FAILED')

  function invalidateAll() {
    relevantBatches.forEach((b) => queryClient.invalidateQueries({ queryKey: ['remittance-batch-items', b.id] }))
    queryClient.invalidateQueries({ queryKey: ['remittance-batches'] })
    queryClient.invalidateQueries({ queryKey: ['remittance-exceptions', 'OPEN'] })
  }

  const outcomeMutation = useMutation({
    mutationFn: async () => (await apiClient.post<ItemResponse>(`/v1/remittance/items/${outcomeTarget!.id}/outcome`, {
      outcome, bankReferenceConfirmed: bankReference || null, evidenceReference: evidenceReference || null, reason: reason || null,
    })).data,
    onSuccess: (item) => {
      show({ tone: 'success', message: `Outcome recorded - item is now ${item.status}.` })
      setOutcomeTarget(null); setBankReference(''); setEvidenceReference(''); setReason('')
      invalidateAll()
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not record this outcome.') }),
  })

  const resubmitMutation = useMutation({
    mutationFn: async (itemId: number) => (await apiClient.post<ItemResponse>(`/v1/remittance/items/${itemId}/resubmit`)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Resubmitted with the unchanged instruction.' }); invalidateAll() },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not resubmit this item - it may need fresh preparation and authorization instead.') }),
  })

  const retryPostingMutation = useMutation({
    mutationFn: async (itemId: number) => (await apiClient.post<ItemResponse>(`/v1/remittance/items/${itemId}/posting-retry`)).data,
    onSuccess: (item) => { show({ tone: item.postingStatus === 'POSTED' ? 'success' : 'info', message: `Posting status: ${item.postingStatus}.` }); invalidateAll() },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not retry posting for this item.') }),
  })

  const releaseMutation = useMutation({
    mutationFn: async (itemId: number) => apiClient.post(`/v1/remittance/items/${itemId}/release`, { reason: 'Released by checker - abandoning this attempt' }),
    onSuccess: () => { show({ tone: 'success', message: 'Allocation released.' }); invalidateAll() },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not release this allocation.') }),
  })

  const resolveMutation = useMutation({
    mutationFn: async () => apiClient.post(`/v1/remittance/exceptions/${exceptionTarget!.id}/resolve`, { resolution, evidence: resolutionEvidence }),
    onSuccess: () => { show({ tone: 'success', message: 'Exception resolved.' }); setExceptionTarget(null); setResolutionEvidence(''); invalidateAll() },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not resolve this exception.') }),
  })

  if (batchesQuery.isLoading) return <LoadingState label="Loading items awaiting reconciliation..." />
  if (batchesQuery.isError) return <ErrorState message={describeApiError(batchesQuery.error, 'Could not load batches.')} retry={batchesQuery.refetch} />

  return (
    <div className="space-y-4">
      {(exceptionsQuery.data?.length ?? 0) > 0 && (
        <Card className="border-rose-300 bg-rose-50">
          <h2 className="mb-2 text-sm font-semibold text-rose-700">Open duplicate-payment exceptions - these liabilities are frozen until resolved</h2>
          <ul className="space-y-2 text-xs">
            {exceptionsQuery.data!.map((ex) => (
              <li key={ex.id} className="flex items-center justify-between gap-2 rounded-md border border-rose-200 bg-white p-2">
                <span>{SOURCE_TYPE_LABELS[ex.sourceType]} #{ex.sourceId} · detected {ex.detectedAt ? new Date(ex.detectedAt).toLocaleString() : '—'}</span>
                {hasPermission('REMITTANCE_REVERSE') && (
                  <SecondaryButton onClick={() => setExceptionTarget(ex)} className="px-2 py-1 text-[11px]">Resolve</SecondaryButton>
                )}
              </li>
            ))}
          </ul>
        </Card>
      )}

      <Card>
        <h2 className="mb-3 text-sm font-semibold text-slate-700">Items awaiting reconciliation or posting retry</h2>
        {actionable.length === 0 ? (
          <EmptyState message="Nothing awaiting reconciliation." />
        ) : (
          <table className="w-full text-xs">
            <thead className="text-slate-500">
              <tr>
                <th className="pb-1 text-left">Source</th>
                <th className="pb-1 text-left">Employee</th>
                <th className="pb-1 text-right">Amount</th>
                <th className="pb-1 text-left">Status</th>
                <th className="pb-1 text-left">Posting</th>
                <th className="pb-1 text-left" />
              </tr>
            </thead>
            <tbody>
              {actionable.map((item) => (
                <tr key={item.id} className="border-t border-slate-100">
                  <td className="py-1.5">{SOURCE_TYPE_LABELS[item.sourceType]}</td>
                  <td className="py-1.5">{item.employeeName ?? '—'}</td>
                  <td className="py-1.5 text-right tabular-nums">₹{(item.amount ?? 0).toLocaleString('en-IN')}</td>
                  <td className="py-1.5">
                    <Badge tone={ITEM_STATUS_TONE[item.status]}>{item.status}</Badge>
                    {item.underInvestigation && <Badge tone="danger" className="ml-1">Under investigation</Badge>}
                  </td>
                  <td className="py-1.5">
                    {item.postingStatus === 'POSTING_FAILED' ? <Badge tone="danger">{item.postingError ?? 'Posting failed'}</Badge> : item.postingStatus}
                  </td>
                  <td className="py-1.5 text-right">
                    <div className="flex justify-end gap-2">
                      {hasPermission('REMITTANCE_RECONCILE') && item.status === 'SUBMITTED' && !item.underInvestigation && (
                        <SecondaryButton onClick={() => { setOutcomeTarget(item); setOutcome('SUCCESS'); setBankReference(''); setEvidenceReference(''); setReason('') }} className="px-2 py-1 text-[11px]">
                          Record outcome
                        </SecondaryButton>
                      )}
                      {hasPermission('REMITTANCE_RECONCILE') && item.status === 'FAILED' && !item.underInvestigation && (
                        <SecondaryButton onClick={() => resubmitMutation.mutate(item.id)} className="px-2 py-1 text-[11px]">Resubmit</SecondaryButton>
                      )}
                      {hasPermission('REMITTANCE_RECONCILE') && item.postingStatus === 'POSTING_FAILED' && (
                        <SecondaryButton onClick={() => retryPostingMutation.mutate(item.id)} className="px-2 py-1 text-[11px]">Retry posting</SecondaryButton>
                      )}
                      {hasPermission('REMITTANCE_REVERSE') && item.status === 'FAILED' && !item.underInvestigation && (
                        <SecondaryButton onClick={() => releaseMutation.mutate(item.id)} className="px-2 py-1 text-[11px]">Release</SecondaryButton>
                      )}
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </Card>

      {outcomeTarget && (
        <Card className="border-brand-forest/40 bg-brand-forest/5">
          <h2 className="mb-2 text-sm font-semibold text-slate-700">Record bank outcome for {outcomeTarget.employeeName ?? `item #${outcomeTarget.id}`}</h2>
          <div className="mb-3 grid gap-3 sm:grid-cols-2">
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Outcome</label>
              <select value={outcome} onChange={(e) => setOutcome(e.target.value as RemittanceOutcome)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm">
                <option value="SUCCESS">Success</option>
                <option value="FAILURE">Failure</option>
                <option value="UNKNOWN">Unknown / pending</option>
              </select>
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Bank reference confirmed</label>
              <input value={bankReference} onChange={(e) => setBankReference(e.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
            </div>
            <div className="sm:col-span-2">
              <label className="mb-1 block text-xs font-medium text-slate-600">Evidence reference {outcome !== 'UNKNOWN' && '(required - bank confirmation/rejection reference or statement line)'}</label>
              <input value={evidenceReference} onChange={(e) => setEvidenceReference(e.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
            </div>
            <div className="sm:col-span-2">
              <label className="mb-1 block text-xs font-medium text-slate-600">Reason / remarks (optional)</label>
              <input value={reason} onChange={(e) => setReason(e.target.value)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
            </div>
          </div>
          <div className="flex gap-2">
            <PrimaryButton onClick={() => outcomeMutation.mutate()} disabled={(outcome !== 'UNKNOWN' && evidenceReference.trim() === '') || outcomeMutation.isPending}>
              Confirm outcome
            </PrimaryButton>
            <SecondaryButton onClick={() => setOutcomeTarget(null)}>Cancel</SecondaryButton>
          </div>
        </Card>
      )}

      {exceptionTarget && (
        <Card className="border-rose-300 bg-rose-50">
          <h2 className="mb-2 text-sm font-semibold text-rose-700">Resolve duplicate-payment exception #{exceptionTarget.id}</h2>
          <div className="mb-3">
            <label className="mb-1 block text-xs font-medium text-slate-600">Resolution</label>
            <select value={resolution} onChange={(e) => setResolution(e.target.value as typeof resolution)} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm">
              <option value="RESOLVED_SINGLE_PAYMENT">Single payment - the late event was erroneous/duplicate notification</option>
              <option value="RESOLVED_DOUBLE_PAYMENT">Confirmed double payment - a real second payment occurred</option>
            </select>
          </div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Evidence (required)</label>
          <input value={resolutionEvidence} onChange={(e) => setResolutionEvidence(e.target.value)} className="mb-3 w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
          <div className="flex gap-2">
            <PrimaryButton onClick={() => resolveMutation.mutate()} disabled={resolutionEvidence.trim().length === 0 || resolveMutation.isPending}>Confirm resolution</PrimaryButton>
            <SecondaryButton onClick={() => setExceptionTarget(null)}>Cancel</SecondaryButton>
          </div>
        </Card>
      )}
    </div>
  )
}
