import { useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Pencil } from 'lucide-react'
import { apiClient } from '../../../../api/client'
import { Badge, Card, EmptyState, ErrorState, LoadingState } from '../../../../components/common/ui'
import type { Page, PayrollBatchDetailsResponse, PayrollEditLogResponse } from '../../../../types/api'
import { EditEmployeeSalaryModal } from '../../../finance/EditEmployeeSalaryModal'
import { usePayrollWorkspace } from '../PayrollWorkspaceContext'

/** Payroll Workspace Review & Edit tab - employee search + head-wise review before HR finalisation, reusing the existing edit-preview/edit APIs and modal. Edits lock once the batch has moved past DRAFT/CALCULATED. Audit trail reads the new GET /v1/payroll/batches/{id}/edit-logs endpoint. */
export function ReviewEditTab() {
  const { selectedBatch } = usePayrollWorkspace()
  const [search, setSearch] = useState('')
  const [editingTranId, setEditingTranId] = useState<number | null>(null)

  const detailsQuery = useQuery({
    queryKey: ['payroll-workspace-review-details', selectedBatch?.id],
    queryFn: async () => (await apiClient.get<PayrollBatchDetailsResponse>(`/v1/payroll/batches/${selectedBatch!.id}/details`)).data,
    enabled: !!selectedBatch,
  })

  const editLogsQuery = useQuery({
    queryKey: ['payroll-workspace-review-edit-logs', selectedBatch?.id],
    queryFn: async () =>
      (await apiClient.get<Page<PayrollEditLogResponse>>(`/v1/payroll/batches/${selectedBatch!.id}/edit-logs`, { params: { size: 50 } })).data.content,
    enabled: !!selectedBatch,
  })

  const records = detailsQuery.data?.records ?? []
  const filtered = useMemo(() => {
    const term = search.trim().toLowerCase()
    if (!term) return records
    return records.filter((r) => r.employeeName.toLowerCase().includes(term) || r.empCode.toLowerCase().includes(term))
  }, [records, search])

  const editingRecord = editingTranId != null ? records.find((r) => r.tranId === editingTranId) ?? null : null
  const editsLocked = !selectedBatch || (selectedBatch.status !== 'DRAFT' && selectedBatch.status !== 'CALCULATED') || selectedBatch.historicalImport;

  if (!selectedBatch) return <EmptyState message="Select a payroll batch using the context selector above." />

  return (
    <div className="space-y-6">
      <Card>
        <div className="flex flex-wrap items-center justify-between gap-3">
          <input
            type="text"
            placeholder="Search by employee name or code..."
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            className="w-64 rounded-md border border-slate-300 px-3 py-2 text-sm"
          />
          {editsLocked && <Badge tone="warning">Edits locked - batch is {selectedBatch.status.replace(/_/g, ' ')}</Badge>}
        </div>
      </Card>

      {detailsQuery.isLoading && <LoadingState />}
      {detailsQuery.isError && <ErrorState message="Could not load batch records." />}
      {detailsQuery.data && filtered.length === 0 && <EmptyState message="No matching employees." />}

      <div className="space-y-2">
        {filtered.map((record) => (
          <Card key={record.tranId}>
            <div className="flex items-center justify-between">
              <div>
                <p className="text-sm font-semibold text-slate-700">{record.employeeName} ({record.empCode})</p>
                <p className="mt-1 text-xs text-slate-500">
                  Gross ₹{record.grossAmount.toFixed(2)} · Deductions ₹{record.totalDeductions.toFixed(2)} · Net ₹{record.netAmount.toFixed(2)}
                </p>
              </div>
              {!editsLocked && (
                <button
                  type="button"
                  onClick={() => setEditingTranId(record.tranId)}
                  className="inline-flex items-center gap-1 rounded-md border border-slate-300 px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-50"
                >
                  <Pencil size={13} /> Edit
                </button>
              )}
            </div>
          </Card>
        ))}
      </div>

      <Card>
        <h2 className="mb-3 text-sm font-semibold text-slate-700">Audit Trail</h2>
        {editLogsQuery.isLoading && <LoadingState />}
        {editLogsQuery.isError && <ErrorState message="Could not load the edit audit trail." />}
        {editLogsQuery.data && editLogsQuery.data.length === 0 && <EmptyState message="No edits recorded for this batch yet." />}
        {editLogsQuery.data && editLogsQuery.data.length > 0 && (
          <table className="w-full text-xs">
            <thead className="text-slate-500">
              <tr>
                <th className="pb-1 text-left">Employee</th>
                <th className="pb-1 text-left">Head</th>
                <th className="pb-1 text-right">Old</th>
                <th className="pb-1 text-right">New</th>
                <th className="pb-1 text-left">Reason</th>
                <th className="pb-1 text-left">By</th>
                <th className="pb-1 text-left">At</th>
              </tr>
            </thead>
            <tbody>
              {editLogsQuery.data.map((log) => (
                <tr key={log.id} className="border-t border-slate-100">
                  <td className="py-1">{log.employeeName} ({log.empCode})</td>
                  <td className="py-1">Head {log.headCount}</td>
                  <td className="py-1 text-right tabular-nums">{log.oldAmount.toFixed(2)}</td>
                  <td className="py-1 text-right tabular-nums">{log.newAmount.toFixed(2)}</td>
                  <td className="py-1">{log.changeReason}</td>
                  <td className="py-1">{log.editedByName ?? '—'}</td>
                  <td className="py-1">{new Date(log.editedAt).toLocaleString()}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </Card>

      {editingRecord && (
        <EditEmployeeSalaryModal
          batchId={selectedBatch.id}
          record={editingRecord}
          onClose={() => {
            setEditingTranId(null)
            void detailsQuery.refetch()
            void editLogsQuery.refetch()
          }}
        />
      )}
    </div>
  )
}
