import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useToast } from '../../components/common/ToastProvider'
import { describeApiError } from '../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import type { ArrearBillBatchResponse, ArrearBillLineResponse, ArrearBillType, PaymentChannel } from '../../types/api'

const ARREAR_TYPES: ArrearBillType[] = ['PAY_FIXATION', 'PROMOTION', 'INCREMENT', 'PAY_REVISION', 'ATTENDANCE_LWP_CORRECTION', 'CLAIM_CORRECTION_TOPUP']

/**
 * Arrear Bill Ledger: manual-entry maker-checker ledger for arrear types with no automated
 * calculation engine elsewhere in this codebase. Bill Section enters the already-sanctioned
 * quantum from a source order; this page never computes an arrear amount itself.
 */
export function ArrearBillLedgerPage() {
  const queryClient = useQueryClient()
  const { show } = useToast()
  const [form, setForm] = useState({ arrearType: 'PAY_FIXATION' as ArrearBillType, sourceOrderRef: '', sourceOrderDate: '', retroPeriodFrom: '', retroPeriodTo: '' })
  const [selectedBatchId, setSelectedBatchId] = useState<number | null>(null)
  const [lineForm, setLineForm] = useState({
    employeeId: '', grossArrearAmount: '', cpfEmployerContributionArrear: '', npsEmployerContributionArrear: '',
    deductionsAmount: '', paymentMethod: 'BANK_TRANSFER', paymentChannel: 'SUPPLEMENTARY_BILL' as PaymentChannel,
  })

  const { data: batches, isLoading, isError } = useQuery({
    queryKey: ['arrear-bill-batches'],
    queryFn: async () => (await apiClient.get<ArrearBillBatchResponse[]>('/v1/claims-bill/arrears')).data,
  })

  const { data: lines } = useQuery({
    queryKey: ['arrear-bill-lines', selectedBatchId],
    queryFn: async () => (await apiClient.get<ArrearBillLineResponse[]>(`/v1/claims-bill/arrears/${selectedBatchId}/lines`)).data,
    enabled: selectedBatchId !== null,
  })

  const invalidate = () => {
    queryClient.invalidateQueries({ queryKey: ['arrear-bill-batches'] })
    queryClient.invalidateQueries({ queryKey: ['arrear-bill-lines', selectedBatchId] })
  }

  const createBatch = useMutation({
    mutationFn: async () =>
      (await apiClient.post<ArrearBillBatchResponse>('/v1/claims-bill/arrears', {
        arrearType: form.arrearType,
        sourceOrderRef: form.sourceOrderRef,
        sourceOrderDate: form.sourceOrderDate,
        retroPeriodFrom: form.retroPeriodFrom || null,
        retroPeriodTo: form.retroPeriodTo || null,
      })).data,
    onSuccess: () => { show({ tone: 'success', message: 'Arrear bill batch created.' }); invalidate() },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not create the batch.') }),
  })

  const addLine = useMutation({
    mutationFn: async () =>
      (await apiClient.post<ArrearBillLineResponse>(`/v1/claims-bill/arrears/${selectedBatchId}/lines`, {
        employeeId: Number(lineForm.employeeId),
        grossArrearAmount: Number(lineForm.grossArrearAmount),
        cpfEmployerContributionArrear: lineForm.cpfEmployerContributionArrear ? Number(lineForm.cpfEmployerContributionArrear) : 0,
        npsEmployerContributionArrear: lineForm.npsEmployerContributionArrear ? Number(lineForm.npsEmployerContributionArrear) : 0,
        deductionsAmount: lineForm.deductionsAmount ? Number(lineForm.deductionsAmount) : 0,
        paymentMethod: lineForm.paymentMethod,
        paymentChannel: lineForm.paymentChannel,
      })).data,
    onSuccess: () => { show({ tone: 'success', message: 'Line added.' }); invalidate() },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not add the line (check for a duplicate entry for this order).') }),
  })

  const transition = useMutation({
    mutationFn: async (action: 'verify' | 'finalize' | 'route' | 'reject') =>
      (await apiClient.post<ArrearBillBatchResponse>(`/v1/claims-bill/arrears/${selectedBatchId}/${action}`)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Batch updated.' }); invalidate() },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not update the batch.') }),
  })

  const selectedBatch = batches?.find((b) => b.id === selectedBatchId) ?? null

  return (
    <div>
      <PageHeader title="Arrear Bill Ledger" description="Pay-fixation, promotion, increment, pay-revision, attendance/LWP-correction, and claim-correction/top-up arrears." />

      <Card className="mb-6">
        <h2 className="mb-3 text-sm font-semibold text-slate-700">New Arrear Batch</h2>
        <form className="flex flex-wrap items-end gap-3" onSubmit={(e) => { e.preventDefault(); createBatch.mutate() }}>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Arrear Type</label>
            <select value={form.arrearType} onChange={(e) => setForm({ ...form, arrearType: e.target.value as ArrearBillType })} className="rounded-md border border-slate-300 px-3 py-2 text-sm">
              {ARREAR_TYPES.map((t) => <option key={t} value={t}>{t.replace(/_/g, ' ')}</option>)}
            </select>
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Source Order Ref</label>
            <input value={form.sourceOrderRef} onChange={(e) => setForm({ ...form, sourceOrderRef: e.target.value })} className="rounded-md border border-slate-300 px-3 py-2 text-sm" required />
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Order Date</label>
            <input type="date" value={form.sourceOrderDate} onChange={(e) => setForm({ ...form, sourceOrderDate: e.target.value })} className="rounded-md border border-slate-300 px-3 py-2 text-sm" required />
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Retro From</label>
            <input type="date" value={form.retroPeriodFrom} onChange={(e) => setForm({ ...form, retroPeriodFrom: e.target.value })} className="rounded-md border border-slate-300 px-3 py-2 text-sm" />
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Retro To</label>
            <input type="date" value={form.retroPeriodTo} onChange={(e) => setForm({ ...form, retroPeriodTo: e.target.value })} className="rounded-md border border-slate-300 px-3 py-2 text-sm" />
          </div>
          <PrimaryButton type="submit" disabled={createBatch.isPending}>Create Batch</PrimaryButton>
        </form>
      </Card>

      {isLoading && <LoadingState />}
      {isError && <ErrorState message="Could not load arrear batches." />}
      {batches && batches.length === 0 && <EmptyState message="No arrear batches yet." />}

      <div className="grid gap-4 lg:grid-cols-2">
        <div className="space-y-2">
          {batches?.map((batch) => (
            <Card key={batch.id} className={`cursor-pointer ${selectedBatchId === batch.id ? 'ring-2 ring-brand-forest' : ''}`} >
              <div onClick={() => setSelectedBatchId(batch.id)}>
                <div className="flex items-center justify-between">
                  <p className="text-sm font-semibold text-slate-700">{batch.arrearType.replace(/_/g, ' ')} - {batch.sourceOrderRef}</p>
                  <Badge tone={batch.status === 'ROUTED' ? 'success' : batch.status === 'REJECTED' || batch.status === 'CANCELLED' ? 'danger' : 'neutral'}>{batch.status}</Badge>
                </div>
                <p className="mt-1 text-xs text-slate-500">Order date: {batch.sourceOrderDate}</p>
              </div>
            </Card>
          ))}
        </div>

        <Card>
          {!selectedBatch && <h2 className="text-sm font-semibold text-slate-700">Select a batch</h2>}
          {selectedBatch && (
            <>
              <div className="mb-3 flex items-center justify-between">
                <h2 className="text-sm font-semibold text-slate-700">{selectedBatch.arrearType.replace(/_/g, ' ')} - {selectedBatch.sourceOrderRef}</h2>
                <Badge>{selectedBatch.status}</Badge>
              </div>

              {selectedBatch.status === 'DRAFT' && (
                <form className="mb-4 flex flex-wrap items-end gap-2 rounded-lg border border-slate-100 p-3" onSubmit={(e) => { e.preventDefault(); addLine.mutate() }}>
                  <div>
                    <label className="mb-1 block text-xs font-medium text-slate-600">Employee ID</label>
                    <input value={lineForm.employeeId} onChange={(e) => setLineForm({ ...lineForm, employeeId: e.target.value })} className="w-24 rounded-md border border-slate-300 px-2 py-1.5 text-sm" required />
                  </div>
                  <div>
                    <label className="mb-1 block text-xs font-medium text-slate-600">Gross Arrear</label>
                    <input value={lineForm.grossArrearAmount} onChange={(e) => setLineForm({ ...lineForm, grossArrearAmount: e.target.value })} className="w-28 rounded-md border border-slate-300 px-2 py-1.5 text-sm" required />
                  </div>
                  <div>
                    <label className="mb-1 block text-xs font-medium text-slate-600">CPF Employer Arrear</label>
                    <input value={lineForm.cpfEmployerContributionArrear} onChange={(e) => setLineForm({ ...lineForm, cpfEmployerContributionArrear: e.target.value })} className="w-28 rounded-md border border-slate-300 px-2 py-1.5 text-sm" />
                  </div>
                  <div>
                    <label className="mb-1 block text-xs font-medium text-slate-600">NPS Employer Arrear</label>
                    <input value={lineForm.npsEmployerContributionArrear} onChange={(e) => setLineForm({ ...lineForm, npsEmployerContributionArrear: e.target.value })} className="w-28 rounded-md border border-slate-300 px-2 py-1.5 text-sm" />
                  </div>
                  <div>
                    <label className="mb-1 block text-xs font-medium text-slate-600">Deductions</label>
                    <input value={lineForm.deductionsAmount} onChange={(e) => setLineForm({ ...lineForm, deductionsAmount: e.target.value })} className="w-24 rounded-md border border-slate-300 px-2 py-1.5 text-sm" />
                  </div>
                  <div>
                    <label className="mb-1 block text-xs font-medium text-slate-600">Payment Channel</label>
                    <select
                      value={lineForm.paymentChannel}
                      onChange={(e) => setLineForm({ ...lineForm, paymentChannel: e.target.value as PaymentChannel })}
                      className="rounded-md border border-slate-300 px-2 py-1.5 text-sm"
                    >
                      <option value="SUPPLEMENTARY_BILL">Supplementary Bill</option>
                      <option value="SALARY_BATCH">Include in Salary Batch</option>
                    </select>
                    <p className="mt-1 text-[10px] text-slate-400">Forced to Supplementary Bill server-side if this employee isn't active.</p>
                  </div>
                  <SecondaryButton type="submit" className="px-3 py-1.5 text-xs" disabled={addLine.isPending}>Add Line</SecondaryButton>
                </form>
              )}

              {lines && lines.length === 0 && <EmptyState message="No lines yet." />}
              {lines && lines.length > 0 && (
                <table className="mb-4 w-full text-xs">
                  <thead className="text-left uppercase tracking-wide text-slate-500">
                    <tr><th className="py-1">Employee</th><th className="py-1 text-right">Net Payable</th><th className="py-1">Channel</th><th className="py-1">Bill / Batch</th></tr>
                  </thead>
                  <tbody>
                    {lines.map((line) => (
                      <tr key={line.id} className="border-t border-slate-100">
                        <td className="py-1">{line.employeeName} ({line.employeeCode})</td>
                        <td className="py-1 text-right tabular-nums">₹{line.netPayableAmount.toFixed(2)}</td>
                        <td className="py-1">
                          <Badge tone={line.paymentChannel === 'SALARY_BATCH' ? 'brand' : 'neutral'}>
                            {line.paymentChannel === 'SALARY_BATCH' ? 'Salary Batch' : 'Supplementary Bill'}
                          </Badge>
                          {!line.salaryBatchEligible && <span className="ml-1 text-[10px] text-slate-400">(inactive)</span>}
                        </td>
                        <td className="py-1">{line.claimSupplementaryBillId ? `Bill #${line.claimSupplementaryBillId}` : '-'}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}

              <div className="flex flex-wrap gap-2">
                {selectedBatch.status === 'DRAFT' && <PrimaryButton onClick={() => transition.mutate('verify')} disabled={transition.isPending}>Verify</PrimaryButton>}
                {selectedBatch.status === 'HR_VERIFIED' && <PrimaryButton onClick={() => transition.mutate('finalize')} disabled={transition.isPending}>HR Finalize</PrimaryButton>}
                {selectedBatch.status === 'HR_FINALIZED' && <PrimaryButton onClick={() => transition.mutate('route')} disabled={transition.isPending}>Route to Finance</PrimaryButton>}
                {selectedBatch.status !== 'ROUTED' && selectedBatch.status !== 'REJECTED' && selectedBatch.status !== 'CANCELLED' && (
                  <SecondaryButton onClick={() => transition.mutate('reject')} disabled={transition.isPending}>Reject</SecondaryButton>
                )}
              </div>
            </>
          )}
        </Card>
      </div>
    </div>
  )
}
