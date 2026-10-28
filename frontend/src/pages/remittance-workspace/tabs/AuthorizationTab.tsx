import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { useToast } from '../../../components/common/ToastProvider'
import { describeApiError } from '../../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../../../components/common/ui'
import { BATCH_STATUS_LABELS, ITEM_STATUS_TONE, SOURCE_TYPE_LABELS, type BatchResponse, type ItemResponse } from '../types'

const DRIFT_PREFIX = 'REMITTANCE_INSTRUCTION_CHANGED_REQUIRES_REPREPARE'

function driftedItemId(message: string): number | null {
  if (!message.startsWith(DRIFT_PREFIX)) return null
  const match = message.match(/itemId=(\d+)/)
  return match ? Number(match[1]) : null
}

/**
 * Independent checker review. Maker != authorizer is enforced server-side (RemittanceService throws
 * FINANCIAL_APPROVAL_CONFLICT, surfaced here as a plain error) - this tab does not try to pre-filter
 * "my own batches" since who the maker was isn't meant to change what a checker sees, only who may act.
 */
export function AuthorizationTab() {
  const { hasPermission } = useAuth()
  const { show } = useToast()
  const queryClient = useQueryClient()

  const [returnTarget, setReturnTarget] = useState<BatchResponse | null>(null)
  const [returnReason, setReturnReason] = useState('')
  const [expandedBatchId, setExpandedBatchId] = useState<number | null>(null)
  const [driftItemId, setDriftItemId] = useState<number | null>(null)

  const batchesQuery = useQuery({
    queryKey: ['remittance-batches'],
    queryFn: async () => (await apiClient.get<BatchResponse[]>('/v1/remittance/batches')).data,
  })
  const pending = (batchesQuery.data ?? []).filter((b) => b.status === 'SUBMITTED_FOR_AUTHORIZATION' || b.status === 'AUTHORIZED')

  const itemsQuery = useQuery({
    queryKey: ['remittance-batch-items', expandedBatchId],
    queryFn: async () => (await apiClient.get<ItemResponse[]>(`/v1/remittance/batches/${expandedBatchId}/items`)).data,
    enabled: expandedBatchId != null,
  })

  function invalidate() {
    queryClient.invalidateQueries({ queryKey: ['remittance-batches'] })
    queryClient.invalidateQueries({ queryKey: ['remittance-batch-items', expandedBatchId] })
  }

  const authorizeMutation = useMutation({
    mutationFn: async (batchId: number) => (await apiClient.post<BatchResponse>(`/v1/remittance/batches/${batchId}/authorize`)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Batch authorized.' }); invalidate(); setDriftItemId(null) },
    onError: (error) => {
      const message = describeApiError(error, 'Could not authorize this batch.')
      const itemId = driftedItemId(message)
      if (itemId != null) {
        setDriftItemId(itemId)
        show({ tone: 'error', message: 'A material field changed since allocation - revise the flagged item before re-authorizing.' })
      } else {
        show({ tone: 'error', message })
      }
    },
  })

  const reviseMutation = useMutation({
    mutationFn: async (itemId: number) => (await apiClient.post(`/v1/remittance/items/${itemId}/revise`)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Instruction revised to the current values - re-submit and re-authorize.' }); setDriftItemId(null); invalidate() },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not revise this item.') }),
  })

  const returnMutation = useMutation({
    mutationFn: async () => {
      const batch = returnTarget!
      const path = batch.status === 'AUTHORIZED' ? 'return-authorized' : 'return'
      return (await apiClient.post<BatchResponse>(`/v1/remittance/batches/${batch.id}/${path}`, { reason: returnReason })).data
    },
    onSuccess: () => { show({ tone: 'success', message: 'Batch returned to the maker.' }); setReturnTarget(null); setReturnReason(''); invalidate() },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not return this batch.') }),
  })

  if (batchesQuery.isLoading) return <LoadingState label="Loading batches pending authorization..." />
  if (batchesQuery.isError) return <ErrorState message={describeApiError(batchesQuery.error, 'Could not load batches.')} retry={batchesQuery.refetch} />

  return (
    <div className="space-y-4">
      {pending.length === 0 ? (
        <EmptyState message="No batches awaiting authorization." />
      ) : (
        pending.map((batch) => (
          <Card key={batch.id}>
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div>
                <h2 className="text-sm font-semibold text-slate-700">{batch.batchNo} · {batch.officeName ?? 'ALL_JCI'}</h2>
                <p className="text-xs text-slate-500">
                  <Badge tone={batch.status === 'AUTHORIZED' ? 'success' : 'warning'}>{BATCH_STATUS_LABELS[batch.status]}</Badge>{' '}
                  ₹{batch.totalAmount.toLocaleString('en-IN')} · {batch.paymentMethod}
                </p>
              </div>
              <div className="flex gap-2">
                <SecondaryButton onClick={() => setExpandedBatchId(expandedBatchId === batch.id ? null : batch.id)}>
                  {expandedBatchId === batch.id ? 'Hide items' : 'Review items'}
                </SecondaryButton>
                {hasPermission('REMITTANCE_AUTHORIZE') && batch.status === 'SUBMITTED_FOR_AUTHORIZATION' && (
                  <>
                    <PrimaryButton onClick={() => authorizeMutation.mutate(batch.id)} disabled={authorizeMutation.isPending}>Authorize</PrimaryButton>
                    <SecondaryButton onClick={() => setReturnTarget(batch)}>Return</SecondaryButton>
                  </>
                )}
                {hasPermission('REMITTANCE_AUTHORIZE') && batch.status === 'AUTHORIZED' && (
                  <SecondaryButton onClick={() => setReturnTarget(batch)}>Return (material change)</SecondaryButton>
                )}
              </div>
            </div>

            {expandedBatchId === batch.id && (
              <div className="mt-3 border-t border-slate-100 pt-3">
                {itemsQuery.isLoading && <LoadingState label="Loading items..." />}
                {itemsQuery.isError && <ErrorState message={describeApiError(itemsQuery.error, 'Could not load items.')} />}
                <table className="w-full text-xs">
                  <thead className="text-slate-500">
                    <tr>
                      <th className="pb-1 text-left">Source</th>
                      <th className="pb-1 text-left">Employee</th>
                      <th className="pb-1 text-left">Beneficiary</th>
                      <th className="pb-1 text-right">Amount</th>
                      <th className="pb-1 text-left">Status</th>
                      <th className="pb-1 text-left" />
                    </tr>
                  </thead>
                  <tbody>
                    {(itemsQuery.data ?? []).map((item) => (
                      <tr key={item.id} className="border-t border-slate-100">
                        <td className="py-1.5">{SOURCE_TYPE_LABELS[item.sourceType]}</td>
                        <td className="py-1.5">{item.employeeName ?? '—'}</td>
                        <td className="py-1.5 text-slate-500">{item.beneficiaryAccountNoMasked ?? '—'} · {item.beneficiaryIfsc ?? ''}</td>
                        <td className="py-1.5 text-right tabular-nums">₹{(item.amount ?? 0).toLocaleString('en-IN')}</td>
                        <td className="py-1.5"><Badge tone={ITEM_STATUS_TONE[item.status]}>{item.status}</Badge></td>
                        <td className="py-1.5 text-right">
                          {driftItemId === item.id && hasPermission('REMITTANCE_PREPARE') && (
                            <SecondaryButton onClick={() => reviseMutation.mutate(item.id)} className="px-2 py-1 text-[11px] border-amber-400 text-amber-700">
                              Revise to current values
                            </SecondaryButton>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </Card>
        ))
      )}

      {returnTarget && (
        <Card className="border-amber-300 bg-amber-50">
          <h2 className="mb-2 text-sm font-semibold text-slate-700">Return {returnTarget.batchNo} to the maker</h2>
          <label className="mb-1 block text-xs font-medium text-slate-600">Reason (required)</label>
          <input value={returnReason} onChange={(e) => setReturnReason(e.target.value)} className="mb-3 w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
          <div className="flex gap-2">
            <PrimaryButton onClick={() => returnMutation.mutate()} disabled={returnReason.trim().length === 0 || returnMutation.isPending}>Confirm return</PrimaryButton>
            <SecondaryButton onClick={() => setReturnTarget(null)}>Cancel</SecondaryButton>
          </div>
        </Card>
      )}
    </div>
  )
}
