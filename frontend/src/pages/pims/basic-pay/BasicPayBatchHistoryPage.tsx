import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { BasicPayManagementLayout } from '../../../components/pims/BasicPayManagementLayout'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PageHeader, SecondaryButton } from '../../../components/common/ui'
import type { BasicPayBatchOperationStatus, BasicPayIncrementBatchDetail, BasicPayIncrementBatchSummary, Page } from '../../../types/api'
import { formatDate, formatInstantIST } from '../../../lib/date'

const PAGE_SIZE = 20

const STATUS_TONE: Record<BasicPayBatchOperationStatus, 'success' | 'warning' | 'neutral' | 'danger'> = {
  WAITING: 'neutral',
  PROCESSING: 'warning',
  COMPLETED: 'success',
  FAILED: 'danger',
}

/** PIMS Basic Pay Management, screen 4: Batch Run History with employee-wise drill-down. */
export function BasicPayBatchHistoryPage() {
  const [incrementMonth, setIncrementMonth] = useState('')
  const [incrementYear, setIncrementYear] = useState('')
  const [employeeCode, setEmployeeCode] = useState('')
  const [pageIndex, setPageIndex] = useState(0)
  const [drillDownBatch, setDrillDownBatch] = useState<BasicPayIncrementBatchSummary | null>(null)

  const historyQuery = useQuery({
    queryKey: ['basic-pay-batch-history', incrementMonth, incrementYear, employeeCode, pageIndex],
    queryFn: async () =>
      (
        await apiClient.get<Page<BasicPayIncrementBatchSummary>>('/v1/basic-pay/increment-batches', {
          params: {
            incrementMonth: incrementMonth || undefined,
            incrementYear: incrementYear || undefined,
            employeeCode: employeeCode || undefined,
            page: pageIndex,
            size: PAGE_SIZE,
          },
        })
      ).data,
  })

  const detailQuery = useQuery({
    queryKey: ['basic-pay-batch-detail', drillDownBatch?.batchId],
    queryFn: async () => (await apiClient.get<BasicPayIncrementBatchDetail>(`/v1/basic-pay/increment-batches/${drillDownBatch!.batchId}`)).data,
    enabled: drillDownBatch !== null,
  })

  return (
    <BasicPayManagementLayout>
      <PageHeader title="Batch Run History" description="Every Annual Increment Batch run, most recent first" />

      <Card className="mb-4">
        <div className="flex flex-wrap items-end gap-3">
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Increment Month</label>
            <input
              type="number"
              min={1}
              max={12}
              value={incrementMonth}
              onChange={(e) => {
                setIncrementMonth(e.target.value)
                setPageIndex(0)
              }}
              className="w-20 rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Increment Year</label>
            <input
              type="number"
              value={incrementYear}
              onChange={(e) => {
                setIncrementYear(e.target.value)
                setPageIndex(0)
              }}
              className="w-24 rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Employee Code</label>
            <input
              value={employeeCode}
              onChange={(e) => {
                setEmployeeCode(e.target.value)
                setPageIndex(0)
              }}
              className="rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
        </div>
      </Card>

      <Card>
        {historyQuery.isLoading && <LoadingState label="Loading batch run history..." />}
        {historyQuery.isError && <ErrorState message="Could not load batch run history." />}
        {historyQuery.data?.content.length === 0 && <EmptyState message="No batch runs matched these filters." />}
        {historyQuery.data && historyQuery.data.content.length > 0 && (
          <>
            <div className="overflow-x-auto">
              <table className="w-full min-w-[960px] border-collapse text-sm">
                <thead>
                  <tr className="border-b border-slate-300 text-left text-slate-500">
                    <th className="py-2 pr-3">Batch</th>
                    <th className="py-2 pr-3">Increment Period</th>
                    <th className="py-2 pr-3">Run At</th>
                    <th className="py-2 pr-3">Run By</th>
                    <th className="py-2 pr-3 text-right">Effected</th>
                    <th className="py-2 pr-3 text-right">Held</th>
                    <th className="py-2 pr-3">Order Reference</th>
                    <th className="py-2 pl-3">Status</th>
                  </tr>
                </thead>
                <tbody>
                  {historyQuery.data.content.map((b) => (
                    <tr key={b.batchId} className="cursor-pointer border-b border-slate-100 hover:bg-slate-50" onClick={() => setDrillDownBatch(b)}>
                      <td className="py-2 pr-3 font-mono text-xs font-medium">{b.batchNumber}</td>
                      <td className="py-2 pr-3">{b.incrementMonth}/{b.incrementYear}</td>
                      <td className="py-2 pr-3 text-xs text-slate-500">{formatInstantIST(b.runAt)} IST</td>
                      <td className="py-2 pr-3">
                        <p>{b.runByEmployeeName ?? '—'}</p>
                        <p className="text-xs text-slate-400">{b.runByDesignation ?? ''}</p>
                      </td>
                      <td className="py-2 pr-3 text-right tabular-nums">{b.effectedCount ?? '—'}</td>
                      <td className="py-2 pr-3 text-right tabular-nums">{b.heldCount ?? '—'}</td>
                      <td className="py-2 pr-3 font-mono text-xs">{b.orderReference ?? '—'}</td>
                      <td className="py-2 pl-3">
                        <Badge tone={STATUS_TONE[b.status]}>{b.status}</Badge>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <div className="mt-3 flex items-center justify-between text-xs text-slate-500">
              <span>
                Page {historyQuery.data.number + 1} of {Math.max(1, historyQuery.data.totalPages)} ({historyQuery.data.totalElements} total)
              </span>
              <div className="flex gap-2">
                <SecondaryButton onClick={() => setPageIndex((p) => Math.max(0, p - 1))} disabled={historyQuery.data.first} className="py-1 text-xs">
                  Previous
                </SecondaryButton>
                <SecondaryButton onClick={() => setPageIndex((p) => p + 1)} disabled={historyQuery.data.last} className="py-1 text-xs">
                  Next
                </SecondaryButton>
              </div>
            </div>
          </>
        )}
      </Card>

      {drillDownBatch && (
        <div className="fixed inset-0 z-40 flex items-start justify-center overflow-y-auto bg-slate-900/40 p-4 pt-16" onClick={() => setDrillDownBatch(null)}>
          <div className="w-full max-w-4xl rounded-lg bg-white p-5 shadow-xl" onClick={(e) => e.stopPropagation()}>
            <div className="mb-4 flex items-center justify-between">
              <div>
                <p className="text-sm font-semibold text-slate-800">Batch {drillDownBatch.batchNumber}</p>
                <p className="text-xs text-slate-500">
                  {drillDownBatch.incrementMonth}/{drillDownBatch.incrementYear} · Run by {drillDownBatch.runByEmployeeName ?? '—'}
                </p>
              </div>
              <SecondaryButton onClick={() => setDrillDownBatch(null)} className="py-1 text-xs">
                Close
              </SecondaryButton>
            </div>
            {detailQuery.isLoading && <LoadingState label="Loading batch detail..." />}
            {detailQuery.isError && <ErrorState message="Could not load batch detail." />}
            {detailQuery.data && (
              <table className="w-full min-w-[800px] border-collapse text-sm">
                <thead>
                  <tr className="border-b border-slate-300 text-left text-slate-500">
                    <th className="py-2 pr-3">Employee Code</th>
                    <th className="py-2 pr-3">Name</th>
                    <th className="py-2 pr-3">Attendance Reference</th>
                    <th className="py-2 pr-3">Effective Date</th>
                    <th className="py-2 pr-3 text-right">Old Basic</th>
                    <th className="py-2 pr-3 text-right">New Basic</th>
                    <th className="py-2 pr-3">Type</th>
                    <th className="py-2 pl-3">Status</th>
                  </tr>
                </thead>
                <tbody>
                  {detailQuery.data.items.map((item, idx) => (
                    <tr key={idx} className="border-b border-slate-100">
                      <td className="py-2 pr-3 font-medium">{item.employeeCode}</td>
                      <td className="py-2 pr-3">{item.employeeName}</td>
                      <td className="py-2 pr-3 text-xs text-slate-500">{item.attendanceReference ?? '—'}</td>
                      <td className="py-2 pr-3">{formatDate(item.effectiveDate)}</td>
                      <td className="py-2 pr-3 text-right tabular-nums">{item.oldBasicPay.toLocaleString('en-IN')}</td>
                      <td className="py-2 pr-3 text-right tabular-nums">{item.newBasicPay.toLocaleString('en-IN')}</td>
                      <td className="py-2 pr-3">
                        <Badge tone={item.incrementType === 'HELD' ? 'warning' : 'success'}>{item.incrementType}</Badge>
                      </td>
                      <td className="py-2 pl-3 text-slate-500">{item.status}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        </div>
      )}
    </BasicPayManagementLayout>
  )
}
