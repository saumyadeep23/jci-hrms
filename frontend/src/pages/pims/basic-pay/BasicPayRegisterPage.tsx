import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { BasicPayManagementLayout } from '../../../components/pims/BasicPayManagementLayout'
import { DepartmentFilter } from '../../../components/reports/DepartmentFilter'
import { Card, EmptyState, ErrorState, LoadingState, PageHeader, SecondaryButton } from '../../../components/common/ui'
import type { BasicPayHistoryEntry, BasicPayRegisterEntry, Page } from '../../../types/api'
import { formatDate } from '../../../lib/date'

const PAGE_SIZE = 20

/** PIMS Basic Pay Management, screen 1: register of active regular employees' basic pay,
 *  with an "as on date" selector for historical reconstruction and a per-employee history drawer. */
export function BasicPayRegisterPage() {
  const [search, setSearch] = useState('')
  const [departmentId, setDepartmentId] = useState('')
  const [asOnDate, setAsOnDate] = useState('')
  const [pageIndex, setPageIndex] = useState(0)
  const [historyEmployee, setHistoryEmployee] = useState<BasicPayRegisterEntry | null>(null)

  const registerQuery = useQuery({
    queryKey: ['basic-pay-register', search, departmentId, asOnDate, pageIndex],
    queryFn: async () =>
      (
        await apiClient.get<Page<BasicPayRegisterEntry>>('/v1/basic-pay/register', {
          params: {
            search: search || undefined,
            departmentId: departmentId || undefined,
            asOnDate: asOnDate || undefined,
            page: pageIndex,
            size: PAGE_SIZE,
          },
        })
      ).data,
  })

  const historyQuery = useQuery({
    queryKey: ['basic-pay-history', historyEmployee?.employeeId],
    queryFn: async () =>
      (await apiClient.get<BasicPayHistoryEntry[]>(`/v1/basic-pay/employees/${historyEmployee!.employeeId}/history`)).data,
    enabled: historyEmployee !== null,
  })

  return (
    <BasicPayManagementLayout>
      <PageHeader title="Basic Pay Register" description="Regular employees' current and as-on-date historical basic pay" />

      <Card className="mb-4">
        <div className="flex flex-wrap items-end gap-3">
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">Search</label>
            <input
              value={search}
              onChange={(e) => {
                setSearch(e.target.value)
                setPageIndex(0)
              }}
              placeholder="Employee code or name"
              className="rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
          <DepartmentFilter
            value={departmentId}
            onChange={(v) => {
              setDepartmentId(v)
              setPageIndex(0)
            }}
          />
          <div>
            <label className="mb-1 block text-xs font-medium text-slate-600">As on Date</label>
            <input
              type="date"
              value={asOnDate}
              onChange={(e) => {
                setAsOnDate(e.target.value)
                setPageIndex(0)
              }}
              className="rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
          </div>
          {asOnDate && (
            <SecondaryButton
              onClick={() => {
                setAsOnDate('')
                setPageIndex(0)
              }}
              className="py-2 text-xs"
            >
              Clear date
            </SecondaryButton>
          )}
        </div>
      </Card>

      <Card>
        {registerQuery.isLoading && <LoadingState label="Loading basic pay register..." />}
        {registerQuery.isError && <ErrorState message="Could not load the basic pay register. Check BASIC_PAY_VIEW permission." />}
        {registerQuery.data?.content.length === 0 && <EmptyState message="No active regular employees matched these filters." />}
        {registerQuery.data && registerQuery.data.content.length > 0 && (
          <>
            <div className="overflow-x-auto">
              <table className="w-full min-w-[920px] border-collapse text-sm">
                <thead>
                  <tr className="border-b border-slate-300 text-left text-slate-500">
                    <th className="py-2 pr-3">Employee Code</th>
                    <th className="py-2 pr-3">Name</th>
                    <th className="py-2 pr-3">Designation</th>
                    <th className="py-2 pr-3">Grade</th>
                    <th className="py-2 pr-3 text-right">Basic Pay{asOnDate ? ` (as on ${formatDate(asOnDate)})` : ''}</th>
                    <th className="py-2 pr-3">Effective Date</th>
                    <th className="py-2 pr-3">Last Pay Event</th>
                    <th className="py-2 pl-3">Status</th>
                  </tr>
                </thead>
                <tbody>
                  {registerQuery.data.content.map((e) => (
                    <tr
                      key={e.employeeId}
                      className="cursor-pointer border-b border-slate-100 hover:bg-slate-50"
                      onClick={() => setHistoryEmployee(e)}
                    >
                      <td className="py-2 pr-3 font-medium">{e.employeeCode}</td>
                      <td className="py-2 pr-3">{e.employeeName}</td>
                      <td className="py-2 pr-3 text-slate-500">{e.designation ?? '—'}</td>
                      <td className="py-2 pr-3 text-slate-500">{e.grade ?? '—'}</td>
                      <td className="py-2 pr-3 text-right tabular-nums">{e.basicPay.toLocaleString('en-IN')}</td>
                      <td className="py-2 pr-3">{formatDate(e.effectiveDate)}</td>
                      <td className="py-2 pr-3 text-slate-500">{e.lastPayEvent}</td>
                      <td className="py-2 pl-3 text-slate-500">{e.status}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <div className="mt-3 flex items-center justify-between text-xs text-slate-500">
              <span>
                Page {registerQuery.data.number + 1} of {Math.max(1, registerQuery.data.totalPages)} ({registerQuery.data.totalElements} total)
              </span>
              <div className="flex gap-2">
                <SecondaryButton onClick={() => setPageIndex((p) => Math.max(0, p - 1))} disabled={registerQuery.data.first} className="py-1 text-xs">
                  Previous
                </SecondaryButton>
                <SecondaryButton onClick={() => setPageIndex((p) => p + 1)} disabled={registerQuery.data.last} className="py-1 text-xs">
                  Next
                </SecondaryButton>
              </div>
            </div>
          </>
        )}
      </Card>

      {historyEmployee && (
        <div className="fixed inset-0 z-40 flex items-start justify-center overflow-y-auto bg-slate-900/40 p-4 pt-16" onClick={() => setHistoryEmployee(null)}>
          <div className="w-full max-w-3xl rounded-lg bg-white p-5 shadow-xl" onClick={(e) => e.stopPropagation()}>
            <div className="mb-4 flex items-center justify-between">
              <div>
                <p className="text-sm font-semibold text-slate-800">{historyEmployee.employeeName}</p>
                <p className="text-xs text-slate-500">{historyEmployee.employeeCode} · Basic Pay History</p>
              </div>
              <SecondaryButton onClick={() => setHistoryEmployee(null)} className="py-1 text-xs">
                Close
              </SecondaryButton>
            </div>
            {historyQuery.isLoading && <LoadingState label="Loading history..." />}
            {historyQuery.isError && <ErrorState message="Could not load basic pay history." />}
            {historyQuery.data?.length === 0 && <EmptyState message="No pay fixation history on record." />}
            {historyQuery.data && historyQuery.data.length > 0 && (
              <table className="w-full min-w-[640px] border-collapse text-sm">
                <thead>
                  <tr className="border-b border-slate-300 text-left text-slate-500">
                    <th className="py-2 pr-3">Event Date</th>
                    <th className="py-2 pr-3">Event</th>
                    <th className="py-2 pr-3 text-right">Old Basic</th>
                    <th className="py-2 pr-3 text-right">Revised Basic</th>
                    <th className="py-2 pr-3">Source / Order Ref</th>
                    <th className="py-2 pl-3">Remarks</th>
                  </tr>
                </thead>
                <tbody>
                  {historyQuery.data.map((h, idx) => (
                    <tr key={idx} className="border-b border-slate-100">
                      <td className="py-2 pr-3">{formatDate(h.eventDate)}</td>
                      <td className="py-2 pr-3 font-medium text-slate-700">{h.eventLabel}</td>
                      <td className="py-2 pr-3 text-right tabular-nums">{h.oldBasicPay != null ? h.oldBasicPay.toLocaleString('en-IN') : '—'}</td>
                      <td className="py-2 pr-3 text-right tabular-nums">{h.revisedBasicPay.toLocaleString('en-IN')}</td>
                      <td className="py-2 pr-3 text-slate-500">{h.sourceReference ?? '—'}</td>
                      <td className="py-2 pl-3 text-slate-500">{h.remarks ?? '—'}</td>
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
