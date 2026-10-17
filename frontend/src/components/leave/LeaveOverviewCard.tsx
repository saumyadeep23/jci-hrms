import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import { apiClient } from '../../api/client'
import { formatDate } from '../../lib/date'
import { Badge, Card, SecondaryButton } from '../common/ui'
import type { LeaveEncashmentResponse } from '../../types/api'

interface MineItem { applicationNumber: string; applicationType: string; startDate: string; endDate: string; status: string }
interface MineResponse { items: MineItem[]; total: number }

/** Where the latest in-service encashment claim stands, from the two-gate approval columns the backend already returns. */
export function encashmentState(e: Pick<LeaveEncashmentResponse, 'hrApprovalStatus' | 'financeApprovalStatus'>): { label: string; tone: 'success' | 'warning' | 'danger' } {
  if (e.hrApprovalStatus === 'REJECTED' || e.financeApprovalStatus === 'REJECTED') return { label: 'Rejected', tone: 'danger' }
  if (e.financeApprovalStatus === 'APPROVED') return { label: 'Sanctioned', tone: 'success' }
  if (e.hrApprovalStatus === 'APPROVED') return { label: 'With Finance', tone: 'warning' }
  return { label: 'With HR', tone: 'warning' }
}

/**
 * Employee Leave dashboard strip on /leaves (the existing Leave page IS the dashboard; this only adds the at-a-glance state that the balance card, the
 * application forms and the applications list do not give): pending requests, the next sanctioned leave, the latest EL encashment claim, and a way into the
 * statutory Leave Account. Everything is read from existing endpoints; nothing here computes a balance or a business rule.
 */
export function LeaveOverviewCard({ onOpenAccount }: { onOpenAccount: () => void }) {
  const mine = useQuery({
    queryKey: ['ess-my-applications', 'overview'],
    queryFn: async () => (await apiClient.get<MineResponse>('/leave-applications/mine', { params: { page: 0, size: 50 } })).data,
  })
  const encashments = useQuery({
    queryKey: ['leave-encashment-mine'],
    queryFn: async () => (await apiClient.get<LeaveEncashmentResponse[]>('/v1/self-service/leave/encashment/mine')).data,
  })
  const today = new Date().toISOString().slice(0, 10)
  const items = mine.data?.items ?? []
  const pending = items.filter((i) => i.status === 'PENDING_APPROVAL')
  const upcoming = items.filter((i) => (i.status === 'APPROVED' || i.status === 'SANCTIONED') && i.endDate >= today).sort((a, b) => a.startDate.localeCompare(b.startDate))[0]
  const latestEncashment = [...(encashments.data ?? [])].sort((a, b) => b.id - a.id)[0]
  const state = latestEncashment ? encashmentState(latestEncashment) : null

  return (
    <Card>
      <div className="grid gap-3 text-sm sm:grid-cols-2 lg:grid-cols-4">
        <div>
          <p className="text-xs text-slate-400">Pending applications</p>
          <p className="text-lg font-semibold text-slate-700" data-testid="overview-pending">{mine.isLoading ? '···' : pending.length}</p>
        </div>
        <div>
          <p className="text-xs text-slate-400">Next sanctioned leave</p>
          <p className="font-medium text-slate-700" data-testid="overview-upcoming">
            {mine.isLoading ? '···' : upcoming ? `${upcoming.applicationType.replace(/_/g, ' ')} · ${formatDate(upcoming.startDate)} to ${formatDate(upcoming.endDate)}` : 'None scheduled'}
          </p>
        </div>
        <div>
          <p className="text-xs text-slate-400">EL encashment</p>
          <p className="font-medium text-slate-700" data-testid="overview-encashment">
            {encashments.isLoading ? '···' : latestEncashment && state ? <><Badge tone={state.tone}>{state.label}</Badge> <span className="text-xs text-slate-500">{latestEncashment.elDaysClaimed} days</span></> : 'No claims'}
          </p>
        </div>
        <div className="flex flex-wrap items-end gap-2 lg:justify-end">
          <SecondaryButton onClick={onOpenAccount}>My Leave Account</SecondaryButton>
          <Link to="/self-service/leave/encashment" className="text-xs font-medium text-brand-forest hover:underline">EL Encashment</Link>
        </div>
      </div>
    </Card>
  )
}

