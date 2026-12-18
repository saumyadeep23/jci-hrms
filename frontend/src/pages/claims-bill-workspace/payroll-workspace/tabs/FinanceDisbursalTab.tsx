import { useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Banknote, ShieldCheck } from 'lucide-react'
import { apiClient } from '../../../../api/client'
import { useAuth } from '../../../../auth/AuthContext'
import { useToast } from '../../../../components/common/ToastProvider'
import { describeApiError } from '../../../../lib/apiError'
import { Badge, Card, EmptyState, PrimaryButton } from '../../../../components/common/ui'
import { usePayrollWorkspace } from '../PayrollWorkspaceContext'

/**
 * Payroll Workspace Finance Disbursal tab - Finance-only review/approval and bank/voucher reference
 * status, wired to /finance-approve (PayrollBatchController). Disbursement itself moved to the
 * Payments & Remittance Workspace (/remittance-workspace, source type PAYROLL_NET): each employee's
 * net pay is paid and reconciled independently there, and CpfLedgerSyncService.disburse() now fires
 * exactly once, only after every payable record in the batch confirms PAID through Remittance - see
 * RemittancePostingService.postPayrollNet's own javadoc. The old /disburse endpoint here is retired.
 * HR_ADMIN_BILL may view this tab's status but Approve is hidden for it client-side, matching the
 * backend's own @PreAuthorize - this is defense in depth, not the only control.
 */
export function FinanceDisbursalTab() {
  const { selectedBatch } = usePayrollWorkspace()
  const { hasRole, hasPermission } = useAuth()
  const { show } = useToast()
  const queryClient = useQueryClient()
  const [approveRemarks, setApproveRemarks] = useState('')

  const canActOnFinance = hasRole('HR_ADMIN', 'FINANCE_ADMIN', 'FIN_ADMIN_DISB') || hasPermission?.('PAYROLL_FINALIZE')

  const approveMutation = useMutation({
    mutationFn: async () =>
      (await apiClient.post(`/v1/payroll/batches/${selectedBatch!.id}/finance-approve`, null, { params: { remarks: approveRemarks || undefined } })).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'Finance approval recorded.' })
      queryClient.invalidateQueries({ queryKey: ['payroll-workspace-batches'] })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not record Finance approval.') }),
  })

  if (!selectedBatch) return <EmptyState message="Select a payroll batch using the context selector above." />
  const alreadyPaid = selectedBatch.paymentStatus === 'PAID' || selectedBatch.status === 'DISBURSED' || !!selectedBatch.disbursedAt

  return (
    <div className="space-y-6">
      <Card>
        <div className="flex items-center justify-between">
          <h2 className="text-sm font-semibold text-slate-700">Batch {selectedBatch.batchNo}</h2>
          <Badge tone={selectedBatch.paymentStatus === 'PAID' ? 'success' : selectedBatch.paymentStatus === 'FAILED' ? 'danger' : 'neutral'}>
            Payment: {selectedBatch.paymentStatus}
          </Badge>
        </div>
        <dl className="mt-3 grid grid-cols-2 gap-3 text-xs sm:grid-cols-4">
          <div>
            <dt className="text-slate-400">HR Finalised By</dt>
            <dd className="text-slate-700">{selectedBatch.hrFinalizedByName ?? '—'}</dd>
          </div>
          <div>
            <dt className="text-slate-400">Finance Approved By</dt>
            <dd className="text-slate-700">{selectedBatch.financeApprovedByName ?? '—'}</dd>
          </div>
          <div>
            <dt className="text-slate-400">Voucher Ref No.</dt>
            <dd className="text-slate-700">{selectedBatch.voucherRefNo ?? '—'}</dd>
          </div>
          <div>
            <dt className="text-slate-400">Disbursed By</dt>
            <dd className="text-slate-700">{selectedBatch.disbursedByName ?? '—'}</dd>
          </div>
        </dl>
        {selectedBatch.financeRemarks && <p className="mt-2 text-xs text-slate-500">Remarks: {selectedBatch.financeRemarks}</p>}
      </Card>

      {!canActOnFinance && (
        <Card className="border-slate-200 bg-slate-50">
          <p className="text-xs text-slate-500">You can view this batch's disbursal status. Approval and disbursement are performed by Finance.</p>
        </Card>
      )}

      {selectedBatch.historicalImport && <Card><p className="text-sm text-slate-600">Imported payroll figures are retained. HR finalisation and Finance approval are required before any outstanding payment is released.</p></Card>}
      {canActOnFinance && !alreadyPaid && selectedBatch.status === 'HR_FINALIZED' && (
        <Card>
          <h2 className="mb-3 flex items-center gap-2 text-sm font-semibold text-slate-700"><ShieldCheck size={16} /> Finance Approval</h2>
          <textarea
            value={approveRemarks}
            onChange={(e) => setApproveRemarks(e.target.value)}
            rows={2}
            placeholder="Approval remarks (optional)"
            className="mb-3 w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          />
          <PrimaryButton onClick={() => approveMutation.mutate()} disabled={approveMutation.isPending}>Approve</PrimaryButton>
        </Card>
      )}

      {canActOnFinance && !alreadyPaid && selectedBatch.status === 'FINANCE_APPROVED' && (
        <Card>
          <h2 className="mb-2 flex items-center gap-2 text-sm font-semibold text-slate-700"><Banknote size={16} /> Disbursement</h2>
          <p className="mb-3 text-xs text-slate-600">
            Disbursement now happens per employee in the Payments &amp; Remittance Workspace. This batch is automatically marked Disbursed once every employee's net pay is confirmed paid there.
          </p>
          <a href={`/remittance-workspace?tab=ready`} className="text-xs font-medium text-brand-forest underline">Open Payments &amp; Remittance Workspace</a>
        </Card>
      )}

      {alreadyPaid && <Card><p className="text-sm text-emerald-700">Payment is already recorded for this batch. No additional disbursement is available.</p></Card>}
    </div>
  )
}
