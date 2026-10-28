import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { useAuth } from '../../../auth/AuthContext'
import { Card, ErrorState, LoadingState } from '../../../components/common/ui'
import { describeApiError } from '../../../lib/apiError'
import type { BatchResponse, ReadyItem } from '../types'
import type { RemittanceWorkspaceTabKey } from '../RemittanceWorkspacePage'

function money(n: number): string {
  return n.toLocaleString('en-IN', { maximumFractionDigits: 2 })
}

/** Landing tab - payable liabilities, pending preparation/authorization, submitted payments, failures and unreconciled amounts, all derived client-side from the same /ready-for-payment and /batches lists the other tabs use (no separate summary endpoint). */
export function OverviewTab({ onNavigateToTab }: { onNavigateToTab: (tab: RemittanceWorkspaceTabKey) => void }) {
  const { hasPermission } = useAuth()
  const readyQuery = useQuery({
    queryKey: ['remittance-ready-for-payment'],
    queryFn: async () => (await apiClient.get<ReadyItem[]>('/v1/remittance/ready-for-payment')).data,
  })
  const batchesQuery = useQuery({
    queryKey: ['remittance-batches'],
    queryFn: async () => (await apiClient.get<BatchResponse[]>('/v1/remittance/batches')).data,
  })

  if (readyQuery.isLoading || batchesQuery.isLoading) return <LoadingState label="Loading overview..." />
  if (readyQuery.isError) return <ErrorState message={describeApiError(readyQuery.error, 'Could not load ready-for-payment liabilities.')} retry={readyQuery.refetch} />
  if (batchesQuery.isError) return <ErrorState message={describeApiError(batchesQuery.error, 'Could not load batches.')} retry={batchesQuery.refetch} />

  const ready = readyQuery.data ?? []
  const batches = batchesQuery.data ?? []
  const readyTotal = ready.reduce((sum, r) => sum + r.amount, 0)
  const pendingPrep = batches.filter((b) => b.status === 'DRAFT')
  const pendingAuth = batches.filter((b) => b.status === 'SUBMITTED_FOR_AUTHORIZATION')
  const bankSubmitted = batches.filter((b) => b.status === 'BANK_SUBMITTED')
  const failedOrPartial = batches.filter((b) => b.status === 'PARTIALLY_COMPLETED')
  const unreconciledAmount = bankSubmitted.reduce((sum, b) => sum + b.totalAmount, 0)

  const cards: { label: string; value: string; onClick?: () => void }[] = [
    { label: 'Payable liabilities (ready for payment)', value: `${ready.length} · ₹${money(readyTotal)}`, onClick: () => onNavigateToTab('ready') },
    { label: 'Draft batches (pending preparation)', value: String(pendingPrep.length), onClick: () => onNavigateToTab('preparation') },
    { label: 'Pending authorization', value: String(pendingAuth.length), onClick: () => onNavigateToTab('authorization') },
    { label: 'Bank-submitted, awaiting reconciliation', value: `${bankSubmitted.length} · ₹${money(unreconciledAmount)}`, onClick: () => onNavigateToTab('reconciliation') },
    { label: 'Batches with failures (partially completed)', value: String(failedOrPartial.length), onClick: () => onNavigateToTab('reconciliation') },
  ]

  return (
    <div className="space-y-4">
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
        {cards.map((c) => (
          <Card key={c.label} className={c.onClick ? 'cursor-pointer hover:border-brand-forest' : ''}>
            <button type="button" onClick={c.onClick} className="w-full text-left" disabled={!c.onClick}>
              <p className="text-xs font-medium text-slate-500">{c.label}</p>
              <p className="mt-1 text-xl font-semibold text-slate-800">{c.value}</p>
            </button>
          </Card>
        ))}
      </div>
      {!hasPermission('REMITTANCE_PREPARE') && !hasPermission('REMITTANCE_AUTHORIZE') && (
        <Card><p className="text-xs text-slate-500">You have read-only access to this workspace.</p></Card>
      )}
    </div>
  )
}
