import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { CheckCircle2 } from 'lucide-react'
import { apiClient } from '../../../../api/client'
import { useAuth } from '../../../../auth/AuthContext'
import { useToast } from '../../../../components/common/ToastProvider'
import { describeApiError } from '../../../../lib/apiError'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PrimaryButton } from '../../../../components/common/ui'
import type { PayrollBatchResponse, PayrollReadinessResponse } from '../../../../types/api'
import { usePayrollWorkspace } from '../PayrollWorkspaceContext'

/** Payroll Workspace HR Finalisation tab - certification checklist (derived from the same readiness items the Payroll Readiness tab shows) + exception summary + the finalize action. Reuses the existing finalize endpoint; no new backend. */
export function HrFinalisationTab() {
  const { selection, selectedBatch } = usePayrollWorkspace()
  const { employeeId } = useAuth()
  const { show } = useToast()
  const queryClient = useQueryClient()
  const [acknowledged, setAcknowledged] = useState(false)

  const readinessQuery = useQuery({
    queryKey: ['payroll-workspace-hrfin-readiness', selection.cycleYear, selection.cycleMonth],
    queryFn: async () =>
      (await apiClient.get<PayrollReadinessResponse>('/v1/claims-bill/payroll-readiness', {
        params: { cycleYear: selection.cycleYear, cycleMonth: selection.cycleMonth },
      })).data,
    enabled: !!selectedBatch && !selectedBatch.historicalImport,
  })

  const finalizeMutation = useMutation({
    mutationFn: async () =>
      (await apiClient.post(`/v1/payroll/batches/${selectedBatch!.id}/finalize`, null, { params: { finalizedByEmployeeId: employeeId } })).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'Batch finalized - handed off to Finance.' })
      queryClient.invalidateQueries({ queryKey: ['payroll-workspace-batches'] })
      setAcknowledged(false)
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not finalize the batch.') }),
  })

  if (!selectedBatch) return <EmptyState message="Select a payroll batch using the context selector above." />
  if (selectedBatch.historicalImport) {
    return <ImportedFinalisation key={selectedBatch.id} batch={selectedBatch} />
  }

  const blockers = readinessQuery.data?.items.filter((i) => i.status === 'BLOCKER') ?? []
  const warnings = readinessQuery.data?.items.filter((i) => i.status === 'WARNING') ?? []
  const canFinalize = selectedBatch.status === 'CALCULATED' && readinessQuery.isSuccess && blockers.length === 0 && acknowledged;

  return (
    <div className="space-y-6">
      <Card>
        <div className="flex items-center justify-between">
          <h2 className="text-sm font-semibold text-slate-700">Batch {selectedBatch.batchNo}</h2>
          <Badge>{selectedBatch.status.replace(/_/g, ' ')}</Badge>
        </div>
        {selectedBatch.status !== 'CALCULATED' && (
          <p className="mt-2 text-xs text-slate-500">
            {selectedBatch.status === 'DRAFT'
              ? 'Run calculation (Batch Initiation tab) before this batch can be finalised.'
              : 'This batch has already moved past HR finalisation.'}
          </p>
        )}
      </Card>

      {readinessQuery.isLoading && <LoadingState />}
      {readinessQuery.isError && <ErrorState message="Could not load readiness." />}

      <Card>
        <h2 className="mb-3 text-sm font-semibold text-slate-700">Certification Checklist</h2>
        {blockers.length === 0 && warnings.length === 0 && <p className="text-sm text-emerald-700">All readiness checks clear.</p>}
        {blockers.map((b) => (
          <p key={b.code} className="mb-1 text-sm text-rose-700">✗ {b.label} - {b.detail}</p>
        ))}
        {warnings.map((w) => (
          <p key={w.code} className="mb-1 text-sm text-amber-700">⚠ {w.label} - {w.detail}</p>
        ))}
        <label className="mt-4 flex items-start gap-2 text-sm text-slate-700">
          <input type="checkbox" checked={acknowledged} onChange={(e) => setAcknowledged(e.target.checked)} className="mt-0.5" />
          I certify that this batch's computed figures have been reviewed and are correct for the cycle.
        </label>
      </Card>

      <PrimaryButton onClick={() => finalizeMutation.mutate()} disabled={!canFinalize || finalizeMutation.isPending}>
        <CheckCircle2 size={15} /> HR Finalize & Hand Off to Finance
      </PrimaryButton>
      {blockers.length > 0 && <p className="text-xs text-rose-600">Resolve every blocker before finalising.</p>}
    </div>
  )
}

function ImportedFinalisation({ batch }: { batch: PayrollBatchResponse }) {
  const [certified, setCertified] = useState(false)
  const [remarks, setRemarks] = useState('')
  const queryClient = useQueryClient()
  const { hasRole, hasPermission } = useAuth()
  const { show } = useToast()
  const allowed = hasRole('HR_ADMIN', 'HR_ADMIN_BILL', 'FINANCE_ADMIN', 'FIN_ADMIN_DISB') || hasPermission?.('PAYROLL_FINALIZE')
  const alreadyPaid = batch.paymentStatus === 'PAID' || batch.status === 'DISBURSED' || !!batch.disbursedAt
  const awaitingHr = batch.status === 'CALCULATED' && batch.paymentStatus === 'PENDING' && !batch.hrFinalizedAt && !batch.financeApprovedAt && !alreadyPaid
  const money = (amount: number) => amount.toLocaleString('en-IN', { style: 'currency', currency: 'INR' })
  const finalise = useMutation({
    mutationFn: async () => (await apiClient.post<PayrollBatchResponse>(`/v1/payroll/batches/${batch.id}/finalize-imported`, {
      certifiedImportedUnpaid: certified, remarks: remarks.trim() || null,
    })).data,
    onSuccess: () => {
      setCertified(false)
      show({ tone: 'success', message: 'Imported payroll finalised. Imported figures retained; Finance approval is next.' })
      void queryClient.invalidateQueries({ queryKey: ['payroll-workspace-batches'] })
      void queryClient.invalidateQueries({ queryKey: ['payroll-workspace-dashboard'] })
    },
  })
  return <div className="space-y-4">
    <Card>
      <div className="flex flex-wrap items-center justify-between gap-2"><h2 className="text-sm font-semibold">Batch {batch.batchNo}</h2><Badge>Imported payroll · {batch.status.replace(/_/g, ' ')}</Badge></div>
      <p className="mt-2 text-sm text-slate-600">Salary figures were imported from the previous system. HR certification authorises the next approval step and preserves those figures.</p>
      <dl className="mt-4 grid grid-cols-2 gap-3 text-sm sm:grid-cols-4">
        <div><dt className="text-slate-500">Employees</dt><dd>{batch.totalEmployees}</dd></div>
        <div><dt className="text-slate-500">Gross</dt><dd>{money(batch.totalGross)}</dd></div>
        <div><dt className="text-slate-500">Deductions</dt><dd>{money(batch.totalDeductions)}</dd></div>
        <div><dt className="text-slate-500">Net payable</dt><dd>{money(batch.totalNet)}</dd></div>
      </dl>
      <a className="mt-3 inline-block text-sm text-brand-forest underline" href={`?year=${batch.salYear}&month=${batch.salMonth}&batch=${batch.id}&tab=review-edit`}>Review imported employee figures</a>
      {batch.hrFinalizedAt && <p className="mt-3 text-sm">HR finalised by {batch.hrFinalizedByName ?? 'recorded official'} on {new Date(batch.hrFinalizedAt).toLocaleString()}.</p>}
      {batch.hrRemarks && <p className="mt-2 whitespace-pre-wrap text-xs text-slate-600">{batch.hrRemarks}</p>}
    </Card>
    {alreadyPaid ? <Card><p className="text-sm text-emerald-700">Payment is already recorded for this batch. It cannot be finalised for another payment.</p></Card>
      : awaitingHr ? <Card>
        <h2 className="text-sm font-semibold">Imported payroll certification</h2>
        <p className="mt-2 text-sm text-slate-600">Review the employee records, earnings, deductions (including imported TDS), net pay and outstanding payment before certifying.</p>
        <label className="mt-4 flex items-start gap-2 text-sm"><input type="checkbox" className="mt-1" checked={certified} disabled={finalise.isPending || !allowed} onChange={event => setCertified(event.target.checked)} />I certify that the imported salary figures have been reviewed and that payment remains outstanding and has not already been made outside HRMS.</label>
        <label className="mt-3 block text-sm">HR remarks (optional)<textarea className="mt-1 block w-full rounded border border-slate-300 p-2" maxLength={1000} rows={2} value={remarks} disabled={finalise.isPending || !allowed} onChange={event => setRemarks(event.target.value)} /></label>
        {finalise.isError && <div className="mt-3"><ErrorState message={describeApiError(finalise.error, 'Imported payroll could not be finalised.')} /></div>}
        <div className="mt-4"><PrimaryButton disabled={!allowed || !certified || finalise.isPending} onClick={() => finalise.mutate()}>{finalise.isPending ? 'Finalising imported payroll...' : 'HR Finalise Imported Batch & Hand Off to Finance'}</PrimaryButton></div>
        {!allowed && <p className="mt-2 text-xs text-slate-500">HR finalisation authority is required to certify this batch.</p>}
      </Card>
      : <Card><p className="text-sm text-slate-600">Current status: {batch.status.replace(/_/g, ' ')}. Payment: {batch.paymentStatus}. Continue with the recorded approval or payment stage.</p></Card>}
  </div>
}
