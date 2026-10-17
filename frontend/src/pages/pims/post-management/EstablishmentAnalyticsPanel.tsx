import { useQuery } from '@tanstack/react-query'
import { Activity, AlertTriangle } from 'lucide-react'
import { apiClient } from '../../../api/client'
import { Card, ErrorState, LoadingState } from '../../../components/common/ui'

interface AnalyticsStock {
  sanctioned: number; allocated: number; occupied: number; vacant: number
  reserved: number; unavailable: number; unallocated: number; excessSeats: number; excessIncumbents: number
}
interface AnalyticsRecruitment {
  openRequisitions: number; awaitingAppointment: number; appointedPendingJoining: number; joined: number
}
interface AnalyticsPromotions {
  pendingApproval: number; approvedPendingExecution: number; executed: number; failed: number; expired: number
}
interface AnalyticsSeparations { pendingApproval: number; approved: number; effective: number }
interface AnalyticsDiagnostic { code: string; postId: number | null; detail: string }
export interface EstablishmentAnalyticsResponse {
  businessDate: string; calculatedAt: string
  stock: AnalyticsStock; recruitment: AnalyticsRecruitment
  promotions: AnalyticsPromotions; separations: AnalyticsSeparations
  diagnostics: AnalyticsDiagnostic[]
}

interface Props { enabled: boolean }

export function EstablishmentAnalyticsPanel({ enabled }: Props) {
  const analyticsQuery = useQuery({
    queryKey: ['establishment-analytics'],
    queryFn: async () =>
      (await apiClient.get<EstablishmentAnalyticsResponse>('/v1/establishment/analytics')).data,
    enabled,
  })

  if (!enabled) return null

  return (
    <Card className="mb-6" data-testid="analytics-panel">
      <div className="mb-3 flex items-center gap-2">
        <Activity size={14} className="text-brand-forest" />
        <p className="text-xs font-semibold uppercase tracking-wide text-slate-500">
          Integrated Establishment Analytics
        </p>
        {analyticsQuery.data && (
          <span className="ml-auto text-xs text-slate-400">as of {analyticsQuery.data.businessDate}</span>
        )}
      </div>

      {analyticsQuery.isLoading && <LoadingState label="Calculating establishment analytics..." />}
      {analyticsQuery.isError && <ErrorState message="Establishment analytics unavailable." />}

      {analyticsQuery.data && (
        <div className="space-y-4">
          {/* Stock summary */}
          <section>
            <p className="mb-2 text-[11px] font-semibold uppercase tracking-wide text-slate-400">Stock</p>
            <div className="grid grid-cols-3 gap-2 text-sm sm:grid-cols-5">
              <Metric label="Sanctioned" value={analyticsQuery.data.stock.sanctioned} />
              <Metric label="Occupied" value={analyticsQuery.data.stock.occupied} />
              <Metric label="Vacant" value={analyticsQuery.data.stock.vacant} />
              <Metric label="Unallocated" value={analyticsQuery.data.stock.unallocated} tone={analyticsQuery.data.stock.unallocated > 0 ? 'warn' : 'neutral'} />
              <Metric label="Excess Seats" value={analyticsQuery.data.stock.excessSeats} tone={analyticsQuery.data.stock.excessSeats > 0 ? 'danger' : 'neutral'} />
            </div>
          </section>

          {/* Workflow summary */}
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
            <section>
              <p className="mb-2 text-[11px] font-semibold uppercase tracking-wide text-slate-400">Recruitment</p>
              <div className="space-y-1 text-sm">
                <WorkflowRow label="Open requisitions" value={analyticsQuery.data.recruitment.openRequisitions} />
                <WorkflowRow label="Awaiting appointment" value={analyticsQuery.data.recruitment.awaitingAppointment} />
                <WorkflowRow label="Pending joining" value={analyticsQuery.data.recruitment.appointedPendingJoining} />
                <WorkflowRow label="Joined" value={analyticsQuery.data.recruitment.joined} />
              </div>
            </section>

            <section>
              <p className="mb-2 text-[11px] font-semibold uppercase tracking-wide text-slate-400">Promotions</p>
              <div className="space-y-1 text-sm">
                <WorkflowRow label="Pending approval" value={analyticsQuery.data.promotions.pendingApproval} />
                <WorkflowRow label="Approved / pending exec." value={analyticsQuery.data.promotions.approvedPendingExecution} />
                <WorkflowRow label="Executed" value={analyticsQuery.data.promotions.executed} />
                <WorkflowRow label="Expired" value={analyticsQuery.data.promotions.expired} tone={analyticsQuery.data.promotions.expired > 0 ? 'warn' : 'neutral'} />
              </div>
            </section>

            <section>
              <p className="mb-2 text-[11px] font-semibold uppercase tracking-wide text-slate-400">Separations</p>
              <div className="space-y-1 text-sm">
                <WorkflowRow label="Pending approval" value={analyticsQuery.data.separations.pendingApproval} />
                <WorkflowRow label="Approved" value={analyticsQuery.data.separations.approved} />
                <WorkflowRow label="Effective / completed" value={analyticsQuery.data.separations.effective} />
              </div>
            </section>
          </div>

          {/* Diagnostics */}
          {analyticsQuery.data.diagnostics.length > 0 && (
            <section>
              <p className="mb-1 flex items-center gap-1 text-[11px] font-semibold uppercase tracking-wide text-amber-600">
                <AlertTriangle size={11} /> Diagnostics ({analyticsQuery.data.diagnostics.length})
              </p>
              <div className="space-y-1">
                {analyticsQuery.data.diagnostics.map((d, i) => (
                  <p key={i} className="text-xs text-amber-700">
                    [{d.code}]{d.postId ? ` post ${d.postId}:` : ''} {d.detail}
                  </p>
                ))}
              </div>
            </section>
          )}
        </div>
      )}
    </Card>
  )
}

function Metric({ label, value, tone = 'neutral' }: { label: string; value: number; tone?: 'neutral' | 'warn' | 'danger' }) {
  const colors = { neutral: 'border-slate-200', warn: 'border-amber-200 bg-amber-50', danger: 'border-red-200 bg-red-50' }
  return (
    <div className={`rounded border p-2 ${colors[tone]}`}>
      <p className="text-xs text-slate-500">{label}</p>
      <p className="font-semibold text-slate-800">{value}</p>
    </div>
  )
}

function WorkflowRow({ label, value, tone = 'neutral' }: { label: string; value: number; tone?: 'neutral' | 'warn' }) {
  return (
    <div className="flex items-center justify-between">
      <span className="text-slate-500">{label}</span>
      <span className={`font-semibold ${tone === 'warn' && value > 0 ? 'text-amber-700' : 'text-slate-800'}`}>{value}</span>
    </div>
  )
}
