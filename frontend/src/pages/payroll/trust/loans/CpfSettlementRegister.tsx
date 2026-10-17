import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../../api/client'
import { describeApiError } from '../../../../lib/apiError'
import { formatDate } from '../../../../lib/date'
import { Badge, EmptyState, ErrorState, LoadingState } from '../../../../components/common/ui'
import type { CpfLoanSettlementResponse, Page } from '../../../../types/api'
import { CpfPagination } from '../members/CpfPagination'
import { formatInr } from './cpfLoanUtils'

const PAGE_SIZE = 25

/** Settlement Register - every direct cash/instrument settlement across every CPF loan, newest first, server-paginated (unlike the Loan Register's "load everything once" approach - settlements accumulate indefinitely and have no natural small-volume ceiling the way open loans do). */
export function CpfSettlementRegister() {
  const [page, setPage] = useState(0)
  const [pageSize, setPageSize] = useState(PAGE_SIZE)

  const { data, isLoading, isError, error } = useQuery({
    queryKey: ['cpf-loan-settlements-all', page, pageSize],
    queryFn: async () =>
      (await apiClient.get<Page<CpfLoanSettlementResponse>>('/v1/payroll/trust/loans/settlements/all', { params: { page, size: pageSize } }))
        .data,
    placeholderData: (previous) => previous,
  })

  if (isLoading) return <LoadingState label="Loading settlement register..." />
  if (isError) return <ErrorState message={describeApiError(error, 'Could not load the settlement register.')} />
  if (!data || data.content.length === 0) return <EmptyState message="No CPF loan settlements have been recorded yet." />

  return (
    <div>
      <div className="overflow-x-auto">
        <table aria-label="Settlement register" className="w-full min-w-[980px] border-collapse text-sm">
          <thead>
            <tr className="border-b border-slate-300 text-left text-slate-500">
              <th className="py-2 pr-3">CPF A/c No. / Member</th>
              <th className="py-2 pr-3">Loan Reference</th>
              <th className="py-2 pr-3">Receipt Voucher</th>
              <th className="py-2 pr-3">Mode</th>
              <th className="py-2 pr-3 text-right">Principal Paid</th>
              <th className="py-2 pr-3 text-right">Interest Paid</th>
              <th className="py-2 pr-3 text-right">Total Paid</th>
              <th className="py-2 pr-3">Foreclosure</th>
              <th className="py-2 pr-3">Date</th>
            </tr>
          </thead>
          <tbody>
            {data.content.map((s) => (
              <tr key={s.id} className="border-b border-slate-100">
                <td className="py-2 pr-3">
                  <p className="font-semibold text-slate-800">{s.employeeCpfAcNo ?? 'CPF A/c Pending'}</p>
                  <p className="text-xs text-slate-400">{s.employeeName} · {s.employeeCode}</p>
                </td>
                <td className="py-2 pr-3 text-xs text-slate-600">{s.loanApplicationNo}</td>
                <td className="py-2 pr-3 text-xs text-slate-600">{s.receiptVoucherNo}</td>
                <td className="py-2 pr-3 text-xs text-slate-500">{s.settlementType.replaceAll('_', ' ')}</td>
                <td className="py-2 pr-3 text-right tabular-nums">{formatInr(s.principalPaid)}</td>
                <td className="py-2 pr-3 text-right tabular-nums">{formatInr(s.interestPaid)}</td>
                <td className="py-2 pr-3 text-right tabular-nums font-semibold text-brand-forest">{formatInr(s.totalAmountPaid)}</td>
                <td className="py-2 pr-3">
                  {s.isEarlyForeclosure ? <Badge tone="success">Foreclosed</Badge> : <Badge tone="neutral">Partial</Badge>}
                </td>
                <td className="py-2 pr-3 text-xs text-slate-500 whitespace-nowrap">{formatDate(s.createdAt, 'dd-MM-yyyy hh:mm a')}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      <CpfPagination
        page={data.number}
        pageSize={data.size}
        totalElements={data.totalElements}
        totalPages={data.totalPages}
        onPageChange={setPage}
        onPageSizeChange={(size) => {
          setPageSize(size)
          setPage(0)
        }}
      />
    </div>
  )
}
