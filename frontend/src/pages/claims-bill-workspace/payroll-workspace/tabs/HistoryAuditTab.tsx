import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../../api/client'
import { Badge, Card, EmptyState, ErrorState, LoadingState } from '../../../../components/common/ui'
import type { Page, PayrollEditLogResponse } from '../../../../types/api'
import { usePayrollWorkspace } from '../PayrollWorkspaceContext'

/**
 * Payroll Workspace History & Audit tab - completed batches, historical imported payroll, the
 * selected batch's lifecycle timeline (HR finalise / Finance approve / disburse - all now recorded
 * with actor+timestamp, see PayrollBatchResponse) and its edit log. Report-generation history is not
 * tracked anywhere in this codebase (no persisted log table) and is therefore not shown here - this is
 * a known gap, not an oversight; flagged in the implementation summary.
 */
export function HistoryAuditTab() {
  const { batches, batchesLoading, selectedBatch } = usePayrollWorkspace()

  const editLogsQuery = useQuery({
    queryKey: ['payroll-workspace-history-edit-logs', selectedBatch?.id],
    queryFn: async () =>
      (await apiClient.get<Page<PayrollEditLogResponse>>(`/v1/payroll/batches/${selectedBatch!.id}/edit-logs`, { params: { size: 100 } })).data.content,
    enabled: !!selectedBatch,
  })

  const completedOrHistorical = batches.filter((b) => b.status === 'DISBURSED' || b.historicalImport)

  return (
    <div className="space-y-6">
      <Card>
        <h2 className="mb-3 text-sm font-semibold text-slate-700">Completed & Historical Batches</h2>
        {batchesLoading && <LoadingState />}
        {!batchesLoading && completedOrHistorical.length === 0 && <EmptyState message="No completed or historical batches yet." />}
        <ul className="space-y-2">
          {completedOrHistorical.map((b) => (
            <li key={b.id} className="flex items-center justify-between rounded-md border border-slate-100 p-2 text-sm">
              <span>{b.batchNo} · {b.salMonth}/{b.salYear}</span>
              <Badge>{b.historicalImport ? `IMPORTED / ${b.paymentStatus === 'PAID' || b.status === 'DISBURSED' || b.disbursedAt ? 'PAYMENT RECORDED' : b.status.replace(/_/g, ' ')}` : b.status}</Badge>
            </li>
          ))}
        </ul>
      </Card>

      {selectedBatch && (
        <Card>
          <h2 className="mb-3 text-sm font-semibold text-slate-700">Batch Activity - {selectedBatch.batchNo}</h2>
          <ol className="space-y-2 text-sm">
            {selectedBatch.hrRemarks && <li className="whitespace-pre-wrap text-slate-600">HR certification: {selectedBatch.hrRemarks}</li>}
            {selectedBatch.hrFinalizedAt && (
              <li>HR Finalised by {selectedBatch.hrFinalizedByName ?? '—'} on {new Date(selectedBatch.hrFinalizedAt).toLocaleString()}</li>
            )}
            {selectedBatch.financeApprovedAt && (
              <li>Finance Approved by {selectedBatch.financeApprovedByName ?? '—'} on {new Date(selectedBatch.financeApprovedAt).toLocaleString()}</li>
            )}
            {selectedBatch.disbursedAt && (
              <li>Disbursed by {selectedBatch.disbursedByName ?? '—'} on {new Date(selectedBatch.disbursedAt).toLocaleString()} (Voucher: {selectedBatch.voucherRefNo ?? '—'})</li>
            )}
            {!selectedBatch.hrFinalizedAt && !selectedBatch.financeApprovedAt && !selectedBatch.disbursedAt && (
              <li className="text-slate-500">No lifecycle events recorded yet for this batch.</li>
            )}
          </ol>
        </Card>
      )}

      {selectedBatch && (
        <Card>
          <h2 className="mb-3 text-sm font-semibold text-slate-700">Edits</h2>
          {editLogsQuery.isLoading && <LoadingState />}
          {editLogsQuery.isError && <ErrorState message="Could not load edit history." />}
          {editLogsQuery.data && editLogsQuery.data.length === 0 && <EmptyState message="No edits recorded for this batch." />}
          {editLogsQuery.data && editLogsQuery.data.length > 0 && (
            <ul className="space-y-1 text-xs">
              {editLogsQuery.data.map((log) => (
                <li key={log.id}>
                  {log.employeeName} ({log.empCode}) · Head {log.headCount}: {log.oldAmount.toFixed(2)} → {log.newAmount.toFixed(2)} ·
                  {' '}{log.changeReason} · {log.editedByName ?? '—'} · {new Date(log.editedAt).toLocaleString()}
                </li>
              ))}
            </ul>
          )}
        </Card>
      )}
    </div>
  )
}
