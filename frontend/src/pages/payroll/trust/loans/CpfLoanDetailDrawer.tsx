import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../../api/client'
import { useAuth } from '../../../../auth/AuthContext'
import { formatDate } from '../../../../lib/date'
import { describeApiError } from '../../../../lib/apiError'
import { Drawer } from '../../../../components/common/Drawer'
import { JsonDiff } from '../../../../components/common/JsonDiff'
import { Badge, Card, EmptyState, ErrorState, LoadingState, PrimaryButton } from '../../../../components/common/ui'
import type {
  AuditLogResponse,
  CpfLoanApplicationResponse,
  CpfLoanProjectedScheduleResponse,
  CpfLoanRecoveryHistoryEntryResponse,
  CpfLoanSettlementQuoteResponse,
  Page,
} from '../../../../types/api'
import { CpfRecoveryStatusBadge } from './CpfRecoveryStatusBadge'
import { formatInr, loanStatusLabel, loanStatusTone } from './cpfLoanUtils'

export type CpfLoanDrawerTab = 'overview' | 'schedule' | 'history' | 'settlement' | 'audit'

const TABS: { key: CpfLoanDrawerTab; label: string }[] = [
  { key: 'overview', label: 'Overview' },
  { key: 'schedule', label: 'Recovery Schedule' },
  { key: 'history', label: 'Recovery History' },
  { key: 'settlement', label: 'Settlement' },
  { key: 'audit', label: 'Audit Trail' },
]

/** The Loan Detail Drawer - a right-side Drawer (not the Modal-as-drawer convention CpfMemberDrawer uses), since this workspace explicitly needs Escape/backdrop-click/close-button dismissal. Opened from CpfLoanRegister's row click or "View details". */
export function CpfLoanDetailDrawer({
  loan,
  initialTab = 'overview',
  onClose,
  onSettle,
  hideTabs = [],
}: {
  loan: CpfLoanApplicationResponse
  initialTab?: CpfLoanDrawerTab
  onClose: () => void
  onSettle: () => void
  /** Merged Loans & Advances dashboard's employee-facing My Loans view passes ['settlement', 'audit'] -
   * both are admin-only concerns the employee has no permission for anyway (SettlementTab's quote fetch
   * would otherwise 403 just by opening that tab), so they're hidden rather than left to fail visibly. */
  hideTabs?: CpfLoanDrawerTab[]
}) {
  const [tab, setTab] = useState<CpfLoanDrawerTab>(hideTabs.includes(initialTab) ? 'overview' : initialTab)
  const visibleTabs = TABS.filter((t) => !hideTabs.includes(t.key))

  return (
    <Drawer
      title={loan.employeeCpfAcNo ? `CPF A/c ${loan.employeeCpfAcNo}` : 'CPF A/c Pending'}
      subtitle={
        <>
          {loan.employeeName} · <span className="text-slate-400">{loan.employeeCode} · Loan {loan.loanApplicationNo} · {loan.employeeDepartmentName}</span>
        </>
      }
      onClose={onClose}
      widthClassName="max-w-2xl"
    >
      <div className="mb-4 flex flex-wrap items-center gap-2">
        <Badge tone={loanStatusTone(loan.status)}>{loanStatusLabel(loan)}</Badge>
        <CpfRecoveryStatusBadge status={loan.recoveryStatus} />
      </div>

      <div className="mb-4 flex flex-wrap gap-2 border-b border-slate-100 pb-3">
        {visibleTabs.map((t) => (
          <button
            key={t.key}
            type="button"
            onClick={() => setTab(t.key)}
            className={`rounded-full px-3 py-1 text-xs font-medium transition-colors ${
              tab === t.key ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
            }`}
          >
            {t.label}
          </button>
        ))}
      </div>

      {tab === 'overview' && <OverviewTab loan={loan} />}
      {tab === 'schedule' && <ScheduleTab loan={loan} />}
      {tab === 'history' && <HistoryTab loan={loan} />}
      {tab === 'settlement' && <SettlementTab loan={loan} onSettle={onSettle} />}
      {tab === 'audit' && <AuditTab loan={loan} />}
    </Drawer>
  )
}

function Grid({ rows }: { rows: [string, string | number | null | undefined][] }) {
  return (
    <div className="grid grid-cols-2 gap-x-4 gap-y-1 text-sm">
      {rows.map(([label, val]) => (
        <div key={label} className="flex justify-between gap-2 border-b border-slate-50 py-1">
          <span className="text-slate-400">{label}</span>
          <span className="text-right text-slate-700">{val ?? '-'}</span>
        </div>
      ))}
    </div>
  )
}

function StatTile({ label, value, emphasize = false }: { label: string; value: number; emphasize?: boolean }) {
  return (
    <div className={`rounded-md border p-3 ${emphasize ? 'border-brand-forest/40 bg-brand-forest/5' : 'border-slate-200'}`}>
      <p className="text-xs text-slate-500">{label}</p>
      <p className={`mt-1 text-lg font-semibold tabular-nums ${emphasize ? 'text-brand-forest' : 'text-slate-800'}`}>{formatInr(value)}</p>
    </div>
  )
}

function OverviewTab({ loan }: { loan: CpfLoanApplicationResponse }) {
  const phase = loan.recoveryPhase
  const paid = phase === 'INTEREST' || phase === 'CLOSED' ? loan.recoveredInterestInstallments : loan.recoveredInstallments
  const total = phase === 'INTEREST' || phase === 'CLOSED' ? loan.totalInterestInstallments : loan.totalInstallments
  const pct = total > 0 ? Math.min(100, Math.round((paid / total) * 100)) : 0

  return (
    <div className="space-y-4">
      <Grid
        rows={[
          ['Loan Type', loan.loanType.replaceAll('_', ' ')],
          ['Purpose', loan.purpose],
          ['Application Reason', loan.applicationReason],
          ['Applied Amount', formatInr(loan.appliedAmount)],
          ['Sanction Order No.', loan.sanctionOrderNo],
          ['Sanction Date', loan.sanctionDate ? formatDate(loan.sanctionDate) : '-'],
          ['Disbursed On', loan.disbursedAt ? formatDate(loan.disbursedAt, 'dd-MM-yyyy hh:mm a') : '-'],
          ['Tenure (Principal)', loan.totalInstallments > 0 ? `${loan.totalInstallments} installments` : '-'],
          ['Recovery Source', 'Payroll (Head 30/31)'],
        ]}
      />
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
        <StatTile label="Sanctioned Amount" value={loan.sanctionedAmount} />
        <StatTile label="Principal Outstanding" value={loan.outstandingBalance} emphasize />
        <StatTile label="Interest Outstanding" value={loan.outstandingInterest} />
        <StatTile label="EMI (Principal)" value={loan.monthlyRecoveryPrincipal} />
        <StatTile label="EMI (Interest)" value={loan.monthlyRecoveryInterest} />
        <StatTile label="Current-Cycle Due" value={loan.currentCycleDue} emphasize />
      </div>
      {total > 0 && (
        <div>
          <div className="mb-1 flex items-center justify-between text-xs text-slate-500">
            <span>Recovery Progress ({phase === 'INTEREST' ? 'Interest phase' : 'Principal phase'})</span>
            <span className="tabular-nums">{paid}/{total}</span>
          </div>
          <div className="h-2 rounded-full bg-slate-100">
            <div className="h-2 rounded-full bg-brand-forest" style={{ width: `${pct}%` }} />
          </div>
        </div>
      )}
    </div>
  )
}

/** Projected (not yet posted) remaining installments - GET .../projected-schedule, built server-side from
 * the loan's own live state (see CpfLoanApplicationService.projectRemainingSchedule's own javadoc). Kept
 * visually distinct from the History tab's actually-posted recovery feed. */
function ScheduleTab({ loan }: { loan: CpfLoanApplicationResponse }) {
  const { data, isLoading, isError, error } = useQuery({
    queryKey: ['cpf-loan-projected-schedule', loan.id],
    queryFn: async () => (await apiClient.get<CpfLoanProjectedScheduleResponse>(`/v1/payroll/trust/loans/${loan.id}/projected-schedule`)).data,
  })

  if (isLoading) return <LoadingState label="Loading projected schedule..." />
  if (isError) return <ErrorState message={describeApiError(error, 'Could not load the projected schedule.')} />
  if (!data || !data.available) return <EmptyState message={data?.unavailableReason ?? 'A recovery schedule is not available for this loan.'} />
  if (data.installments.length === 0) return <EmptyState message="No installments remain - this loan is fully recovered." />

  return (
    <div>
      {data.assumptionNote && (
        <p className="mb-2 rounded-md border border-amber-200 bg-amber-50 p-2 text-[11px] text-amber-800">{data.assumptionNote}</p>
      )}
      <div className="max-h-[50vh] overflow-auto rounded-md border border-slate-200">
        <table aria-label="Projected recovery schedule" className="w-full min-w-[480px] border-collapse text-sm">
          <thead className="sticky top-0 bg-slate-50">
            <tr className="border-b border-slate-300 text-left text-slate-500">
              <th className="py-2 px-3">#</th>
              <th className="py-2 px-3">Phase</th>
              <th className="py-2 px-3 text-right">Amount</th>
              <th className="py-2 px-3 text-right">Balance After</th>
            </tr>
          </thead>
          <tbody>
            {data.installments.map((row) => (
              <tr key={`${row.phase}-${row.installmentNo}`} className="border-b border-slate-100">
                <td className="py-1.5 px-3 text-xs tabular-nums">{row.installmentNo}</td>
                <td className="py-1.5 px-3">
                  <Badge tone={row.phase === 'PRINCIPAL' ? 'brand' : 'neutral'}>{row.phase}</Badge>
                </td>
                <td className="py-1.5 px-3 text-right tabular-nums">{formatInr(row.amount)}</td>
                <td className="py-1.5 px-3 text-right tabular-nums">{formatInr(row.balanceAfter)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  )
}

const HISTORY_SOURCE_LABEL: Record<CpfLoanRecoveryHistoryEntryResponse['source'], string> = {
  PAYROLL_DEDUCTION: 'Payroll Deduction',
  CASH_SETTLEMENT: 'Cash Settlement',
}

function HistoryTab({ loan }: { loan: CpfLoanApplicationResponse }) {
  const { data, isLoading, isError, error } = useQuery({
    queryKey: ['cpf-loan-recovery-history', loan.id],
    queryFn: async () =>
      (await apiClient.get<CpfLoanRecoveryHistoryEntryResponse[]>(`/v1/payroll/trust/loans/${loan.id}/recovery-history`)).data,
  })

  if (isLoading) return <LoadingState label="Loading recovery history..." />
  if (isError) return <ErrorState message={describeApiError(error, 'Could not load the recovery history.')} />
  if (!data || data.length === 0) return <EmptyState message="No recovery history recorded for this loan yet." />

  return (
    <div className="max-h-[55vh] overflow-auto rounded-md border border-slate-200">
      <table aria-label="Recovery history" className="w-full min-w-[560px] border-collapse text-sm">
        <thead className="sticky top-0 bg-slate-50">
          <tr className="border-b border-slate-300 text-left text-slate-500">
            <th className="py-2 px-3">Date</th>
            <th className="py-2 px-3">Source</th>
            <th className="py-2 px-3">Reference</th>
            <th className="py-2 px-3">Action Type</th>
            <th className="py-2 px-3 text-right">Amount</th>
            <th className="py-2 px-3">Status</th>
          </tr>
        </thead>
        <tbody>
          {data.map((entry) => (
            <tr key={`${entry.source}-${entry.id}`} className="border-b border-slate-100">
              <td className="py-1.5 px-3 whitespace-nowrap text-xs">{formatDate(entry.postingDate, 'dd-MM-yyyy hh:mm a')}</td>
              <td className="py-1.5 px-3 text-xs">{HISTORY_SOURCE_LABEL[entry.source]}</td>
              <td className="py-1.5 px-3 text-xs">{entry.referenceNo}</td>
              <td className="py-1.5 px-3 text-xs">{entry.actionType}</td>
              <td className="py-1.5 px-3 text-right tabular-nums">{formatInr(entry.amount)}</td>
              <td className="py-1.5 px-3">
                <Badge tone={entry.status === 'RECOVERED' || entry.status === 'COMPLETED' ? 'success' : 'warning'}>
                  {entry.status.replaceAll('_', ' ')}
                </Badge>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function SettlementTab({ loan, onSettle }: { loan: CpfLoanApplicationResponse; onSettle: () => void }) {
  const { hasPermission } = useAuth()
  const canSettle = hasPermission('CPF_SETTLEMENT_APPROVE')

  const quoteQuery = useQuery({
    queryKey: ['cpf-loan-settlement-quote', loan.id],
    queryFn: async () => (await apiClient.get<CpfLoanSettlementQuoteResponse>(`/v1/payroll/trust/loans/${loan.id}/settlement-quote`)).data,
    enabled: loan.status === 'DISBURSED',
  })

  if (loan.status !== 'DISBURSED') {
    return <EmptyState message="Not applicable - this loan has not been disbursed (or has already closed)." />
  }
  if (quoteQuery.isLoading) return <LoadingState label="Loading settlement quote..." />
  if (quoteQuery.isError) return <ErrorState message={describeApiError(quoteQuery.error, 'Could not load the settlement quote.')} />

  const quote = quoteQuery.data

  return (
    <div className="space-y-4">
      {quote && (
        <>
          <Grid
            rows={[
              ['Elapsed Months', quote.elapsedMonths],
              ['Outstanding Principal', formatInr(quote.outstandingBalance)],
              ['Outstanding Interest', formatInr(quote.outstandingInterest)],
              ['Original Projected Interest', formatInr(quote.originalProjectedInterest)],
              ['Recomputed Statutory Interest', formatInr(quote.recomputedStatutoryInterest)],
            ]}
          />
          <div className="grid grid-cols-2 gap-3">
            <StatTile label="Interest Rebate (if foreclosed today)" value={quote.interestRebateAmount} />
            <StatTile label="Net Payoff to Fully Close Today" value={quote.netPayoffAmount} emphasize />
          </div>
        </>
      )}
      <div>
        <Badge tone={loan.isPreclosed ? 'success' : 'neutral'}>{loan.isPreclosed ? 'Settled' : 'Open'}</Badge>
      </div>
      {canSettle ? (
        <PrimaryButton onClick={onSettle}>Record Cash Settlement</PrimaryButton>
      ) : (
        <p className="text-xs text-slate-400">Settlement actions require the CPF_SETTLEMENT_APPROVE permission.</p>
      )}
    </div>
  )
}

function AuditTab({ loan }: { loan: CpfLoanApplicationResponse }) {
  const { hasRole } = useAuth()
  const canView = hasRole('SUPER_ADMIN', 'HR_ADMIN')

  const { data, isLoading, isError } = useQuery({
    queryKey: ['cpf-loan-audit-trail', loan.id],
    queryFn: async () =>
      (await apiClient.get<Page<AuditLogResponse>>('/audit-logs', { params: { entityName: 'CpfLoanApplication', entityId: loan.id, size: 20 } })).data,
    enabled: canView,
  })

  if (!canView) {
    return <EmptyState message="Audit trail is restricted to Super Admin / HR Admin." />
  }
  if (isLoading) return <LoadingState label="Loading audit trail..." />
  if (isError) return <ErrorState message="Could not load the audit trail." />
  if (!data || data.content.length === 0) return <EmptyState message="No audit history recorded for this loan yet." />

  return (
    <div className="max-h-[55vh] space-y-3 overflow-auto">
      {data.content.map((log) => (
        <Card key={log.id} className="p-3">
          <div className="mb-1 flex items-center justify-between text-xs text-slate-500">
            <span className="font-medium text-slate-700">{log.action}</span>
            <span>{formatDate(log.createdAt, 'dd-MM-yyyy hh:mm a')} · {log.actingUsername}</span>
          </div>
          <JsonDiff before={log.beforeState} after={log.afterState} />
        </Card>
      ))}
    </div>
  )
}
