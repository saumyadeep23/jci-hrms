import { useMemo } from 'react'
import { EmptyState } from '../../../../components/common/ui'
import type { CpfLoanApplicationResponse } from '../../../../types/api'
import { CpfRecoveryStatusBadge } from './CpfRecoveryStatusBadge'
import { formatInr } from './cpfLoanUtils'

/**
 * Overdue / Arrears Register - every DISBURSED loan whose recovery is behind schedule (recoveryStatus
 * OVERDUE or DUE_THIS_MONTH), overdue loans first. Derived from the same bulk loan list the Loan Register
 * already loads - see CpfLoanRecoveryStatus's own javadoc for exactly how "behind schedule" is computed
 * (calendar months elapsed since disbursement vs. installments actually recovered).
 */
export function CpfOverdueArrearsRegister({
  loans,
  onRowClick,
}: {
  loans: CpfLoanApplicationResponse[] | undefined
  onRowClick: (loan: CpfLoanApplicationResponse) => void
}) {
  const rows = useMemo(() => {
    return (loans ?? [])
      .filter((l) => l.recoveryStatus === 'OVERDUE' || l.recoveryStatus === 'DUE_THIS_MONTH')
      .sort((a, b) => (a.recoveryStatus === b.recoveryStatus ? 0 : a.recoveryStatus === 'OVERDUE' ? -1 : 1))
  }, [loans])

  if (rows.length === 0) {
    return <EmptyState message="No loans are currently overdue or due this month - every disbursed loan's recovery is on track." />
  }

  return (
    <div className="overflow-x-auto">
      <table aria-label="Overdue and arrears register" className="w-full min-w-[920px] border-collapse text-sm">
        <thead>
          <tr className="border-b border-slate-300 text-left text-slate-500">
            <th className="py-2 pr-3">CPF A/c No. / Member</th>
            <th className="py-2 pr-3">Loan Reference</th>
            <th className="py-2 pr-3">Department</th>
            <th className="py-2 pr-3 text-right">Principal Outstanding</th>
            <th className="py-2 pr-3 text-right">Interest Outstanding</th>
            <th className="py-2 pr-3 text-right">Current-Cycle Due</th>
            <th className="py-2 pr-3">Recovery Status</th>
            <th className="py-2 pl-3 text-right">Action</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((loan) => (
            <tr key={loan.id} className="border-b border-slate-100">
              <td className="py-2 pr-3">
                <p className="font-semibold text-slate-800">{loan.employeeCpfAcNo ?? 'CPF A/c Pending'}</p>
                <p className="text-xs text-slate-400">{loan.employeeName} · {loan.employeeCode}</p>
              </td>
              <td className="py-2 pr-3 text-xs text-slate-600">{loan.loanApplicationNo}</td>
              <td className="py-2 pr-3 text-xs text-slate-500">{loan.employeeDepartmentName}</td>
              <td className="py-2 pr-3 text-right tabular-nums font-medium text-slate-800">{formatInr(loan.outstandingBalance)}</td>
              <td className="py-2 pr-3 text-right tabular-nums text-slate-600">{formatInr(loan.outstandingInterest)}</td>
              <td className="py-2 pr-3 text-right tabular-nums font-semibold text-red-700">{formatInr(loan.currentCycleDue)}</td>
              <td className="py-2 pr-3">
                <CpfRecoveryStatusBadge status={loan.recoveryStatus} />
              </td>
              <td className="py-2 pl-3 text-right">
                <button type="button" onClick={() => onRowClick(loan)} className="text-xs font-medium text-brand-forest hover:underline">
                  View Loan
                </button>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
