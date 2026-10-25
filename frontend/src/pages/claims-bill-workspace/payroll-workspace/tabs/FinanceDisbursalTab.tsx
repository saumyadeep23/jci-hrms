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
 * Payroll Workspace Finance Disbursal tab - Finance-only review/approval, bank/voucher reference,
 * payment-status recording, and disbursement, wired to the new /finance-approve and extended
 * /disburse endpoints (PayrollBatchController). HR_ADMIN_BILL may view this tab's status but the
 * Approve/Disburse actions are hidden for it client-side, matching the backend's own @PreAuthorize
 * (FINANCE_APPROVE/DISBURSE both now exclude HR_ADMIN_BILL) - this is defense in depth, not the only
 * control; the server enforces it regardless of what the UI shows.
 */
export function FinanceDisbursalTab() {
  const { selectedBatch } = usePayrollWorkspace()
  const { hasRole } = useAuth()
  const { show } = useToast()
  const queryClient = useQueryClient()
  const [approveRemarks, setApproveRemarks] = useState('')
  const [voucherRefNo, setVoucherRefNo] = useState('')
  const [disburseRemarks, setDisburseRemarks] = useState('')

  const canActOnFinance = hasRole('HR_ADMIN', 'FINANCE_ADMIN', 'FIN_ADMIN_DISB')

  const approveMutation = useMutation({
    mutationFn: async () =>
      (await apiClient.post(`/v1/payroll/batches/${selectedBatch!.id}/finance-approve`, null, { params: { remarks: approveRemarks || undefined } })).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'Finance approval recorded.' })
      queryClient.invalidateQueries({ queryKey: ['payroll-workspace-batches'] })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not record Finance approval.') }),
  })

  const disburseMutation = useMutation({
    mutationFn: async () =>
      (await apiClient.post(`/v1/payroll/batches/${selectedBatch!.id}/disburse`, null, {
        params: { voucherRefNo: voucherRefNo || undefined, remarks: disburseRemarks || undefined },
      })).data,
    onSuccess: () => {
      show({ tone: 'success', message: 'Batch disbursed.' })
      queryClient.invalidateQueries({ queryKey: ['payroll-workspace-batches'] })
    },
    onError: (error) => show({ tone: 'error', message: describeApiError(error, 'Could not disburse the batch.') }),
  })

  if (!selectedBatch) return <EmptyState message="Select a payroll batch using the context selector above." />
  if (selectedBatch.historicalImport) {
    return <EmptyState message="This is a historical imported batch - it was already disbursed before HRMS." />
  }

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

      {canActOnFinance && selectedBatch.status === 'HR_FINALIZED' && (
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

      {canActOnFinance && (selectedBatch.status === 'HR_FINALIZED' || selectedBatch.status === 'FINANCE_APPROVED') && (
        <Card>
          <h2 className="mb-3 flex items-center gap-2 text-sm font-semibold text-slate-700"><Banknote size={16} /> Disbursement</h2>
          <div className="mb-3 grid gap-3 sm:grid-cols-2">
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Bank / Voucher Reference No.</label>
              <input
                type="text"
                value={voucherRefNo}
                onChange={(e) => setVoucherRefNo(e.target.value)}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-600">Remarks</label>
              <input
                type="text"
                value={disburseRemarks}
                onChange={(e) => setDisburseRemarks(e.target.value)}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            </div>
          </div>
          <PrimaryButton onClick={() => disburseMutation.mutate()} disabled={disburseMutation.isPending}>Record Payment & Disburse</PrimaryButton>
        </Card>
      )}

      {selectedBatch.status === 'DISBURSED' && <Card><p className="text-sm text-emerald-700">This batch has been disbursed.</p></Card>}
    </div>
  )
}
