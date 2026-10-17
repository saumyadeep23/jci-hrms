import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import { apiClient } from '../../api/client'
import { LATE_PENALTY_ENDPOINT, LATE_PENALTY_KEY } from '../../lib/latePenalty'
import { LC_ENDPOINT, LC_KEY } from '../../lib/lateCondonation'
import type { LateCondonationBatchSummary, LatePenaltyRow } from '../../types/api'
import { Card } from '../common/ui'
import { LatePenaltyTable } from '../leave/LatePenaltyTable'

/**
 * ESS view under the attendance page (next to the Attendance Regularization GUI - no separate Leave page): the employee's own automatic late-attendance
 * leave deductions, whether a condonation is pending / approved / rejected, and the linked reversal; plus, for a reporting / forwarding authority, the
 * condonation requests routed to them. Renders nothing at all when there is nothing to show.
 */
export function MyLatePenaltiesCard() {
  const mine = useQuery({
    queryKey: [LATE_PENALTY_KEY, 'mine'],
    queryFn: async () => (await apiClient.get<LatePenaltyRow[]>(`${LATE_PENALTY_ENDPOINT}/mine`)).data,
  })
  const awaiting = useQuery({
    queryKey: [LATE_PENALTY_KEY, 'awaiting'],
    queryFn: async () => (await apiClient.get<LatePenaltyRow[]>(`${LATE_PENALTY_ENDPOINT}/awaiting-my-decision`)).data,
  })
  // Monthly condonation batches frozen to this officer (HoD / CVO / Regional Manager). Assignment based: an ordinary employee simply has none.
  const batches = useQuery({
    queryKey: [LC_KEY, 'authority-batches', 'card'], retry: false,
    queryFn: async () => (await apiClient.get<LateCondonationBatchSummary[]>(`${LC_ENDPOINT}/authority/batches`)).data,
  })
  const authorityBatches = batches.data ?? []
  const myRows = mine.data ?? []
  const decideRows = awaiting.data ?? []
  if (myRows.length === 0 && decideRows.length === 0 && authorityBatches.length === 0) return null
  return (
    <div className="mt-6 space-y-4">
      {authorityBatches.length > 0 && (
        <Card>
          <h3 className="mb-1 text-sm font-semibold text-slate-800">Late attendance condonation assigned to you</h3>
          <p className="text-xs text-slate-600">{authorityBatches.length} monthly batch(es), {authorityBatches.reduce((n, b) => n + b.outstanding, 0)} case(s) outstanding for your decision.</p>
          <Link to="/leave/late-condonation" className="mt-2 inline-block text-sm font-medium text-brand-forest underline">Review and decide</Link>
        </Card>
      )}
      {decideRows.length > 0 && (
        <Card>
          <h3 className="mb-1 text-sm font-semibold text-slate-800">Late-attendance condonation requests awaiting your decision</h3>
          <LatePenaltyTable rows={decideRows} />
        </Card>
      )}
      {myRows.length > 0 && (
        <Card>
          <h3 className="mb-1 text-sm font-semibold text-slate-800">My late-attendance leave deductions</h3>
          <p className="mb-3 text-xs text-slate-500">A 0.5-day deduction is made automatically. Condonation is handled through the monthly HR Personnel process and decided by your competent authority - you do not need to request anything. If it is approved, a linked reversal is posted and the original deduction stays on record.</p>
          <LatePenaltyTable rows={myRows} showEmployee={false} />
        </Card>
      )}
    </div>
  )
}
