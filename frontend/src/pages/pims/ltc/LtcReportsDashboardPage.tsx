import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../../../api/client'
import { LtcLayout } from '../../../components/pims/LtcLayout'
import { Card, ErrorState, LoadingState, PageHeader } from '../../../components/common/ui'

interface LtcReportSummary {
  entitlementByStatus: Record<string, number>
  applicationByStatus: Record<string, number>
  pendingWorkflowCount: number
  pendingWithdrawalApprovals: number
  carryForwardAvailableCount: number
  carryForwardExpiredCount: number
  ordinaryExpiredCount: number
  serviceBookHandoffFailures: number
  tadaHandoffPending: number
  applicationByLtcType: Record<string, number>
  entitlementByBlock: Record<string, number>
}

function StatTile({ label, value, tone }: { label: string; value: number; tone?: 'warning' | 'danger' | 'neutral' }) {
  const bg = tone === 'warning' ? 'bg-amber-50 border-amber-200' : tone === 'danger' ? 'bg-red-50 border-red-200' : 'bg-slate-50 border-slate-200'
  const text = tone === 'warning' ? 'text-amber-700' : tone === 'danger' ? 'text-red-700' : 'text-slate-700'
  return (
    <div className={`rounded-lg border p-4 ${bg}`}>
      <div className={`text-2xl font-bold ${text}`}>{value}</div>
      <div className="mt-1 text-xs text-slate-500">{label}</div>
    </div>
  )
}

function MapTable({ title, data }: { title: string; data: Record<string, number> }) {
  const entries = Object.entries(data)
  if (entries.length === 0) return null
  return (
    <div>
      <h3 className="mb-2 text-sm font-semibold text-slate-700">{title}</h3>
      <table className="w-full text-sm">
        <thead>
          <tr className="border-b border-slate-200 text-left text-xs text-slate-500">
            <th className="pb-1 pr-4">Category</th>
            <th className="pb-1 text-right">Count</th>
          </tr>
        </thead>
        <tbody>
          {entries.map(([k, v]) => (
            <tr key={k} className="border-b border-slate-100">
              <td className="py-1 pr-4 text-slate-700">{k}</td>
              <td className="py-1 text-right font-medium text-slate-900">{v}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

export function LtcReportsDashboardPage() {
  const summaryQuery = useQuery({
    queryKey: ['ltc-reports-summary'],
    queryFn: async () =>
      (await apiClient.get<LtcReportSummary>('/v1/ltc/reports/summary')).data,
  })

  const d = summaryQuery.data

  return (
    <LtcLayout>
      <PageHeader
        title="LTC Reports"
        description="HR summary of LTC entitlement utilisation, workflow status, carry-forward and handoff exceptions."
      />

      {summaryQuery.isLoading && <LoadingState label="Loading LTC summary…" />}
      {summaryQuery.isError && <ErrorState message="Failed to load LTC report summary." retry={() => summaryQuery.refetch()} />}

      {d && (
        <div className="space-y-6">
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-4">
            <StatTile label="Pending Workflow" value={d.pendingWorkflowCount} tone="warning" />
            <StatTile label="Pending Withdrawal Approvals" value={d.pendingWithdrawalApprovals} tone="warning" />
            <StatTile label="Carry-Forward Available" value={d.carryForwardAvailableCount} />
            <StatTile label="Carry-Forward Expired" value={d.carryForwardExpiredCount} tone="danger" />
            <StatTile label="Ordinary Expired" value={d.ordinaryExpiredCount} tone="danger" />
            <StatTile label="SB Handoff Failures" value={d.serviceBookHandoffFailures} tone={d.serviceBookHandoffFailures > 0 ? 'danger' : 'neutral'} />
            <StatTile label="TA/DA Handoff Pending" value={d.tadaHandoffPending} tone={d.tadaHandoffPending > 0 ? 'warning' : 'neutral'} />
          </div>

          <div className="grid gap-6 md:grid-cols-2 lg:grid-cols-3">
            <Card>
              <MapTable title="Entitlements by Status" data={d.entitlementByStatus} />
            </Card>
            <Card>
              <MapTable title="Applications by Status" data={d.applicationByStatus} />
            </Card>
            <Card>
              <MapTable title="Applications by LTC Type" data={d.applicationByLtcType} />
            </Card>
            <Card className="md:col-span-2">
              <MapTable title="Entitlements by Block Year" data={d.entitlementByBlock} />
            </Card>
          </div>
        </div>
      )}
    </LtcLayout>
  )
}
