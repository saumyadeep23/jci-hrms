import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { formatDate } from '../../lib/date'
import { Badge, EmptyState, ErrorState, LoadingState } from '../common/ui'
import { Modal } from '../common/Modal'
import { SOURCE_LABELS } from '../../lib/leaveLedger'
import { useState } from 'react'
import type { LeaveBalanceResponse, LeaveEncashmentResponse, LeaveEntitlementBalanceResponse, LeaveLedgerEntryResponse } from '../../types/api'


function SummaryStat({ label, value, tone }: { label: string; value: string; tone?: 'amber' }) {
  return (
    <div className={`rounded-md border px-3 py-2 ${tone === 'amber' ? 'border-amber-200 bg-amber-50' : 'border-slate-200 bg-slate-50'}`}>
      <p className={`text-[11px] uppercase tracking-wide ${tone === 'amber' ? 'text-amber-600' : 'text-slate-400'}`}>{label}</p>
      <p className={`mt-0.5 text-sm font-semibold tabular-nums ${tone === 'amber' ? 'text-amber-700' : 'text-slate-800'}`}>{value}</p>
    </div>
  )
}

/** An application still holding an encashable-EL reservation - HR gate pending, or HR approved but Finance gate still pending. */
function isUnderProcess(app: LeaveEncashmentResponse): boolean {
  // A withdrawal releases the reservation in LeaveEncashmentService.withdraw().
  // It must therefore never appear as an active hold alongside a later claim.
  return app.withdrawnAt === null && (
    app.hrApprovalStatus === 'PENDING' || (app.hrApprovalStatus === 'APPROVED' && app.financeApprovalStatus === 'PENDING')
  )
}

type Row =
  | { kind: 'ledger'; date: string; entry: LeaveLedgerEntryResponse }
  | { kind: 'hold'; date: string; application: LeaveEncashmentResponse }

/**
 * A certified reconciliation may adopt a same-day baseline take-on as its
 * opening evidence. Older data could contain both the baseline credit and a
 * technical migration-opening credit for that identical amount. The former
 * is the actual statutory opening; the latter remains in the audit data but
 * must not be counted again in this running balance.
 */
export function isSupersededMigrationOpening(entry: LeaveLedgerEntryResponse, entries: LeaveLedgerEntryResponse[]): boolean {
  return entry.source === 'MIGRATION_OPENING_BALANCE' && entries.some((candidate) =>
    candidate.source === 'BASELINE_TAKEON'
    && candidate.entryDate === entry.entryDate
    && candidate.deltaDays === entry.deltaDays,
  )
}

/**
 * Read-only EL sub-ledger audit trail for one employee - opened from the
 * In-Service EL Encashment admin review queue's "View Ledger" action so a
 * Gate 1 (HR) or Gate 2 (Finance) reviewer can see the transactions behind a
 * pending claim before deciding it. "Balance After" is derived client-side
 * (running total seeded from the sub-ledger's own openingBalance, entries
 * applied oldest-first) since leave_ledger_entries only stores each delta,
 * not a running balance column. Still-pending encashment applications are
 * merged into the same chronological run as amber "hold" rows - they haven't
 * hit leave_ledger_entries yet (that only happens on Finance's final
 * sanction), but they've already reserved days out of encashableAvailable,
 * so the ledger's own ending balance would otherwise look 20 days too high
 * for as long as the claim stays undecided.
 */
export function ElLedgerModal({ employeeId, employeeLabel, onClose, self = false }: { employeeId: number; employeeLabel: string; onClose: () => void; self?: boolean }) {
  const year = new Date().getFullYear()
  // Statutory Leave Account: EL and HPL are separate ledgers of the same immutable statutory ledger. Read-only - no balance editing anywhere.
  const [leaveType, setLeaveType] = useState<'EL' | 'HPL'>('EL')
  // The signed-in employee's own authoritative pool (backend leave-balances/mine); for UNIFIED_ACTIVE it replaces the legacy encashable/enjoyable split.
  const poolQuery = useQuery({
    queryKey: ['leave-balances-mine', year],
    enabled: self,
    queryFn: async () => (await apiClient.get<LeaveBalanceResponse[]>('/leave-balances/mine', { params: { year } })).data,
  })
  // A disabled query can still expose cached /mine data from the parent page.
  // Only self-service may use that pool; reviewers must use the target employee's balances.
  const pool = self ? poolQuery.data?.find((b) => b.leaveTypeCode === leaveType) : undefined
  const unified = pool?.authorityState === 'UNIFIED_ACTIVE'

  const balanceQuery = useQuery({
    queryKey: [self ? 'leave-entitlement-balance-mine' : 'leave-entitlement-balance-by-employee', employeeId, year],
    queryFn: async () =>
      (await apiClient.get<LeaveEntitlementBalanceResponse[]>(
        self ? '/v1/leave-entitlement-balance/mine' : `/v1/leave-entitlement-balance/by-employee/${employeeId}`,
        {
        params: { year },
        },
      )).data,
  })
  const el = balanceQuery.data?.find((b) => b.leaveTypeCode === 'EL')

  const ledgerQuery = useQuery({
    queryKey: ['leave-ledger-entries', leaveType, employeeId],
    queryFn: async () =>
      (await apiClient.get<LeaveLedgerEntryResponse[]>('/leave-ledger-entries', {
        params: { employeeId, leaveTypeCode: leaveType },
      })).data,
  })

  const applicationsQuery = useQuery({
    queryKey: [self ? 'leave-encashment-mine' : 'leave-encashment-by-employee', employeeId],
    queryFn: async () => (await apiClient.get<LeaveEncashmentResponse[]>(
      self ? '/v1/self-service/leave/encashment/mine' : `/v1/admin/leave/encashment/by-employee/${employeeId}`,
    )).data,
  })
  const underProcess = leaveType === 'EL' ? (applicationsQuery.data ?? []).filter(isUnderProcess) : []
  const reservedDays = underProcess.reduce((sum, app) => sum + app.elDaysClaimed, 0)
  // The statutory EL account is one account: the main credit is capped at 300
  // days and any verified excess is retained as Separate EL Credit. The legacy
  // encashable/enjoyable projection may already exclude reservations, so it
  // must not be used to calculate this audit view.
  const mainElCredit = el?.currentBalance ?? null
  const separateElCredit = el?.separateAccountCurrent ?? null
  const availableBeforeHold = mainElCredit == null || separateElCredit == null ? null : mainElCredit + separateElCredit
  const availableAfterHold = availableBeforeHold == null ? null : Math.max(0, availableBeforeHold - reservedDays)

  const ledgerEntries = ledgerQuery.data ?? []
  const supersededMigrationOpeningCount = ledgerEntries.filter((entry) => isSupersededMigrationOpening(entry, ledgerEntries)).length
  const displayedLedgerEntries = ledgerEntries.filter((entry) => !isSupersededMigrationOpening(entry, ledgerEntries))

  const rows: Row[] = [
    ...displayedLedgerEntries.map((entry): Row => ({ kind: 'ledger', date: entry.entryDate, entry })),
    ...underProcess.map((application): Row => ({ kind: 'hold', date: application.applicationDate, application })),
  ].sort((a, b) => new Date(a.date).getTime() - new Date(b.date).getTime())

  // Starts at 0, not el.openingBalance: the ledger's own chronologically-first entry for an
  // employee's EL is always the BASELINE_TAKEON row itself (LeaveBaselineTakeOnService writes
  // opening_balance onto the entitlement AND a matching ledger entry with the same delta at the
  // same time) - seeding at openingBalance would double-count that entry's own effect on top of
  // the balance it establishes. A hold row subtracts like a debit, since that's exactly what a
  // reservation does to available balance even before it becomes a real ledger entry.
  const withRunningBalance = rows.reduce<{ row: Row; balanceAfter: number }[]>((acc, row) => {
    const previous = acc.length > 0 ? acc[acc.length - 1].balanceAfter : 0
    acc.push({ row, balanceAfter: previous + (row.kind === 'ledger' ? row.entry.deltaDays : -row.application.elDaysClaimed) })
    return acc
  }, [])
  const mostRecentFirst = [...withRunningBalance].reverse()

  const isLoading = balanceQuery.isLoading || ledgerQuery.isLoading || applicationsQuery.isLoading || (self && poolQuery.isLoading)
  const isError = balanceQuery.isError || ledgerQuery.isError || applicationsQuery.isError

  return (
    <Modal title={`${self ? 'My Leave Account' : leaveType + ' Ledger'} - ${employeeLabel}`} onClose={onClose} maxWidthClassName="max-w-3xl">
      {isLoading && <LoadingState label="Loading EL ledger..." />}
      {isError && <ErrorState message="Could not load the EL ledger for this employee." />}

      {!isLoading && !isError && (
        <>
          {self && (
            <div className="mb-3 flex gap-2">
              {(['EL', 'HPL'] as const).map((t) => (
                <button key={t} type="button" onClick={() => setLeaveType(t)} className={`rounded-full px-3 py-1 text-xs font-medium ${leaveType === t ? 'bg-brand-forest text-white' : 'bg-slate-100 text-slate-600'}`}>{t === 'EL' ? 'Earned Leave' : 'Half Pay Leave'}</button>
              ))}
            </div>
          )}
          {unified && pool && (
            <div className="mb-3 grid grid-cols-2 gap-2 sm:grid-cols-4">
              <SummaryStat label="Credited" value={pool.creditedDays.toFixed(2)} />
              <SummaryStat label="Used / encashed" value={pool.usedDays.toFixed(2)} />
              <SummaryStat label="Held by pending requests" value={(pool.reservedDays + (pool.reservedBufferDays ?? 0)).toFixed(2)} tone="amber" />
              <SummaryStat label="Available (single statutory pool)" value={(pool.unifiedAvailableDays ?? pool.availableDays).toFixed(2)} />
            </div>
          )}
          {pool?.authorityState === 'RECONCILIATION_REQUIRED' && <p className="mb-3 rounded bg-amber-50 p-2 text-xs text-amber-800">This account is awaiting statutory reconciliation; balances are not authoritative yet.</p>}
          {!unified && leaveType === 'EL' && (
          <div className="mb-2 grid grid-cols-2 gap-2 sm:grid-cols-4">
            <SummaryStat label="Main EL Credit" value={mainElCredit?.toFixed(2) ?? '—'} />
            <SummaryStat label="Separate EL Credit" value={separateElCredit?.toFixed(2) ?? '—'} />
            <SummaryStat label="Availed (Physical)" value={el ? el.availedDays.toFixed(2) : '—'} />
            <SummaryStat label="Encashed" value={el ? el.encashedDays.toFixed(2) : '—'} />
            <SummaryStat label="Total EL Credit" value={availableBeforeHold?.toFixed(2) ?? '—'} />
            <SummaryStat label="Under Process (Hold)" value={reservedDays.toFixed(2)} tone="amber" />
            <SummaryStat
              label="Available after hold"
              value={availableAfterHold?.toFixed(2) ?? '—'}
            />
          </div>
          )}
          {el && !unified && leaveType === 'EL' && (
            <p className="mb-4 text-[11px] text-slate-400">
              Main EL Credit {mainElCredit?.toFixed(2) ?? '—'} + Separate EL Credit {separateElCredit?.toFixed(2) ?? '—'} - Under
              Process {reservedDays.toFixed(2)} = Available after hold {availableAfterHold?.toFixed(2) ?? '—'}
            </p>
          )}
          {supersededMigrationOpeningCount > 0 && (
            <p className="mb-3 rounded bg-slate-50 p-2 text-xs text-slate-600">
              A legacy migration opening duplicates the certified baseline opening. It remains in the audit history but is excluded from this running balance.
            </p>
          )}

          {mostRecentFirst.length === 0 && <EmptyState message={`No ${leaveType} ledger entries recorded yet.`} />}
          {mostRecentFirst.length > 0 && (
            <div className="overflow-x-auto">
              <table className="w-full min-w-[640px] border-collapse text-xs">
                <thead>
                  <tr className="border-b border-slate-300 text-left text-slate-500">
                    <th className="py-2 pr-3">Entry Date</th>
                    <th className="py-2 pr-3">Source</th>
                    <th className="py-2 pr-3 text-right">Credit/Debit</th>
                    <th className="py-2 pr-3 text-right">Balance After</th>
                    <th className="py-2 pl-3">Remarks / Ref</th>
                  </tr>
                </thead>
                <tbody>
                  {mostRecentFirst.map(({ row, balanceAfter }) =>
                    row.kind === 'hold' ? (
                      <tr key={`hold-${row.application.id}`} className="border-b border-slate-100 bg-amber-50/50">
                        <td className="py-1.5 pr-3 tabular-nums">{formatDate(row.application.applicationDate)}</td>
                        <td className="py-1.5 pr-3">
                          In-Service Encashment (Claim #{row.application.id}){' '}
                          <Badge tone="warning">UNDER REVIEW</Badge>
                        </td>
                        <td className="py-1.5 pr-3 text-right tabular-nums font-medium text-amber-700">
                          -{row.application.elDaysClaimed.toFixed(2)} (Hold)
                        </td>
                        <td className="py-1.5 pr-3 text-right tabular-nums">{balanceAfter.toFixed(2)}</td>
                        <td className="py-1.5 pl-3 text-slate-500">Application pending sanction; days held from available balance</td>
                      </tr>
                    ) : (
                      <tr key={`entry-${row.entry.id}`} className="border-b border-slate-100">
                        <td className="py-1.5 pr-3 tabular-nums">{formatDate(row.entry.entryDate)}</td>
                        <td className="py-1.5 pr-3">{SOURCE_LABELS[row.entry.source] ?? row.entry.source}</td>
                        <td
                          className={`py-1.5 pr-3 text-right tabular-nums font-medium ${row.entry.deltaDays >= 0 ? 'text-emerald-600' : 'text-red-600'}`}
                        >
                          {row.entry.deltaDays >= 0 ? '+' : ''}
                          {row.entry.deltaDays.toFixed(2)}
                        </td>
                        <td className="py-1.5 pr-3 text-right tabular-nums">{balanceAfter.toFixed(2)}</td>
                        <td className="py-1.5 pl-3 text-slate-500">
                          {row.entry.description}
                          {row.entry.relatedLeaveApplicationId && ` (App #${row.entry.relatedLeaveApplicationId})`}
                          {row.entry.relatedDailyAttendanceId && ` (Attendance #${row.entry.relatedDailyAttendanceId})`}
                        </td>
                      </tr>
                    ),
                  )}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}
    </Modal>
  )
}
