import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { ACCOUNTING_LABELS, PAY_LABELS } from '../../lib/leavePolicy'
import { Card, EmptyState, ErrorState, LoadingState } from '../common/ui'

interface Row {
  code: string; name: string; accountingMode: string; payConsequence: string | null
  draft: number; pending: number; approved: number; rejected: number; cancelled: number; approvedDays: number
}

/** Category-wise leave register of a year: applications by status, sanctioned days and the accounting / pay consequence each category carries (HR Personnel). */
export function LeaveCategoryRegister() {
  const [year, setYear] = useState(new Date().getFullYear())
  const register = useQuery({
    queryKey: ['leave-category-register', year],
    queryFn: async () => (await apiClient.get<Row[]>('/leave-applications/policy/category-register', { params: { year } })).data,
  })
  return (
    <Card>
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-sm font-semibold text-slate-700">Leave register by category</h2>
        <label className="flex items-center gap-2 text-xs font-medium text-slate-600">Year
          <input type="number" min={2000} max={2100} value={year} onChange={(e) => setYear(Number(e.target.value))} className="w-24 rounded border border-slate-300 px-2 py-1" />
        </label>
      </div>
      {register.isLoading && <LoadingState />}
      {register.isError && <ErrorState message="The category register could not be loaded." />}
      {register.data && register.data.length === 0 && <EmptyState message={`No leave applications start in ${year}.`} />}
      {register.data && register.data.length > 0 && (
        <div className="overflow-x-auto">
          <table className="w-full min-w-[40rem] text-left text-xs">
            <caption className="sr-only">Leave applications by category for {year}</caption>
            <thead className="border-b border-slate-200 text-slate-500">
              <tr><th className="py-1 pr-2">Category</th><th className="pr-2">Accounting</th><th className="pr-2">Pay</th><th className="pr-2 text-right">Draft</th><th className="pr-2 text-right">Pending</th><th className="pr-2 text-right">Sanctioned</th><th className="pr-2 text-right">Rejected</th><th className="pr-2 text-right">Cancelled</th><th className="text-right">Sanctioned days</th></tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {register.data.map((r) => (
                <tr key={`${r.code}-${r.accountingMode}-${r.payConsequence}`}>
                  <td className="py-1 pr-2 font-medium text-slate-700">{r.code} <span className="font-normal text-slate-400">{r.name}</span></td>
                  <td className="pr-2">{ACCOUNTING_LABELS[r.accountingMode] ?? r.accountingMode}</td>
                  <td className="pr-2">{r.payConsequence ? PAY_LABELS[r.payConsequence] ?? r.payConsequence : '-'}</td>
                  <td className="pr-2 text-right tabular-nums">{r.draft}</td><td className="pr-2 text-right tabular-nums">{r.pending}</td><td className="pr-2 text-right tabular-nums">{r.approved}</td>
                  <td className="pr-2 text-right tabular-nums">{r.rejected}</td><td className="pr-2 text-right tabular-nums">{r.cancelled}</td><td className="text-right tabular-nums font-medium">{r.approvedDays}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </Card>
  )
}
