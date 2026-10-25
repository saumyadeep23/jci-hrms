import { useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { isAxiosError } from 'axios'
import { Plus } from 'lucide-react'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { useToast } from '../../components/common/ToastProvider'
import { describeApiError } from '../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import type { Page, PayrollBatchResponse, PayrollBatchType } from '../../types/api'

const MIN_RERUN_REASON_LENGTH = 10

function isConflict(error: unknown): boolean {
  return isAxiosError(error) && error.response?.status === 409
}

const STEPS = ['Inputs received', 'Readiness validation', 'Bill preparation', 'HR Bill review/finalisation', 'Financial approval', 'Disbursement']

function currentStepIndex(status: PayrollBatchResponse['status']): number {
  switch (status) {
    case 'DRAFT': return 1
    case 'CALCULATED': return 2
    case 'HR_FINALIZED': return 3
    case 'FINANCE_APPROVED': return 4
    case 'DISBURSED': return 5
    default: return 3
  }
}

/**
 * Employee Claims & Bill Workspace's guided hand-off for payroll batch initiation - HR Bill side
 * only (create / calculate / finalize). Deliberately has NO disburse action: that step is Finance/
 * Disbursement authority and is shown here only as a read-only stage in the stepper, never a
 * button. Finance continues to use the existing Payroll Batches page for financial approval and
 * disbursement.
 *
 * `showHeader` defaults to true for the standalone route; the Payroll Workspace's embedded Batch
 * Initiation tab passes `showHeader={false}` so its own PageHeader isn't duplicated inside the
 * workspace's already-titled tab.
 */
export function ClaimsBillPayrollBatchPage({ showHeader = true }: { showHeader?: boolean } = {}) {
  const queryClient = useQueryClient()
  const { show } = useToast()
  const { employeeId } = useAuth()
  const [searchParams] = useSearchParams()
  const [form, setForm] = useState({
    cycleYear: Number(searchParams.get('cycleYear')) || new Date().getFullYear(),
    cycleMonth: Number(searchParams.get('cycleMonth')) || new Date().getMonth() + 1,
    batchType: 'REGULAR' as PayrollBatchType,
  })
  const [selectedBatchId, setSelectedBatchId] = useState<number | null>(null)

  const { data, isLoading, isError } = useQuery({
    queryKey: ['claims-bill-payroll-batches'],
    queryFn: async () => (await apiClient.get<Page<PayrollBatchResponse>>('/v1/payroll/batches', { params: { size: 24 } })).data,
  })

  const invalidate = () => queryClient.invalidateQueries({ queryKey: ['claims-bill-payroll-batches'] })

  const createMutation = useMutation({
    mutationFn: async () => (await apiClient.post('/v1/payroll/batches', form)).data,
    onSuccess: () => { show({ tone: 'success', message: 'Batch created.' }); invalidate() },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not create the batch (one may already exist for this cycle).') }),
  })

  const [rerunTarget, setRerunTarget] = useState<number | null>(null)
  const [rerunReason, setRerunReason] = useState('')

  const calculateMutation = useMutation({
    mutationFn: async ({ id, confirmRerun, reason }: { id: number; confirmRerun?: boolean; reason?: string }) =>
      (await apiClient.post(`/v1/payroll/batches/${id}/calculate`, confirmRerun ? { confirmRerun: true, reason } : {})).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'Batch calculated.' })
      setRerunTarget(null)
      setRerunReason('')
      invalidate()
    },
    onError: (error) => show({
      tone: 'error',
      message: isConflict(error)
        ? 'A calculation is already in progress for this batch - try again shortly.'
        : describeApiError(error, 'Could not calculate the batch.'),
    }),
  })
  const rerunReasonValid = rerunReason.trim().length >= MIN_RERUN_REASON_LENGTH

  const finalizeMutation = useMutation({
    mutationFn: async (id: number) => (await apiClient.post(`/v1/payroll/batches/${id}/finalize`, null, { params: { finalizedByEmployeeId: employeeId } })).data,
    onSuccess: () => { show({ tone: 'success', message: 'Batch finalized - handed off to Finance.' }); invalidate() },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not finalize the batch.') }),
  })

  const selectedBatch = data?.content.find((b) => b.id === selectedBatchId) ?? null

  return (
    <div>
      {showHeader && (
        <PageHeader title="Payroll Batch Initiation" description="HR Bill: prepare and finalize a salary batch. Financial approval and disbursement happen on Finance's own screen." />
      )}

      <Card className="mb-6">
        <Link to="/claims-bill-workspace/payroll-readiness" className="mb-3 inline-block text-xs font-medium text-brand-forest underline">
          Check readiness first
        </Link>
        <h2 className="mb-3 text-sm font-semibold text-slate-700">New Batch</h2>
        <form className="flex flex-wrap items-end gap-3" onSubmit={(e) => { e.preventDefault(); createMutation.mutate() }}>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Cycle Year</label>
            <input type="number" value={form.cycleYear} onChange={(e) => setForm({ ...form, cycleYear: Number(e.target.value) })} className="w-28 rounded-md border border-slate-300 px-3 py-2 text-sm" />
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Cycle Month</label>
            <input type="number" min={1} max={12} value={form.cycleMonth} onChange={(e) => setForm({ ...form, cycleMonth: Number(e.target.value) })} className="w-20 rounded-md border border-slate-300 px-3 py-2 text-sm" />
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Batch Type</label>
            <select value={form.batchType} onChange={(e) => setForm({ ...form, batchType: e.target.value as PayrollBatchType })} className="rounded-md border border-slate-300 px-3 py-2 text-sm">
              <option value="REGULAR">Regular (Salary Batch)</option>
              <option value="SUPPLEMENTARY">Supplementary</option>
            </select>
          </div>
          <PrimaryButton type="submit" disabled={createMutation.isPending}><Plus size={15} /> Create Batch</PrimaryButton>
        </form>
      </Card>

      {isLoading && <LoadingState />}
      {isError && <ErrorState message="Could not load payroll batches." />}
      {data && data.content.length === 0 && <EmptyState message="No payroll batches yet." />}

      <div className="grid gap-4 lg:grid-cols-2">
        <div className="space-y-2">
          {data?.content.map((batch) => (
            <Card key={batch.id} className={`cursor-pointer ${selectedBatchId === batch.id ? 'ring-2 ring-brand-forest' : ''}`}>
              <div onClick={() => setSelectedBatchId(batch.id)}>
                <div className="flex items-center justify-between">
                  <p className="text-sm font-semibold text-slate-700">{batch.batchNo}</p>
                  <Badge>{batch.historicalImport ? 'HISTORICAL' : batch.status}</Badge>
                </div>
                <p className="mt-1 text-xs text-slate-500">{batch.totalEmployees} employees · ₹{batch.totalNet.toFixed(2)} net</p>
              </div>
            </Card>
          ))}
        </div>

        <Card>
          {!selectedBatch && <h2 className="text-sm font-semibold text-slate-700">Select a batch</h2>}
          {selectedBatch && (
            <>
              <h2 className="mb-3 text-sm font-semibold text-slate-700">{selectedBatch.batchNo}</h2>
              {selectedBatch.historicalImport ? (
                <div className="rounded-md border border-slate-200 bg-slate-50 p-3 text-sm text-slate-600">
                  <p className="font-medium text-slate-700">Completed historical payroll</p>
                  <p className="mt-1 text-xs">Imported from the legacy payroll system. This batch was already disbursed before HRMS and does not go through the current HR or Finance workflow.</p>
                </div>
              ) : (
                <>
              <ol className="mb-4 space-y-1 text-xs">
                {STEPS.map((step, i) => {
                  const current = currentStepIndex(selectedBatch.status)
                  const financeOnly = i >= 4
                  return (
                    <li key={step} className={`flex items-center gap-2 rounded-md px-2 py-1 ${i === current ? 'bg-brand-forest/10 font-semibold text-brand-forest' : i < current ? 'text-slate-400' : 'text-slate-500'}`}>
                      <span>{i < current ? '✓' : i + 1}.</span> {step} {financeOnly && <span className="text-[10px] uppercase text-slate-400">(Finance)</span>}
                    </li>
                  )
                })}
              </ol>

              <div className="flex flex-wrap gap-2">
                {selectedBatch.status === 'DRAFT' && (
                  <PrimaryButton onClick={() => calculateMutation.mutate({ id: selectedBatch.id })} disabled={calculateMutation.isPending}>
                    Calculate
                  </PrimaryButton>
                )}
                {selectedBatch.status === 'CALCULATED' && (
                  <PrimaryButton onClick={() => { setRerunTarget(selectedBatch.id); setRerunReason('') }} disabled={calculateMutation.isPending}>
                    Recalculate
                  </PrimaryButton>
                )}
                {selectedBatch.status === 'CALCULATED' && (
                  <PrimaryButton onClick={() => finalizeMutation.mutate(selectedBatch.id)} disabled={finalizeMutation.isPending}>
                    HR Finalize &amp; Hand Off to Finance
                  </PrimaryButton>
                )}
                {(selectedBatch.status === 'HR_FINALIZED' || selectedBatch.status === 'FINANCE_APPROVED' || selectedBatch.status === 'DISBURSED') && (
                  <p className="text-xs text-slate-500">This batch is now with Finance. Financial approval and disbursement happen on Finance's own Payroll Batches screen.</p>
                )}
              </div>
              {rerunTarget === selectedBatch.id && (
                <div className="mt-3 rounded-md border border-amber-300 bg-amber-50 p-3">
                  <p className="text-xs text-amber-800">
                    This batch was already calculated. Recalculating starts a new run, invalidates any previously
                    prepared or approved Salary TDS entries for it, and requires a reason.
                  </p>
                  <label htmlFor="rerun-reason" className="mb-1 mt-2 block text-xs font-medium text-slate-600">Reason (minimum {MIN_RERUN_REASON_LENGTH} characters)</label>
                  <input
                    id="rerun-reason"
                    type="text"
                    value={rerunReason}
                    onChange={(e) => setRerunReason(e.target.value)}
                    className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
                  />
                  <div className="mt-2 flex gap-2">
                    <PrimaryButton
                      onClick={() => calculateMutation.mutate({ id: selectedBatch.id, confirmRerun: true, reason: rerunReason })}
                      disabled={!rerunReasonValid || calculateMutation.isPending}
                    >
                      Confirm Recalculation
                    </PrimaryButton>
                    <SecondaryButton onClick={() => setRerunTarget(null)}>Cancel</SecondaryButton>
                  </div>
                </div>
              )}
                </>
              )}
            </>
          )}
        </Card>
      </div>
    </div>
  )
}
