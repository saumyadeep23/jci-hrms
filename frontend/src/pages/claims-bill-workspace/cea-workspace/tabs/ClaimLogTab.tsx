import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useAuth } from '../../../../auth/AuthContext'
import { Badge, Card, EmptyState, ErrorState, LoadingState, SecondaryButton } from '../../../../components/common/ui'
import { describeApiError } from '../../../../lib/apiError'
import type { CeaClaimResponse, CeaClaimStatus } from '../../../../types/api'
import { fetchAllCeaClaims, fetchCeaClaimHistory, fetchMyCeaClaimHistory, fetchMyCeaClaims } from '../shared/ceaApi'
import { ActionHistoryList } from '../shared/ActionHistoryList'
import { CLAIM_TYPE_LABELS, formatInr, STATUS_TONE } from '../shared/ceaShared'

const STATUS_OPTIONS: Array<CeaClaimStatus | 'ALL'> = ['ALL', 'SUBMITTED', 'VERIFIED', 'BILL_PASSED', 'DISBURSED', 'REJECTED']

/**
 * Claim Log & Trail - searchable/filterable claim list, each row drilling down into its full,
 * persisted action trail (never reconstructed from current-state fields - see ActionHistoryList).
 * Scoped to the caller's own claims for an employee-only session, or every claim in scope for
 * HR/Finance/Register viewers.
 */
export function ClaimLogTab() {
  const { hasPermission } = useAuth()
  const isReviewer = hasPermission('CEA_HR_VIEW', 'CEA_FINANCE_VIEW', 'CEA_REGISTER_VIEW')
  const [search, setSearch] = useState('')
  const [statusFilter, setStatusFilter] = useState<CeaClaimStatus | 'ALL'>('ALL')
  const [selected, setSelected] = useState<CeaClaimResponse | null>(null)

  const claimsQuery = useQuery({
    queryKey: isReviewer ? ['cea-claims-all'] : ['cea-my-claims'],
    queryFn: () => (isReviewer ? fetchAllCeaClaims() : fetchMyCeaClaims()),
  })

  const historyQuery = useQuery({
    queryKey: ['cea-claim-history', selected?.id, isReviewer],
    queryFn: () => (isReviewer ? fetchCeaClaimHistory(selected!.id) : fetchMyCeaClaimHistory(selected!.id)),
    enabled: selected != null,
  })

  const rows = (claimsQuery.data ?? []).filter((c) => {
    if (statusFilter !== 'ALL' && c.claimStatus !== statusFilter) return false
    if (search.trim() === '') return true
    const q = search.trim().toLowerCase()
    return c.claimNo.toLowerCase().includes(q) || c.fullName.toLowerCase().includes(q) || c.employeeCode.toLowerCase().includes(q) || c.dependentName.toLowerCase().includes(q)
  })

  return (
    <div className="space-y-4">
      <Card>
        <div className="mb-3 flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="text-sm font-semibold text-slate-700">Claim Log &amp; Trail</h2>
            <p className="mt-0.5 text-xs text-slate-500">Claim movements, officer actions, amounts, and remarks in chronological order.</p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <input
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Search claim, employee, or child..."
              className="w-56 rounded-md border border-slate-300 px-3 py-2 text-xs"
            />
            <select
              value={statusFilter}
              onChange={(e) => setStatusFilter(e.target.value as CeaClaimStatus | 'ALL')}
              className="rounded-md border border-slate-300 px-2 py-2 text-xs"
            >
              {STATUS_OPTIONS.map((s) => (
                <option key={s} value={s}>
                  {s === 'ALL' ? 'All statuses' : s}
                </option>
              ))}
            </select>
          </div>
        </div>

        {claimsQuery.isLoading && <LoadingState label="Loading claims..." />}
        {claimsQuery.isError && <ErrorState message={describeApiError(claimsQuery.error, 'Could not load claims.')} retry={claimsQuery.refetch} />}
        {claimsQuery.isSuccess && rows.length === 0 && <EmptyState message="No claims match this filter." />}

        {rows.length > 0 && (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[900px] border-collapse text-xs">
              <thead>
                <tr className="border-b border-slate-300 text-left text-slate-500">
                  <th className="py-2 pr-3">Claim / Employee</th>
                  <th className="py-2 pr-3">Child / Type</th>
                  <th className="py-2 pr-3 text-right">Claimed</th>
                  <th className="py-2 pr-3 text-right">Admissible</th>
                  <th className="py-2 pr-3">Status</th>
                  <th className="py-2 pl-3">Action</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((c) => (
                  <tr key={c.id} className={`border-b border-slate-100 ${selected?.id === c.id ? 'bg-slate-50' : ''}`}>
                    <td className="py-1.5 pr-3">
                      <span className="font-medium">#{c.claimNo}</span>
                      <span className="block text-slate-400">{c.employeeCode} · {c.fullName}</span>
                    </td>
                    <td className="py-1.5 pr-3">
                      {c.dependentName}
                      <span className="block text-slate-400">{CLAIM_TYPE_LABELS[c.claimType]}</span>
                    </td>
                    <td className="py-1.5 pr-3 text-right tabular-nums">{formatInr(c.claimedAmount)}</td>
                    <td className="py-1.5 pr-3 text-right tabular-nums">{formatInr(c.admissibleAmount)}</td>
                    <td className="py-1.5 pr-3">
                      <Badge tone={STATUS_TONE(c.claimStatus)}>{c.claimStatus}</Badge>
                    </td>
                    <td className="py-1.5 pl-3">
                      <SecondaryButton onClick={() => setSelected(c)}>View trail</SecondaryButton>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>

      {selected && (
        <Card>
          <div className="mb-3 flex items-center justify-between">
            <div>
              <h3 className="text-sm font-semibold text-slate-700">
                #{selected.claimNo} &middot; {selected.fullName}
              </h3>
              <p className="text-xs text-slate-500">{selected.dependentName} · {CLAIM_TYPE_LABELS[selected.claimType]}</p>
            </div>
            <Badge tone={STATUS_TONE(selected.claimStatus)}>{selected.claimStatus}</Badge>
          </div>
          <ActionHistoryList entries={historyQuery.data} isLoading={historyQuery.isLoading} />
        </Card>
      )}
    </div>
  )
}
