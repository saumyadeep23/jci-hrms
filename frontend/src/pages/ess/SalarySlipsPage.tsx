import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Download } from 'lucide-react'
import { apiClient } from '../../api/client'
import { Card, EmptyState, ErrorState, LoadingState, PageHeader, SecondaryButton } from '../../components/common/ui'
import { describeApiError } from '../../lib/apiError'
import type { EssSalarySlipDetailResponse, EssSalarySlipSummaryResponse } from '../../types/api'

function monthName(month: number): string {
  return new Date(2000, month - 1, 1).toLocaleString('en-IN', { month: 'long' })
}

function formatInr(amount: number): string {
  return `₹${amount.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
}

export function SalarySlipsPage() {
  const [openTranId, setOpenTranId] = useState<number | null>(null)
  const [yearFilter, setYearFilter] = useState('all')
  const [monthFilter, setMonthFilter] = useState('all')

  const { data, isLoading, isError, error } = useQuery({
    queryKey: ['ess-salary-slips'],
    queryFn: async () => (await apiClient.get<EssSalarySlipSummaryResponse[]>('/v1/ess/salary-slips')).data,
  })

  const { data: detail } = useQuery({
    queryKey: ['ess-salary-slip-detail', openTranId],
    queryFn: async () => (await apiClient.get<EssSalarySlipDetailResponse>(`/v1/ess/salary-slips/${openTranId}`)).data,
    enabled: openTranId !== null,
  })

  const { data: currentDetail } = useQuery({
    queryKey: ['ess-current-salary-slip-detail', data?.[0]?.tranId],
    queryFn: async () => (await apiClient.get<EssSalarySlipDetailResponse>(`/v1/ess/salary-slips/${data![0].tranId}`)).data,
    enabled: Boolean(data?.[0]),
  })

  async function download(tranId: number, year: number, month: number) {
    const response = await apiClient.get(`/v1/ess/salary-slips/${tranId}/download`, { responseType: 'blob' })
    const url = window.URL.createObjectURL(response.data as Blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `salary-slip-${year}-${String(month).padStart(2, '0')}.pdf`
    link.click()
    window.URL.revokeObjectURL(url)
  }

  const currentSlip = data?.[0]
  const archivedSlips = (data ?? []).slice(1)
  const years = [...new Set(archivedSlips.map((slip) => slip.year))].sort((a, b) => b - a)
  const archivedMatches = archivedSlips.filter((slip) =>
    (yearFilter === 'all' || slip.year === Number(yearFilter))
    && (monthFilter === 'all' || slip.month === Number(monthFilter)),
  )

  return (
    <div>
      <PageHeader title="Salary Slips" description="Your current and archived disbursed salary slips" />

      {isLoading && <LoadingState />}
      {isError && <ErrorState message={describeApiError(error, 'Could not load your salary slips.')} />}
      {data && data.length === 0 && <EmptyState message="No disbursed salary slips yet." />}

      {currentSlip && (
        <Card className="mb-6 border-emerald-100">
          <div className="flex flex-col gap-5 sm:flex-row sm:items-center sm:justify-between">
            <div>
              <p className="text-sm font-medium text-emerald-800">Current salary slip</p>
              <h2 className="mt-1 text-xl font-semibold text-slate-800">{monthName(currentSlip.month)} {currentSlip.year}</h2>
              <div className="mt-4 grid grid-cols-3 gap-5 text-sm">
                <div><p className="text-slate-500">Gross</p><p className="mt-1 font-semibold tabular-nums">{formatInr(currentSlip.grossAmount)}</p></div>
                <div><p className="text-slate-500">Deductions</p><p className="mt-1 font-semibold tabular-nums">{formatInr(currentSlip.totalDeductions)}</p></div>
                <div><p className="text-slate-500">Net pay</p><p className="mt-1 font-semibold tabular-nums text-brand-forest">{formatInr(currentSlip.netAmount)}</p></div>
              </div>
            </div>
            <div className="flex gap-2">
              <SecondaryButton onClick={() => download(currentSlip.tranId, currentSlip.year, currentSlip.month)}>
                <Download size={14} /> Download PDF
              </SecondaryButton>
            </div>
          </div>
          {currentDetail && <SalarySummary detail={currentDetail} className="mt-6 border-t border-slate-200 pt-5" />}
        </Card>
      )}

      {currentSlip && (
        <Card>
          <div className="mb-4 flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
            <div>
              <h2 className="text-base font-semibold text-slate-800">Archived Salary Slips</h2>
              <p className="mt-1 text-sm text-slate-500">Previous disbursed months, newest first.</p>
            </div>
            <div className="flex gap-2">
              <label className="text-sm text-slate-600">Year
                <select className="ml-2 rounded-md border border-slate-300 bg-white px-2 py-1.5 text-slate-800" value={yearFilter} onChange={(event) => setYearFilter(event.target.value)}>
                  <option value="all">All years</option>
                  {years.map((year) => <option key={year} value={year}>{year}</option>)}
                </select>
              </label>
              <label className="text-sm text-slate-600">Month
                <select className="ml-2 rounded-md border border-slate-300 bg-white px-2 py-1.5 text-slate-800" value={monthFilter} onChange={(event) => setMonthFilter(event.target.value)}>
                  <option value="all">All months</option>
                  {Array.from({ length: 12 }, (_, index) => index + 1).map((month) => <option key={month} value={month}>{monthName(month)}</option>)}
                </select>
              </label>
            </div>
          </div>
          <table className="w-full text-sm">
            <thead className="text-left text-slate-500">
              <tr>
                <th className="pb-2">Month</th>
                <th className="pb-2 text-right">Gross</th>
                <th className="pb-2 text-right">Deductions</th>
                <th className="pb-2 text-right">Net Pay</th>
                <th className="pb-2"></th>
              </tr>
            </thead>
            <tbody>
              {archivedMatches.map((slip) => (
                <tr key={slip.tranId} className="border-t border-slate-100">
                  <td className="py-2">{monthName(slip.month)} {slip.year}</td>
                  <td className="py-2 text-right tabular-nums">{slip.grossAmount.toFixed(2)}</td>
                  <td className="py-2 text-right tabular-nums">{slip.totalDeductions.toFixed(2)}</td>
                  <td className="py-2 text-right font-semibold tabular-nums text-brand-forest">{slip.netAmount.toFixed(2)}</td>
                  <td className="py-2 text-right">
                    <div className="flex justify-end gap-2">
                      <SecondaryButton onClick={() => setOpenTranId(slip.tranId)}>View</SecondaryButton>
                      <SecondaryButton onClick={() => download(slip.tranId, slip.year, slip.month)}>
                        <Download size={14} />
                      </SecondaryButton>
                    </div>
                  </td>
                </tr>
              ))}
              {archivedMatches.length === 0 && (
                <tr><td colSpan={5} className="py-8 text-center text-slate-500">No archived slips match the selected filters.</td></tr>
              )}
            </tbody>
          </table>
        </Card>
      )}

      {openTranId && detail && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4" onClick={() => setOpenTranId(null)}>
          <div
            className="max-h-[90vh] w-full max-w-3xl overflow-y-auto rounded-xl bg-white p-6 shadow-xl"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="mb-5 border-b border-slate-200 pb-4">
              <h2 className="text-lg font-semibold text-slate-800">Salary Summary</h2>
              <p className="mt-1 text-sm text-slate-500">{monthName(detail.month)} {detail.year}</p>
            </div>
            <SalarySummary detail={detail} />
          </div>
        </div>
      )}
    </div>
  )
}

function SalarySummary({ detail, className = '' }: { detail: EssSalarySlipDetailResponse; className?: string }) {
  const jcieccsHeads = new Set([47, 51, 52, 53, 54, 55, 56])
  return (
    <div className={className}>
      <div className="grid gap-6 md:grid-cols-2">
        {(['EARNING', 'DEDUCTION'] as const).map((category) => {
          const rawLines = detail.headLines.filter((head) => head.category === category && head.amount !== 0)
          const coOpAmount = category === 'DEDUCTION'
            ? rawLines.filter((head) => jcieccsHeads.has(head.headCount)).reduce((sum, head) => sum + head.amount, 0)
            : 0
          const lines = rawLines.filter((head) => !jcieccsHeads.has(head.headCount))
          const isEarning = category === 'EARNING'
          return (
            <section key={category}>
              <h3 className={isEarning ? 'mb-2 text-sm font-semibold text-emerald-800' : 'mb-2 text-sm font-semibold text-rose-800'}>
                {isEarning ? 'Earnings' : 'Deductions'}
              </h3>
              {lines.length > 0 ? (
                <table className="w-full text-sm"><tbody>{lines.map((head) => (
                  <tr key={head.headCount} className="border-b border-slate-100">
                    <td className="py-2 text-slate-700">{head.description}</td>
                    <td className="py-2 text-right font-medium tabular-nums text-slate-800">{formatInr(head.amount)}</td>
                  </tr>
                ))}{coOpAmount > 0 && (
                  <tr className="border-b border-slate-100">
                    <td className="py-2 text-slate-700">Co-Op</td>
                    <td className="py-2 text-right font-medium tabular-nums text-slate-800">{formatInr(coOpAmount)}</td>
                  </tr>
                )}</tbody></table>
              ) : <p className="text-sm text-slate-500">No entries for this month.</p>}
            </section>
          )
        })}
      </div>
      <div className="mt-6 grid gap-3 border-t border-slate-200 pt-4 text-sm sm:grid-cols-3">
        <div><p className="text-slate-500">Gross earnings</p><p className="mt-1 font-semibold tabular-nums text-slate-800">{formatInr(detail.grossAmount)}</p></div>
        <div><p className="text-slate-500">Total deductions</p><p className="mt-1 font-semibold tabular-nums text-slate-800">{formatInr(detail.totalDeductions)}</p></div>
        <div className="rounded-lg bg-emerald-50 px-3 py-2 sm:-mt-2"><p className="text-emerald-800">Net pay</p><p className="mt-1 text-lg font-bold tabular-nums text-brand-forest">{formatInr(detail.netAmount)}</p></div>
      </div>
    </div>
  )
}
