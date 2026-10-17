import { useQuery } from '@tanstack/react-query'
import { Info } from 'lucide-react'
import { apiClient } from '../../api/client'
import { Card } from '../common/ui'
import type { LeaveBalanceResponse, LeaveEntitlementBalanceResponse } from '../../types/api'

function Chip({ label, value, tone }: { label: string; value: string; tone: 'brand' | 'success' | 'neutral' | 'warning' }) {
  const toneClass = {
    brand: 'bg-brand-forest/10 text-brand-forest border-brand-forest/20',
    success: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    neutral: 'bg-slate-100 text-slate-600 border-slate-200',
    warning: 'bg-amber-50 text-amber-700 border-amber-200',
  }[tone]
  return (
    <div className={`rounded-lg border px-3 py-2 ${toneClass}`}>
      <p className="text-[11px] uppercase tracking-wide opacity-70">{label}</p>
      <p className="mt-0.5 text-lg font-semibold tabular-nums">{value}</p>
    </div>
  )
}

/** ALMS Phase 3, Section 2's "Split Balance Display Card" - EL encashable/enjoyable split (LeaveEntitlementBalanceController), CL/HPL/RH from the existing /leave-balances/mine. */
export function LeaveBalanceSplitCard({ year }: { year: number }) {
  const entitlementQuery = useQuery({
    queryKey: ['leave-entitlement-balance-mine', year],
    queryFn: async () =>
      (await apiClient.get<LeaveEntitlementBalanceResponse[]>('/v1/leave-entitlement-balance/mine', { params: { year } })).data,
  })
  const balancesQuery = useQuery({
    queryKey: ['leave-balances-mine', year],
    queryFn: async () => (await apiClient.get<LeaveBalanceResponse[]>('/leave-balances/mine', { params: { year } })).data,
  })

  const el = entitlementQuery.data?.find((b) => b.leaveTypeCode === 'EL')
  // UNIFIED_ACTIVE (accepted statutory-ledger backend): EL is ONE pool - the encashable/enjoyable split is not authoritative and is not shown.
  // The split remains only for LEGACY accounts; RECONCILIATION_REQUIRED is shown as such instead of guessing a balance.
  const elPool = balancesQuery.data?.find((b) => b.leaveTypeCode === 'EL')
  const elUnified = elPool?.authorityState === 'UNIFIED_ACTIVE'
  const elReconciling = elPool?.authorityState === 'RECONCILIATION_REQUIRED'
  const hpl = balancesQuery.data?.find((b) => b.leaveTypeCode === 'HPL')
  const cl = balancesQuery.data?.find((b) => b.leaveTypeCode === 'CL')
  const rh = balancesQuery.data?.find((b) => b.leaveTypeCode === 'RH')
  // Computed from the split rather than trusted from el.availableBalance directly - the two are
  // supposed to always agree, but deriving the total this way means a display never contradicts
  // itself even if a future write path ever lets them drift again.
  const totalElAvailable = elUnified ? Number(elPool!.unifiedAvailableDays ?? elPool!.availableDays) : el ? Number(el.availableBalance || 0) : null

  return (
    <Card>
      <h2 className="mb-3 text-sm font-semibold text-slate-700">Leave Balance Summary</h2>
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
        <Chip label="Total EL" value={totalElAvailable !== null ? totalElAvailable.toFixed(2) : '—'} tone="brand" />
        {elUnified ? (
          <>
            <Chip label="EL held by pending requests" value={(Number(elPool!.reservedDays) + Number(elPool!.reservedBufferDays ?? 0)).toFixed(2)} tone="warning" />
            <Chip label="EL used / encashed" value={Number(elPool!.usedDays).toFixed(2)} tone="neutral" />
          </>
        ) : (
          <>
            <Chip label="EL (pending reconciliation)" value={el ? el.availableBalance.toFixed(2) : '—'} tone="warning" />
          </>
        )}
        <Chip label="HPL" value={hpl ? hpl.availableDays.toFixed(1) : '—'} tone="neutral" />
        <Chip label="Casual Leave (CL)" value={cl ? cl.availableDays.toFixed(1) : '—'} tone="neutral" />
        <Chip
          label="Restricted Holiday (RH)"
          value={rh ? `${rh.usedDays.toFixed(0)}/${rh.creditedDays.toFixed(0)} used` : '—'}
          tone="warning"
        />
      </div>
      {elReconciling && (
        <p className="mt-3 rounded bg-amber-50 p-2 text-xs text-amber-800">Your Earned Leave / Half Pay Leave account is awaiting statutory reconciliation. Balances are not shown as authoritative until HR completes it, and EL encashment is unavailable meanwhile.</p>
      )}
      {elUnified && (
        <p className="mt-3 flex items-start gap-1.5 text-xs text-slate-500">
          <Info size={13} className="mt-0.5 shrink-0" />
          Earned Leave is a single statutory pool: physical leave and in-service encashment draw on the same balance, and pending requests hold days until decided.
        </p>
      )}
      {el && !elUnified && (
        <p className="mt-3 flex items-start gap-1.5 text-xs text-slate-500">
          <Info size={13} className="mt-0.5 shrink-0" />
          Enjoyable EL is debited first for physical leave to protect your encashable balance (Favorable Preservation).
        </p>
      )}
    </Card>
  )
}
