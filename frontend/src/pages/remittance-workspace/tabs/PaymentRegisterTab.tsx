import { Fragment, useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { describeApiError } from '../../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState } from '../../../components/common/ui'
import { BATCH_STATUS_LABELS, ITEM_STATUS_TONE, SOURCE_TYPE_LABELS, type BatchResponse, type ItemResponse } from '../types'

function batchTone(status: BatchResponse['status']): 'neutral' | 'success' | 'warning' | 'danger' {
  if (status === 'COMPLETED') return 'success'
  if (status === 'PARTIALLY_COMPLETED' || status === 'RETURNED') return 'warning'
  if (status === 'CANCELLED') return 'danger'
  return 'neutral'
}

/** Searchable payment history across every batch in scope - always masked (REMITTANCE_VIEW only); drills down into each batch's items for the full source/beneficiary/outcome trail. */
export function PaymentRegisterTab() {
  const { hasPermission } = useAuth()
  const [search, setSearch] = useState('')
  const [expandedBatchId, setExpandedBatchId] = useState<number | null>(null)

  const batchesQuery = useQuery({
    queryKey: ['remittance-batches'],
    queryFn: async () => (await apiClient.get<BatchResponse[]>('/v1/remittance/batches')).data,
  })

  const itemsQuery = useQuery({
    queryKey: ['remittance-batch-items', expandedBatchId],
    queryFn: async () => (await apiClient.get<ItemResponse[]>(`/v1/remittance/batches/${expandedBatchId}/items`)).data,
    enabled: expandedBatchId != null,
  })

  const filtered = useMemo(() => {
    const rows = batchesQuery.data ?? []
    if (!search.trim()) return rows
    const q = search.trim().toLowerCase()
    return rows.filter((b) => b.batchNo.toLowerCase().includes(q) || (b.officeName ?? '').toLowerCase().includes(q) || (b.bankAdviceReference ?? '').toLowerCase().includes(q))
  }, [batchesQuery.data, search])

  function downloadRegisterCsv() {
    const header = 'batchNo,office,status,paymentMethod,totalAmount,bankAdviceReference\n'
    const body = filtered.map((b) => [b.batchNo, b.officeName ?? 'ALL_JCI', b.status, b.paymentMethod, b.totalAmount, b.bankAdviceReference ?? ''].join(',')).join('\n')
    const blob = new Blob([header + body], { type: 'text/csv' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = 'payment-register.csv'
    a.click()
    URL.revokeObjectURL(url)
  }

  if (batchesQuery.isLoading) return <LoadingState label="Loading payment register..." />
  if (batchesQuery.isError) return <ErrorState message={describeApiError(batchesQuery.error, 'Could not load the payment register.')} retry={batchesQuery.refetch} />

  return (
    <div className="space-y-4">
      <Card>
        <div className="flex flex-wrap items-end justify-between gap-3">
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Search (batch no., office, advice reference)</label>
            <input value={search} onChange={(e) => setSearch(e.target.value)} className="min-w-[16rem] rounded-md border border-slate-300 px-3 py-2 text-sm" />
          </div>
          <button type="button" onClick={downloadRegisterCsv} className="rounded-md border border-slate-300 bg-white px-3 py-2 text-xs font-medium text-slate-700 hover:bg-slate-50">
            Download register (masked, CSV)
          </button>
        </div>
      </Card>

      {filtered.length === 0 ? (
        <EmptyState message="No batches match your search." />
      ) : (
        <Card>
          <table className="w-full text-xs">
            <thead className="text-slate-500">
              <tr>
                <th className="pb-1 text-left">Batch</th>
                <th className="pb-1 text-left">Office</th>
                <th className="pb-1 text-left">Status</th>
                <th className="pb-1 text-left">Method</th>
                <th className="pb-1 text-right">Amount</th>
                <th className="pb-1 text-left">Advice ref.</th>
                <th className="pb-1 text-left" />
              </tr>
            </thead>
            <tbody>
              {filtered.map((b) => (
                <Fragment key={b.id}>
                  <tr className="border-t border-slate-100">
                    <td className="py-1.5">{b.batchNo}</td>
                    <td className="py-1.5">{b.officeName ?? 'ALL_JCI'}</td>
                    <td className="py-1.5"><Badge tone={batchTone(b.status)}>{BATCH_STATUS_LABELS[b.status]}</Badge></td>
                    <td className="py-1.5">{b.paymentMethod}</td>
                    <td className="py-1.5 text-right tabular-nums">₹{b.totalAmount.toLocaleString('en-IN')}</td>
                    <td className="py-1.5 text-slate-500">{b.bankAdviceReference ?? '—'}</td>
                    <td className="py-1.5 text-right">
                      <button type="button" onClick={() => setExpandedBatchId(expandedBatchId === b.id ? null : b.id)} className="text-[11px] font-medium text-brand-forest underline">
                        {expandedBatchId === b.id ? 'Hide' : 'Details'}
                      </button>
                    </td>
                  </tr>
                  {expandedBatchId === b.id && (
                    <tr>
                      <td colSpan={7} className="bg-slate-50 px-2 py-2">
                        {itemsQuery.isLoading && <LoadingState label="Loading items..." />}
                        {itemsQuery.isError && <ErrorState message={describeApiError(itemsQuery.error, 'Could not load items.')} />}
                        {itemsQuery.data && itemsQuery.data.length === 0 && <EmptyState message="No items." />}
                        {itemsQuery.data && itemsQuery.data.length > 0 && (
                          <table className="w-full text-xs">
                            <thead className="text-slate-500">
                              <tr>
                                <th className="pb-1 text-left">Source</th>
                                <th className="pb-1 text-left">Employee</th>
                                <th className="pb-1 text-left">Beneficiary {hasPermission('REMITTANCE_BANK_DETAIL_UNMASK') ? '' : '(masked)'}</th>
                                <th className="pb-1 text-right">Amount</th>
                                <th className="pb-1 text-left">Status</th>
                              </tr>
                            </thead>
                            <tbody>
                              {itemsQuery.data.map((item) => (
                                <tr key={item.id} className="border-t border-slate-200">
                                  <td className="py-1">{SOURCE_TYPE_LABELS[item.sourceType]}</td>
                                  <td className="py-1">{item.employeeName ?? '—'}</td>
                                  <td className="py-1 text-slate-500">{item.beneficiaryAccountNoMasked ?? '—'} · {item.beneficiaryIfsc ?? ''}</td>
                                  <td className="py-1 text-right tabular-nums">₹{(item.amount ?? 0).toLocaleString('en-IN')}</td>
                                  <td className="py-1"><Badge tone={ITEM_STATUS_TONE[item.status]}>{item.status}</Badge></td>
                                </tr>
                              ))}
                            </tbody>
                          </table>
                        )}
                      </td>
                    </tr>
                  )}
                </Fragment>
              ))}
            </tbody>
          </table>
        </Card>
      )}
    </div>
  )
}
