import { AlertTriangle, Banknote, CheckCircle2, Clock, Info, Wallet } from 'lucide-react'
import type { CpfLoanApplicationResponse } from '../../../../types/api'
import type { CpfLoanQuickFilter } from './cpfLoanTypes'

interface KpiCardDef {
  key: CpfLoanQuickFilter
  label: string
  value: number
  icon: typeof Wallet
  attention?: boolean
}

function computeCounts(loans: CpfLoanApplicationResponse[]) {
  return {
    activeLoans: loans.filter((l) => l.status === 'DISBURSED' && !l.isPreclosed && l.recoveryPhase !== 'CLOSED').length,
    pendingSanction: loans.filter((l) => l.status === 'APPLIED').length,
    pendingDisbursement: loans.filter((l) => l.status === 'SANCTIONED').length,
    recoveryDueThisMonth: loans.filter((l) => l.recoveryStatus === 'DUE_THIS_MONTH').length,
    overdueRecovery: loans.filter((l) => l.recoveryStatus === 'OVERDUE').length,
  }
}

/** Interactive KPI summary strip for the Loan & Recovery Desk - every clickable card applies the matching register filter (onSelect), mirroring CpfMemberKpiCards' own pattern. Values are derived entirely from the loans already loaded into the register (no separate summary endpoint exists for loans). */
export function CpfLoanKpiCards({
  loans,
  isLoading,
  active,
  onSelect,
}: {
  loans: CpfLoanApplicationResponse[] | undefined
  isLoading: boolean
  active: CpfLoanQuickFilter
  onSelect: (filter: CpfLoanQuickFilter) => void
}) {
  const counts = loans ? computeCounts(loans) : undefined

  const cards: KpiCardDef[] = [
    { key: 'activeLoans', label: 'Active Loans', value: counts?.activeLoans ?? 0, icon: Banknote },
    { key: 'pendingSanction', label: 'Pending Sanction', value: counts?.pendingSanction ?? 0, icon: Clock },
    { key: 'pendingDisbursement', label: 'Pending Disbursement', value: counts?.pendingDisbursement ?? 0, icon: Wallet },
    {
      key: 'recoveryDueThisMonth', label: 'Recovery Due This Month', value: counts?.recoveryDueThisMonth ?? 0, icon: Clock,
      attention: !!counts && counts.recoveryDueThisMonth > 0,
    },
    {
      key: 'overdueRecovery', label: 'Overdue Recovery', value: counts?.overdueRecovery ?? 0, icon: AlertTriangle,
      attention: !!counts && counts.overdueRecovery > 0,
    },
  ]

  return (
    <div className="mb-4 grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6" role="group" aria-label="CPF loan summary filters">
      {cards.map((card) => {
        const isActive = active === card.key
        const Icon = card.icon
        return (
          <button
            key={card.key}
            type="button"
            disabled={isLoading}
            onClick={() => onSelect(isActive ? 'all' : card.key)}
            aria-pressed={isActive}
            className={`rounded-xl border p-3 text-left shadow-sm transition-colors disabled:cursor-wait ${
              isActive
                ? 'border-brand-forest bg-brand-forest/5'
                : card.attention
                  ? 'border-red-200 bg-red-50/60 hover:bg-red-50'
                  : 'border-slate-200 bg-white hover:bg-slate-50'
            }`}
          >
            <div className="flex items-center justify-between">
              <p className={`text-xs ${card.attention ? 'font-medium text-red-700' : 'text-slate-400'}`}>{card.label}</p>
              <Icon size={14} className={card.attention ? 'text-red-500' : 'text-slate-300'} />
            </div>
            <p className={`mt-1 text-xl font-semibold tabular-nums sm:text-2xl ${card.attention ? 'text-red-700' : 'text-slate-800'}`}>
              {isLoading ? '-' : card.value.toLocaleString('en-IN')}
            </p>
          </button>
        )
      })}

      {/*
        Settlement Queue: deliberately NOT a count or a filter. A real settlement queue would mean loans
        with an explicit settlement request, a separation/retirement event, or an approved settlement
        workflow - none of which exist as a tracked entity yet (today, settlement is a single instant
        maker action with no request/approval stage of its own). Showing a number here would mean
        guessing at a definition nobody has confirmed, so this stays a plain "Not available" tile until
        that workflow exists.
      */}
      <div className="flex items-start justify-between gap-2 rounded-xl border border-dashed border-slate-200 bg-slate-50/60 p-3">
        <div>
          <p className="text-xs text-slate-400">Settlement Queue</p>
          <p className="mt-1 text-sm font-medium text-slate-400">Not available</p>
        </div>
        <span title="No settlement-request/separation-triggered workflow exists yet to queue against.">
          <Info size={14} className="mt-0.5 shrink-0 text-slate-300" aria-label="Settlement Queue is not available yet" />
        </span>
      </div>

      {active !== 'all' && (
        <button
          type="button"
          onClick={() => onSelect('all')}
          className="col-span-2 flex items-center justify-center gap-1 rounded-xl border border-dashed border-slate-300 p-3 text-xs font-medium text-slate-500 hover:bg-slate-50 sm:col-span-1"
        >
          <CheckCircle2 size={13} /> Clear filter
        </button>
      )}
    </div>
  )
}
