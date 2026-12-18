import { useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { useToast } from '../../../components/common/ToastProvider'
import { describeApiError } from '../../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, SecondaryButton } from '../../../components/common/ui'
import { SOURCE_TYPE_LABELS, type ReadyItem, type RemittanceSourceType } from '../types'
import { useRemittanceWorkspace } from '../RemittanceWorkspaceContext'

/** Filterable, read-only list of liabilities eligible for payment - office/region/HO/ALL_JCI scope is enforced server-side; filters here are further client-side narrowing only. */
export function ReadyForPaymentTab() {
  const { hasPermission } = useAuth()
  const { show } = useToast()
  const queryClient = useQueryClient()
  const { selection } = useRemittanceWorkspace()

  const [sourceFilter, setSourceFilter] = useState<RemittanceSourceType | ''>('')
  const [search, setSearch] = useState('')

  const readyQuery = useQuery({
    queryKey: ['remittance-ready-for-payment'],
    queryFn: async () => (await apiClient.get<ReadyItem[]>('/v1/remittance/ready-for-payment')).data,
  })

  const addMutation = useMutation({
    mutationFn: async (row: ReadyItem) =>
      (await apiClient.post(`/v1/remittance/batches/${selection.batchId}/items`, { sourceType: row.sourceType, sourceId: row.sourceId })).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'Added to the current draft batch.' })
      queryClient.invalidateQueries({ queryKey: ['remittance-ready-for-payment'] })
      queryClient.invalidateQueries({ queryKey: ['remittance-batch-items', selection.batchId] })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not add this liability to the batch.') }),
  })

  const filtered = useMemo(() => {
    const rows = readyQuery.data ?? []
    return rows.filter((r) => {
      if (sourceFilter && r.sourceType !== sourceFilter) return false
      if (search.trim()) {
        const q = search.trim().toLowerCase()
        if (!r.employeeName.toLowerCase().includes(q) && !r.employeeCode.toLowerCase().includes(q)) return false
      }
      return true
    })
  }, [readyQuery.data, sourceFilter, search])

  if (readyQuery.isLoading) return <LoadingState label="Loading ready-for-payment liabilities..." />
  if (readyQuery.isError) return <ErrorState message={describeApiError(readyQuery.error, 'Could not load liabilities.')} retry={readyQuery.refetch} />

  return (
    <div className="space-y-4">
      <p className="text-sm text-slate-600">Sanctioned claim payments awaiting payee checks are listed in Payment Preparation. {hasPermission('REMITTANCE_PREPARE') && <a className="font-medium underline" href="/remittance-workspace?tab=preparation">Open payee verification</a>}</p>
      <Card>
        <div className="flex flex-wrap items-end gap-3">
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Source</label>
            <select value={sourceFilter} onChange={(e) => setSourceFilter(e.target.value as RemittanceSourceType | '')} className="rounded-md border border-slate-300 px-3 py-2 text-sm">
              <option value="">All sources</option>
              {Object.entries(SOURCE_TYPE_LABELS).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
            </select>
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Employee name/code</label>
            <input value={search} onChange={(e) => setSearch(e.target.value)} className="rounded-md border border-slate-300 px-3 py-2 text-sm" placeholder="Search..." />
          </div>
          {!selection.batchId && hasPermission('REMITTANCE_PREPARE') && (
            <p className="text-xs text-amber-700">Select or create a draft batch in Payment Preparation to start adding items.</p>
          )}
        </div>
      </Card>

      {filtered.length === 0 ? (
        <EmptyState message="No eligible liabilities match your filters." />
      ) : (
        <Card>
          <table className="w-full text-xs">
            <thead className="text-slate-500">
              <tr>
                <th className="pb-1 text-left">Source</th>
                <th className="pb-1 text-left">Employee</th>
                <th className="pb-1 text-left">Status</th>
                <th className="pb-1 text-right">Amount</th>
                <th className="pb-1 text-left" />
              </tr>
            </thead>
            <tbody>
              {filtered.map((row) => (
                <tr key={`${row.sourceType}:${row.sourceId}`} className="border-t border-slate-100">
                  <td className="py-1.5"><Badge tone="neutral">{SOURCE_TYPE_LABELS[row.sourceType]}</Badge></td>
                  <td className="py-1.5">{row.employeeName} <span className="text-slate-400">({row.employeeCode})</span>{row.recipientName && <div>Payee: {row.recipientName}</div>}</td>
                  <td className="py-1.5 text-slate-500">{row.statusName}</td>
                  <td className="py-1.5 text-right tabular-nums font-medium">₹{row.amount.toLocaleString('en-IN', { maximumFractionDigits: 2 })}</td>
                  <td className="py-1.5 text-right">
                    {hasPermission('REMITTANCE_PREPARE') && selection.batchId && (
                      <SecondaryButton onClick={() => addMutation.mutate(row)} className="px-2 py-1 text-[11px]">
                        Add to batch
                      </SecondaryButton>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}
    </div>
  )
}
