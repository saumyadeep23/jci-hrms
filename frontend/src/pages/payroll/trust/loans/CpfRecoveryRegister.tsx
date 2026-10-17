import { useMemo } from 'react'
import { Info } from 'lucide-react'
import { Badge, Card, EmptyState } from '../../../../components/common/ui'
import type { CpfLoanApplicationResponse } from '../../../../types/api'
import { formatInr, nextRecoveryLabel, reconciliationStatusLabel, reconciliationStatusTone } from './cpfLoanUtils'

/**
 * Monthly Recovery Register - a reconciliation-flavoured view of the same loans already loaded for the
 * register above, scoped to loans where payroll recovery actually applies (DISBURSED, not preclosed).
 * "Recovered Amount" and "Variance" are deliberately shown as unavailable rather than guessed: there is no
 * bulk endpoint joining CpfLoanBatchRecovery across every loan for "this month" (only a per-loan recovery
 * history exists, in the Loan Detail Drawer) - see this component's own close-out note in the task summary
 * for what a real reconciliation register would need from the backend.
 */
export function CpfRecoveryRegister({
  loans,
  onViewHistory,
}: {
  loans: CpfLoanApplicationResponse[] | undefined
  onViewHistory: (loan: CpfLoanApplicationResponse) => void
}) {
  const rows = useMemo(
    () => (loans ?? []).filter((l) => l.status === 'DISBURSED' && !l.isPreclosed && l.recoveryPhase !== 'CLOSED'),
    [loans],
  )

  const metrics = useMemo(() => {
    const expectedRecovery = rows.reduce((sum, l) => sum + l.currentCycleDue, 0)
    const unrecoveredAmount = rows
      .filter((l) => l.recoveryStatus === 'OVERDUE' || l.recoveryStatus === 'DUE_THIS_MONTH')
      .reduce((sum, l) => sum + l.currentCycleDue, 0)
    const pendingReconciliation = rows.filter((l) => l.recoveryStatus === 'DUE_THIS_MONTH').length
    return { expectedRecovery, unrecoveredAmount, pendingReconciliation }
  }, [rows])

  return (
    <Card className="mt-6">
      <div className="mb-1 flex items-center justify-between">
        <h2 className="text-lg font-semibold text-slate-800 sm:text-xl">Monthly Recovery Register</h2>
      </div>
      <p className="mb-4 text-sm text-slate-500">Expected payroll recovery for disbursed loans this cycle, with reconciliation flags.</p>

      <div className="mb-4 grid grid-cols-2 gap-3 sm:grid-cols-4">
        <div className="rounded-lg border border-slate-200 p-3">
          <p className="text-xs text-slate-400">Expected Recovery</p>
          <p className="mt-1 text-lg font-semibold tabular-nums text-slate-800">{formatInr(metrics.expectedRecovery)}</p>
        </div>
        <div className="flex items-center gap-1 rounded-lg border border-dashed border-slate-200 p-3">
          <div>
            <p className="text-xs text-slate-400">Payroll Recovery Posted</p>
            <p className="mt-1 text-sm text-slate-400">Unavailable</p>
          </div>
          <Info size={13} className="text-slate-300" aria-label="Not tracked in bulk - see per-loan Recovery History" />
        </div>
        <div className="rounded-lg border border-slate-200 p-3">
          <p className="text-xs text-slate-400">Unrecovered Amount</p>
          <p className="mt-1 text-lg font-semibold tabular-nums text-red-700">{formatInr(metrics.unrecoveredAmount)}</p>
        </div>
        <div className="rounded-lg border border-slate-200 p-3">
          <p className="text-xs text-slate-400">Pending Reconciliation</p>
          <p className="mt-1 text-lg font-semibold tabular-nums text-slate-800">{metrics.pendingReconciliation.toLocaleString('en-IN')}</p>
        </div>
      </div>

      {rows.length === 0 ? (
        <EmptyState message="No disbursed loans currently under payroll recovery." />
      ) : (
        <div className="overflow-x-auto">
          <table aria-label="Monthly recovery register" className="w-full min-w-[820px] border-collapse text-sm">
            <thead>
              <tr className="border-b border-slate-300 text-left text-slate-500">
                <th className="py-2 pr-3">CPF A/c No. / Member</th>
                <th className="py-2 pr-3">Loan Reference</th>
                <th className="py-2 pr-3 text-right">Expected Amount</th>
                <th className="py-2 pr-3 text-right">Recovered Amount</th>
                <th className="py-2 pr-3">Source</th>
                <th className="py-2 pr-3">Recovery Date</th>
                <th className="py-2 pr-3">Reconciliation Status</th>
                <th className="py-2 pl-3 text-right">Action</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((loan) => (
                <tr key={loan.id} className="border-b border-slate-100">
                  <td className="py-2 pr-3">
                    <p className="font-medium text-slate-800">{loan.employeeCpfAcNo ?? 'CPF A/c Pending'}</p>
                    <p className="text-xs text-slate-400">{loan.employeeName}</p>
                  </td>
                  <td className="py-2 pr-3 text-xs text-slate-600">{loan.loanApplicationNo}</td>
                  <td className="py-2 pr-3 text-right tabular-nums">{formatInr(loan.currentCycleDue)}</td>
                  <td className="py-2 pr-3 text-right text-xs text-slate-400">Unavailable</td>
                  <td className="py-2 pr-3 text-xs text-slate-500">Payroll</td>
                  <td className="py-2 pr-3 text-xs text-slate-500">{nextRecoveryLabel(loan)}</td>
                  <td className="py-2 pr-3">
                    <Badge tone={reconciliationStatusTone(loan.recoveryStatus)}>{reconciliationStatusLabel(loan.recoveryStatus)}</Badge>
                  </td>
                  <td className="py-2 pl-3 text-right">
                    <button type="button" onClick={() => onViewHistory(loan)} className="text-xs font-medium text-brand-forest hover:underline">
                      View History
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </Card>
  )
}
