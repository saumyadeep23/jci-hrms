import { useState } from 'react'
import { useAuth } from '../../../auth/AuthContext'
import { PayeeVerificationPanel } from '../PayeeVerificationPanel'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { useToast } from '../../../components/common/ToastProvider'
import { describeApiError } from '../../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../../../components/common/ui'
import { BATCH_STATUS_LABELS, ITEM_STATUS_TONE, SOURCE_TYPE_LABELS, type BatchResponse, type ItemResponse, type RemittancePaymentMethod } from '../types'
import { useRemittanceWorkspace } from '../RemittanceWorkspaceContext'

const PAYMENT_METHODS: RemittancePaymentMethod[] = ['NEFT', 'RTGS', 'CHEQUE', 'MANUAL']
type OfficeChoices = { allJci: boolean; offices: { id: number; label: string }[] }

/** Maker's workbench: create a draft batch, review items added from Ready for Payment, verify beneficiary details, remove a mistaken item, and submit for independent authorization. */
export function PaymentPreparationTab() {
  const { hasPermission } = useAuth()
  return <div className="space-y-5"><PayeeVerificationPanel />{hasPermission('REMITTANCE_PREPARE') && <PaymentBatchPreparation />}</div>
}

function PaymentBatchPreparation() {
  const { show } = useToast()
  const queryClient = useQueryClient()
  const { selection, setSelection } = useRemittanceWorkspace()

  const [officeId, setOfficeId] = useState<number | ''>('')
  const [paymentMethod, setPaymentMethod] = useState<RemittancePaymentMethod>('NEFT')

  const officesQuery = useQuery({
    queryKey: ['remittance-regional-offices'],
    queryFn: async () => (await apiClient.get<OfficeChoices>('/v1/remittance/lookups/offices')).data,
  })
  const canCreateBatch = officesQuery.isSuccess && (officeId !== ''
    ? officesQuery.data.offices.some((office) => office.id === officeId)
    : officesQuery.data.allJci)

  const batchesQuery = useQuery({
    queryKey: ['remittance-batches'],
    queryFn: async () => (await apiClient.get<BatchResponse[]>('/v1/remittance/batches')).data,
  })
  const draftBatches = (batchesQuery.data ?? []).filter((b) => b.status === 'DRAFT' || b.status === 'RETURNED')

  const itemsQuery = useQuery({
    queryKey: ['remittance-batch-items', selection.batchId],
    queryFn: async () => (await apiClient.get<ItemResponse[]>(`/v1/remittance/batches/${selection.batchId}/items`)).data,
    enabled: selection.batchId != null,
  })

  const createBatchMutation = useMutation({
    mutationFn: async () => (await apiClient.post<BatchResponse>('/v1/remittance/batches', { officeId: officeId || null, paymentMethod })).data,
    onSuccess: (batch) => {
      show({ tone: 'success', message: `Draft batch ${batch.batchNo} created.` })
      setSelection({ batchId: batch.id })
      queryClient.invalidateQueries({ queryKey: ['remittance-batches'] })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not create the batch.') }),
  })

  const removeItemMutation = useMutation({
    mutationFn: async (itemId: number) => apiClient.delete(`/v1/remittance/items/${itemId}`),
    onSuccess: () => {
      show({ tone: 'success', message: 'Item removed from the batch.' })
      queryClient.invalidateQueries({ queryKey: ['remittance-batch-items', selection.batchId] })
      queryClient.invalidateQueries({ queryKey: ['remittance-ready-for-payment'] })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not remove this item.') }),
  })

  const submitMutation = useMutation({
    mutationFn: async () => (await apiClient.post<BatchResponse>(`/v1/remittance/batches/${selection.batchId}/submit`)).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'Submitted for authorization.' })
      queryClient.invalidateQueries({ queryKey: ['remittance-batches'] })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not submit this batch for authorization.') }),
  })

  const currentBatch = draftBatches.find((b) => b.id === selection.batchId) ?? null;
  const items = itemsQuery.data ?? []
  const allocatedCount = items.filter((i) => i.status === 'ALLOCATED').length

  return (
    <div className="space-y-4">
      <Card>
        <h2 className="mb-3 text-sm font-semibold text-slate-700">Create a new draft batch</h2>
        <div className="flex flex-wrap items-end gap-3">
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Office</label>
            <select disabled={!officesQuery.isSuccess} value={officeId} onChange={(e) => setOfficeId(e.target.value ? Number(e.target.value) : '')} className="min-w-[14rem] rounded-md border border-slate-300 px-3 py-2 text-sm">
              <option value="">{officesQuery.data?.allJci ? 'All authorized offices' : 'Select an authorized office'}</option>
              {(officesQuery.data?.offices ?? []).map((o) => <option key={o.id} value={o.id}>{o.label}</option>)}
            </select>
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Payment method</label>
            <select value={paymentMethod} onChange={(e) => setPaymentMethod(e.target.value as RemittancePaymentMethod)} className="rounded-md border border-slate-300 px-3 py-2 text-sm">
              {PAYMENT_METHODS.map((m) => <option key={m} value={m}>{m}</option>)}
            </select>
          </div>
          <PrimaryButton onClick={() => createBatchMutation.mutate()} disabled={!canCreateBatch || createBatchMutation.isPending}>Create draft batch</PrimaryButton>
        </div>
        {officesQuery.isLoading && <LoadingState label="Loading authorized offices..." />}
        {officesQuery.isError && <ErrorState message={describeApiError(officesQuery.error, 'Could not load authorized offices.')} retry={officesQuery.refetch} />}
        {officesQuery.isSuccess && !officesQuery.data.allJci && officesQuery.data.offices.length === 0 && <EmptyState message="Your role has no office scope for payment preparation. Contact your administrator." />}
      </Card>

      <Card>
        <h2 className="mb-3 text-sm font-semibold text-slate-700">My draft batches</h2>
        {batchesQuery.isLoading && <LoadingState label="Loading batches..." />}
        {batchesQuery.isError && <ErrorState message={describeApiError(batchesQuery.error, 'Could not load batches.')} retry={batchesQuery.refetch} />}
        {draftBatches.length === 0 ? (
          <EmptyState message="No draft batches yet - create one above." />
        ) : (
          <div className="flex flex-wrap gap-2">
            {draftBatches.map((b) => (
              <button
                key={b.id}
                type="button"
                onClick={() => setSelection({ batchId: b.id })}
                className={`rounded-md border px-3 py-1.5 text-xs ${selection.batchId === b.id ? 'border-brand-forest bg-brand-forest/10 font-medium' : 'border-slate-300'}`}
              >
                {b.batchNo} · {BATCH_STATUS_LABELS[b.status]} · ₹{b.totalAmount.toLocaleString('en-IN')}
              </button>
            ))}
          </div>
        )}
      </Card>

      {currentBatch && (
        <Card>
          <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
            <div>
              <h2 className="text-sm font-semibold text-slate-700">{currentBatch.batchNo} items</h2>
              <p className="text-xs text-slate-500">{items.length} item(s), total ₹{currentBatch.totalAmount.toLocaleString('en-IN')}</p>
            </div>
            <PrimaryButton onClick={() => submitMutation.mutate()} disabled={allocatedCount === 0 || submitMutation.isPending}>
              Submit for authorization ({allocatedCount})
            </PrimaryButton>
          </div>

          {itemsQuery.isLoading && <LoadingState label="Loading items..." />}
          {itemsQuery.isError && <ErrorState message={describeApiError(itemsQuery.error, 'Could not load items.')} retry={itemsQuery.refetch} />}
          {items.length === 0 ? (
            <EmptyState message="No items yet - add liabilities from the Ready for Payment tab." />
          ) : (
            <table className="w-full text-xs">
              <thead className="text-slate-500">
                <tr>
                  <th className="pb-1 text-left">Source</th>
                  <th className="pb-1 text-left">Employee</th>
                  <th className="pb-1 text-left">Beneficiary (masked)</th>
                  <th className="pb-1 text-right">Amount</th>
                  <th className="pb-1 text-left">Status</th>
                  <th className="pb-1 text-left" />
                </tr>
              </thead>
              <tbody>
                {items.map((item) => (
                  <tr key={item.id} className="border-t border-slate-100">
                    <td className="py-1.5">{SOURCE_TYPE_LABELS[item.sourceType]}</td>
                    <td className="py-1.5">{item.employeeName ?? '—'} {item.employeeCode ? <span className="text-slate-400">({item.employeeCode})</span> : null}</td>
                    <td className="py-1.5 text-slate-500">{item.beneficiaryAccountNoMasked ?? '—'} {item.beneficiaryIfsc ? `· ${item.beneficiaryIfsc}` : ''}</td>
                    <td className="py-1.5 text-right tabular-nums">₹{(item.amount ?? 0).toLocaleString('en-IN')}</td>
                    <td className="py-1.5"><Badge tone={ITEM_STATUS_TONE[item.status]}>{item.status}</Badge></td>
                    <td className="py-1.5 text-right">
                      {item.status === 'ALLOCATED' && (
                        <SecondaryButton onClick={() => removeItemMutation.mutate(item.id)} className="px-2 py-1 text-[11px]">Remove</SecondaryButton>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </Card>
      )}
    </div>
  )
}
